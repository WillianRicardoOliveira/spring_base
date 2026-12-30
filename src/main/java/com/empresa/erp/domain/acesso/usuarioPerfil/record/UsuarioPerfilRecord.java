package com.empresa.erp.domain.acesso.usuarioPerfil.record;

import com.empresa.erp.core.contrato.IdentificadorJson;

import com.empresa.erp.domain.acesso.abrangencia.record.AbrangenciaAtribuicaoRecord;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

public record UsuarioPerfilRecord(

        @NotNull(
                message = "{usuario.perfil.usuario.obrigatorio}"
        )
        @Positive(
                message = "Usuario deve possuir identificador positivo."
        )
        @IdentificadorJson Long idUsuario,

        @NotNull(
                message = "{usuario.perfil.perfil.obrigatorio}"
        )
        @Positive(
                message = "Perfil deve possuir identificador positivo."
        )
        @IdentificadorJson Long idPerfil,

        @Valid
        AbrangenciaAtribuicaoRecord abrangencia

) {

    /**
     * Preserva as chamadas Java com dois argumentos.
     */
    public UsuarioPerfilRecord(
            Long idUsuario,
            Long idPerfil
    ) {
        this(idUsuario, idPerfil, null);
    }
}