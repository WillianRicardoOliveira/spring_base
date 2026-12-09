package com.empresa.erp.domain.plataforma.tenant.service;

import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;

@Repository
public class AuditoriaReativacaoTenant {

    @PersistenceContext(unitName = "plataforma")
    private EntityManager central;

    @Transactional(transactionManager = "plataformaTransactionManager", propagation = Propagation.MANDATORY)
    public void confirmar(long tenant, long revisao, long ator) {
        if (central.createNativeQuery("""
                UPDATE tenant_reativacao SET confirmado_em = UTC_TIMESTAMP(6), confirmado_por = :ator
                WHERE tenant_id = :tenant AND revisao_suspensao = :revisao AND confirmado_em IS NULL
                """).setParameter("tenant", tenant).setParameter("revisao", revisao)
                .setParameter("ator", ator).executeUpdate() != 1) {
            throw new IllegalStateException("Auditoria de reativacao nao confirmada.");
        }
    }
}
