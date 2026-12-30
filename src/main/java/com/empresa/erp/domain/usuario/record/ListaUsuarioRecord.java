package com.empresa.erp.domain.usuario.record;

import com.empresa.erp.core.contrato.IdentificadorJson;

import com.empresa.erp.domain.acesso.usuarioOrganizacao.model.UsuarioOrganizacaoModel;
import com.empresa.erp.domain.base.model.StatusEnum;

public record ListaUsuarioRecord(
        @IdentificadorJson Long id,
        String email,
        StatusEnum status
) {

    public ListaUsuarioRecord(
            UsuarioOrganizacaoModel usuarioOrganizacao
    ) {
        this(
                usuarioOrganizacao
                        .getUsuario()
                        .getId(),
                usuarioOrganizacao
                        .getUsuario()
                        .getEmail(),
                usuarioOrganizacao.getStatus()
        );
    }
}