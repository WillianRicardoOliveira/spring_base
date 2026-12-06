package com.empresa.erp.core.tenant.contexto;

import org.springframework.stereotype.Component;
import org.springframework.web.context.annotation.RequestScope;

import com.empresa.erp.core.exception.ValidacaoException;

/**
 * Registra a origem validada da requisição para seleção da persistência.
 * A origem não representa autenticação nem autorização.
 */
@Component
@RequestScope
public class ContextoOrigemPersistencia {

    public enum Origem {
        PLATAFORMA,
        TENANT
    }

    private final ContextoTenant contextoTenant;
    private Origem origem;

    public ContextoOrigemPersistencia(ContextoTenant contextoTenant) {
        this.contextoTenant = contextoTenant;
    }

    public void definirPlataforma() {
        definir(Origem.PLATAFORMA);
    }

    public void definirTenant() {
        definir(Origem.TENANT);
    }

    public synchronized Origem getOrigem() {
        if (origem == null) {
            throw new ValidacaoException("Origem da persistencia nao definida.");
        }

        validarContextoTenant(origem);
        return origem;
    }

    private synchronized void definir(Origem origemValidada) {
        if (origem != null) {
            throw new IllegalStateException("Origem da persistencia ja definida.");
        }

        validarContextoTenant(origemValidada);
        origem = origemValidada;
    }

    private void validarContextoTenant(Origem origemValidada) {
        Long tenantId;
        try {
            tenantId = contextoTenant.getIdTenant();
        } catch (ValidacaoException excecao) {
            tenantId = null;
        }

        boolean consistente = switch (origemValidada) {
            case PLATAFORMA -> tenantId == null;
            case TENANT -> tenantId != null && tenantId > 0;
        };
        if (!consistente) {
            throw new ValidacaoException("Contexto de persistencia inconsistente.");
        }
    }
}
