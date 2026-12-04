package com.empresa.erp.core.tenant.estado;

/**
 * Representa o estado administrativo de um servidor de banco cadastrado
 * pela plataforma.
 *
 * <p>Este estado não substitui as verificações de disponibilidade,
 * saúde técnica ou segurança do endpoint.</p>
 */
public enum EstadoServidorBanco {

    /**
     * Indica que o servidor está habilitado para uso pela plataforma,
     * sujeito às verificações técnicas aplicáveis.
     */
    ATIVO,

    /**
     * Indica que o servidor não deve receber novas utilizações enquanto
     * as operações existentes são concluídas.
     */
    DRENANDO,

    /**
     * Indica que o servidor está desabilitado para uso pela plataforma.
     */
    INATIVO
}
