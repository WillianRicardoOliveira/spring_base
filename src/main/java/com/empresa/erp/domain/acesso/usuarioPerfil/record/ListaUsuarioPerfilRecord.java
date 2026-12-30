package com.empresa.erp.domain.acesso.usuarioPerfil.record;

import com.empresa.erp.core.contrato.IdentificadorJson;

import com.empresa.erp.domain.acesso.usuarioPerfil.model.UsuarioPerfilModel;
import com.empresa.erp.domain.base.model.StatusEnum;

public record ListaUsuarioPerfilRecord(
        @IdentificadorJson Long id,
        @IdentificadorJson Long idPerfil,
        String perfil,
        StatusEnum status,
        String tipoAbrangencia,
        @IdentificadorJson Long idAlvoAbrangencia
) {

    /**
     * Preserva chamadas existentes com quatro argumentos.
     * Não presume a abrangência quando ela não foi informada.
     */
    public ListaUsuarioPerfilRecord(
            Long id,
            Long idPerfil,
            String perfil,
            StatusEnum status
    ) {
        this(
                id,
                idPerfil,
                perfil,
                status,
                null,
                null
        );
    }

    public ListaUsuarioPerfilRecord(
            UsuarioPerfilModel dados
    ) {
        this(
                dados.getId(),
                dados.getPerfil().getId(),
                dados.getPerfil().getNome(),
                dados.getStatus(),
                dados.getTipoAbrangencia(),
                dados.getIdAlvoAbrangencia()
        );
    }
}