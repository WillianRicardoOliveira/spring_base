package com.empresa.erp.core.tenant.conexao;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.Semaphore;
import java.util.function.BooleanSupplier;

import javax.sql.DataSource;

import org.springframework.jdbc.datasource.AbstractDataSource;

import com.empresa.erp.core.tenant.conexao.RegistroObservacaoProvisionamento.Conta;
import com.empresa.erp.core.tenant.conexao.RegistroObservacaoProvisionamento.Evidencia;
import com.mysql.cj.jdbc.MysqlDataSource;

/** Confirma o trabalho do operador usando as próprias identidades publicadas. */
final class CredenciaisProvisionamentoMySql {

    static final Set<String> GRANTS_MIGRATION = Set.of("SELECT", "INSERT", "UPDATE", "DELETE",
            "CREATE", "ALTER", "INDEX", "REFERENCES", "TRIGGER");
    private static final Set<String> GRANTS_RUNTIME = Set.of("SELECT");
    static final Set<String> TABELAS_RUNTIME_PRE_CONVITE = Set.of(
            "usuario_login_tentativa_reserva",
            "usuario",
            "organizacao",
            "convite_organizacao",
            "permissao",
            "pais",
            "tipo_documento_fiscal",
            "usuario_sessao",
            "tenant_seguranca_sessao",
            "usuario_login_tentativa",
            "usuario_organizacao",
            "perfil",
            "permissao_abrangencia",
            "pais_tipo_documento_fiscal",
            "perfil_permissao",
            "usuario_perfil",
            "empresa",
            "estabelecimento",
            "usuario_empresa",
            "usuario_estabelecimento",
            "unidade_medida",
            "marca",
            "produto",
            "produto_sequencia",
            "usuario_identidade_externa",
            "flyway_schema_history");

    private final PoliticaDestinoTenant politica;
    private final ConfiguradorPoolTenant.Parametros parametros;
    private final ResolvedorCredencialBancoTenantPort migration;
    private final ResolvedorCredencialBancoTenantPort runtime;
    private final String usuarioCriacao;
    private final Semaphore vagas;
    private final java.util.Map<String, Set<String>> grantsRuntimeFinal;

    CredenciaisProvisionamentoMySql(PoliticaDestinoTenantProperties politica,
            ConfiguradorPoolTenant.Parametros parametros, ResolvedorCredencialBancoTenantPort migration,
            ResolvedorCredencialBancoTenantPort runtime, String contaCriacao, int concorrencia, boolean diarioVinculos, boolean diarioSessoes, boolean resetSenha) {
        this.politica = politica.politica();
        this.parametros = parametros;
        this.migration = migration;
        this.runtime = runtime;
        this.usuarioCriacao = contaCriacao == null ? null : usuario(contaCriacao);
        this.vagas = new Semaphore(concorrencia);
        this.grantsRuntimeFinal = MatrizGrantsRuntimeTenant.grants(diarioVinculos, diarioSessoes, resetSenha);
    }

    MigradorProvisionamentoTenantMySql migrador(int concorrencia) {
        return migration == null ? null : new MigradorProvisionamentoTenantMySql(politica, parametros, migration, concorrencia);
    }

    boolean confirmar(MetadadosConexaoTenant alvo, Evidencia prova, long expira, boolean finalizacao) {
        var contas = prova.contas();
        return contas != null && alvo.referenciaSegredo().equals(contas.runtime().referencia())
                && separada(contas.migration(), prova) && separada(contas.runtime(), prova)
                && confirmar(alvo, prova, migration, contas.migration(), GRANTS_MIGRATION, expira, false)
                && confirmar(alvo, prova, runtime, contas.runtime(), GRANTS_RUNTIME, expira, finalizacao);
    }

    private boolean separada(Conta conta, Evidencia prova) {
        return !conta.referencia().equals(prova.referenciaObservador())
                && !conta.usuario().equalsIgnoreCase(usuarioCriacao)
                && !conta.usuario().equalsIgnoreCase(usuario(prova.contaObservador()));
    }

    private static String usuario(String identidade) {
        return identidade.substring(0, identidade.indexOf('@'));
    }

    private boolean confirmar(MetadadosConexaoTenant alvo, Evidencia prova, ResolvedorCredencialBancoTenantPort fonte,
            Conta conta, Set<String> grants, long expira, boolean finalizacao) {
        if (!vagas.tryAcquire()) {
            return false;
        }
        RecursosFisicosPool recursos = null;
        boolean encerrados;
        boolean confirmada;
        try {
            var config = ConfiguradorPoolTenant.configurar(alvo,
                    politica.paraConexao(alvo.servidorBancoId(), alvo.hostname().valor(), alvo.porta()),
                    resolver(fonte, conta), SondaObservacaoProvisionamentoMySql.parametrosLimitados(parametros, expira));
            recursos = ConfiguradorPoolTenant.recursosFisicos(config);
            var dataSource = (MysqlDataSource) config.getDataSource();
            dataSource.setQueryTimeoutKillsConnection(true);
            try (Connection conexao = dataSource.getConnection()) {
                confirmada = SondaObservacaoProvisionamentoMySql.confirmarContaInstancia(conexao,
                        prova.servidorUuid(), conta.identidade(), prova.banco(), expira)
                        && conferirPropriedade(conexao, prova, conta, expira)
                        && (finalizacao ? GrantsProvisionamentoTenant.iguais(conexao, prova.banco(), grantsRuntimeFinal, expira)
                            : conferirGrants(conexao, prova.banco(), grants, expira)
                                || fonte == runtime && conferirRuntimeRestrito(conexao, prova.banco(), expira))
                        && fonte.confirmarAutorizacao(conta.referencia(), conta.versao());
            }
        } catch (SQLException | RuntimeException falha) {
            return false;
        } finally {
            encerrados = recursos == null || SondaObservacaoProvisionamentoMySql.fecharTransportes(recursos);
            if (encerrados) {
                vagas.release();
            }
        }
        return confirmada && encerrados;
    }

    boolean consultarRuntime(MetadadosConexaoTenant alvo, Evidencia prova, long expira,
            BooleanSupplier vigente, int limiteFisico, boolean finalizacao, ConsultaRuntime consulta) {
        return consultarRuntime(alvo, prova, expira, vigente, limiteFisico, finalizacao, false, false, consulta);
    }

    boolean consultarRuntimeAdocao(MetadadosConexaoTenant alvo, Evidencia prova, long expira,
            BooleanSupplier vigente, ConsultaRuntime consulta) {
        return consultarRuntimeAdocao(alvo, prova, expira, vigente, false, consulta);
    }

    boolean consultarRuntimeAdocao(MetadadosConexaoTenant alvo, Evidencia prova, long expira,
            BooleanSupplier vigente, boolean runtimeRestrito, ConsultaRuntime consulta) {
        return consultarRuntimeAdocao(alvo, prova, expira, vigente, runtimeRestrito, false, consulta);
    }

    boolean consultarRuntimeFinalAdocao(MetadadosConexaoTenant alvo, Evidencia prova, long expira,
            BooleanSupplier vigente, ConsultaRuntime consulta) {
        return consultarRuntimeAdocao(alvo, prova, expira, vigente, false, true, consulta);
    }

    private boolean consultarRuntimeAdocao(MetadadosConexaoTenant alvo, Evidencia prova, long expira,
            BooleanSupplier vigente, boolean runtimeRestrito, boolean finalizacao, ConsultaRuntime consulta) {
        if (alvo == null || prova == null || prova.contas() == null
                || prova.comprovacao() != RegistroObservacaoProvisionamento.Comprovacao.ADOCAO_CONFIRMADA
                || !ObservadorAdocaoBancoTenant.INSTANCIA.equals(prova.servidorUuid())
                || alvo.porta() != 63268 || alvo.servidorBancoId() != 1
                || alvo.tenantId() != prova.tenantId() || alvo.localizacaoId() != prova.localizacaoId()
                || !alvo.nomeBanco().valor().equals(prova.banco())
                || !contaDevAdocaoCompativel(prova)) {
            return false;
        }
        return consultarRuntime(alvo, prova, expira, vigente, 1, finalizacao, true, runtimeRestrito, consulta);
    }

    private static boolean contaDevAdocaoCompativel(Evidencia prova) {
        String conta = prova.contas().runtime().identidade();
        return ("erp_dpt_dev_a".equals(prova.banco()) && "dpt_dev_rt_a@localhost".equals(conta))
                || ("erp_dpt_dev_b".equals(prova.banco()) && "dpt_dev_rt_b@localhost".equals(conta));
    }

    private static java.util.Map<String, Set<String>> matrizRuntimeAdocaoDev() {
        var matriz = new java.util.HashMap<>(MatrizGrantsRuntimeTenant.grants(false, false, false));
        matriz.put("flyway_schema_history", Set.of("SELECT"));
        return java.util.Map.copyOf(matriz);
    }

    private boolean consultarRuntime(MetadadosConexaoTenant alvo, Evidencia prova, long expira,
            BooleanSupplier vigente, int limiteFisico, boolean finalizacao, boolean adocaoDev, boolean runtimeRestrito, ConsultaRuntime consulta) {
        if (!vigente.getAsBoolean() || !vagas.tryAcquire()) {
            return false;
        }
        RecursosFisicosPool recursos = null;
        boolean encerrados;
        boolean confirmada;
        try {
            Conta conta = prova.contas().runtime();
            if (!alvo.referenciaSegredo().equals(conta.referencia()) || !separada(conta, prova)) {
                return false;
            }
            var config = ConfiguradorPoolTenant.configurar(alvo,
                    politica.paraConexao(alvo.servidorBancoId(), alvo.hostname().valor(), alvo.porta()),
                    resolver(runtime, conta),
                    SondaObservacaoProvisionamentoMySql.parametrosLimitados(parametros, expira, limiteFisico));
            recursos = ConfiguradorPoolTenant.recursosFisicos(config);
            var jdbc = (MysqlDataSource) config.getDataSource();
            jdbc.setQueryTimeoutKillsConnection(true);
            DataSource fonte = new AbstractDataSource() {
                @Override
                public Connection getConnection() throws SQLException {
                    if (!vigente.getAsBoolean() || !runtime.confirmarAutorizacao(conta.referencia(), conta.versao())) {
                        throw new SQLException("Consulta empresarial nao autorizada.");
                    }
                    Connection conexao = jdbc.getConnection();
                    boolean aprovada = false;
                    try {
                        conexao.setReadOnly(true);
                        aprovada = SondaObservacaoProvisionamentoMySql.confirmarContaInstancia(conexao,
                                prova.servidorUuid(), conta.identidade(), prova.banco(), expira)
                                && (adocaoDev || conferirPropriedade(conexao, prova, conta, expira))
                                && (finalizacao
                                    ? GrantsProvisionamentoTenant.iguais(conexao, prova.banco(), grantsRuntimeFinal, expira)
                                    : adocaoDev
                                        ? (runtimeRestrito ? conferirRuntimeRestrito(conexao, prova.banco(), expira)
                                                : GrantsProvisionamentoTenant.iguais(conexao, prova.banco(), matrizRuntimeAdocaoDev(), expira))
                                    : conferirGrants(conexao, prova.banco(), GRANTS_RUNTIME, expira)
                                        || conferirRuntimeRestrito(conexao, prova.banco(), expira))
                                && vigente.getAsBoolean();
                        if (!aprovada) {
                            throw new SQLException("Identidade da consulta empresarial nao confirmada.");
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
            confirmada = consulta.executar(fonte) && runtime.confirmarAutorizacao(conta.referencia(), conta.versao())
                    && vigente.getAsBoolean();
        } catch (SQLException | RuntimeException falha) {
            return false;
        } finally {
            encerrados = recursos == null || SondaObservacaoProvisionamentoMySql.fecharTransportes(recursos);
            if (encerrados) {
                vagas.release();
            }
        }
        return confirmada && encerrados;
    }

    @FunctionalInterface
    interface ConsultaRuntime {
        boolean executar(DataSource fonte) throws SQLException;
    }

    static CredencialBancoTenant resolver(ResolvedorCredencialBancoTenantPort fonte, Conta conta) {
        var credencial = fonte.resolver(conta.referencia()).orElseThrow();
        if (!conta.versao().equals(credencial.identificadorVersao())
                || !conta.usuario().equals(credencial.usuario())
                || !fonte.confirmarAutorizacao(conta.referencia(), conta.versao())) {
            throw new IllegalStateException("Credencial de provisionamento nao autorizada.");
        }
        return credencial;
    }

    static boolean conferirPropriedade(Connection conexao, Evidencia prova, Conta conta, long expira)
            throws SQLException {
        try (var consulta = conexao.prepareStatement("""
                SELECT ATTRIBUTE->>'$.dpt_intencao', ATTRIBUTE->>'$.dpt_recurso'
                FROM information_schema.USER_ATTRIBUTES
                WHERE CAST(USER AS BINARY) = CAST(? AS BINARY)
                  AND CAST(HOST AS BINARY) = CAST(? AS BINARY)
                """)) {
            SondaObservacaoProvisionamentoMySql.limitarConsulta(consulta, expira);
            consulta.setString(1, conta.usuario());
            consulta.setString(2, conta.identidade().substring(conta.usuario().length() + 1));
            try (var linhas = consulta.executeQuery()) {
                return linhas.next() && prova.contas().chave().toString().equals(linhas.getString(1))
                        && prova.recursoId().toString().equals(linhas.getString(2)) && !linhas.next();
            }
        }
    }

    static boolean conferirRuntimeRestrito(Connection conexao, String banco, long expira) throws SQLException {
        String prefixo = "GRANT SELECT ON `" + banco + "`.`";
        Set<String> tabelas = new HashSet<>();
        try (var consulta = conexao.createStatement()) {
            SondaObservacaoProvisionamentoMySql.limitarConsulta(consulta, expira);
            if (!semPapeis(consulta)) {
                return false;
            }
            try (var linhas = consulta.executeQuery("SHOW GRANTS")) {
                while (linhas.next()) {
                    String grant = linhas.getString(1);
                    if (grant == null || grant.contains(" WITH ")) {
                        return false;
                    }
                    if (grant.startsWith("GRANT USAGE ON *.* TO ")) {
                        continue;
                    }
                    int fim = grant.indexOf("` TO ", prefixo.length());
                    if (!grant.startsWith(prefixo) || fim < 0
                            || !tabelas.add(grant.substring(prefixo.length(), fim))) {
                        return false;
                    }
                }
            }
        }
        return tabelas.equals(TABELAS_RUNTIME_PRE_CONVITE);
    }

    static boolean conferirGrants(Connection conexao, String banco, Set<String> esperados, long expira)
            throws SQLException {
        try (var consulta = conexao.createStatement()) {
            SondaObservacaoProvisionamentoMySql.limitarConsulta(consulta, expira);
            boolean literal;
            try (var linhas = consulta.executeQuery("SELECT @@global.partial_revokes")) {
                if (!linhas.next()) {
                    return false;
                }
                literal = linhas.getBoolean(1);
            }
            String schema = literal ? banco : banco.replace("_", "\\_");
            String escopo = " ON `" + schema + "`.* TO ";
            Set<String> efetivos = new HashSet<>();
            if (!semPapeis(consulta)) {
                return false;
            }
            try (var linhas = consulta.executeQuery("SHOW GRANTS")) {
                while (linhas.next()) {
                    String grant = linhas.getString(1);
                    if (grant == null || grant.contains(" WITH ")) {
                        return false;
                    }
                    if (grant.startsWith("GRANT USAGE ON *.* TO ")) {
                        continue;
                    }
                    int fim = grant.indexOf(escopo);
                    if (!grant.startsWith("GRANT ") || fim <= 6) {
                        return false;
                    }
                    efetivos.addAll(Arrays.asList(grant.substring(6, fim).split(", ")));
                }
            }
            return efetivos.equals(esperados);
        }
    }

    private static boolean semPapeis(java.sql.Statement consulta) throws SQLException {
        try (var linha = consulta.executeQuery("SELECT CURRENT_ROLE(), @@GLOBAL.mandatory_roles")) {
            return linha.next() && "NONE".equals(linha.getString(1)) && "".equals(linha.getString(2)) && !linha.next();
        }
    }
}
