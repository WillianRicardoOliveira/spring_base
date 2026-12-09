package com.empresa.erp.core.tenant.conexao;

import java.util.Objects;

import org.springframework.transaction.support.TransactionSynchronizationManager;

/** Encadeia um lote já autorizado e o checkpoint sem manter transações entre os bancos. */
final class ProcessadorRevogacaoSessoesSuspensas {

    private final RevogadorSessoesSuspensasMySql revogador;
    private final CheckpointRevogacaoSessoesTenant checkpoint;

    ProcessadorRevogacaoSessoesSuspensas(RevogadorSessoesSuspensasMySql revogador,
            CheckpointRevogacaoSessoesTenant checkpoint) {
        this.revogador = Objects.requireNonNull(revogador);
        this.checkpoint = Objects.requireNonNull(checkpoint);
    }

    Resultado processarLote(RevogadorSessoesSuspensasMySql.Destino destino,
            CheckpointRevogacaoSessoesTenant.Pendencia observada) {
        if (TransactionSynchronizationManager.isActualTransactionActive()
                || TransactionSynchronizationManager.isSynchronizationActive()) {
            throw new IllegalStateException("A revogacao exige chamada sem transacao externa.");
        }
        var recibo = revogador.executarLote(destino);
        if (!recibo.concluido()) {
            return Resultado.SESSOES_REMANESCENTES;
        }
        return checkpoint.confirmar(recibo, observada) ? Resultado.CONCLUIDO : Resultado.REVISAO_OBSOLETA;
    }

    enum Resultado {
        SESSOES_REMANESCENTES, CONCLUIDO, REVISAO_OBSOLETA
    }
}
