package com.empresa.erp.core.tenant.conexao;

import java.nio.ByteBuffer;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Semaphore;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

import javax.sql.DataSource;

import org.springframework.data.jpa.repository.support.JpaRepositoryFactory;
import org.springframework.jdbc.datasource.AbstractDataSource;

import com.empresa.erp.core.persistencia.tenant.config.ValidadorSchemaTenant;
import com.empresa.erp.core.tenant.conexao.RegistroObservacaoProvisionamento.Conta;
import com.empresa.erp.core.tenant.conexao.RegistroObservacaoProvisionamento.Evidencia;
import com.empresa.erp.domain.acesso.abrangencia.repository.PermissaoAbrangenciaRepository;
import com.empresa.erp.domain.acesso.perfil.repository.PerfilRepository;
import com.empresa.erp.domain.acesso.perfilPermissao.repository.PerfilPermissaoRepository;
import com.empresa.erp.domain.acesso.permissao.repository.PermissaoRepository;
import com.empresa.erp.domain.acesso.usuarioOrganizacao.repository.UsuarioOrganizacaoRepository;
import com.empresa.erp.domain.acesso.usuarioPerfil.repository.UsuarioPerfilRepository;
import com.empresa.erp.domain.organizacao.provisionamento.service.ProvisionamentoOrganizacaoService;
import com.empresa.erp.domain.organizacao.repository.OrganizacaoRepository;
import com.empresa.erp.domain.plataforma.organizacao.convite.record.ConviteOrganizacaoRecord;
import com.empresa.erp.domain.plataforma.tenant.provisionamento.EfeitosExternosProvisionamentoTenantPort.EstadoEfeito;
import com.empresa.erp.domain.plataforma.tenant.provisionamento.EfeitosExternosProvisionamentoTenantPort.Identidade;
import com.empresa.erp.domain.plataforma.tenant.repository.OperacaoProvisionamentoTenantPlataformaRepository.IntencaoEfeito;
import com.empresa.erp.domain.usuario.model.UsuarioModel;
import com.empresa.erp.domain.usuario.record.UsuarioRecord;
import com.mysql.cj.jdbc.MysqlDataSource;

import jakarta.persistence.EntityManager;

final class AdministradorProvisionamentoMySql {

    private static final Map<String, Set<String>> GRANTS = grants();
    private static final String ACEITE = """
            FROM convite_provisionamento_credencial credencial
            JOIN convite_organizacao convite ON convite.id = credencial.convite_id
            WHERE convite.provisionamento_operacao_id = :operacao AND convite.provisionamento_geracao = :geracao
              AND convite.provisionamento_intencao = :intencao
              AND CAST(convite.nome_organizacao AS BINARY) = CAST(:nome AS BINARY)
              AND CAST(convite.email_administrador AS BINARY) = CAST(:email AS BINARY)
              AND convite.status = 'ACEITO' AND convite.aceito_em < convite.expira_em
              AND convite.provisionamento_credencial_em IS NOT NULL AND convite.removido_em IS NULL
            """;

    private final PoliticaDestinoTenant politica;
    private final ConfiguradorPoolTenant.Parametros parametros;
    private final ResolvedorCredencialBancoTenantPort segredos;
    private final ValidadorSchemaTenant validador;
    private final String host;
    private final String usuarioCriacao;
    private final Semaphore vagas;

    AdministradorProvisionamentoMySql(PoliticaDestinoTenantProperties politica,
            ConfiguradorPoolTenant.Parametros parametros, ResolvedorCredencialBancoTenantPort segredos,
            ValidadorSchemaTenant validador, String host, String contaCriacao, int concorrencia) {
        if (!host.matches("[A-Za-z0-9_.:-]{1,255}") || !contaCriacao.contains("@")) {
            throw new IllegalArgumentException("Identidade de provisionamento administrativo invalida.");
        }
        this.politica = politica.politica();
        this.parametros = parametros;
        this.segredos = segredos;
        this.validador = validador;
        this.host = host;
        this.usuarioCriacao = contaCriacao.substring(0, contaCriacao.indexOf('@'));
        this.vagas = new Semaphore(concorrencia);
    }

    EstadoEfeito processar(Identidade identidade, MetadadosConexaoTenant alvo, Evidencia prova,
            ConviteOrganizacaoRecord dados, IntencaoEfeito registro, IntencaoEfeito intencao,
            long expira, BooleanSupplier vigente, Supplier<IntencaoEfeito> despachar) {
        return usar(identidade, alvo, prova, expira, vigente, (fonte, autorizado) -> {
            Recibo recibo = recibo(fonte, identidade, dados, registro, intencao, expira);
            if (recibo != null) {
                return recibo.valido() ? EstadoEfeito.CONCLUIDO_CONFIRMADO : EstadoEfeito.CONFLITO_DE_PROPRIEDADE;
            }
            if (intencao != null || !possuiCredencial(fonte, identidade, dados, registro, expira)) {
                return EstadoEfeito.INDETERMINADO;
            }
            if (despachar == null) {
                return EstadoEfeito.AUSENTE_CONFIRMADO;
            }
            IntencaoEfeito despacho = autorizado.getAsBoolean() ? despachar.get() : null;
            if (despacho == null || !autorizado.getAsBoolean()) {
                return EstadoEfeito.INDETERMINADO;
            }
            validador.transacaoProvisionamento(fonte, autorizado,
                    em -> criar(em, identidade, dados, registro, despacho, expira));
            return EstadoEfeito.CONCLUIDO_CONFIRMADO;
        }, EstadoEfeito.INDETERMINADO);
    }

    boolean descartarCredencialCancelada(Identidade identidade, MetadadosConexaoTenant alvo, Evidencia prova,
            IntencaoEfeito registro, long expira, BooleanSupplier cancelamentoVigente) {
        return usar(identidade, alvo, prova, expira, cancelamentoVigente, (fonte, autorizado) -> {
            try (var conexao = fonte.getConnection()) {
                conexao.setAutoCommit(false);
                try {
                    if (!autorizado.getAsBoolean()) {
                        conexao.rollback();
                        return false;
                    }
                    try (var comando = conexao.prepareStatement("""
                            DELETE FROM convite_provisionamento_credencial
                            WHERE convite_id = (
                                SELECT id FROM convite_organizacao
                                WHERE provisionamento_operacao_id = ?
                                  AND provisionamento_geracao = ? AND provisionamento_intencao = ?
                            )
                            """)) {
                        SondaObservacaoProvisionamentoMySql.limitarConsulta(comando, expira);
                        comando.setLong(1, identidade.operacaoId());
                        comando.setLong(2, registro.geracao());
                        comando.setBytes(3, binario(registro.chave()));
                        comando.executeUpdate();
                    }
                    if (!autorizado.getAsBoolean()) {
                        conexao.rollback();
                        return false;
                    }
                    conexao.commit();
                    return true;
                } catch (SQLException | RuntimeException falha) {
                    try {
                        conexao.rollback();
                    } catch (SQLException secundaria) {
                        falha.addSuppressed(secundaria);
                    }
                    throw falha;
                }
            }
        }, false);
    }

    Recibo comprovar(Identidade identidade, MetadadosConexaoTenant alvo, Evidencia prova,
            ConviteOrganizacaoRecord dados, IntencaoEfeito registro, IntencaoEfeito intencao,
            long expira, BooleanSupplier vigente) {
        return usar(identidade, alvo, prova, expira, vigente,
                (fonte, autorizado) -> recibo(fonte, identidade, dados, registro, intencao, expira), null);
    }

    private static long criar(EntityManager em, Identidade identidade, ConviteOrganizacaoRecord dados,
            IntencaoEfeito registro, IntencaoEfeito despacho, long expira) {
        Object[] aceite = (Object[]) em.createNativeQuery(
                "SELECT convite.id, credencial.senha_hash " + ACEITE + " FOR UPDATE OF credencial")
                .setParameter("operacao", identidade.operacaoId()).setParameter("geracao", registro.geracao())
                .setParameter("intencao", binario(registro.chave())).setParameter("nome", dados.nomeOrganizacao())
                .setParameter("email", dados.emailAdministrador()).setHint("jakarta.persistence.query.timeout", timeout(expira))
                .getSingleResultOrNull();
        if (aceite == null || !(aceite[1] instanceof String hash)
                || !hash.matches("\\$2[aby]\\$(1[0-9]|2[0-9]|3[01])\\$[./A-Za-z0-9]{53}")) {
            throw invalido();
        }
        long conviteId = ((Number) aceite[0]).longValue();
        if (!em.createNativeQuery("SELECT id FROM organizacao WHERE nome = :nome")
                    .setParameter("nome", dados.nomeOrganizacao()).setMaxResults(1).getResultList().isEmpty()
                || !em.createNativeQuery("SELECT id FROM usuario WHERE email = :email")
                    .setParameter("email", dados.emailAdministrador()).setMaxResults(1).getResultList().isEmpty()) {
            throw invalido();
        }
        var administrador = new UsuarioModel(new UsuarioRecord(dados.emailAdministrador(), null), hash);
        em.persist(administrador);
        var repositorios = new JpaRepositoryFactory(em);
        var provisionamento = new ProvisionamentoOrganizacaoService(
                repositorios.getRepository(OrganizacaoRepository.class),
                repositorios.getRepository(UsuarioOrganizacaoRepository.class),
                repositorios.getRepository(PerfilRepository.class),
                repositorios.getRepository(PermissaoRepository.class),
                repositorios.getRepository(PerfilPermissaoRepository.class),
                repositorios.getRepository(UsuarioPerfilRepository.class),
                repositorios.getRepository(PermissaoAbrangenciaRepository.class));
        var organizacao = provisionamento.provisionar(dados.nomeOrganizacao(), administrador);
        em.flush();
        if (em.createNativeQuery("""
                INSERT INTO tenant_seguranca_sessao (id, tenant_id, geracao, emissao_bloqueada)
                VALUES (1, :tenant, 0, TRUE)
                """).setParameter("tenant", identidade.tenantId())
                .setHint("jakarta.persistence.query.timeout", timeout(expira)).executeUpdate() != 1) {
            throw invalido();
        }
        int inseridos = em.createNativeQuery("""
                INSERT INTO convite_provisionamento_admin
                    (operacao_id, convite_id, organizacao_id, usuario_id, geracao_execucao, chave_intencao)
                VALUES (:operacao, :convite, :organizacao, :usuario, :geracao, :intencao)
                """).setParameter("operacao", identidade.operacaoId()).setParameter("convite", conviteId)
                .setParameter("organizacao", organizacao.getId()).setParameter("usuario", administrador.getId())
                .setParameter("geracao", despacho.geracao()).setParameter("intencao", binario(despacho.chave()))
                .setHint("jakarta.persistence.query.timeout", timeout(expira)).executeUpdate();
        int baixas = em.createNativeQuery("DELETE FROM convite_provisionamento_credencial WHERE convite_id = :convite")
                .setParameter("convite", conviteId).setHint("jakarta.persistence.query.timeout", timeout(expira))
                .executeUpdate();
        if (inseridos != 1 || baixas != 1) {
            throw invalido();
        }
        return conviteId;
    }

    private static boolean possuiCredencial(DataSource fonte, Identidade identidade, ConviteOrganizacaoRecord dados,
            IntencaoEfeito registro, long expira) throws SQLException {
        try (var conexao = fonte.getConnection();
                var consulta = conexao.prepareStatement("SELECT convite.id " + ACEITE
                        .replace(":operacao", "?").replace(":geracao", "?").replace(":intencao", "?")
                        .replace(":nome", "?").replace(":email", "?"))) {
            SondaObservacaoProvisionamentoMySql.limitarConsulta(consulta, expira);
            consulta.setLong(1, identidade.operacaoId());
            consulta.setLong(2, registro.geracao());
            consulta.setBytes(3, binario(registro.chave()));
            consulta.setString(4, dados.nomeOrganizacao());
            consulta.setString(5, dados.emailAdministrador());
            try (var linhas = consulta.executeQuery()) {
                return linhas.next() && !linhas.next();
            }
        }
    }

    private static Recibo recibo(DataSource fonte, Identidade identidade, ConviteOrganizacaoRecord dados,
            IntencaoEfeito registro, IntencaoEfeito intencao, long expira) throws SQLException {
        try (var conexao = fonte.getConnection(); var consulta = conexao.prepareStatement("""
                SELECT admin.organizacao_id, admin.usuario_id, admin.geracao_execucao, admin.chave_intencao,
                       convite.provisionamento_geracao, convite.provisionamento_intencao, organizacao.nome,
                       usuario.email, convite.status = 'ACEITO' AND convite.aceito_em < convite.expira_em,
                       organizacao.status = 0 AND usuario.status = 0 AND membro.status = 0,
                       NOT EXISTS (SELECT 1 FROM convite_provisionamento_credencial c WHERE c.convite_id = convite.id),
                       EXISTS (SELECT 1 FROM tenant_seguranca_sessao s WHERE s.id = 1 AND s.tenant_id = ?)
                FROM convite_provisionamento_admin admin
                JOIN convite_organizacao convite ON convite.id = admin.convite_id
                JOIN organizacao ON organizacao.id = admin.organizacao_id
                JOIN usuario ON usuario.id = admin.usuario_id
                JOIN usuario_organizacao membro ON membro.id_usuario = usuario.id AND membro.id_organizacao = organizacao.id
                WHERE admin.operacao_id = ?
                """)) {
            SondaObservacaoProvisionamentoMySql.limitarConsulta(consulta, expira);
            consulta.setLong(1, identidade.tenantId());
            consulta.setLong(2, identidade.operacaoId());
            try (var linha = consulta.executeQuery()) {
                if (!linha.next()) {
                    return null;
                }
                boolean valido = intencao != null && intencao.geracao() == linha.getLong(3)
                        && Arrays.equals(binario(intencao.chave()), linha.getBytes(4))
                        && registro.geracao() == linha.getLong(5)
                        && Arrays.equals(binario(registro.chave()), linha.getBytes(6))
                        && dados.nomeOrganizacao().equals(linha.getString(7))
                        && dados.emailAdministrador().equals(linha.getString(8))
                        && linha.getBoolean(9) && linha.getBoolean(10) && linha.getBoolean(11) && linha.getBoolean(12);
                return new Recibo(linha.getLong(1), linha.getLong(2), valido && !linha.next());
            }
        }
    }

    boolean prepararControleLegadoFechado(Identidade identidade, MetadadosConexaoTenant alvo, Evidencia prova,
            long expira, BooleanSupplier vigente) {
        return usar(identidade, alvo, prova, expira, vigente, (fonte, autorizado) -> {
            try (var conexao = fonte.getConnection()) {
                if (!conexao.getAutoCommit() || !autorizado.getAsBoolean()) {
                    return false;
                }
                try (var comando = conexao.prepareStatement("""
                        INSERT INTO tenant_seguranca_sessao (id, tenant_id, geracao, emissao_bloqueada)
                        SELECT 1, ?, 0, TRUE
                        WHERE NOT EXISTS (SELECT id FROM tenant_seguranca_sessao)
                          AND NOT EXISTS (SELECT id FROM usuario_sessao WHERE geracao_seguranca IS NOT NULL)
                        """)) {
                    SondaObservacaoProvisionamentoMySql.limitarConsulta(comando, expira);
                    comando.setLong(1, identidade.tenantId());
                    if (comando.executeUpdate() == 1) {
                        return true;
                    }
                }
                try (var consulta = conexao.prepareStatement("""
                        SELECT id FROM tenant_seguranca_sessao WHERE id = 1 AND tenant_id = ?
                        """)) {
                    SondaObservacaoProvisionamentoMySql.limitarConsulta(consulta, expira);
                    consulta.setLong(1, identidade.tenantId());
                    try (var linhas = consulta.executeQuery()) {
                        return linhas.next();
                    }
                }
            }
        }, false);
    }

    boolean abrirGeracaoInicial(Identidade identidade, MetadadosConexaoTenant alvo, Evidencia prova,
            long expira, BooleanSupplier vigente) {
        return usar(identidade, alvo, prova, expira, vigente, (fonte, autorizado) -> {
            try (var conexao = fonte.getConnection()) {
                try (var update = conexao.prepareStatement("""
                        UPDATE tenant_seguranca_sessao SET geracao = 1, emissao_bloqueada = FALSE
                        WHERE id = 1 AND tenant_id = ? AND geracao = 0 AND emissao_bloqueada = TRUE
                          AND revisao_suspensao IS NULL
                        """)) {
                    SondaObservacaoProvisionamentoMySql.limitarConsulta(update, expira);
                    update.setLong(1, identidade.tenantId());
                    if (!autorizado.getAsBoolean()) {
                        return false;
                    }
                    if (update.executeUpdate() == 1) {
                        return true;
                    }
                }
                try (var consulta = conexao.prepareStatement("""
                        SELECT id FROM tenant_seguranca_sessao
                        WHERE id = 1 AND tenant_id = ? AND geracao = 1 AND emissao_bloqueada = FALSE
                          AND revisao_suspensao IS NULL
                        """)) {
                    SondaObservacaoProvisionamentoMySql.limitarConsulta(consulta, expira);
                    consulta.setLong(1, identidade.tenantId());
                    try (var linha = consulta.executeQuery()) {
                        return linha.next();
                    }
                }
            }
        }, false);
    }

    private <T> T usar(Identidade identidade, MetadadosConexaoTenant alvo, Evidencia prova, long expira,
            BooleanSupplier vigente, Trabalho<T> trabalho, T falha) {
        if (!vigente.getAsBoolean() || !vagas.tryAcquire()) {
            return falha;
        }
        RecursosFisicosPool recursos = null;
        T resultado;
        try {
            String referencia = "dpt-admin:" + identidade.tenantId() + ":" + identidade.localizacaoId();
            var credencial = segredos.resolver(referencia).orElseThrow();
            var conta = new Conta(referencia, credencial.identificadorVersao(), credencial.usuario() + "@" + host);
            String usuario = conta.usuario();
            if (usuario.equalsIgnoreCase(usuarioCriacao) || usuario.equalsIgnoreCase(prova.contas().runtime().usuario())
                    || usuario.equalsIgnoreCase(prova.contas().migration().usuario())
                    || prova.contaObservador().regionMatches(true, 0, usuario + "@", 0, usuario.length() + 1)) {
                return falha;
            }
            BooleanSupplier autorizado = () -> vigente.getAsBoolean()
                    && segredos.confirmarAutorizacao(referencia, conta.versao()) && vigente.getAsBoolean();
            var config = ConfiguradorPoolTenant.configurar(alvo,
                    politica.paraConexao(alvo.servidorBancoId(), alvo.hostname().valor(), alvo.porta()), credencial,
                    SondaObservacaoProvisionamentoMySql.parametrosLimitados(parametros, expira, 2));
            recursos = ConfiguradorPoolTenant.recursosFisicos(config);
            var jdbc = (MysqlDataSource) config.getDataSource();
            jdbc.setQueryTimeoutKillsConnection(true);
            resultado = trabalho.executar(fonteGuardada(jdbc, prova, conta, expira, autorizado), autorizado);
        } catch (SQLException | RuntimeException excecao) {
            return falha;
        } finally {
            if (recursos == null || SondaObservacaoProvisionamentoMySql.fecharTransportes(recursos)) {
                vagas.release();
            } else {
                resultado = falha;
            }
        }
        return vigente.getAsBoolean() ? resultado : falha;
    }

    private static DataSource fonteGuardada(MysqlDataSource jdbc, Evidencia prova, Conta conta, long expira,
            BooleanSupplier autorizado) {
        return new AbstractDataSource() {
            @Override
            public Connection getConnection() throws SQLException {
                if (!autorizado.getAsBoolean()) {
                    throw new SQLException("Conexao administrativa nao autorizada.");
                }
                Connection conexao = jdbc.getConnection();
                boolean aprovada = false;
                try {
                    aprovada = SondaObservacaoProvisionamentoMySql.confirmarContaInstancia(conexao,
                            prova.servidorUuid(), conta.identidade(), prova.banco(), expira)
                            && CredenciaisProvisionamentoMySql.conferirPropriedade(conexao, prova, conta, expira)
                            && GrantsProvisionamentoTenant.iguais(conexao, prova.banco(), GRANTS, expira);
                    if (!aprovada) {
                        throw new SQLException("Identidade administrativa nao confirmada.");
                    }
                    return conexao;
                } finally {
                    if (!aprovada) {
                        conexao.close();
                    }
                }
            }

            @Override
            public Connection getConnection(String usuario, String senha) throws SQLException {
                throw new SQLException("Credenciais adicionais nao permitidas.");
            }
        };
    }

    private static int timeout(long expira) {
        long restante = expira - System.nanoTime();
        if (restante <= 0 || Thread.currentThread().isInterrupted()) {
            throw invalido();
        }
        return (int) Math.max(1L, java.util.concurrent.TimeUnit.NANOSECONDS.toMillis(restante));
    }

    private static Map<String, Set<String>> grants() {
        Map<String, Set<String>> mapa = new HashMap<>();
        for (String tabela : CredenciaisProvisionamentoMySql.TABELAS_RUNTIME_PRE_CONVITE) {
            mapa.put(tabela, Set.of("SELECT"));
        }
        for (String tabela : Set.of("usuario", "organizacao", "usuario_organizacao", "perfil",
                "perfil_permissao", "usuario_perfil", "convite_provisionamento_admin")) {
            mapa.put(tabela, Set.of("SELECT", "INSERT"));
        }
        mapa.put("convite_provisionamento_credencial", Set.of("SELECT", "DELETE"));
        mapa.put("tenant_seguranca_sessao", Set.of("SELECT", "INSERT", "UPDATE"));
        return Map.copyOf(mapa);
    }

    private static IllegalStateException invalido() {
        return new IllegalStateException("Provisionamento administrativo inconclusivo.");
    }

    private static byte[] binario(UUID chave) {
        return ByteBuffer.allocate(16).putLong(chave.getMostSignificantBits()).putLong(chave.getLeastSignificantBits()).array();
    }

    record Recibo(long organizacao, long usuario, boolean valido) {
    }

    @FunctionalInterface
    private interface Trabalho<T> {
        T executar(DataSource fonte, BooleanSupplier autorizado) throws SQLException;
    }
}
