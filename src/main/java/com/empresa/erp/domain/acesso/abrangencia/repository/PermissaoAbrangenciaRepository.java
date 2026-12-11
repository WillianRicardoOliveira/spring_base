package com.empresa.erp.domain.acesso.abrangencia.repository;

import java.util.List;

import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import com.empresa.erp.domain.acesso.abrangencia.model.PermissaoAbrangenciaModel;
import com.empresa.erp.domain.acesso.permissao.model.EscopoPermissaoEnum;
import com.empresa.erp.domain.acesso.permissao.model.PermissaoModel;
import com.empresa.erp.domain.base.model.StatusEnum;

/**
 * Consulta a compatibilidade de permissões e perfis
 * com os tipos de abrangência.
 *
 * Não concede acesso nem verifica vínculos do usuário.
 */
public interface PermissaoAbrangenciaRepository
        extends Repository<PermissaoAbrangenciaModel, Long> {

    @Query("""
            SELECT permissao
            FROM PermissaoAbrangenciaModel abrangencia
            JOIN abrangencia.permissao permissao
            WHERE permissao.sistema = true
              AND permissao.escopo = :escopo
              AND permissao.status = :status
              AND abrangencia.tipoAbrangencia = :tipoAbrangencia
            ORDER BY permissao.id
            """)
    List<PermissaoModel> listarPermissoesSistemaCompativeis(
            @Param("escopo") EscopoPermissaoEnum escopo,
            @Param("status") StatusEnum status,
            @Param("tipoAbrangencia") String tipoAbrangencia
    );

    @Query("""
            SELECT CASE
                    WHEN COUNT(permissaoAbrangencia) > 0
                    THEN true
                    ELSE false
                   END
            FROM PermissaoAbrangenciaModel permissaoAbrangencia
            JOIN permissaoAbrangencia.permissao permissao
            WHERE permissao.chave = :chavePermissao
              AND permissao.escopo = :escopo
              AND permissao.status = :status
              AND permissaoAbrangencia.tipoAbrangencia =
                    :tipoAbrangencia
            """)
    boolean permiteAtribuicao(
            @Param("chavePermissao")
            String chavePermissao,

            @Param("tipoAbrangencia")
            String tipoAbrangencia,

            @Param("escopo")
            EscopoPermissaoEnum escopo,

            @Param("status")
            StatusEnum status
    );

    /**
     * Lista permissões incompatíveis vinculadas ao perfil.
     *
     * O status considerado é o do vínculo perfil-permissão.
     * A situação da própria permissão não elimina a necessidade
     * de verificar sua compatibilidade.
     *
     * A existência e a situação do perfil devem ser
     * verificadas pelo serviço chamador.
     */
    @Query("""
            SELECT DISTINCT permissao.chave
            FROM PerfilPermissaoModel perfilPermissao
            JOIN perfilPermissao.permissao permissao
            WHERE perfilPermissao.perfil.id = :idPerfil
              AND perfilPermissao.perfil.organizacao.id =
                    :idOrganizacao
              AND perfilPermissao.status = :statusVinculo
              AND (
                    permissao.escopo <> :escopo
                    OR NOT EXISTS (
                        SELECT permissaoAbrangencia.id
                        FROM PermissaoAbrangenciaModel permissaoAbrangencia
                        WHERE permissaoAbrangencia.permissao = permissao
                          AND permissaoAbrangencia.tipoAbrangencia =
                                :tipoAbrangencia
                    )
              )
            ORDER BY permissao.chave
            """)
    List<String> listarPermissoesIncompativeisDoPerfil(
            @Param("idPerfil")
            Long idPerfil,

            @Param("idOrganizacao")
            Long idOrganizacao,

            @Param("tipoAbrangencia")
            String tipoAbrangencia,

            @Param("escopo")
            EscopoPermissaoEnum escopo,

            @Param("statusVinculo")
            StatusEnum statusVinculo
    );
}