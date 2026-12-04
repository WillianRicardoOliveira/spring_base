package com.empresa.erp.core.tenant.contexto;

import org.springframework.stereotype.Component;
import org.springframework.web.context.annotation.RequestScope;

import com.empresa.erp.core.exception.ValidacaoException;

/**
 * Mantém o tenant resolvido para a requisição HTTP atual.
 *
 * <p>O componente confiável de resolução define o tenant antes do uso. Este contexto não substitui a autorização.
 */
@Component
@RequestScope
public class ContextoTenant {

    private Long idTenant;

    /**
     * Define o tenant da requisição atual uma única vez.
     *
     * @param idTenant - Identificador positivo do tenant.
     * @throws ValidacaoException Se o identificador for nulo ou menor ou igual a zero.
     * @throws IllegalStateException Se outro tenant já estiver definido.
     */
    public void definir(Long idTenant) {
        validarId(idTenant);

        if (this.idTenant != null
                && !this.idTenant.equals(idTenant)) {
            throw new IllegalStateException(
                    "Tenant da requisicao ja definido."
            );
        }

        this.idTenant = idTenant;
    }

    /**
     * Consulta o identificador do tenant definido para a requisição atual.
     *
     * @return Identificador do tenant.
     * @throws ValidacaoException Se nenhum tenant tiver sido definido.
     */
    public Long getIdTenant() {
        if (idTenant == null) {
            throw new ValidacaoException(
                    "Tenant nao informado."
            );
        }

        return idTenant;
    }

    /**
     * Valida o identificador informado para o tenant.
     *
     * @param idTenant - Identificador do tenant.
     * @throws ValidacaoException Se o identificador for nulo ou menor ou igual a zero.
     */
    private void validarId(Long idTenant) {
        if (idTenant == null || idTenant <= 0L) {
            throw new ValidacaoException(
                    "Tenant invalido."
            );
        }
    }
}
