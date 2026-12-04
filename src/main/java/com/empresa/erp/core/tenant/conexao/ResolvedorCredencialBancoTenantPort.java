package com.empresa.erp.core.tenant.conexao;

import java.util.Optional;

/**
 * Define a recuperação interna das credenciais operacionais de um tenant.
 *
 * <p>O contrato não depende do fornecedor do gerenciador de segredos. A
 * referência recebida é opaca e deve vir exclusivamente dos metadados
 * centrais já validados. Falhas não autorizam credenciais padrão nem a
 * seleção de outro tenant ou banco.</p>
 */
public interface ResolvedorCredencialBancoTenantPort {

    /**
     * Recupera a credencial operacional correspondente à referência informada.
     *
     * @param referenciaSegredo - Referência opaca obtida dos metadados centrais.
     * @return Credencial atual ou {@code Optional} vazio se a referência for
     *         inválida, inexistente ou revogada.
     * @throws IllegalStateException Se o gerenciador estiver indisponível;
     *         a mensagem não deve conter referência, credencial ou detalhe
     *         do fornecedor, permitindo diagnóstico apenas com dados
     *         operacionais não sensíveis.
     */
    Optional<CredencialBancoTenant> resolver(String referenciaSegredo);
}