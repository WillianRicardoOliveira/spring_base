package com.empresa.erp.domain.plataforma.tenant.service;

import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.empresa.erp.core.tenant.contexto.ContextoOrigemPersistencia;

import com.empresa.erp.domain.plataforma.tenant.repository.GuardaAdministrativaTenant;
import com.empresa.erp.domain.plataforma.tenant.repository.GuardaAdministrativaTenant.Tipo;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;

@Repository
@Transactional(transactionManager = "plataformaTransactionManager", propagation = Propagation.REQUIRES_NEW)
public class ReativacaoTenantCatalogo {

    public static final String AUTORIDADE = "PLATAFORMA_TENANT_REATIVAR";

    private final ContextoOrigemPersistencia origem;
    private final AuditoriaReativacaoTenant auditoria;
    private final org.springframework.context.ApplicationEventPublisher eventos;

    @PersistenceContext(unitName = "plataforma")
    private EntityManager central;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private GuardaAdministrativaTenant guarda;

    public ReativacaoTenantCatalogo(ContextoOrigemPersistencia origem, AuditoriaReativacaoTenant auditoria,
            org.springframework.context.ApplicationEventPublisher eventos) {
        this.origem = origem;
        this.auditoria = auditoria;
        this.eventos = eventos;
    }

    public Intencao admitir(long tenant, long revisao) {
        long ator = OperadorCatalogoTenant.exigir(origem, central, AUTORIDADE);
        if (guarda != null && (!guarda.bloquearTenant(tenant)
                || (!guarda.livre(tenant) && !guarda.corresponde(tenant, Tipo.REATIVACAO, revisao)))) {
            return null;
        }
        Intencao candidata = bloquearCandidata(tenant, revisao);
        if (candidata == null) {
            return null;
        }
        Object[] registrada = registro(tenant, revisao);
        if (registrada != null) {
            return candidata.equals(mapear(registrada)) && (guarda == null
                    || guarda.corresponde(tenant, Tipo.REATIVACAO, revisao)) ? candidata : null;
        }
        exigirUmaLinha(central.createNativeQuery("""
                INSERT INTO tenant_reativacao (tenant_id, revisao_suspensao, localizacao_id,
                    revisao_localizacao, revisao_servidor, geracao_empresarial, solicitado_por)
                VALUES (:tenant, :revisao, :localizacao, :revLocal, :revServidor, :geracao, :ator)
                """).setParameter("tenant", tenant).setParameter("revisao", revisao)
                .setParameter("localizacao", candidata.localizacao()).setParameter("revLocal", candidata.revisaoLocalizacao())
                .setParameter("revServidor", candidata.revisaoServidor()).setParameter("geracao", candidata.geracao())
                .setParameter("ator", ator).executeUpdate());
        if (guarda != null) {
            guarda.reservar(tenant, Tipo.REATIVACAO, revisao);
        }
        return candidata;
    }

    boolean concluir(Intencao observada) {
        long ator = OperadorCatalogoTenant.exigir(origem, central, AUTORIDADE);
        if (guarda != null && (!guarda.bloquearTenant(observada.tenant())
                || !guarda.corresponde(observada.tenant(), Tipo.REATIVACAO, observada.revisao()))) {
            return false;
        }
        if (!observada.equals(bloquearCandidata(observada.tenant(), observada.revisao()))) {
            return false;
        }
        Object[] registrada = registro(observada.tenant(), observada.revisao());
        if (registrada == null || !observada.equals(mapear(registrada))) {
            return false;
        }
        exigirUmaLinha(central.createNativeQuery("""
                UPDATE tenant SET estado_ciclo_vida = 'ATIVO', acesso_habilitado = TRUE
                WHERE id = :tenant AND revisao_catalogo = :revisao AND acesso_habilitado = FALSE
                """).setParameter("tenant", observada.tenant()).setParameter("revisao", observada.revisao())
                .executeUpdate());
        auditoria.confirmar(observada.tenant(), observada.revisao(), ator);
        if (guarda != null) {
            guarda.liberar(observada.tenant(), Tipo.REATIVACAO, observada.revisao());
        }
        eventos.publishEvent(new ReativacaoConfirmada());
        return true;
    }

    boolean jaConcluida(long tenant, long revisao) {
        OperadorCatalogoTenant.exigir(origem, central, AUTORIDADE);
        return central.createNativeQuery("""
                SELECT i.tenant_id FROM tenant_reativacao i
                JOIN tenant t ON t.id = i.tenant_id AND t.revisao_catalogo = i.revisao_suspensao + 1
                WHERE i.tenant_id = :tenant AND i.revisao_suspensao = :revisao AND i.confirmado_em IS NOT NULL
                  AND t.estado_ciclo_vida = 'ATIVO' AND t.acesso_habilitado = TRUE
                  AND t.localizacao_banco_tenant_id = i.localizacao_id
                FOR SHARE
                """).setParameter("tenant", tenant).setParameter("revisao", revisao).getSingleResultOrNull() != null;
    }

    private Intencao bloquearCandidata(long tenant, long revisao) {
        Object[] linha = (Object[]) central.createNativeQuery("""
                SELECT t.id, r.revisao_catalogo, l.id, l.revisao_catalogo, s.revisao_catalogo, r.geracao_empresarial
                FROM tenant t
                JOIN tenant_revogacao_suspensao r ON r.tenant_id = t.id AND r.revisao_catalogo = t.revisao_catalogo
                JOIN localizacao_banco_tenant l ON l.id = t.localizacao_banco_tenant_id AND l.tenant_id = t.id
                JOIN servidor_banco s ON s.id = l.servidor_banco_id
                WHERE t.id = :tenant AND t.revisao_catalogo = :revisao AND t.estado_ciclo_vida = 'SUSPENSO'
                  AND t.acesso_habilitado = FALSE AND r.confirmado_em IS NOT NULL AND r.geracao_empresarial > 0
                  AND l.estado_localizacao = 'PRONTA' AND s.estado_servidor = 'ATIVO'
                FOR UPDATE
                """).setParameter("tenant", tenant).setParameter("revisao", revisao).getSingleResultOrNull();
        return linha == null ? null : mapear(linha);
    }

    private Object[] registro(long tenant, long revisao) {
        return (Object[]) central.createNativeQuery("""
                SELECT tenant_id, revisao_suspensao, localizacao_id, revisao_localizacao, revisao_servidor, geracao_empresarial
                FROM tenant_reativacao
                WHERE tenant_id = :tenant AND revisao_suspensao = :revisao AND confirmado_em IS NULL FOR UPDATE
                """).setParameter("tenant", tenant).setParameter("revisao", revisao).getSingleResultOrNull();
    }

    private static Intencao mapear(Object[] linha) {
        return new Intencao(numero(linha[0]), numero(linha[1]), numero(linha[2]), numero(linha[3]), numero(linha[4]),
                numero(linha[5]));
    }

    private static long numero(Object valor) {
        return ((Number) valor).longValue();
    }

    private static void exigirUmaLinha(int linhas) {
        if (linhas != 1) {
            throw new IllegalStateException("Transicao de reativacao nao confirmada.");
        }
    }

    public record ReativacaoConfirmada() {
    }

    public record Intencao(long tenant, long revisao, long localizacao, long revisaoLocalizacao,
            long revisaoServidor, long geracao) {
    }
}
