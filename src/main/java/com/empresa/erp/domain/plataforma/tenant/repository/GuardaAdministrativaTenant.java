package com.empresa.erp.domain.plataforma.tenant.repository;

import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;

/** Somente importação explícita após reconciliação operacional e revisão dos fluxos. */
@Transactional(transactionManager = "plataformaTransactionManager", propagation = Propagation.MANDATORY)
public class GuardaAdministrativaTenant {

    @PersistenceContext(unitName = "plataforma")
    private EntityManager central;

    public boolean bloquearTenant(long tenant) {
        return central.createNativeQuery("SELECT id FROM tenant WHERE id = :tenant FOR UPDATE")
                .setParameter("tenant", tenant).getSingleResultOrNull() != null;
    }

    public boolean livre(long tenant) {
        return titular(tenant) == null;
    }

    public boolean corresponde(long tenant, Tipo tipo, long identificador) {
        Object[] titular = titular(tenant);
        return titular != null && titular[tipo.ordinal()] instanceof Number numero && numero.longValue() == identificador;
    }

    public void reservar(long tenant, Tipo tipo, long identificador) {
        exigirUma(central.createNativeQuery("""
                INSERT INTO tenant_guarda_operacao_administrativa (tenant_id, %s) VALUES (:tenant, :id)
                """.formatted(tipo.coluna)).setParameter("tenant", tenant).setParameter("id", identificador).executeUpdate());
    }

    public void liberar(long tenant, Tipo tipo, long identificador) {
        exigirUma(central.createNativeQuery("""
                DELETE FROM tenant_guarda_operacao_administrativa WHERE tenant_id = :tenant AND %s = :id
                """.formatted(tipo.coluna)).setParameter("tenant", tenant).setParameter("id", identificador).executeUpdate());
    }

    /**
     * Deve preceder a alteração do servidor na mesma transação. A releitura bloqueante
     * detecta novos vínculos entre a captura inicial e a aquisição do bloqueio do servidor.
     */
    public boolean bloquearServidorLivre(long servidor, long revisao) {
        if (servidor <= 0 || revisao <= 0) {
            return false;
        }
        var antes = tenantsDoServidor(servidor, false);
        for (long tenant : antes) {
            if (!bloquearTenant(tenant) || !livre(tenant)) {
                return false;
            }
        }
        if (central.createNativeQuery("""
                SELECT id FROM servidor_banco WHERE id = :servidor AND revisao_catalogo = :revisao FOR UPDATE
                """).setParameter("servidor", servidor).setParameter("revisao", revisao).getSingleResultOrNull() == null) {
            return false;
        }
        return antes.equals(tenantsDoServidor(servidor, true));
    }

    /**
     * Exige o servidor de origem e o pretendido sob bloqueio, inclusive quando o alvo é novo.
     * Chamadas que compartilhem servidores adquirem os IDs em ordem crescente.
     */
    public boolean bloquearDestinoLivre(long tenant, long localizacao, long revisao,
            long servidorOrigem, long servidorDestino) {
        if (tenant <= 0 || localizacao <= 0 || revisao <= 0 || servidorOrigem <= 0 || servidorDestino <= 0
                || !bloquearTenant(tenant) || !livre(tenant)) {
            return false;
        }
        long primeiro = Math.min(servidorOrigem, servidorDestino);
        long ultimo = Math.max(servidorOrigem, servidorDestino);
        if (!bloquearServidor(primeiro) || (ultimo != primeiro && !bloquearServidor(ultimo))) {
            return false;
        }
        return central.createNativeQuery("""
                SELECT id FROM localizacao_banco_tenant WHERE tenant_id = :tenant AND id = :localizacao
                  AND revisao_catalogo = :revisao AND servidor_banco_id = :servidor FOR UPDATE
                """).setParameter("tenant", tenant).setParameter("localizacao", localizacao)
                .setParameter("revisao", revisao).setParameter("servidor", servidorOrigem).getSingleResultOrNull() != null;
    }

    private boolean bloquearServidor(long servidor) {
        return central.createNativeQuery("""
                SELECT id FROM servidor_banco WHERE id = :servidor AND estado_servidor = 'ATIVO' FOR UPDATE
                """).setParameter("servidor", servidor).getSingleResultOrNull() != null;
    }

    private java.util.List<Long> tenantsDoServidor(long servidor, boolean bloquear) {
        java.util.List<?> linhas = central.createNativeQuery("""
                SELECT tenant_id FROM localizacao_banco_tenant WHERE servidor_banco_id = :servidor ORDER BY tenant_id, id
                """ + (bloquear ? " FOR UPDATE" : "")).setParameter("servidor", servidor).getResultList();
        return linhas.stream().map(linha -> ((Number) linha).longValue()).distinct().toList();
    }

    private Object[] titular(long tenant) {
        return (Object[]) central.createNativeQuery("""
                SELECT provisionamento_id, manutencao_id, ativacao_operacao_id, reativacao_revisao, encerramento_id
                FROM tenant_guarda_operacao_administrativa WHERE tenant_id = :tenant FOR UPDATE
                """).setParameter("tenant", tenant).getSingleResultOrNull();
    }

    private static void exigirUma(int linhas) {
        if (linhas != 1) {
            throw new IllegalStateException("Transicao da guarda administrativa nao confirmada.");
        }
    }

    public enum Tipo {
        PROVISIONAMENTO("provisionamento_id"), MANUTENCAO("manutencao_id"), ATIVACAO("ativacao_operacao_id"),
        REATIVACAO("reativacao_revisao"), ENCERRAMENTO("encerramento_id");

        private final String coluna;

        Tipo(String coluna) {
            this.coluna = coluna;
        }
    }
}
