package com.empresa.erp.core.tenant.config;

import java.util.List;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Configuração externa obrigatória para identificar os hosts da plataforma e
 * o domínio-base dos tenants.
 *
 * <p>Os valores são fornecidos pelo ambiente confiável. A validação canônica
 * dos nomes dos hosts e a rejeição de duplicidades permanecem no
 * {@code ResolucaoTenantFilter}.</p>
 *
 * @param baseDomain Domínio-base canônico, sem esquema nem porta.
 * @param platformHosts Lista explícita dos hosts reservados à plataforma.
 */
@ConfigurationProperties(prefix = "app.tenant")
public record ResolucaoTenantProperties(
        String baseDomain,
        List<String> platformHosts
) {

    /**
     * Rejeita configuração ausente e copia defensivamente os hosts recebidos.
     *
     * @throws IllegalStateException Se algum valor obrigatório estiver ausente.
     */
    public ResolucaoTenantProperties {
        if (baseDomain == null
                || baseDomain.isBlank()
                || platformHosts == null
                || platformHosts.isEmpty()
                || platformHosts.stream().anyMatch(
                        host -> host == null || host.isBlank()
                )) {
            throw new IllegalStateException(
                    "A configuracao de hosts do tenant e obrigatoria."
            );
        }

        platformHosts = List.copyOf(platformHosts);
    }

    /**
     * Redige os valores de infraestrutura em representações textuais.
     *
     * @return Representação sem os nomes de host configurados.
     */
    @Override
    public String toString() {
        return "ResolucaoTenantProperties[configuracao=REDACTED]";
    }
}