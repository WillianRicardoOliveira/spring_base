package com.empresa.erp.domain.plataforma.tenant.controller;

import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.empresa.erp.domain.plataforma.tenant.service.CadastroServidorBancoPlataformaService;
import com.empresa.erp.domain.plataforma.tenant.service.CadastroServidorBancoPlataformaService.Resultado;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/plataforma/servidor-banco")
@RequiredArgsConstructor
public class CadastroServidorBancoPlataformaController {

    private final CadastroServidorBancoPlataformaService cadastro;

    @PostMapping
    @PreAuthorize("hasAuthority('" + CadastroServidorBancoPlataformaService.AUTORIDADE + "')")
    public ResponseEntity<Resultado> cadastrar(@RequestBody @Valid DadosCadastro dados) {
        var resultado = cadastro.cadastrar(dados.hostname(), dados.porta(), dados.chaveIdempotencia());
        var status = switch (resultado.estado()) {
            case CRIADO -> HttpStatus.CREATED;
            case REPETIDO -> HttpStatus.OK;
            case CONFLITO -> HttpStatus.CONFLICT;
        };
        return ResponseEntity.status(status).body(resultado);
    }

    public record DadosCadastro(
            @NotBlank @Size(max = 253) String hostname,
            @NotNull @Positive @Max(65535) Integer porta,
            @NotNull UUID chaveIdempotencia
    ) {}
}
