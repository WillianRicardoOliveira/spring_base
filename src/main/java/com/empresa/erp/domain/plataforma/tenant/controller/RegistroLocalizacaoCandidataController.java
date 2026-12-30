package com.empresa.erp.domain.plataforma.tenant.controller;

import com.empresa.erp.core.contrato.IdentificadorJson;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import com.empresa.erp.domain.plataforma.tenant.service.RegistroLocalizacaoCandidataService;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

@RestController
public class RegistroLocalizacaoCandidataController {

    private final RegistroLocalizacaoCandidataService registro;

    public RegistroLocalizacaoCandidataController(RegistroLocalizacaoCandidataService registro) {
        this.registro = registro;
    }

    @PostMapping("/plataforma/tenant/{tenantId}/localizacoes-candidatas")
    @PreAuthorize("hasAuthority('PLATAFORMA_TENANT_PROVISIONAR')")
    public ResponseEntity<RegistroLocalizacaoCandidataService.Resultado> registrar(
            @PathVariable @Positive long tenantId, @Valid @RequestBody Dados dados) {
        RegistroLocalizacaoCandidataService.Resultado resultado;
        try {
            resultado = registro.registrar(tenantId, dados.servidorId(), dados.banco(),
                    dados.referenciaCredencial(), dados.versaoSchema());
        } catch (RuntimeException falha) {
            if (!duplicidadeDoDestino(falha)) {
                throw falha;
            }
            // A primeira transação já foi revertida pelo proxy do serviço.
            resultado = registro.reler(tenantId, dados.servidorId(), dados.banco(),
                    dados.referenciaCredencial(), dados.versaoSchema());
        }
        var status = resultado.localizacaoId() == null ? HttpStatus.CONFLICT
                : resultado.criada() ? HttpStatus.CREATED : HttpStatus.OK;
        return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).body(resultado);
    }

    static boolean duplicidadeDoDestino(Throwable falha) {
        for (Throwable causa = falha; causa != null; causa = causa.getCause()) {
            if (causa instanceof org.hibernate.exception.ConstraintViolationException violacao
                    && violacao.getErrorCode() == 1062 && chaveDestino(violacao.getConstraintName())) {
                return true;
            }
            if (causa instanceof java.sql.SQLException sql && sql.getErrorCode() == 1062
                    && sql.getMessage() != null) {
                int inicio = sql.getMessage().lastIndexOf(" for key '");
                if (inicio >= 0 && sql.getMessage().endsWith("'")
                        && chaveDestino(sql.getMessage().substring(inicio + 10, sql.getMessage().length() - 1))) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean chaveDestino(String chave) {
        return "uk_localizacao_servidor_banco".equals(chave)
                || "localizacao_banco_tenant.uk_localizacao_servidor_banco".equals(chave);
    }

    public record Dados(@NotNull @Positive @IdentificadorJson Long servidorId, @NotBlank @Size(max = 64) String banco,
            @NotBlank @Size(max = 255) String referenciaCredencial, @NotBlank @Size(max = 50) String versaoSchema) {
        @Override
        public String toString() {
            return "Dados[conteudo=REDACTED]";
        }
    }
}
