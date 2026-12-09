package com.empresa.erp.domain.plataforma.tenant.controller;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import com.empresa.erp.domain.plataforma.tenant.service.SuspensaoTenantService;
import com.empresa.erp.domain.plataforma.tenant.service.SuspensaoTenantService.Resultado;

import jakarta.validation.constraints.Positive;

@RestController
public class SuspensaoTenantPlataformaController {

    private final SuspensaoTenantService suspensao;

    public SuspensaoTenantPlataformaController(SuspensaoTenantService suspensao) {
        this.suspensao = suspensao;
    }

    @PostMapping("/plataforma/tenant/{tenantId}/suspensao")
    @PreAuthorize("hasAuthority('" + SuspensaoTenantService.AUTORIDADE + "')")
    public ResponseEntity<Resposta> suspender(@PathVariable @Positive long tenantId) {
        var resultado = suspensao.suspender(tenantId);
        return ResponseEntity.status(resultado == Resultado.INELEGIVEL ? HttpStatus.CONFLICT : HttpStatus.OK)
                .cacheControl(CacheControl.noStore()).body(new Resposta(resultado));
    }

    @PostMapping("/plataforma/tenant/{tenantId}/revisoes/{revisao}/contencao-emergencial")
    @PreAuthorize("hasAuthority('" + SuspensaoTenantService.AUTORIDADE + "')")
    public ResponseEntity<Resposta> conter(@PathVariable @Positive long tenantId, @PathVariable @Positive long revisao) {
        var resultado = suspensao.conterEmergencialmente(tenantId, revisao);
        return ResponseEntity.status(resultado == Resultado.INELEGIVEL ? HttpStatus.CONFLICT : HttpStatus.OK)
                .cacheControl(CacheControl.noStore()).body(new Resposta(resultado));
    }

    public record Resposta(Resultado resultado) {
    }
}
