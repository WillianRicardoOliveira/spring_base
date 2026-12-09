package com.empresa.erp.core.tenant.conexao;

import java.nio.ByteBuffer;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Semaphore;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

import com.empresa.erp.core.security.service.TokenOpacoService;
import com.empresa.erp.core.tenant.conexao.CriptografiaConviteProvisionamento.Envelope;
import com.empresa.erp.core.tenant.conexao.CriptografiaConviteProvisionamento.Vinculo;
import com.empresa.erp.core.tenant.conexao.RegistroObservacaoProvisionamento.Conta;
import com.empresa.erp.core.tenant.conexao.RegistroObservacaoProvisionamento.Evidencia;
import com.empresa.erp.domain.plataforma.organizacao.convite.config.ConviteOrganizacaoProperties;
import com.empresa.erp.domain.plataforma.organizacao.convite.model.ConviteOrganizacaoModel;
import com.empresa.erp.domain.plataforma.organizacao.convite.record.ConviteOrganizacaoRecord;
import com.empresa.erp.domain.plataforma.tenant.provisionamento.EfeitosExternosProvisionamentoTenantPort.EstadoEfeito;
import com.empresa.erp.domain.plataforma.tenant.provisionamento.EfeitosExternosProvisionamentoTenantPort.Identidade;
import com.empresa.erp.domain.plataforma.tenant.repository.OperacaoProvisionamentoTenantPlataformaRepository.IntencaoEfeito;
import com.mysql.cj.jdbc.MysqlDataSource;

/** Registro transacional no banco empresarial. O checkpoint é responsabilidade da plataforma. */
final class RegistroConviteProvisionamentoMySql {

    private static final Set<String> TABELAS = Set.of("convite_organizacao", "convite_provisionamento_envio");
    private final PoliticaDestinoTenant politica;
    private final ConfiguradorPoolTenant.Parametros parametros;
    private final ResolvedorCredencialBancoTenantPort segredos;
    private final CriptografiaConviteProvisionamento criptografia;
    private final ConviteOrganizacaoProperties propriedades;
    private final TokenOpacoService tokens;
    private final String hostConta;
    private final String usuarioCriacao;
    private final Semaphore vagas;

    RegistroConviteProvisionamentoMySql(PoliticaDestinoTenantProperties politica,
            ConfiguradorPoolTenant.Parametros parametros, ResolvedorCredencialBancoTenantPort segredos,
            ChaveConviteProvisionamentoPort chaves, ConviteOrganizacaoProperties propriedades,
            TokenOpacoService tokens, String hostConta, String contaCriacao, int concorrencia) {
        if (!hostConta.matches("[A-Za-z0-9_.:-]{1,255}") || !contaCriacao.contains("@")) {
            throw new IllegalArgumentException("Identidade de registro de convite invalida.");
        }
        this.politica = politica.politica();
        this.parametros = parametros;
        this.segredos = segredos;
        this.criptografia = new CriptografiaConviteProvisionamento(chaves);
        this.propriedades = propriedades;
        this.tokens = tokens;
        this.hostConta = hostConta;
        this.usuarioCriacao = contaCriacao.substring(0, contaCriacao.indexOf('@'));
        this.vagas = new Semaphore(concorrencia);
    }

    EstadoEfeito processar(Identidade identidade, MetadadosConexaoTenant alvo, Evidencia prova,
            ConviteOrganizacaoRecord dados, IntencaoEfeito intencao, long expira, BooleanSupplier vigente,
            Supplier<IntencaoEfeito> despachar) {
        if (!vigente.getAsBoolean() || !vagas.tryAcquire()) {
            return EstadoEfeito.INDETERMINADO;
        }
        RecursosFisicosPool recursos = null;
        EstadoEfeito resultado;
        try {
            String referencia = "dpt-convite:" + identidade.tenantId() + ":" + identidade.localizacaoId();
            var credencial = segredos.resolver(referencia).orElseThrow();
            var conta = new Conta(referencia, credencial.identificadorVersao(), credencial.usuario() + "@" + hostConta);
            if (!contaSeparada(conta, prova) || !segredos.confirmarAutorizacao(referencia, conta.versao())
                    || !vigente.getAsBoolean()) {
                return EstadoEfeito.INDETERMINADO;
            }
            var config = ConfiguradorPoolTenant.configurar(alvo,
                    politica.paraConexao(alvo.servidorBancoId(), alvo.hostname().valor(), alvo.porta()), credencial,
                    SondaObservacaoProvisionamentoMySql.parametrosLimitados(parametros, expira));
            recursos = ConfiguradorPoolTenant.recursosFisicos(config);
            var fonte = (MysqlDataSource) config.getDataSource();
            fonte.setQueryTimeoutKillsConnection(true);
            try (Connection conexao = fonte.getConnection()) {
                if (!SondaObservacaoProvisionamentoMySql.confirmarContaInstancia(conexao, prova.servidorUuid(),
                        conta.identidade(), prova.banco(), expira)
                        || !CredenciaisProvisionamentoMySql.conferirPropriedade(conexao, prova, conta, expira)
                        || !conferirGrants(conexao, prova.banco(), expira)) {
                    return EstadoEfeito.INDETERMINADO;
                }
                resultado = buscar(conexao, identidade, dados, intencao, expira);
                if (resultado == EstadoEfeito.AUSENTE_CONFIRMADO && despachar != null) {
                    IntencaoEfeito criada = despachar.get();
                    BooleanSupplier autorizado = () -> vigente.getAsBoolean()
                            && segredos.confirmarAutorizacao(referencia, conta.versao());
                    resultado = criada != null && autorizado.getAsBoolean()
                            ? registrar(conexao, identidade, dados, criada, expira, autorizado)
                            : EstadoEfeito.INDETERMINADO;
                }
            }
        } catch (SQLException | RuntimeException falha) {
            return EstadoEfeito.INDETERMINADO;
        } finally {
            if (recursos == null || SondaObservacaoProvisionamentoMySql.fecharTransportes(recursos)) {
                vagas.release();
            } else {
                resultado = EstadoEfeito.INDETERMINADO;
            }
        }
        return vigente.getAsBoolean() ? resultado : EstadoEfeito.INDETERMINADO;
    }

    private boolean contaSeparada(Conta conta, Evidencia prova) {
        return !conta.usuario().equalsIgnoreCase(usuarioCriacao)
                && !conta.usuario().equalsIgnoreCase(prova.contas().runtime().usuario())
                && !conta.usuario().equalsIgnoreCase(prova.contas().migration().usuario())
                && !prova.contaObservador().regionMatches(true, 0, conta.usuario() + "@", 0, conta.usuario().length() + 1)
                && !conta.referencia().equals(prova.referenciaObservador())
                && !conta.referencia().equals(prova.contas().runtime().referencia())
                && !conta.referencia().equals(prova.contas().migration().referencia());
    }

    private static boolean conferirGrants(Connection conexao, String banco, long expira) throws SQLException {
        Set<String> tabelas = new HashSet<>();
        try (var comando = conexao.createStatement()) {
            SondaObservacaoProvisionamentoMySql.limitarConsulta(comando, expira);
            try (var linhas = comando.executeQuery("SHOW GRANTS FOR CURRENT_USER()")) {
                while (linhas.next()) {
                    String linha = linhas.getString(1);
                    if (linha == null || linha.contains(" WITH ")) {
                        return false;
                    }
                    if (linha.startsWith("GRANT USAGE ON *.* TO ")) {
                        continue;
                    }
                    String prefixo = "GRANT SELECT, INSERT ON `" + banco + "`.`";
                    int fim = linha.indexOf("` TO ", prefixo.length());
                    if (!linha.startsWith(prefixo) || fim < 0
                            || !tabelas.add(linha.substring(prefixo.length(), fim))) {
                        return false;
                    }
                }
            }
        }
        return tabelas.equals(TABELAS);
    }

    private EstadoEfeito buscar(Connection conexao, Identidade identidade, ConviteOrganizacaoRecord dados,
            IntencaoEfeito intencao, long expira) throws SQLException {
        try (var comando = conexao.prepareStatement("""
                SELECT convite.id, convite.provisionamento_geracao, convite.provisionamento_intencao,
                       convite.nome_organizacao, convite.email_administrador, convite.token_hash,
                       convite.expira_em, envio.formato, envio.chave_versao, envio.nonce, envio.conteudo_cifrado,
                       convite.status = 'PENDENTE' AND convite.aceito_em IS NULL AND convite.removido_em IS NULL
                FROM convite_organizacao convite
                LEFT JOIN convite_provisionamento_envio envio ON envio.convite_id = convite.id
                    AND envio.expira_em = convite.expira_em AND envio.expira_em > UTC_TIMESTAMP()
                WHERE convite.provisionamento_operacao_id = ?
                """)) {
            SondaObservacaoProvisionamentoMySql.limitarConsulta(comando, expira);
            comando.setLong(1, identidade.operacaoId());
            try (var linhas = comando.executeQuery()) {
                if (!linhas.next()) {
                    return intencao == null ? EstadoEfeito.AUSENTE_CONFIRMADO : EstadoEfeito.INDETERMINADO;
                }
                if (intencao == null || intencao.geracao() != linhas.getLong(2)
                        || !java.util.Arrays.equals(binario(intencao.chave()), linhas.getBytes(3))
                        || !dados.nomeOrganizacao().equals(linhas.getString(4))
                        || !dados.emailAdministrador().equals(linhas.getString(5))) {
                    return EstadoEfeito.CONFLITO_DE_PROPRIEDADE;
                }
                if (linhas.getInt(8) != CriptografiaConviteProvisionamento.FORMATO || !linhas.getBoolean(12)) {
                    return EstadoEfeito.INDETERMINADO;
                }
                var vinculo = new Vinculo(identidade.tenantId(), identidade.operacaoId(), linhas.getLong(1),
                        linhas.getObject(7, LocalDateTime.class));
                var envelope = new Envelope(linhas.getString(9), linhas.getBytes(10), linhas.getBytes(11));
                return criptografia.confirmaHash(envelope, vinculo, linhas.getString(6))
                        ? EstadoEfeito.CONCLUIDO_CONFIRMADO : EstadoEfeito.INDETERMINADO;
            }
        }
    }

    private EstadoEfeito registrar(Connection conexao, Identidade identidade, ConviteOrganizacaoRecord dados,
            IntencaoEfeito intencao, long expira, BooleanSupplier vigente) throws SQLException {
        LocalDateTime agora;
        try (var comando = conexao.createStatement()) {
            SondaObservacaoProvisionamentoMySql.limitarConsulta(comando, expira);
            try (var linhas = comando.executeQuery("SELECT UTC_TIMESTAMP()")) {
                if (!linhas.next()) {
                    return EstadoEfeito.INDETERMINADO;
                }
                agora = linhas.getObject(1, LocalDateTime.class);
            }
        }
        LocalDateTime validade = agora.plus(propriedades.validade()).withNano(0);
        if (!validade.isAfter(agora) || !vigente.getAsBoolean()) {
            return EstadoEfeito.INDETERMINADO;
        }
        var chave = criptografia.chaveVigente();
        String token = tokens.gerar();
        var convite = new ConviteOrganizacaoModel(dados.nomeOrganizacao(), dados.emailAdministrador(),
                tokens.gerarHash(token), validade);
        if (!vigente.getAsBoolean()) {
            return EstadoEfeito.INDETERMINADO;
        }
        conexao.setAutoCommit(false);
        try {
            long id = inserirConvite(conexao, identidade, convite, intencao, agora, expira);
            Envelope envelope = criptografia.cifrar(token,
                    new Vinculo(identidade.tenantId(), identidade.operacaoId(), id, validade), chave);
            try (var comando = conexao.prepareStatement("""
                    INSERT INTO convite_provisionamento_envio
                        (convite_id, formato, chave_versao, nonce, conteudo_cifrado, expira_em)
                    VALUES (?, ?, ?, ?, ?, ?)
                    """)) {
                SondaObservacaoProvisionamentoMySql.limitarConsulta(comando, expira);
                comando.setLong(1, id);
                comando.setInt(2, CriptografiaConviteProvisionamento.FORMATO);
                comando.setString(3, envelope.chaveVersao());
                comando.setBytes(4, envelope.nonce());
                comando.setBytes(5, envelope.conteudo());
                comando.setObject(6, validade);
                if (comando.executeUpdate() != 1 || !vigente.getAsBoolean()) {
                    throw new SQLException("Registro empresarial de convite inconclusivo.");
                }
            }
            conexao.commit();
            return EstadoEfeito.CONCLUIDO_CONFIRMADO;
        } catch (SQLException | RuntimeException falha) {
            try {
                conexao.rollback();
            } catch (SQLException falhaSecundaria) {
                // O resultado permanece indeterminado para reconciliação.
            }
            return EstadoEfeito.INDETERMINADO;
        }
    }

    private static long inserirConvite(Connection conexao, Identidade identidade, ConviteOrganizacaoModel convite,
            IntencaoEfeito intencao, LocalDateTime agora, long expira) throws SQLException {
        try (var comando = conexao.prepareStatement("""
                INSERT INTO convite_organizacao (nome_organizacao, email_administrador, email_pendente,
                    token_hash, expira_em, status, criado_em, provisionamento_operacao_id,
                    provisionamento_geracao, provisionamento_intencao)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, Statement.RETURN_GENERATED_KEYS)) {
            SondaObservacaoProvisionamentoMySql.limitarConsulta(comando, expira);
            comando.setString(1, convite.getNomeOrganizacao());
            comando.setString(2, convite.getEmailAdministrador());
            comando.setString(3, convite.getEmailAdministrador());
            comando.setString(4, convite.getTokenHash());
            comando.setObject(5, convite.getExpiraEm());
            comando.setString(6, convite.getStatus().name());
            comando.setObject(7, agora);
            comando.setLong(8, identidade.operacaoId());
            comando.setLong(9, intencao.geracao());
            comando.setBytes(10, binario(intencao.chave()));
            if (comando.executeUpdate() == 1) {
                try (var chaves = comando.getGeneratedKeys()) {
                    if (chaves.next() && chaves.getLong(1) > 0) {
                        return chaves.getLong(1);
                    }
                }
            }
            throw new SQLException("Convite empresarial nao confirmado.");
        }
    }

    private static byte[] binario(UUID chave) {
        return ByteBuffer.allocate(16).putLong(chave.getMostSignificantBits())
                .putLong(chave.getLeastSignificantBits()).array();
    }
}
