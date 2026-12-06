package com.empresa.erp.core.security.record;

import org.springframework.util.StringUtils;

import com.empresa.erp.core.tenant.contexto.ContextoOrigemPersistencia.Origem;

/**
 * Identidade e escopo obtidos de um access token validado.
 */
public record AccessTokenValidadoSecurity(
        String subject,
        String jti,
        Long usuarioId,
        Origem origem,
        Long tenantId
) {
    public AccessTokenValidadoSecurity {
        if (!StringUtils.hasText(subject) || !StringUtils.hasText(jti)
                || usuarioId == null || usuarioId <= 0L || origem == null
                || (origem == Origem.PLATAFORMA && tenantId != null)
                || (origem == Origem.TENANT && (tenantId == null || tenantId <= 0L))) {
            throw new IllegalArgumentException("Identificacao do access token invalida.");
        }
    }

    @Override
    public String toString() {
        return "AccessTokenValidadoSecurity[identificacao=REDACTED]";
    }
}
