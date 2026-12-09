package com.empresa.erp.domain.plataforma.tenant.service;

import java.util.List;

import org.flywaydb.core.api.MigrationVersion;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;

/** Enumera candidatos do catálogo. A versão aplicada ainda deve ser lida no histórico empresarial. */
@Repository
public class CandidatasEvolucaoSchemaTenant {

    private static final int LIMITE_MAXIMO = 64;

    @PersistenceContext(unitName = "plataforma")
    private EntityManager central;

    @Transactional(transactionManager = "plataformaTransactionManager", readOnly = true, timeout = 3)
    public List<Candidata> buscar(String versaoAtualCatalogo, String versaoPretendida, long aposTenant, int limite) {
        if (!versaoValida(versaoAtualCatalogo) || !versaoValida(versaoPretendida)
                || MigrationVersion.fromVersion(versaoAtualCatalogo).compareTo(MigrationVersion.fromVersion(versaoPretendida)) >= 0
                || aposTenant < 0 || limite <= 0 || limite > LIMITE_MAXIMO) {
            throw new IllegalArgumentException("Selecao de evolucao de schema invalida.");
        }
        List<?> linhas = central.createNativeQuery("""
                SELECT t.id, l.id, s.id, t.revisao_catalogo, l.revisao_catalogo, s.revisao_catalogo,
                       l.versao_schema_esperada, r.geracao_empresarial
                FROM tenant t
                JOIN localizacao_banco_tenant l ON l.id = t.localizacao_banco_tenant_id AND l.tenant_id = t.id
                JOIN servidor_banco s ON s.id = l.servidor_banco_id
                JOIN tenant_revogacao_suspensao r ON r.tenant_id = t.id AND r.revisao_catalogo = t.revisao_catalogo
                WHERE t.id > :apos AND t.estado_ciclo_vida = 'SUSPENSO' AND t.acesso_habilitado = FALSE
                  AND l.estado_localizacao = 'PRONTA' AND s.estado_servidor = 'ATIVO'
                  AND r.confirmado_em IS NOT NULL AND r.geracao_empresarial > 0
                  AND l.versao_schema_esperada = :versao
                  AND NOT EXISTS (SELECT 1 FROM tenant_reativacao a WHERE a.tenant_id = t.id AND a.confirmado_em IS NULL)
                  AND NOT EXISTS (SELECT 1 FROM tenant_provisionamento_operacao p
                                  WHERE p.tenant_operacao_aberta = t.id)
                ORDER BY t.id
                """).setParameter("apos", aposTenant).setParameter("versao", versaoAtualCatalogo)
                .setMaxResults(limite).getResultList();
        return linhas.stream().map(linha -> mapear((Object[]) linha, versaoPretendida)).toList();
    }

    private static boolean versaoValida(String valor) {
        return valor != null && valor.length() <= 50 && valor.matches("[0-9]+([._][0-9]+)*");
    }

    private static Candidata mapear(Object[] linha, String versaoPretendida) {
        return new Candidata(numero(linha[0]), numero(linha[1]), numero(linha[2]), numero(linha[3]),
                numero(linha[4]), numero(linha[5]), (String) linha[6], versaoPretendida, numero(linha[7]));
    }

    private static long numero(Object valor) {
        return ((Number) valor).longValue();
    }

    public record Candidata(long tenant, long localizacao, long servidor, long revisaoTenant,
            long revisaoLocalizacao, long revisaoServidor, String versaoAtualCatalogo,
            String versaoPretendida, long geracaoEmpresarial) {
    }
}
