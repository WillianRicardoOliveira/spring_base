package com.empresa.erp.domain.acesso.usuarioPerfil.record;

import com.empresa.erp.domain.acesso.usuarioPerfil.model.UsuarioPerfilModel;
import com.empresa.erp.domain.base.model.StatusEnum;
import com.empresa.erp.domain.base.record.AuditoriaRecord;

public record DetalheUsuarioPerfilRecord(
        Long id,
        Long idUsuario,
        String usuario,
        Long idPerfil,
        String perfil,
        StatusEnum status,
        AuditoriaRecord auditoria,
        String tipoAbrangencia,
        Long idAlvoAbrangencia
) {

    /**
     * Preserva chamadas existentes sem auditoria.
     */
    public DetalheUsuarioPerfilRecord(
            Long id,
            Long idUsuario,
            String usuario,
            Long idPerfil,
            String perfil,
            StatusEnum status
    ) {
        this(
                id,
                idUsuario,
                usuario,
                idPerfil,
                perfil,
                status,
                null,
                null,
                null
        );
    }

    /**
     * Preserva chamadas existentes com auditoria.
     * Não presume a abrangência quando ela não foi informada.
     */
    public DetalheUsuarioPerfilRecord(
            Long id,
            Long idUsuario,
            String usuario,
            Long idPerfil,
            String perfil,
            StatusEnum status,
            AuditoriaRecord auditoria
    ) {
        this(
                id,
                idUsuario,
                usuario,
                idPerfil,
                perfil,
                status,
                auditoria,
                null,
                null
        );
    }

    public DetalheUsuarioPerfilRecord(
            UsuarioPerfilModel dados
    ) {
        this(
                dados.getId(),
                dados.getUsuarioOrganizacao()
                        .getUsuario()
                        .getId(),
                dados.getUsuarioOrganizacao()
                        .getUsuario()
                        .getEmail(),
                dados.getPerfil().getId(),
                dados.getPerfil().getNome(),
                dados.getStatus(),
                new AuditoriaRecord(dados),
                dados.getTipoAbrangencia(),
                dados.getIdAlvoAbrangencia()
        );
    }
}