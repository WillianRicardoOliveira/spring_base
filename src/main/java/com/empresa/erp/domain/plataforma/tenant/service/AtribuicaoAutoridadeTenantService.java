package com.empresa.erp.domain.plataforma.tenant.service;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.empresa.erp.core.tenant.contexto.ContextoOrigemPersistencia;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;

@Service
public class AtribuicaoAutoridadeTenantService {

    public static final String AUTORIDADE = "PLATAFORMA_TENANT_ATRIBUIR_AUTORIDADE";

    private final ContextoOrigemPersistencia origem;
    private final AuditoriaAutoridadesTenant auditoria;

    @PersistenceContext(unitName = "plataforma")
    private EntityManager central;

    public AtribuicaoAutoridadeTenantService(ContextoOrigemPersistencia origem, AuditoriaAutoridadesTenant auditoria) {
        this.origem = origem;
        this.auditoria = auditoria;
    }

    @Transactional(transactionManager = "plataformaTransactionManager")
    public Resultado atribuir(long perfilId, AutoridadeOperacional autoridade) {
        return atribuir(central, perfilId, autoridade);
    }

    Resultado atribuir(EntityManager central, long perfilId, AutoridadeOperacional autoridade) {
        long ator = OperadorCatalogoTenant.exigir(origem, central, AUTORIDADE);
        if (perfilId <= 0 || autoridade == null) {
            return Resultado.INELEGIVEL;
        }
        Object perfil = central.createNativeQuery("""
                SELECT id FROM perfil_plataforma WHERE id = :perfil AND status = 0 AND tipo_sistema IS NULL FOR UPDATE
                """).setParameter("perfil", perfilId).getSingleResultOrNull();
        if (perfil == null) {
            return Resultado.INELEGIVEL;
        }
        var ids = central.createNativeQuery("""
                SELECT id FROM permissao WHERE CAST(chave AS BINARY) = CAST(:autoridade AS BINARY)
                  AND status = 0 AND sistema = TRUE AND escopo = 'PLATAFORMA'
                FOR SHARE
                """).setParameter("autoridade", "PLATAFORMA_TENANT_" + autoridade.name()).getResultList();
        if (ids.size() != 1) {
            return Resultado.INELEGIVEL;
        }
        long permissao = ((Number) ids.get(0)).longValue();
        var vinculos = central.createNativeQuery("""
                SELECT acesso.id_permissao, acesso.status, evento.perfil_id
                FROM perfil_plataforma_permissao acesso
                LEFT JOIN tenant_atribuicao_autoridade evento
                    ON evento.perfil_id = acesso.id_perfil_plataforma AND evento.permissao_id = acesso.id_permissao
                WHERE acesso.id_perfil_plataforma = :perfil
                """ + (central == this.central ? "FOR UPDATE" : "FOR UPDATE OF acesso FOR SHARE OF evento")).setParameter("perfil", perfilId).getResultList();
        if (vinculos.size() == 1 && vinculos.get(0) instanceof Object[] vinculo
                && ((Number) vinculo[0]).longValue() == permissao && ((Number) vinculo[1]).intValue() == 0
                && vinculo[2] != null) {
            return Resultado.JA_ATRIBUIDA;
        }
        if (!vinculos.isEmpty() || !central.createNativeQuery("""
                SELECT id FROM usuario_perfil_plataforma WHERE id_perfil_plataforma = :perfil FOR UPDATE
                """).setParameter("perfil", perfilId).getResultList().isEmpty()) {
            return Resultado.INELEGIVEL;
        }
        if (central.createNativeQuery("""
                INSERT INTO perfil_plataforma_permissao (id_perfil_plataforma, id_permissao, status, criado_em, criado_por)
                VALUES (:perfil, :permissao, 0, UTC_TIMESTAMP(), :ator)
                """).setParameter("perfil", perfilId).setParameter("permissao", permissao)
                .setParameter("ator", ator).executeUpdate() != 1) {
            throw new IllegalStateException("Alteracao de vinculo nao confirmada.");
        }
        auditoria.atribuicao(central, perfilId, permissao, ator);
        return Resultado.ATRIBUIDA;
    }

    public enum AutoridadeOperacional {
        PROVISIONAR, RECONCILIAR, ATIVAR, LISTAR
    }

    public enum Resultado {
        ATRIBUIDA, JA_ATRIBUIDA, INELEGIVEL
    }
}
