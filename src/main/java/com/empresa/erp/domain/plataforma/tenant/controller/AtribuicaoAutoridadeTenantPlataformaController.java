package com.empresa.erp.domain.plataforma.tenant.controller;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import com.empresa.erp.domain.plataforma.tenant.service.AtribuicaoAutoridadeTenantService;
import com.empresa.erp.domain.plataforma.tenant.service.AtribuicaoAutoridadeTenantService.AutoridadeOperacional;
import com.empresa.erp.domain.plataforma.tenant.service.AtribuicaoAutoridadeTenantService.Resultado;

import jakarta.validation.constraints.Positive;

@RestController
public class AtribuicaoAutoridadeTenantPlataformaController {

    private final AtribuicaoAutoridadeTenantService atribuicao;

    public AtribuicaoAutoridadeTenantPlataformaController(AtribuicaoAutoridadeTenantService atribuicao) {
        this.atribuicao = atribuicao;
    }

    @PostMapping("/plataforma/perfil/{perfilId}/autoridades-tenant/{autoridade}")
    @PreAuthorize("hasAuthority('" + AtribuicaoAutoridadeTenantService.AUTORIDADE + "')")
    public ResponseEntity<Resposta> atribuir(@PathVariable @Positive long perfilId,
            @PathVariable AutoridadeOperacional autoridade) {
        var resultado = atribuicao.atribuir(perfilId, autoridade);
        return ResponseEntity.status(resultado == Resultado.INELEGIVEL ? HttpStatus.CONFLICT : HttpStatus.OK)
                .cacheControl(CacheControl.noStore()).body(new Resposta(resultado));
    }

    public record Resposta(Resultado resultado) {
    }
}
