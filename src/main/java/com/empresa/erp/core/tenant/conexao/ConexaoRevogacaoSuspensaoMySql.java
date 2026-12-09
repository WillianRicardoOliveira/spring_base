package com.empresa.erp.core.tenant.conexao;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Semaphore;
import java.util.function.BooleanSupplier;
import java.util.regex.Pattern;

import org.springframework.jdbc.datasource.AbstractDataSource;

import com.empresa.erp.core.tenant.conexao.CheckpointRevogacaoSessoesTenant.Pendencia;
import com.empresa.erp.core.tenant.conexao.RegistroObservacaoProvisionamento.Comprovacao;
import com.empresa.erp.core.tenant.conexao.RegistroObservacaoProvisionamento.Conta;
import com.empresa.erp.domain.plataforma.tenant.model.OperacaoProvisionamentoTenantModel.Etapa;
import com.empresa.erp.domain.plataforma.tenant.provisionamento.EfeitosExternosProvisionamentoTenantPort.EstadoEfeito;
import com.empresa.erp.domain.plataforma.tenant.provisionamento.EfeitosExternosProvisionamentoTenantPort.Identidade;
import com.empresa.erp.domain.plataforma.tenant.repository.OperacaoProvisionamentoTenantPlataformaRepository;
import com.mysql.cj.jdbc.MysqlDataSource;

final class ConexaoRevogacaoSuspensaoMySql {

    private static final Pattern GRANT = Pattern.compile(
            "GRANT SELECT, UPDATE \\(([^)]+)\\) ON `([a-z0-9_]+)`\\.`([a-z0-9_]+)` TO .+");
    private static final Map<String, Set<String>> GRANTS = Map.of(
            "tenant_seguranca_sessao", Set.of("geracao", "revisao_suspensao", "emissao_bloqueada"),
            "usuario_sessao", Set.of("status", "revogado_em", "revogado_por", "motivo_revogacao", "atualizado_em"));

    private static final Map<String, Set<String>> GRANTS_REATIVACAO = Map.of(
            "tenant_seguranca_sessao", Set.of("emissao_bloqueada"));

    private final PoliticaDestinoTenant politica;
    private final ConfiguradorPoolTenant.Parametros parametros;
    private final RegistroObservacaoProvisionamento registro;
    private final SondaObservacaoProvisionamentoMySql sonda;
    private final OperacaoProvisionamentoTenantPlataformaRepository operacoes;
    private final ResolvedorCredencialBancoTenantPort segredosRevogacao;
    private final ResolvedorCredencialBancoTenantPort segredosReativacao;
    private final CheckpointRevogacaoSessoesTenant checkpoint;
    private final String hostConta;
    private final Semaphore vagas = new Semaphore(1);

    ConexaoRevogacaoSuspensaoMySql(PoliticaDestinoTenantProperties politica,
            ConfiguradorPoolTenant.Parametros parametros, RegistroObservacaoProvisionamento registro,
            SondaObservacaoProvisionamentoMySql sonda, OperacaoProvisionamentoTenantPlataformaRepository operacoes,
            ResolvedorCredencialBancoTenantPort segredosRevogacao, ResolvedorCredencialBancoTenantPort segredosReativacao,
            CheckpointRevogacaoSessoesTenant checkpoint,
            String hostConta) {
        if (!hostConta.matches("[A-Za-z0-9_.:-]{1,255}")) {
            throw invalida();
        }
        this.politica = politica.politica();
        this.parametros = parametros;
        this.registro = registro;
        this.sonda = sonda;
        this.operacoes = operacoes;
        this.segredosRevogacao = segredosRevogacao;
        this.segredosReativacao = segredosReativacao;
        this.checkpoint = checkpoint;
        this.hostConta = hostConta;
    }

    void processar(Pendencia pendencia, long expira) {
        comFonte(pendencia, expira, "dpt-revogacao:", segredosRevogacao, GRANTS, () -> checkpoint.vigente(pendencia), (fonte, prova) -> {
            var revogador = new RevogadorSessoesSuspensasMySql(destino -> fonte);
            var alvo = pendencia.destino();
            new ProcessadorRevogacaoSessoesSuspensas(revogador, checkpoint).processarLote(
                    new RevogadorSessoesSuspensasMySql.Destino(alvo.tenantId(), pendencia.revisao(),
                            alvo.nomeBanco(), prova.servidorUuid()), pendencia);
            return true;
        });
    }

    boolean abrirReativacao(Pendencia pendencia, long geracao, long expira, BooleanSupplier vigente) {
        return comFonte(pendencia, expira, "dpt-reativacao:", segredosReativacao, GRANTS_REATIVACAO, vigente, (fonte, prova) -> {
            try (var conexao = fonte.getConnection()) {
                if (!conexao.getAutoCommit() || !vigente.getAsBoolean()) {
                    return false;
                }
                try (var comando = conexao.prepareStatement("""
                        UPDATE tenant_seguranca_sessao SET emissao_bloqueada = FALSE
                        WHERE id = 1 AND tenant_id = ? AND revisao_suspensao = ? AND geracao = ?
                          AND emissao_bloqueada = TRUE
                        """)) {
                    SondaObservacaoProvisionamentoMySql.limitarConsulta(comando, expira);
                    comando.setLong(1, pendencia.destino().tenantId());
                    comando.setLong(2, pendencia.revisao());
                    comando.setLong(3, geracao);
                    if (comando.executeUpdate() == 1) {
                        return true;
                    }
                }
                try (var consulta = conexao.prepareStatement("""
                        SELECT id FROM tenant_seguranca_sessao
                        WHERE id = 1 AND tenant_id = ? AND revisao_suspensao = ? AND geracao = ?
                          AND emissao_bloqueada = FALSE
                        """)) {
                    SondaObservacaoProvisionamentoMySql.limitarConsulta(consulta, expira);
                    consulta.setLong(1, pendencia.destino().tenantId());
                    consulta.setLong(2, pendencia.revisao());
                    consulta.setLong(3, geracao);
                    try (var linhas = consulta.executeQuery()) {
                        return linhas.next();
                    }
                }
            }
        });
    }

    private boolean comFonte(Pendencia pendencia, long expira, String prefixo, ResolvedorCredencialBancoTenantPort segredosDedicados,
            Map<String, Set<String>> grants,
            BooleanSupplier autorizadoCentral, Trabalho trabalho) {
        if (!vagas.tryAcquire()) {
            return false;
        }
        RecursosFisicosPool recursos = null;
        boolean confirmado = false;
        boolean encerrado;
        try {
            var alvo = pendencia.destino();
            var identidade = new Identidade(pendencia.operacao(), alvo.tenantId(), alvo.localizacaoId(), Etapa.CRIAR_BANCO);
            var prova = registro.consultar(identidade).orElseThrow(ConexaoRevogacaoSuspensaoMySql::invalida);
            if (prova.comprovacao() != Comprovacao.CRIACAO_CONFIRMADA || prova.contas() == null
                    || !autorizadoCentral.getAsBoolean()
                    || operacoes.consultarIntencaoEfeito(identidade).filter(evento -> evento.corresponde(
                            identidade, prova.servidorId(), prova.servidorUuid(), prova.banco(),
                            prova.chaveIntencao(), prova.geracaoDespacho(), prova.atestadoEm())).isEmpty()
                    || sonda.observar(alvo, prova, expira) != EstadoEfeito.CONCLUIDO_CONFIRMADO) {
                throw invalida();
            }
            String referencia = prefixo + alvo.tenantId() + ":" + alvo.localizacaoId();
            var credencial = segredosDedicados.resolver(referencia).orElseThrow(ConexaoRevogacaoSuspensaoMySql::invalida);
            var conta = new Conta(referencia, credencial.identificadorVersao(), credencial.usuario() + "@" + hostConta);
            if (conta.usuario().equalsIgnoreCase(prova.contas().runtime().usuario())
                    || conta.usuario().equalsIgnoreCase(prova.contas().migration().usuario())
                    || prova.contaObservador().regionMatches(true, 0, conta.usuario() + "@", 0, conta.usuario().length() + 1)) {
                throw invalida();
            }
            BooleanSupplier vigente = () -> expira - System.nanoTime() > 0
                    && autorizadoCentral.getAsBoolean() && registro.consultar(identidade).filter(prova::equals).isPresent()
                    && segredosDedicados.confirmarAutorizacao(conta.referencia(), conta.versao());
            var config = ConfiguradorPoolTenant.configurar(alvo,
                    politica.paraConexao(alvo.servidorBancoId(), alvo.hostname().valor(), alvo.porta()), credencial,
                    SondaObservacaoProvisionamentoMySql.parametrosLimitados(parametros, expira, 2));
            recursos = ConfiguradorPoolTenant.recursosFisicos(config);
            var jdbc = (MysqlDataSource) config.getDataSource();
            jdbc.setQueryTimeoutKillsConnection(true);
            var fonte = new AbstractDataSource() {
                @Override
                public Connection getConnection() throws SQLException {
                    if (!vigente.getAsBoolean()) {
                        throw new SQLException("Revogacao sem autorizacao vigente.");
                    }
                    var conexao = jdbc.getConnection();
                    boolean aprovada = false;
                    try {
                        aprovada = SondaObservacaoProvisionamentoMySql.confirmarContaInstancia(conexao,
                                prova.servidorUuid(), conta.identidade(), prova.banco(), expira)
                                && CredenciaisProvisionamentoMySql.conferirPropriedade(conexao, prova, conta, expira)
                                && grantsExatos(conexao, prova.banco(), expira, grants) && vigente.getAsBoolean();
                        if (!aprovada) {
                            throw new SQLException("Identidade dedicada nao confirmada.");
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
            confirmado = trabalho.executar(fonte, prova);
        } catch (SQLException | RuntimeException falha) {
            throw invalida();
        } finally {
            encerrado = recursos == null || SondaObservacaoProvisionamentoMySql.fecharTransportes(recursos);
            if (encerrado) {
                vagas.release();
            }
        }
        return confirmado && encerrado;
    }

    @FunctionalInterface
    private interface Trabalho {
        boolean executar(javax.sql.DataSource fonte, RegistroObservacaoProvisionamento.Evidencia prova) throws SQLException;
    }

    private static boolean grantsExatos(Connection conexao, String banco, long expira, Map<String, Set<String>> esperados) throws SQLException {
        Map<String, Set<String>> grants = new HashMap<>();
        try (var consulta = conexao.createStatement()) {
            SondaObservacaoProvisionamentoMySql.limitarConsulta(consulta, expira);
            try (var linhas = consulta.executeQuery("SHOW GRANTS FOR CURRENT_USER()")) {
                while (linhas.next()) {
                    String linha = linhas.getString(1);
                    if (linha == null || linha.contains(" WITH ")) {
                        return false;
                    }
                    if (linha.startsWith("GRANT USAGE ON *.* TO ")) {
                        continue;
                    }
                    var partes = GRANT.matcher(linha);
                    if (!partes.matches() || !banco.equals(partes.group(2))
                            || grants.putIfAbsent(partes.group(3), Set.of(
                                    partes.group(1).replace("`", "").split("\\s*,\\s*"))) != null) {
                        return false;
                    }
                }
            }
        }
        return esperados.equals(grants);
    }

    private static IllegalStateException invalida() {
        return new IllegalStateException("Identidade ou destino da revogacao nao confirmado.");
    }
}
