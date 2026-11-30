package com.empresa.erp.domain.acesso.abrangencia.repository;

import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import com.empresa.erp.domain.acesso.permissao.model.EscopoPermissaoEnum;
import com.empresa.erp.domain.acesso.usuarioPerfil.model.UsuarioPerfilModel;
import com.empresa.erp.domain.base.model.StatusEnum;

/**
 * Consulta concessões de permissões em uma abrangência exata.
 *
 * Não valida acesso operacional nem resolve herança.
 */
public interface ConcessaoAbrangenciaRepository
        extends Repository<UsuarioPerfilModel, Long> {

    @Query("""
            SELECT CASE
                    WHEN COUNT(usuarioPerfil) > 0
                    THEN true
                    ELSE false
                   END
            FROM UsuarioPerfilModel usuarioPerfil
            JOIN PerfilPermissaoModel perfilPermissao
                ON perfilPermissao.perfil = usuarioPerfil.perfil
            JOIN perfilPermissao.permissao permissao
            WHERE usuarioPerfil.usuarioOrganizacao.usuario.id =
                    :idUsuario
              AND usuarioPerfil.usuarioOrganizacao.organizacao.id =
                    :idOrganizacao
              AND usuarioPerfil.perfil.organizacao.id =
                    :idOrganizacao
              AND usuarioPerfil.tipoAbrangencia = :tipoAbrangencia
              AND usuarioPerfil.idAlvoAbrangencia = :idAlvo
              AND permissao.chave = :chavePermissao
              AND permissao.escopo = :escopo
              AND usuarioPerfil.usuarioOrganizacao.organizacao.status =
                    :status
              AND usuarioPerfil.usuarioOrganizacao.status =
                    :status
              AND usuarioPerfil.usuarioOrganizacao.usuario.status =
                    :status
              AND usuarioPerfil.status = :status
              AND usuarioPerfil.perfil.status = :status
              AND perfilPermissao.status = :status
              AND permissao.status = :status
            """)
    boolean existeConcessao(
            @Param("idUsuario")
            Long idUsuario,

            @Param("idOrganizacao")
            Long idOrganizacao,

            @Param("tipoAbrangencia")
            String tipoAbrangencia,

            @Param("idAlvo")
            Long idAlvo,

            @Param("chavePermissao")
            String chavePermissao,

            @Param("escopo")
            EscopoPermissaoEnum escopo,

            @Param("status")
            StatusEnum status
    );
}