package com.empresa.erp.core.tenant.conexao;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import javax.sql.DataSource;

import com.empresa.erp.core.tenant.conexao.PreflightBackupTenant.ObservacaoDestino;
import com.empresa.erp.core.tenant.conexao.PreflightBackupTenant.Plano;
import com.empresa.erp.domain.plataforma.tenant.service.ControleReconciliacaoSegurancaTenant.Marco;

/** Escrita empresarial isolada. O resultado requer releitura independente e checkpoint central. */
final class AplicadorGeracaoRecuperacaoMySql {

    enum Resultado {
        APLICADA,
        JA_CONTIDA,
        REJEITADA,
        INDETERMINADA
    }

    @FunctionalInterface
    interface VerificadorPrivilegios {
        boolean conferir(Connection conexao, String banco, long expira) throws SQLException;
    }

    /**
     * A fonte dedicada deve impor TLS com verificação de identidade e prazo na aquisição.
     * O coordenador autentica o testemunho, a propriedade e o plano antes de chamar.
     * A autorização vigente deve conferir posse, contenção, destino e revisão da operação.
     */
    Resultado aplicar(Plano plano, ObservacaoDestino propriedade, Marco reservado, Marco testemunhado,
            DataSource fonteDedicada, String conta,
            VerificadorPrivilegios privilegios, BooleanSupplier vigente, long expira) {
        Resultado resultado = Resultado.REJEITADA;
        try {
            if (plano == null || propriedade == null || !propriedade.propriedadeConfirmada()
                    || propriedade.ausenciaConfirmada() || !plano.destino().equals(propriedade.destino())
                    || reservado == null || !reservado.equals(testemunhado)
                    || fonteDedicada == null || conta == null || conta.isBlank() || privilegios == null
                    || vigente == null || !autorizado(vigente, expira)) {
                return resultado;
            }
            var destino = plano.destino();
            if (destino.tenant() != testemunhado.tenant()) {
                return resultado;
            }
            try (Connection conexao = fonteDedicada.getConnection()) {
                if (!conexao.getAutoCommit()) {
                    return resultado;
                }
                limitarRede(conexao, expira);
                if (!SondaObservacaoProvisionamentoMySql.confirmarContaInstancia(
                        conexao, destino.instancia(), conta, destino.banco(), expira)
                        || !privilegios.conferir(conexao, destino.banco(), expira)
                        || !autorizado(vigente, expira)) {
                    return resultado;
                }
                conexao.setAutoCommit(false);
                boolean commitIniciado = false;
                try {
                    resultado = atualizarSobBloqueio(conexao, testemunhado, vigente, expira);
                    if (resultado == Resultado.APLICADA) {
                        resultado = Resultado.REJEITADA;
                        if (!autorizado(vigente, expira)) {
                            return resultado;
                        }
                        commitIniciado = true;
                        resultado = Resultado.INDETERMINADA;
                        try {
                            conexao.commit();
                            resultado = Resultado.APLICADA;
                        } catch (SQLException | RuntimeException falhaDeCommit) {
                            // O rollback é apenas contenção. Não comprova ausência do efeito.
                            try {
                                conexao.rollback();
                            } catch (SQLException | RuntimeException falhaDeContencao) {
                                if (falhaDeContencao != falhaDeCommit) {
                                    falhaDeCommit.addSuppressed(falhaDeContencao);
                                }
                            }
                            return Resultado.INDETERMINADA;
                        }
                    }
                } finally {
                    if (!commitIniciado) {
                        conexao.rollback();
                    }
                }
            }
            return resultado;
        } catch (SQLException | RuntimeException falha) {
            return resultado == Resultado.APLICADA || resultado == Resultado.INDETERMINADA
                    ? resultado : Resultado.REJEITADA;
        }
    }

    private static Resultado atualizarSobBloqueio(Connection conexao, Marco marco,
            BooleanSupplier vigente, long expira) throws SQLException {
        long geracao;
        boolean bloqueada;
        try (var consulta = conexao.prepareStatement("""
                SELECT geracao, emissao_bloqueada FROM tenant_seguranca_sessao
                WHERE id = 1 AND tenant_id = ? FOR UPDATE
                """)) {
            SondaObservacaoProvisionamentoMySql.limitarConsulta(consulta, expira);
            consulta.setLong(1, marco.tenant());
            try (var linha = consulta.executeQuery()) {
                if (!linha.next()) {
                    return Resultado.REJEITADA;
                }
                geracao = linha.getLong(1);
                bloqueada = linha.getBoolean(2);
            }
        }
        if (geracao > marco.geracao() || !autorizado(vigente, expira)) {
            return Resultado.REJEITADA;
        }
        if (geracao == marco.geracao()) {
            return bloqueada ? Resultado.JA_CONTIDA : Resultado.REJEITADA;
        }
        try (var alteracao = conexao.prepareStatement("""
                UPDATE tenant_seguranca_sessao SET geracao = ?, emissao_bloqueada = TRUE
                WHERE id = 1 AND tenant_id = ? AND geracao = ?
                """)) {
            SondaObservacaoProvisionamentoMySql.limitarConsulta(alteracao, expira);
            alteracao.setLong(1, marco.geracao());
            alteracao.setLong(2, marco.tenant());
            alteracao.setLong(3, geracao);
            if (alteracao.executeUpdate() != 1 || !autorizado(vigente, expira)) {
                return Resultado.REJEITADA;
            }
            limitarRede(conexao, expira);
            return Resultado.APLICADA;
        }
    }

    private static boolean autorizado(BooleanSupplier vigente, long expira) {
        return expira - System.nanoTime() > 0 && vigente.getAsBoolean() && expira - System.nanoTime() > 0;
    }

    private static void limitarRede(Connection conexao, long expira) throws SQLException {
        long restante = expira - System.nanoTime();
        if (restante <= 0) {
            throw new SQLException("Prazo da aplicacao de geracao expirado.");
        }
        int limite = (int) Math.max(1L, Math.min(4_000L, TimeUnit.NANOSECONDS.toMillis(restante)));
        int atual = conexao.getNetworkTimeout();
        conexao.setNetworkTimeout(Runnable::run, atual > 0 ? Math.min(atual, limite) : limite);
    }
}
