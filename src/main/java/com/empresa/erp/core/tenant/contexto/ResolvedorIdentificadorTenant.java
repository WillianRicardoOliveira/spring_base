package com.empresa.erp.core.tenant.contexto;

import org.hibernate.context.spi.CurrentTenantIdentifierResolver;
import org.springframework.stereotype.Component;

import com.empresa.erp.core.exception.ValidacaoException;

/**
 * Fornece ao Hibernate o identificador do tenant resolvido para a requisição
 * atual.
 *
 * <p>O identificador seleciona o contexto de persistência empresarial e não
 * comprova autenticação nem autorização. A ausência do tenant no contexto
 * impede a resolução.</p>
 */
@Component
public class ResolvedorIdentificadorTenant
        implements CurrentTenantIdentifierResolver<Long> {

    private final ContextoTenant contextoTenant;

    /**
     * Cria o resolvedor que consulta o contexto da requisição.
     *
     * @param contextoTenant - Contexto que contém o tenant previamente resolvido.
     */
    public ResolvedorIdentificadorTenant(
            ContextoTenant contextoTenant
    ) {
        this.contextoTenant = contextoTenant;
    }

    /**
     * Obtém o identificador interno do tenant definido no contexto atual.
     *
     * @return Identificador positivo do tenant.
     * @throws ValidacaoException Se nenhum tenant tiver sido definido.
     */
    @Override
    public Long resolveCurrentTenantIdentifier() {
        return contextoTenant.getIdTenant();
    }

    /**
     * Solicita ao Hibernate a validação do identificador em sessões correntes.
     *
     * <p>Essa verificação é aplicável ao mecanismo de sessões correntes do
     * Hibernate e não substitui os controles de autorização nem garante, por si
     * só, a validação de todas as transações JPA/Spring.</p>
     *
     * @return {@code true}, para solicitar a validação em sessões correntes.
     */
    @Override
    public boolean validateExistingCurrentSessions() {
        return true;
    }
}