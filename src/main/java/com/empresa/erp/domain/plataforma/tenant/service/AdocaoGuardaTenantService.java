package com.empresa.erp.domain.plataforma.tenant.service;

import java.util.HexFormat;
import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.empresa.erp.core.tenant.contexto.ContextoOrigemPersistencia;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;

/** Adoção pré-comissionamento. Nunca conclui a operação nem libera a guarda. */
@Service
public class AdocaoGuardaTenantService {

    private final ContextoOrigemPersistencia origem;

    @PersistenceContext(unitName = "plataforma")
    private EntityManager central;

    public AdocaoGuardaTenantService(ContextoOrigemPersistencia origem) {
        this.origem = origem;
    }

    @Transactional(transactionManager = "plataformaTransactionManager", timeout = 5)
    public Resultado adotar(long tenant, Tipo tipo, long titular, String evidenciaSha256) {
        long ator = OperadorCatalogoTenant.exigir(origem, central, CatalogoManutencaoTenant.AUTORIDADE);
        if (tenant <= 0 || titular <= 0 || tipo == null || evidenciaSha256 == null
                || !evidenciaSha256.matches("[0-9a-f]{64}")) {
            return Resultado.CONFLITO;
        }
        byte[] evidencia = HexFormat.of().parseHex(evidenciaSha256);
        if (central.createNativeQuery("SELECT id FROM tenant WHERE id = :tenant FOR UPDATE")
                .setParameter("tenant", tenant).getSingleResultOrNull() == null) {
            return Resultado.CONFLITO;
        }
        Object guarda = central.createNativeQuery("""
                SELECT tenant_id FROM tenant_guarda_operacao_administrativa WHERE tenant_id = :tenant FOR UPDATE
                """).setParameter("tenant", tenant).getSingleResultOrNull();
        if (guarda != null) {
            return repetida(tenant, tipo, titular, ator, evidencia) ? Resultado.JA_ADOTADA : Resultado.CONFLITO;
        }
        if (!unicoTitular(tenant, tipo, titular)) {
            return Resultado.CONFLITO;
        }
        exigirUma(central.createNativeQuery("""
                INSERT INTO tenant_guarda_operacao_administrativa (tenant_id, %s) VALUES (:tenant, :titular)
                """.formatted(tipo.coluna)).setParameter("tenant", tenant).setParameter("titular", titular).executeUpdate());
        exigirUma(central.createNativeQuery("""
                INSERT INTO tenant_guarda_adocao (tenant_id, tipo, titular, ator_id, evidencia_sha256)
                VALUES (:tenant, :tipo, :titular, :ator, :evidencia)
                """).setParameter("tenant", tenant).setParameter("tipo", tipo.name()).setParameter("titular", titular)
                .setParameter("ator", ator).setParameter("evidencia", evidencia).executeUpdate());
        return Resultado.ADOTADA;
    }

    private boolean repetida(long tenant, Tipo tipo, long titular, long ator, byte[] evidencia) {
        return central.createNativeQuery("""
                SELECT a.id FROM tenant_guarda_adocao a JOIN tenant_guarda_operacao_administrativa g
                    ON g.tenant_id = a.tenant_id AND g.%s = a.titular
                WHERE a.tenant_id = :tenant AND a.tipo = :tipo AND a.titular = :titular
                  AND a.ator_id = :ator AND a.evidencia_sha256 = :evidencia
                """.formatted(tipo.coluna)).setParameter("tenant", tenant).setParameter("tipo", tipo.name())
                .setParameter("titular", titular).setParameter("ator", ator).setParameter("evidencia", evidencia)
                .getSingleResultOrNull() != null;
    }

    private boolean unicoTitular(long tenant, Tipo esperado, long titular) {
        boolean encontrado = false;
        for (Tipo tipo : Tipo.values()) {
            List<?> linhas = central.createNativeQuery(tipo.aberta + " FOR UPDATE")
                    .setParameter("tenant", tenant).setMaxResults(2).getResultList();
            if (linhas.isEmpty()) {
                continue;
            }
            if (encontrado || tipo != esperado || linhas.size() != 1 || ((Number) linhas.get(0)).longValue() != titular) {
                return false;
            }
            encontrado = true;
        }
        return encontrado;
    }

    private static void exigirUma(int linhas) {
        if (linhas != 1) {
            throw new IllegalStateException("Adocao da guarda nao confirmada.");
        }
    }

    public enum Resultado { ADOTADA, JA_ADOTADA, CONFLITO }

    public enum Tipo {
        PROVISIONAMENTO("provisionamento_id", """
                SELECT id FROM tenant_provisionamento_operacao WHERE tenant_operacao_aberta = :tenant
                """),
        MANUTENCAO("manutencao_id", """
                SELECT id FROM tenant_manutencao_operacao WHERE tenant_id = :tenant AND estado NOT IN ('CONCLUIDA', 'CANCELADA')
                """),
        ATIVACAO("ativacao_operacao_id", """
                SELECT i.operacao_id FROM tenant_ativacao_intencao i WHERE i.tenant_id = :tenant
                  AND NOT EXISTS (SELECT 1 FROM tenant_ativacao a WHERE a.tenant_id = i.tenant_id AND a.operacao_id = i.operacao_id)
                """),
        REATIVACAO("reativacao_revisao", """
                SELECT revisao_suspensao FROM tenant_reativacao WHERE tenant_id = :tenant AND confirmado_em IS NULL
                """),
        ENCERRAMENTO("encerramento_id", """
                SELECT id FROM tenant_encerramento WHERE tenant_id = :tenant AND estado <> 'ENCERRADO'
                """);

        private final String coluna;
        private final String aberta;

        Tipo(String coluna, String aberta) {
            this.coluna = coluna;
            this.aberta = aberta;
        }
    }
}
