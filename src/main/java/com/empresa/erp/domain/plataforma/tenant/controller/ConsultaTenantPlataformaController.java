package com.empresa.erp.domain.plataforma.tenant.controller;

import com.empresa.erp.core.contrato.IdentificadorJson;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.empresa.erp.core.tenant.contexto.ContextoOrigemPersistencia;
import com.empresa.erp.core.tenant.contexto.ContextoOrigemPersistencia.Origem;
import com.empresa.erp.core.tenant.estado.EstadoCicloVidaTenant;
import com.empresa.erp.domain.plataforma.tenant.model.TenantModel;
import com.empresa.erp.domain.plataforma.tenant.repository.TenantPlataformaRepository;

import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/plataforma/tenant")
@RequiredArgsConstructor
public class ConsultaTenantPlataformaController {

    private final ContextoOrigemPersistencia contextoOrigem;
    private final TenantPlataformaRepository repository;

    @GetMapping
    @PreAuthorize("hasAuthority('PLATAFORMA_TENANT_LISTAR')")
    public Page<TenantResumo> listar(
            @RequestParam(name = "filtro", defaultValue = "") String filtro,
            @PageableDefault(size = 10, sort = "id", direction = Sort.Direction.DESC) Pageable paginacao
    ) {
        if (contextoOrigem.getOrigem() != Origem.PLATAFORMA) {
            throw new AccessDeniedException("Acesso negado.");
        }

        return repository.findBySubdominioContainingIgnoreCase(filtro.trim(), paginacao)
                .map(TenantResumo::new);
    }

    public record TenantResumo(
            @IdentificadorJson Long id,
            String subdominio,
            EstadoCicloVidaTenant estadoCicloVida,
            boolean acessoHabilitado
    ) {
        private TenantResumo(TenantModel tenant) {
            this(tenant.getId(), tenant.getSubdominio(), tenant.getEstadoCicloVida(), tenant.isAcessoHabilitado());
        }
    }
}
