package com.empresa.erp.domain.plataforma.tenant.controller;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import com.empresa.erp.domain.plataforma.tenant.service.ReativacaoTenantService;
import com.empresa.erp.domain.plataforma.tenant.service.ReativacaoTenantService.Resultado;

import jakarta.validation.constraints.Positive;

@RestController
public class ReativacaoTenantController {

    private final ReativacaoTenantService service;

    public ReativacaoTenantController(ReativacaoTenantService service) {
        this.service = service;
    }

    @PostMapping("/plataforma/tenant/{tenantId}/suspensoes/{revisao}/reativacao")
    @PreAuthorize("hasAuthority('PLATAFORMA_TENANT_REATIVAR')")
    public ResponseEntity<Resposta> reativar(@PathVariable @Positive long tenantId, @PathVariable @Positive long revisao) {
        var resultado = service.reativar(tenantId, revisao);
        return ResponseEntity.status(switch (resultado) {
            case INELEGIVEL -> HttpStatus.CONFLICT;
            case PENDENTE -> HttpStatus.ACCEPTED;
            case REATIVADO -> HttpStatus.OK;
        }).cacheControl(CacheControl.noStore()).body(new Resposta(resultado));
    }

    public record Resposta(Resultado resultado) {
    }
}
