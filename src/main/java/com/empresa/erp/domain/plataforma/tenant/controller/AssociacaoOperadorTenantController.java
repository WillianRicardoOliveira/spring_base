package com.empresa.erp.domain.plataforma.tenant.controller;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import com.empresa.erp.domain.plataforma.tenant.service.AssociacaoOperadorTenantService;
import com.empresa.erp.domain.plataforma.tenant.service.AssociacaoOperadorTenantService.Resultado;

import jakarta.validation.constraints.Positive;

@RestController
public class AssociacaoOperadorTenantController {

    private final AssociacaoOperadorTenantService associacoes;

    public AssociacaoOperadorTenantController(AssociacaoOperadorTenantService associacoes) {
        this.associacoes = associacoes;
    }

    @PostMapping("/plataforma/perfil/{perfilId}/operadores-tenant/{usuarioId}")
    @PreAuthorize("hasAuthority('PLATAFORMA_TENANT_ATRIBUIR_AUTORIDADE')")
    public ResponseEntity<Resposta> associar(@PathVariable @Positive long perfilId,
            @PathVariable @Positive long usuarioId) {
        var resultado = associacoes.associar(perfilId, usuarioId);
        return ResponseEntity.status(resultado == Resultado.INELEGIVEL ? HttpStatus.CONFLICT : HttpStatus.OK)
                .cacheControl(CacheControl.noStore()).body(new Resposta(resultado));
    }

    @org.springframework.web.bind.annotation.DeleteMapping("/plataforma/perfil/{perfilId}/operadores-tenant/{usuarioId}")
    @PreAuthorize("hasAuthority('PLATAFORMA_TENANT_ATRIBUIR_AUTORIDADE')")
    public ResponseEntity<RespostaRetirada> retirar(@PathVariable @Positive long perfilId,
            @PathVariable @Positive long usuarioId) {
        var resultado = associacoes.retirar(perfilId, usuarioId);
        boolean inelegivel = resultado == AssociacaoOperadorTenantService.ResultadoRetirada.INELEGIVEL;
        return ResponseEntity.status(inelegivel ? HttpStatus.CONFLICT : HttpStatus.OK)
                .cacheControl(CacheControl.noStore()).body(new RespostaRetirada(resultado));
    }

    public record RespostaRetirada(AssociacaoOperadorTenantService.ResultadoRetirada resultado) {
    }


    public record Resposta(Resultado resultado) {
    }
}
