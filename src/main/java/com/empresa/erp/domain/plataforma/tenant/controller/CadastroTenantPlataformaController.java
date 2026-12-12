package com.empresa.erp.domain.plataforma.tenant.controller;

import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.empresa.erp.domain.plataforma.tenant.service.CadastroTenantPlataformaService;
import com.empresa.erp.domain.plataforma.tenant.service.CadastroTenantPlataformaService.Resultado;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/plataforma/tenant")
@RequiredArgsConstructor
public class CadastroTenantPlataformaController {

    private final CadastroTenantPlataformaService cadastro;

    @PostMapping
    @PreAuthorize("hasAuthority('" + CadastroTenantPlataformaService.AUTORIDADE + "')")
    public ResponseEntity<Resultado> cadastrar(@RequestBody @Valid DadosCadastro dados) {
        var resultado = cadastro.cadastrar(dados.subdominio(), dados.chaveIdempotencia());
        var status = switch (resultado.estado()) {
            case CRIADO -> HttpStatus.CREATED;
            case REPETIDO -> HttpStatus.OK;
            case CONFLITO -> HttpStatus.CONFLICT;
        };
        return ResponseEntity.status(status).body(resultado);
    }

    public record DadosCadastro(
            @NotBlank @Size(max = 63) String subdominio,
            @NotNull UUID chaveIdempotencia
    ) {}
}
