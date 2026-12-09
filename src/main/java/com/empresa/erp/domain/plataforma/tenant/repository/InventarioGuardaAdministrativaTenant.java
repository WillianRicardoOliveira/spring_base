package com.empresa.erp.domain.plataforma.tenant.repository;

import java.util.List;

import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;

/** Inventário pré-comissionamento. Nenhum achado libera ou encerra a operação. */
@Repository
public class InventarioGuardaAdministrativaTenant {

    private static final String ABERTAS = """
            SELECT p.tenant_id, 'PROVISIONAMENTO' AS tipo, p.id AS operacao, p.estado
                FROM tenant_provisionamento_operacao p WHERE p.tenant_id > :apos AND p.tenant_operacao_aberta IS NOT NULL
            UNION ALL
            SELECT m.tenant_id, 'MANUTENCAO', m.id, m.estado
                FROM tenant_manutencao_operacao m WHERE m.tenant_id > :apos AND m.estado NOT IN ('CONCLUIDA', 'CANCELADA')
            UNION ALL
            SELECT a.tenant_id, 'REATIVACAO', a.revisao_suspensao, 'PENDENTE'
                FROM tenant_reativacao a WHERE a.tenant_id > :apos AND a.confirmado_em IS NULL
            UNION ALL
            SELECT e.tenant_id, 'ENCERRAMENTO', e.id, e.estado
                FROM tenant_encerramento e WHERE e.tenant_id > :apos AND e.estado <> 'ENCERRADO'
            UNION ALL
            SELECT a.tenant_id, 'ATIVACAO', a.operacao_id, 'PENDENTE'
                FROM tenant_ativacao_intencao a
                LEFT JOIN tenant_ativacao f ON f.tenant_id = a.tenant_id AND f.operacao_id = a.operacao_id
                WHERE a.tenant_id > :apos AND f.operacao_id IS NULL
            """;

    @PersistenceContext(unitName = "plataforma")
    private EntityManager central;

    @Transactional(transactionManager = "plataformaTransactionManager", readOnly = true, timeout = 5)
    public List<Pendencia> listar(long aposTenant, int limite) {
        if (aposTenant < 0 || limite < 1 || limite > 128) {
            throw new IllegalArgumentException("Pagina de reconciliacao invalida.");
        }
        List<?> linhas = central.createNativeQuery("""
                WITH abertas AS (
                """ + ABERTAS + """
                ), total AS (SELECT tenant_id, COUNT(*) qtd FROM abertas GROUP BY tenant_id)
                SELECT r.tenant_id, r.qtd, g.tenant_id IS NOT NULL AS tem_guarda,
                       EXISTS (SELECT 1 FROM abertas a WHERE a.tenant_id = r.tenant_id AND a.estado = 'RECONCILIACAO')
                FROM total r LEFT JOIN tenant_guarda_operacao_administrativa g ON g.tenant_id = r.tenant_id
                WHERE r.qtd > 1 OR g.tenant_id IS NULL
                    OR EXISTS (SELECT 1 FROM abertas a WHERE a.tenant_id = r.tenant_id AND a.estado = 'RECONCILIACAO')
                    OR NOT EXISTS (SELECT 1 FROM abertas a WHERE a.tenant_id = r.tenant_id AND (
                        (a.tipo = 'PROVISIONAMENTO' AND a.operacao = g.provisionamento_id)
                        OR (a.tipo = 'MANUTENCAO' AND a.operacao = g.manutencao_id)
                        OR (a.tipo = 'REATIVACAO' AND a.operacao = g.reativacao_revisao)
                        OR (a.tipo = 'ENCERRAMENTO' AND a.operacao = g.encerramento_id)
                        OR (a.tipo = 'ATIVACAO' AND a.operacao = g.ativacao_operacao_id)
                    ))
                UNION ALL
                SELECT g.tenant_id, 0, TRUE, FALSE FROM tenant_guarda_operacao_administrativa g
                WHERE g.tenant_id > :apos AND NOT EXISTS (SELECT 1 FROM total r WHERE r.tenant_id = g.tenant_id)
                ORDER BY 1
                """).setParameter("apos", aposTenant).setMaxResults(limite).getResultList();
        return linhas.stream().map(linha -> mapear((Object[]) linha)).toList();
    }

    private static Pendencia mapear(Object[] linha) {
        return new Pendencia(((Number) linha[0]).longValue(), ((Number) linha[1]).longValue(),
                habilitado(linha[2]), habilitado(linha[3]));
    }

    private static boolean habilitado(Object valor) {
        return Boolean.TRUE.equals(valor) || valor instanceof Number numero && numero.intValue() != 0;
    }

    public record Pendencia(long tenant, long operacoesAbertas, boolean guardaExiste, boolean emReconciliacao) {
    }
}
