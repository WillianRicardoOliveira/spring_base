package com.empresa.erp.core.tenant.contexto;

import java.util.Objects;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.context.annotation.RequestScope;
import org.springframework.web.context.request.RequestContextHolder;

import com.empresa.erp.core.exception.ValidacaoException;

/**
 * Acesso ao tenant validado da requisição ou de uma execução interna delimitada.
 * O contexto seleciona a persistência empresarial. Autorização e revalidação
 * do destino continuam a cargo dos componentes responsáveis.
 */
@Component
@Import(ContextoTenant.EstadoRequisicao.class)
public class ContextoTenant {

    private final EstadoRequisicao requisicao;
    private final ThreadLocal<Long> tenantManutencao = new ThreadLocal<>();

    @Autowired
    ContextoTenant(EstadoRequisicao requisicao) {
        this.requisicao = requisicao;
    }

    /**
     * Cria um contexto independente em instâncias construídas fora do Spring.
     */
    public ContextoTenant() {
        this(new EstadoRequisicao());
    }

    /**
     * Define o tenant da requisição. A resolução repetida do mesmo ID é idempotente.
     */
    public void definir(Long idTenant) {
        validarId(idTenant);
        if (tenantManutencao.get() != null) {
            throw new IllegalStateException("A execucao de manutencao ja possui um tenant.");
        }
        requisicao.definir(idTenant);
    }

    public Long getIdTenant() {
        Long idTenant = tenantManutencao.get();
        if (idTenant != null) {
            if (RequestContextHolder.getRequestAttributes() != null) {
                throw new IllegalStateException("Contextos de requisicao e manutencao simultaneos.");
            }
            return idTenant;
        }
        return requisicao.obter();
    }

    /**
     * Delimita uma tarefa síncrona para um tenant selecionado pelo catálogo
     * central. O chamador deve encerrar a leitura do catálogo antes da chamada
     * e abrir a transação empresarial dentro da operação.
     */
    public void executarManutencao(Long idTenant, Runnable operacao) {
        validarId(idTenant);
        Objects.requireNonNull(operacao, "Operacao de manutencao obrigatoria.");
        if (tenantManutencao.get() != null
                || RequestContextHolder.getRequestAttributes() != null
                || TransactionSynchronizationManager.isActualTransactionActive()
                || TransactionSynchronizationManager.isSynchronizationActive()
                || !TransactionSynchronizationManager.getResourceMap().isEmpty()) {
            throw new IllegalStateException("A manutencao exige uma nova execucao sem contexto ou transacao.");
        }

        tenantManutencao.set(idTenant);
        try {
            operacao.run();
        } finally {
            tenantManutencao.remove();
        }
    }

    private static void validarId(Long idTenant) {
        if (idTenant == null || idTenant <= 0L) {
            throw new ValidacaoException("Tenant invalido.");
        }
    }

    @RequestScope
    public static class EstadoRequisicao {

        private Long idTenant;

        public void definir(Long idTenant) {
            if (this.idTenant != null && !this.idTenant.equals(idTenant)) {
                throw new IllegalStateException("Tenant da requisicao ja definido.");
            }
            this.idTenant = idTenant;
        }

        public Long obter() {
            if (idTenant == null) {
                throw new ValidacaoException("Tenant nao informado.");
            }
            return idTenant;
        }
    }
}
