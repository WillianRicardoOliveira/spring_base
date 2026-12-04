package com.empresa.erp.core.tenant.estado;

/**
 * Representa o estado administrativo de uma localização de banco de dados
 * vinculada a um tenant.
 *
 * <p>O estado PRONTA, isoladamente, não autoriza o acesso empresarial.</p>
 */
public enum EstadoLocalizacaoTenant {

    /**
     * Indica que a localização está em preparação e ainda não deve ser
     * utilizada para acesso empresarial.
     */
    PREPARANDO,

    /**
     * Indica que a localização concluiu a preparação, sem autorizar acesso
     * empresarial por si só.
     */
    PRONTA,

    /**
     * Indica que a localização está desativada e deve ser preservada para
     * rastreabilidade e recuperação, conforme as regras aplicáveis.
     */
    DESATIVADA
}
