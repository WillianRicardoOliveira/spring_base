package com.empresa.erp.domain.plataforma.tenant.provisionamento;

import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import com.empresa.erp.domain.plataforma.tenant.model.OperacaoProvisionamentoTenantModel.CodigoFalha;
import com.empresa.erp.domain.plataforma.tenant.repository.OperacaoProvisionamentoTenantPlataformaRepository;
import com.empresa.erp.domain.plataforma.tenant.repository.OperacaoProvisionamentoTenantPlataformaRepository.Cursor;

/**
 * Processa lotes centrais de operações expiradas, sem agendamento ou chamadas
 * ao destino. O chamador conserva os dois cursores entre execuções.
 */
@Service
public class RecuperacaoProvisionamentoTenant {

    private static final int LIMITE_POR_FILA = 128;

    private final OperacaoProvisionamentoTenantPlataformaRepository operacoes;

    public RecuperacaoProvisionamentoTenant(OperacaoProvisionamentoTenantPlataformaRepository operacoes) {
        this.operacoes = operacoes;
    }

    /**
     * Processa até um lote de cada fila. Cada candidata é tratada em uma
     * transação central independente, usando o relógio do MySQL no repositório.
     */
    public ResultadoLote processarLote(Cursor cursorExecucoes, Cursor cursorPendentes,
            int tamanhoPorFila, int limiteTentativas) {
        if (tamanhoPorFila < 1 || tamanhoPorFila > LIMITE_POR_FILA || limiteTentativas <= 0) {
            throw new IllegalArgumentException("Limites do lote de recuperacao invalidos.");
        }
        if (TransactionSynchronizationManager.isActualTransactionActive()
                || TransactionSynchronizationManager.isSynchronizationActive()) {
            throw new IllegalStateException("A recuperacao exige uma chamada sem transacao externa.");
        }

        var execucoes = operacoes.buscarExecucoesExpiradas(cursorExecucoes, tamanhoPorFila);
        int execucoesEncaminhadas = 0;
        for (var execucao : execucoes) {
            if (operacoes.recuperarExecucaoExpirada(execucao.posse())) {
                execucoesEncaminhadas++;
            }
        }

        var pendentes = operacoes.buscarPendentesParaReconciliacao(cursorPendentes, tamanhoPorFila, limiteTentativas);
        int pendentesEncaminhadas = 0;
        for (var pendente : pendentes) {
            var operacao = pendente.operacao();
            long id = operacao.cursor().id();
            boolean encaminhada = pendente.motivo() == CodigoFalha.PRAZO_EXPIRADO
                    ? operacoes.registrarPrazoPendenteExpirado(id, operacao.etapa(), operacao.geracao())
                    : operacoes.registrarTentativasEsgotadas(id, operacao.etapa(), operacao.geracao(), limiteTentativas);
            if (encaminhada) {
                pendentesEncaminhadas++;
            }
        }

        Cursor proximaExecucao = execucoes.size() < tamanhoPorFila
                ? null : execucoes.get(execucoes.size() - 1).cursor();
        Cursor proximaPendente = pendentes.size() < tamanhoPorFila
                ? null : pendentes.get(pendentes.size() - 1).operacao().cursor();
        return new ResultadoLote(proximaExecucao, proximaPendente, execucoes.size(), execucoesEncaminhadas,
                pendentes.size(), pendentesEncaminhadas);
    }

    public record ResultadoLote(Cursor proximaExecucao, Cursor proximaPendente,
            int execucoesSelecionadas, int execucoesEncaminhadas,
            int pendentesSelecionadas, int pendentesEncaminhadas) {
    }
}
