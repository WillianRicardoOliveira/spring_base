package com.empresa.erp.core.tenant.conexao;

import java.io.IOException;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.UUID;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

import com.empresa.erp.core.tenant.conexao.RegistroObservacaoProvisionamento.Comprovacao;
import com.empresa.erp.core.tenant.conexao.RegistroObservacaoProvisionamento.Evidencia;
import com.empresa.erp.domain.plataforma.tenant.provisionamento.EfeitosExternosProvisionamentoTenantPort.EstadoEfeito;
import com.mysql.cj.jdbc.MysqlDataSource;

/**
 * Sonda sem pool e sem mutações. A infraestrutura deve expor uma visão
 * somente leitura restrita à identidade observadora. Cada linha precisa
 * afirmar visibilidade para o nome consultado e relatar o vínculo atual,
 * inclusive quando comprovadamente ausente.
 */
final class SondaObservacaoProvisionamentoMySql {

    private static final String SQL_RECURSO = """
            SELECT presente, CAST(recurso_id AS CHAR), estado_preparacao
            FROM erp_infra_observacao.recurso_schema
            WHERE CAST(nome_banco AS BINARY) = CAST(? AS BINARY) AND visibilidade_completa = 1
            """;
    private static final String GRANT_VISAO =
            "GRANT SELECT ON `erp_infra_observacao`.`recurso_schema` TO ";

    private final PoliticaDestinoTenant politica;
    private final ConfiguradorPoolTenant.Parametros parametros;
    private final ResolvedorCredencialBancoTenantPort credenciaisObservacao;
    private final Semaphore vagasFisicas;

    SondaObservacaoProvisionamentoMySql(PoliticaDestinoTenantProperties politica,
            ConfiguradorPoolTenant.Parametros parametros,
            ResolvedorCredencialBancoTenantPort credenciaisObservacao, int concorrencia) {
        this.politica = politica.politica();
        this.parametros = parametros;
        this.credenciaisObservacao = credenciaisObservacao;
        vagasFisicas = new Semaphore(concorrencia);
    }

    EstadoEfeito observar(MetadadosConexaoTenant destino, Evidencia evidencia, long prazoNanos) {
        if (destino.servidorBancoId() != evidencia.servidorId()
                || !destino.nomeBanco().valor().equals(evidencia.banco())
                || destino.referenciaSegredo().equals(evidencia.referenciaObservador())
                || !vagasFisicas.tryAcquire()) {
            return EstadoEfeito.INDETERMINADO;
        }

        RecursosFisicosPool recursos = null;
        EstadoEfeito resultado = EstadoEfeito.INDETERMINADO;
        boolean encerrada;
        try {
            var snapshot = politica.paraConexao(destino.servidorBancoId(),
                    destino.hostname().valor(), destino.porta());
            exigirTempo(prazoNanos);
            var credencial = credenciaisObservacao.resolver(evidencia.referenciaObservador()).orElseThrow();
            if (!evidencia.contaObservador().startsWith(credencial.usuario() + "@")
                    || !credenciaisObservacao.confirmarAutorizacao(
                            evidencia.referenciaObservador(), credencial.identificadorVersao())) {
                return EstadoEfeito.INDETERMINADO;
            }

            var configuracao = ConfiguradorPoolTenant.configurar(
                    destino, snapshot, credencial, parametrosLimitados(parametros, prazoNanos));
            recursos = ConfiguradorPoolTenant.recursosFisicos(configuracao);
            var fonte = (MysqlDataSource) configuracao.getDataSource();
            // A conexão de observação não seleciona o schema empresarial.
            fonte.setDatabaseName("");
            fonte.setQueryTimeoutKillsConnection(true);
            try (Connection conexao = fonte.getConnection()) {
                if (!confirmarContaInstancia(conexao, evidencia.servidorUuid(), evidencia.contaObservador(), prazoNanos)
                        || !confirmarAcessoSomenteAVisao(conexao, prazoNanos)) {
                    return EstadoEfeito.INDETERMINADO;
                }
                resultado = lerRecurso(conexao, evidencia, prazoNanos);
            }
        } catch (SQLException | RuntimeException falha) {
            return EstadoEfeito.INDETERMINADO;
        } finally {
            encerrada = recursos == null || fecharTransportes(recursos);
            if (encerrada) {
                vagasFisicas.release();
            }
        }
        return encerrada ? resultado : EstadoEfeito.INDETERMINADO;
    }

    static boolean confirmarContaInstancia(Connection conexao, UUID servidorUuid, String conta, long prazoNanos)
            throws SQLException {
        return confirmarContaInstancia(conexao, servidorUuid, conta, null, prazoNanos);
    }

    static boolean confirmarContaInstancia(Connection conexao, UUID servidorUuid, String conta, String banco,
            long prazoNanos) throws SQLException {
        try (Statement comando = conexao.createStatement()) {
            limitarConsulta(comando, prazoNanos);
            try (ResultSet dados = comando.executeQuery(
                    "SELECT DATABASE(), @@server_uuid, CURRENT_USER(), CURRENT_ROLE()")) {
                return dados.next() && java.util.Objects.equals(banco, dados.getString(1))
                        && servidorUuid.toString().equals(dados.getString(2))
                        && conta.equals(dados.getString(3))
                        && "NONE".equals(dados.getString(4)) && !dados.next();
            }
        }
    }

    private static boolean confirmarAcessoSomenteAVisao(Connection conexao, long prazoNanos) throws SQLException {
        try (Statement comando = conexao.createStatement()) {
            limitarConsulta(comando, prazoNanos);
            try (ResultSet papeis = comando.executeQuery("SELECT CURRENT_ROLE(), @@GLOBAL.mandatory_roles")) {
                if (!papeis.next() || !"NONE".equals(papeis.getString(1)) || !"".equals(papeis.getString(2))
                        || papeis.next()) {
                    return false;
                }
            }
            try (ResultSet permissoes = comando.executeQuery("SHOW GRANTS")) {
                int acessoVisao = 0;
                while (permissoes.next()) {
                    String permissao = permissoes.getString(1);
                    if (permissao == null || permissao.contains(" WITH ")) {
                        return false;
                    }
                    if (permissao.startsWith(GRANT_VISAO)) {
                        acessoVisao++;
                    } else if (!permissao.startsWith("GRANT USAGE ON *.* TO ")) {
                        return false;
                    }
                }
                return acessoVisao == 1;
            }
        }
    }

    private static EstadoEfeito lerRecurso(Connection conexao, Evidencia evidencia, long prazoNanos)
            throws SQLException {
        try (var comando = conexao.prepareStatement(SQL_RECURSO)) {
            limitarConsulta(comando, prazoNanos);
            comando.setMaxRows(2);
            comando.setString(1, evidencia.banco());
            try (ResultSet dados = comando.executeQuery()) {
                if (!dados.next()) {
                    return EstadoEfeito.INDETERMINADO;
                }
                int presente = dados.getInt(1);
                boolean indicadorNulo = dados.wasNull();
                String recurso = dados.getString(2);
                String preparacao = dados.getString(3);
                if (indicadorNulo || dados.next()) {
                    return EstadoEfeito.INDETERMINADO;
                }
                if (presente == 0 && recurso == null && preparacao == null
                        && evidencia.comprovacao() == Comprovacao.INTENCAO) {
                    return EstadoEfeito.AUSENTE_CONFIRMADO;
                }
                if (presente != 1 || recurso == null || evidencia.comprovacao() != Comprovacao.CRIACAO_CONFIRMADA) {
                    return EstadoEfeito.INDETERMINADO;
                }
                UUID recursoAtual = UUID.fromString(recurso);
                if (!recursoAtual.toString().equals(recurso)) {
                    return EstadoEfeito.INDETERMINADO;
                }
                if (!evidencia.recursoId().equals(recursoAtual)) {
                    return EstadoEfeito.CONFLITO_DE_PROPRIEDADE;
                }
                if ("CRIADO".equals(preparacao)) {
                    return EstadoEfeito.CONCLUIDO_CONFIRMADO;
                }
                return "PARCIAL".equals(preparacao)
                        ? EstadoEfeito.PARCIAL_CONFIRMADO
                        : preparacao == null ? EstadoEfeito.PROPRIEDADE_CONFIRMADA : EstadoEfeito.INDETERMINADO;
            }
        }
    }

    static ConfiguradorPoolTenant.Parametros parametrosLimitados(ConfiguradorPoolTenant.Parametros parametros,
            long prazoNanos) {
        return parametrosLimitados(parametros, prazoNanos, 1);
    }

    static ConfiguradorPoolTenant.Parametros parametrosLimitados(ConfiguradorPoolTenant.Parametros parametros,
            long prazoNanos, int tamanho) {
        long restante = exigirTempo(prazoNanos);
        int ms = (int) Math.max(1, Math.min(Integer.MAX_VALUE, TimeUnit.NANOSECONDS.toMillis(restante)));
        return new ConfiguradorPoolTenant.Parametros(tamanho, 0, parametros.connectionTimeoutMs(),
                parametros.validationTimeoutMs(), 0L, parametros.maxLifetimeMs(), 0L,
                parametros.initializationFailTimeoutMs(), Math.min(ms, parametros.timeoutConexaoJdbcMs()),
                Math.min(ms, parametros.timeoutSocketJdbcMs()), parametros.versoesTls(),
                parametros.truststoreUri(), parametros.truststoreTipo(), parametros.truststoreSenha());
    }

    static void limitarConsulta(Statement comando, long prazoNanos) throws SQLException {
        long restante = exigirTempo(prazoNanos);
        comando.setQueryTimeout((int) Math.max(1, TimeUnit.NANOSECONDS.toSeconds(restante)));
    }

    private static long exigirTempo(long prazoNanos) {
        long restante = prazoNanos - System.nanoTime();
        if (restante <= 0 || Thread.currentThread().isInterrupted()) {
            throw new IllegalStateException("Prazo da observacao de provisionamento esgotado.");
        }
        return restante;
    }

    static boolean fecharTransportes(RecursosFisicosPool recursos) {
        recursos.selarAdmissao();
        try {
            recursos.tentarFecharTransportesRemanescentes();
        } catch (IOException | RuntimeException falha) {
            return false;
        }
        // Se o fechamento for inconclusivo, a capacidade permanece reservada.
        return recursos.encerramentoConfirmado();
    }
}
