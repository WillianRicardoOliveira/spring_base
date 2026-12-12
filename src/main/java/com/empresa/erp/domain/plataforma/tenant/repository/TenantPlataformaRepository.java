package com.empresa.erp.domain.plataforma.tenant.repository;

import java.util.Optional;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.empresa.erp.core.tenant.estado.EstadoCicloVidaTenant;
import com.empresa.erp.domain.plataforma.tenant.model.TenantModel;

/**
 * Consulta candidatos a tenant no catálogo central da plataforma.
 *
 * <p>O resultado exige acesso habilitado, estado de ciclo de vida informado e localização referenciada. Não substitui a validação completa da localização, do servidor, do schema, da autenticação ou da autorização.</p>
 */
public interface TenantPlataformaRepository extends Repository<TenantModel, Long> {

    /** Grava o tenant dentro da transacao central do cadastro. */
    @Transactional(transactionManager = "plataformaTransactionManager", propagation = Propagation.MANDATORY)
    <S extends TenantModel> S save(S tenant);

    /** Lista tenants do catalogo, incluindo os que ainda nao estao aptos ao roteamento. */
    @Transactional(transactionManager = "plataformaTransactionManager", readOnly = true)
    Page<TenantModel> findBySubdominioContainingIgnoreCase(String subdominio, Pageable paginacao);

    /**
     * Localiza um tenant pelo subdomínio canônico e pelos critérios de elegibilidade informados.
     *
     * @param subdominio - Subdomínio canônico previamente normalizado e validado.
     * @param estadoCicloVida - Estado exigido; para acesso empresarial, deve ser ATIVO.
     * @return Candidato às verificações adicionais, ou {@code Optional} vazio.
     */
    @Query("""
            select tenant from TenantModel tenant
            where tenant.subdominio = :subdominio
              and tenant.acessoHabilitado = true
              and tenant.estadoCicloVida = :estado
              and tenant.localizacaoBancoTenantId is not null
              and exists (
                  select ativacao.operacaoId from TenantAtivacaoModel ativacao where ativacao.tenantId = tenant.id
              )
            """)
    Optional<TenantModel>
            findBySubdominioAndAcessoHabilitadoTrueAndEstadoCicloVidaAndLocalizacaoBancoTenantIdIsNotNull(
                    @Param("subdominio") String subdominio, @Param("estado") EstadoCicloVidaTenant estadoCicloVida);
    
}
