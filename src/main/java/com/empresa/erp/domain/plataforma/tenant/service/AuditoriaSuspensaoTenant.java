package com.empresa.erp.domain.plataforma.tenant.service;

import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;

@Repository
public class AuditoriaSuspensaoTenant {

    @PersistenceContext(unitName = "plataforma")
    private EntityManager central;

    @Transactional(transactionManager = "plataformaTransactionManager", propagation = Propagation.MANDATORY)
    public void registrar(long tenant, long ator) {
        if (central.createNativeQuery("""
                INSERT INTO tenant_suspensao (tenant_id, revisao_catalogo, autorizado_por)
                SELECT id, revisao_catalogo, :ator FROM tenant WHERE id = :tenant
                """).setParameter("tenant", tenant).setParameter("ator", ator).executeUpdate() != 1) {
            throw new IllegalStateException("Nao foi possivel auditar a suspensao do tenant.");
        }
    }
}
