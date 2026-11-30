package com.empresa.erp.domain.acesso.abrangencia.model;

/**
 * Define a abrangência de uma atribuição de perfil
 * dentro de uma organização.
 *
 * A abrangência não concede acesso operacional por si só.
 * A autorização também depende das permissões do perfil,
 * dos vínculos ativos e do recurso solicitado.
 */
public enum AbrangenciaAcessoEnum {

    ORGANIZACAO,
    EMPRESA,
    ESTABELECIMENTO
}