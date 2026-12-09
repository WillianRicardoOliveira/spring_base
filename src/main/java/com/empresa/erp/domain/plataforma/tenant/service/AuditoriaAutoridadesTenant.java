package com.empresa.erp.domain.plataforma.tenant.service;

import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;

@Repository
public class AuditoriaAutoridadesTenant {

    @PersistenceContext(unitName = "plataforma")
    private EntityManager central;

    @Transactional(transactionManager = "plataformaTransactionManager", propagation = Propagation.MANDATORY)
    public void atribuicao(long perfil, long permissao, long ator) {
        atribuicao(central, perfil, permissao, ator);
    }

    void atribuicao(EntityManager central, long perfil, long permissao, long ator) {
        exigirUmaLinha(central.createNativeQuery("""
                INSERT INTO tenant_atribuicao_autoridade (perfil_id, permissao_id, autorizado_por)
                VALUES (:perfil, :permissao, :ator)
                """).setParameter("perfil", perfil).setParameter("permissao", permissao)
                .setParameter("ator", ator).executeUpdate());
    }

    void associacao(EntityManager central, long perfil, long usuario, long ator) {
        exigirUmaLinha(central.createNativeQuery("""
                INSERT INTO tenant_associacao_operador (usuario_id, perfil_id, autorizado_por)
                VALUES (:usuario, :perfil, :ator)
                """).setParameter("usuario", usuario).setParameter("perfil", perfil)
                .setParameter("ator", ator).executeUpdate());
    }

    @Transactional(transactionManager = "plataformaTransactionManager", propagation = Propagation.MANDATORY)
    public void retirada(long perfil, long usuario, long ator) {
        exigirUmaLinha(central.createNativeQuery("""
                INSERT INTO tenant_retirada_operador (usuario_id, perfil_id, autorizado_por)
                VALUES (:usuario, :perfil, :ator)
                """).setParameter("usuario", usuario).setParameter("perfil", perfil)
                .setParameter("ator", ator).executeUpdate());
    }

    private static void exigirUmaLinha(int linhas) {
        if (linhas != 1) {
            throw new IllegalStateException("Operacao de autoridade sem auditoria.");
        }
    }
}
