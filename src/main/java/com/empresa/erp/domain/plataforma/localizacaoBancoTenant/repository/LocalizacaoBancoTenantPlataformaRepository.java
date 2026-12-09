package com.empresa.erp.domain.plataforma.localizacaoBancoTenant.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.empresa.erp.core.tenant.conexao.MetadadosConexaoTenant;
import com.empresa.erp.domain.plataforma.localizacaoBancoTenant.model.LocalizacaoBancoTenantModel;

/**
 * Consulta localizações de banco no catálogo central da plataforma.
 *
 * <p>As consultas retornam somente candidatos às verificações posteriores;
 * não concedem autorização nem comprovam a saúde do servidor ou a
 * compatibilidade do schema.</p>
 */
public interface LocalizacaoBancoTenantPlataformaRepository
        extends Repository<LocalizacaoBancoTenantModel, Long> {

    @Transactional(transactionManager = "plataformaTransactionManager", readOnly = true, timeout = 3)
    @Query("""
            select count(tenant) > 0 from TenantModel tenant
            where tenant.id = :tenantId
              and tenant.estadoCicloVida in (com.empresa.erp.core.tenant.estado.EstadoCicloVidaTenant.SUSPENSO,
                  com.empresa.erp.core.tenant.estado.EstadoCicloVidaTenant.EM_ENCERRAMENTO,
                  com.empresa.erp.core.tenant.estado.EstadoCicloVidaTenant.ENCERRADO)
            """)
    boolean tenantSuspenso(@Param("tenantId") long tenantId);

    @Transactional(transactionManager = "plataformaTransactionManager", readOnly = true, timeout = 3,
            propagation = Propagation.REQUIRES_NEW)
    @Query(value = """
            SELECT COALESCE(MAX(revisao_catalogo), 0) FROM tenant
            WHERE id = :tenantId AND estado_ciclo_vida IN ('SUSPENSO', 'EM_ENCERRAMENTO', 'ENCERRADO') AND acesso_habilitado = FALSE
            """, nativeQuery = true)
    long revisaoDaSuspensao(@Param("tenantId") long tenantId);

    @Transactional(transactionManager = "plataformaTransactionManager", readOnly = true, timeout = 3,
            propagation = Propagation.REQUIRES_NEW)
    @Query(value = """
            SELECT COUNT(*) FROM tenant t
            WHERE t.id = :tenant AND t.estado_ciclo_vida = 'SUSPENSO' AND t.acesso_habilitado = FALSE
              AND t.revisao_catalogo = :revisao AND t.localizacao_banco_tenant_id = :localizacao
              AND NOT EXISTS (SELECT 1 FROM tenant_reativacao a WHERE a.tenant_id = t.id AND a.confirmado_em IS NULL)
            """, nativeQuery = true)
    long contarContencaoRecuperacao(@Param("tenant") long tenant, @Param("revisao") long revisao,
            @Param("localizacao") long localizacao);

    String CATALOGO_ELEGIVEL = """
            from TenantModel tenant,
                 LocalizacaoBancoTenantModel localizacao,
                 ServidorBancoModel servidor
            where tenant.acessoHabilitado = true
              and tenant.estadoCicloVida =
                  com.empresa.erp.core.tenant.estado.EstadoCicloVidaTenant.ATIVO
              and tenant.localizacaoBancoTenantId is not null
              and localizacao.id = tenant.localizacaoBancoTenantId
              and localizacao.tenantId = tenant.id
              and localizacao.estadoLocalizacao =
                  com.empresa.erp.core.tenant.estado.EstadoLocalizacaoTenant.PRONTA
              and servidor.id = localizacao.servidorBancoId
              and servidor.estadoServidor =
                  com.empresa.erp.core.tenant.estado.EstadoServidorBanco.ATIVO
              and exists (
                  select ativacao.operacaoId from TenantAtivacaoModel ativacao where ativacao.tenantId = tenant.id
              )
            """;

    /**
     * Localiza a configuração pertencente ao tenant informado.
     *
     * @param tenantId - Identificador interno do tenant.
     * @param id - Identificador da localização.
     * @return Localização encontrada ou {@code Optional} vazio.
     */
    Optional<LocalizacaoBancoTenantModel>
            findByTenantIdAndId(Long tenantId, Long id);

    /**
     * Recupera os metadados somente se tenant, localização atual e servidor
     * satisfizerem os critérios de elegibilidade.
     *
     * @param tenantId - Identificador definido pelo contexto confiável.
     * @return Metadados centrais elegíveis ou {@code Optional} vazio.
     */
    @Transactional(
            transactionManager = "plataformaTransactionManager",
            readOnly = true
    )
    @Query("""
            select new com.empresa.erp.core.tenant.conexao.MetadadosConexaoTenant(
                tenant.id,
                localizacao.id,
                servidor.id,
                servidor.hostname,
                servidor.porta,
                localizacao.nomeBanco,
                localizacao.referenciaSegredo,
                localizacao.versaoSchemaEsperada
            )
            """ + CATALOGO_ELEGIVEL + " and tenant.id = :tenantId")
    Optional<MetadadosConexaoTenant> findConnectionMetadataByTenantId(
            @Param("tenantId") Long tenantId
    );

    /**
     * Seleciona um lote de identificadores candidatos à manutenção, ordenados
     * por ID. Use zero no primeiro lote e o último ID retornado como cursor do
     * lote seguinte. O consumidor deve informar um limite positivo e finito.
     * Cada aquisição empresarial revalida o catálogo vigente.
     */
    @Transactional(transactionManager = "plataformaTransactionManager", readOnly = true)
    @Query("select tenant.id " + CATALOGO_ELEGIVEL
            + " and tenant.id > :ultimoId order by tenant.id")
    List<Long> buscarIdsElegiveisParaManutencao(@Param("ultimoId") long ultimoId, Limit limite);
}
