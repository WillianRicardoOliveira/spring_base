package com.empresa.erp.core.security.config;

import java.util.Map;

import org.springframework.boot.context.properties.ConfigurationProperties;

import com.empresa.erp.core.security.service.ValidadorCredencialExterna.PoliticaEntra;

/**
 * Políticas externas do SSO para origens independentes.
 * Ausência de política indica que a origem não oferece autenticação externa.
 */
@ConfigurationProperties(prefix = "app.security.identidade-externa", ignoreUnknownFields = false)
public record PoliticaIdentidadeExternaProperties(
        PoliticaEntra plataforma,
        Map<Long, PoliticaEntra> tenants
) {

    public PoliticaIdentidadeExternaProperties {
        if (tenants != null && tenants.entrySet().stream().anyMatch(
                entrada -> entrada.getKey() == null || entrada.getKey() <= 0L || entrada.getValue() == null
        )) {
            throw new IllegalArgumentException("Politica de identidade externa empresarial invalida.");
        }

        tenants = tenants == null ? Map.of() : Map.copyOf(tenants);
    }

    @Override
    public String toString() {
        return "PoliticaIdentidadeExternaProperties[configuracao=REDACTED]";
    }
}
