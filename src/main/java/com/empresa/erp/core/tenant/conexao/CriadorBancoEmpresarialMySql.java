package com.empresa.erp.core.tenant.conexao;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.concurrent.Semaphore;
import java.util.function.BooleanSupplier;

import com.empresa.erp.core.tenant.conexao.RegistroObservacaoProvisionamento.Evidencia;
import com.mysql.cj.jdbc.MysqlDataSource;

/** Despacha apenas a criação inicial do schema, com identidade exclusiva de provisionamento. */
final class CriadorBancoEmpresarialMySql {

    enum ResultadoCriacao {
        DDL_CONFIRMADO, CONFLITO, INDETERMINADO
    }

    private final PoliticaDestinoTenant politica;
    private final ConfiguradorPoolTenant.Parametros parametros;
    private final ResolvedorCredencialBancoTenantDpapi credenciais;
    private final String referencia;
    private final String conta;
    private final Semaphore vagas;

    CriadorBancoEmpresarialMySql(PoliticaDestinoTenantProperties politica,
            ConfiguradorPoolTenant.Parametros parametros, ResolvedorCredencialBancoTenantDpapi credenciais,
            String referencia, String conta, int concorrencia) {
        if (!referencia.matches("[A-Za-z0-9._-]{1,100}")
                || !conta.matches("[A-Za-z0-9_.-]{1,32}@[A-Za-z0-9_.:%-]{1,255}")) {
            throw new IllegalArgumentException("Identidade de criacao de banco invalida.");
        }
        this.politica = politica.politica();
        this.parametros = parametros;
        this.credenciais = credenciais;
        this.referencia = referencia;
        this.conta = conta;
        this.vagas = new Semaphore(concorrencia);
    }

    ResultadoCriacao criar(MetadadosConexaoTenant destino, Evidencia evidencia, long prazoNanos,
            BooleanSupplier registrarIntencao) {
        String nome = destino.nomeBanco().valor();
        if (destino.servidorBancoId() != evidencia.servidorId() || !nome.equals(evidencia.banco())
                || !nome.matches("[a-z0-9_]{1,64}") || referencia.equals(destino.referenciaSegredo())
                || referencia.equals(evidencia.referenciaObservador())
                || conta.substring(0, conta.indexOf('@')).equalsIgnoreCase(
                        evidencia.contaObservador().substring(0, evidencia.contaObservador().indexOf('@')))
                || !vagas.tryAcquire()) {
            return ResultadoCriacao.INDETERMINADO;
        }

        RecursosFisicosPool recursos = null;
        boolean encerrada;
        try {
            var snapshot = politica.paraConexao(destino.servidorBancoId(),
                    destino.hostname().valor(), destino.porta());
            var credencial = credenciais.resolver(referencia).orElseThrow();
            if (!conta.startsWith(credencial.usuario() + "@")
                    || !credenciais.confirmarAutorizacao(referencia, credencial.identificadorVersao())) {
                return ResultadoCriacao.INDETERMINADO;
            }
            var configuracao = ConfiguradorPoolTenant.configurar(destino, snapshot, credencial,
                    SondaObservacaoProvisionamentoMySql.parametrosLimitados(parametros, prazoNanos));
            recursos = ConfiguradorPoolTenant.recursosFisicos(configuracao);
            var fonte = (MysqlDataSource) configuracao.getDataSource();
            fonte.setDatabaseName("");
            fonte.setQueryTimeoutKillsConnection(true);
            try (Connection conexao = fonte.getConnection()) {
                if (!SondaObservacaoProvisionamentoMySql.confirmarContaInstancia(
                        conexao, evidencia.servidorUuid(), conta, prazoNanos)) {
                    return ResultadoCriacao.INDETERMINADO;
                }
                try (var ddl = conexao.createStatement()) {
                    SondaObservacaoProvisionamentoMySql.limitarConsulta(ddl, prazoNanos);
                    if (!registrarIntencao.getAsBoolean()) {
                        return ResultadoCriacao.INDETERMINADO;
                    }
                    SondaObservacaoProvisionamentoMySql.limitarConsulta(ddl, prazoNanos);
                    // Sem IF NOT EXISTS: uma criação concorrente nunca constitui sucesso.
                    try {
                        ddl.executeUpdate("CREATE DATABASE `" + nome
                                + "` CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci");
                    } catch (SQLException falha) {
                        return falha.getErrorCode() == 1007 ? ResultadoCriacao.CONFLITO
                                : ResultadoCriacao.INDETERMINADO;
                    }
                }
            }
        } catch (SQLException | RuntimeException falha) {
            return ResultadoCriacao.INDETERMINADO;
        } finally {
            encerrada = recursos == null || SondaObservacaoProvisionamentoMySql.fecharTransportes(recursos);
            if (encerrada) {
                vagas.release();
            }
        }
        // Aqui o retorno do DDL foi confirmado, mas a propriedade ainda depende
        // da fonte independente. Este resultado interno nunca avança a etapa.
        return encerrada ? ResultadoCriacao.DDL_CONFIRMADO : ResultadoCriacao.INDETERMINADO;
    }
}
