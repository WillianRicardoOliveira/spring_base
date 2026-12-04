package com.empresa.erp.core.tenant.service;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.empresa.erp.core.exception.ValidacaoException;
import com.empresa.erp.core.tenant.contexto.ContextoTenant;
import com.empresa.erp.core.tenant.estado.EstadoCicloVidaTenant;
import com.empresa.erp.core.tenant.estado.EstadoLocalizacaoTenant;
import com.empresa.erp.core.tenant.estado.EstadoServidorBanco;
import com.empresa.erp.core.tenant.identificador.SubdominioTenant;
import com.empresa.erp.domain.plataforma.localizacaoBancoTenant.model.LocalizacaoBancoTenantModel;
import com.empresa.erp.domain.plataforma.localizacaoBancoTenant.repository.LocalizacaoBancoTenantPlataformaRepository;
import com.empresa.erp.domain.plataforma.servidorBanco.repository.ServidorBancoPlataformaRepository;
import com.empresa.erp.domain.plataforma.tenant.model.TenantModel;
import com.empresa.erp.domain.plataforma.tenant.repository.TenantPlataformaRepository;

import lombok.RequiredArgsConstructor;

/**
 * Resolve a elegibilidade do tenant no catálogo central e define seu contexto.
 *
 * <p>O contexto identifica o tenant para o roteamento da persistência; não
 * comprova autenticação, autorização, conectividade nem compatibilidade do
 * schema empresarial.</p>
 */
@Service
@RequiredArgsConstructor
public class ResolucaoTenantService {

    private final ContextoTenant contextoTenant;
    private final TenantPlataformaRepository tenantRepository;
    private final LocalizacaoBancoTenantPlataformaRepository
            localizacaoRepository;
    private final ServidorBancoPlataformaRepository servidorRepository;

    /**
     * Valida os registros centrais e define o tenant da requisição.
     *
     * @param subdominio - Subdomínio previamente normalizado e validado.
     * @throws ValidacaoException Se o tenant ou sua configuração não estiverem aptos.
     */
    @Transactional(
            transactionManager = "plataformaTransactionManager",
            readOnly = true
    )
    public void resolver(SubdominioTenant subdominio) {
        if (subdominio == null) {
            throw tenantIndisponivel();
        }

        TenantModel tenant = tenantRepository
                .findBySubdominioAndAcessoHabilitadoTrueAndEstadoCicloVidaAndLocalizacaoBancoTenantIdIsNotNull(
                        subdominio.valor(),
                        EstadoCicloVidaTenant.ATIVO
                )
                .orElseThrow(this::tenantIndisponivel);

        Long tenantId = tenant.getId();
        Long localizacaoId = tenant.getLocalizacaoBancoTenantId();

        LocalizacaoBancoTenantModel localizacao =
                localizacaoRepository
                        .findByTenantIdAndId(tenantId, localizacaoId)
                        .orElseThrow(this::tenantIndisponivel);

        if (localizacao.getEstadoLocalizacao()
                != EstadoLocalizacaoTenant.PRONTA) {
            throw tenantIndisponivel();
        }

        servidorRepository
                .findByIdAndEstadoServidor(
                        localizacao.getServidorBancoId(),
                        EstadoServidorBanco.ATIVO
                )
                .orElseThrow(this::tenantIndisponivel);

        contextoTenant.definir(tenantId);
    }

    private ValidacaoException tenantIndisponivel() {
        return new ValidacaoException(
                "Tenant indisponivel."
        );
    }
}