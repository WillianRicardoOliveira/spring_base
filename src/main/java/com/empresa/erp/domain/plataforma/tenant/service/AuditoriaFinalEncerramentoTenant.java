package com.empresa.erp.domain.plataforma.tenant.service;

import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;

@Repository
public class AuditoriaFinalEncerramentoTenant {

    @PersistenceContext(unitName = "plataforma")
    private EntityManager central;

    @Transactional(transactionManager = "plataformaTransactionManager", propagation = Propagation.MANDATORY)
    public void registrar(long operacao, long revisao, long ator) {
        int alteradas = central.createNativeQuery("""
                INSERT INTO tenant_encerramento_evento
                    (operacao_id, revisao_operacao, ator_id, tipo, estado, etapa, resultado)
                VALUES (:operacao, :revisao, :ator, 'CONCLUIDO', 'ENCERRADO', 'CONCLUIDO', 'CONFIRMADO')
                """).setParameter("operacao", operacao).setParameter("revisao", revisao)
                .setParameter("ator", ator).executeUpdate();
        if (alteradas != 1) {
            throw new IllegalStateException("Auditoria final de encerramento nao confirmada.");
        }
    }
}
