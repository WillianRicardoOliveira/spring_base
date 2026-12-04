package com.empresa.erp.core.tenant.estado;

/**
 * Representa a situação do tenant ao longo do seu ciclo de vida.
 *
 * <p>Este estado não substitui o controle de acesso empresarial nem o
 * workflow detalhado de provisionamento.</p>
 */
public enum EstadoCicloVidaTenant {

    /**
     * Indica que o tenant está na etapa geral de provisionamento.
     */
    EM_PROVISIONAMENTO,

    /**
     * Indica que o ciclo de vida do tenant está ativo.
     */
    ATIVO,

    /**
     * Indica que o tenant está suspenso.
     */
    SUSPENSO,

    /**
     * Indica que o tenant está passando por reativação.
     */
    EM_REATIVACAO,

    /**
     * Indica que o tenant está em processo de encerramento.
     */
    EM_ENCERRAMENTO,

    /**
     * Indica que o ciclo de vida do tenant foi encerrado.
     */
    ENCERRADO
}
