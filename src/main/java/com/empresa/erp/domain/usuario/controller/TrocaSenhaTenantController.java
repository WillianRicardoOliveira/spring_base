package com.empresa.erp.domain.usuario.controller;

import java.util.UUID;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import com.empresa.erp.core.validation.SenhaForte;
import com.empresa.erp.domain.usuario.service.TrocaSenhaTenantService;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

@RestController
@ConditionalOnProperty(prefix = "app.tenant.diario", name = "troca-senha-habilitada", havingValue = "true")
public class TrocaSenhaTenantController {
    private final TrocaSenhaTenantService troca;

    public TrocaSenhaTenantController(TrocaSenhaTenantService troca) {
        this.troca = troca;
    }

    @PostMapping(path = "/usuario/senha", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Void> trocar(@RequestBody @Valid Solicitacao dados) {
        troca.trocar(dados.operacao(), dados.senhaAtual(), dados.senhaNova());
        return ResponseEntity.noContent().build();
    }

    public record Solicitacao(@NotNull UUID operacao, @NotBlank @Size(max = 72) String senhaAtual,
            @NotBlank @Size(max = 72) @SenhaForte String senhaNova) {
        @Override public String toString() { return "Solicitacao de troca de senha"; }
    }
}
