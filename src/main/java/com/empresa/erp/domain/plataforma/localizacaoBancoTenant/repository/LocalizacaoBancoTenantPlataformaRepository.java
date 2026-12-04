package com.empresa.erp.domain.plataforma.localizacaoBancoTenant.repository;

import java.util.Optional;

import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;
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
            from TenantModel tenant,
                 LocalizacaoBancoTenantModel localizacao,
                 ServidorBancoModel servidor
            where tenant.id = :tenantId
              and tenant.acessoHabilitado = true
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
            """)
    Optional<MetadadosConexaoTenant> findConnectionMetadataByTenantId(
            @Param("tenantId") Long tenantId
    );
}