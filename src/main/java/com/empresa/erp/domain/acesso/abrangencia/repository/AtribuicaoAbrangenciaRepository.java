package com.empresa.erp.domain.acesso.abrangencia.repository;

import java.util.List;

import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import com.empresa.erp.domain.acesso.usuarioPerfil.model.UsuarioPerfilModel;
import com.empresa.erp.domain.base.model.StatusEnum;

/**
 * Consulta as abrangências utilizadas nas atribuições
 * de perfis.
 *
 * Reutiliza usuario_perfil e não expõe operações de gravação.
 */
public interface AtribuicaoAbrangenciaRepository
        extends Repository<UsuarioPerfilModel, Long> {

    /**
     * Retorna os tipos utilizados por atribuições não removidas.
     *
     * Inclui atribuições inativas e vínculos de usuários
     * atualmente inativos, preservando a compatibilidade
     * em caso de reativação.
     *
     * A existência e a autorização para administrar o perfil
     * devem ser verificadas pelo serviço chamador.
     */
    @Query("""
            SELECT DISTINCT usuarioPerfil.tipoAbrangencia
            FROM UsuarioPerfilModel usuarioPerfil
            WHERE usuarioPerfil.perfil.id = :idPerfil
              AND usuarioPerfil.perfil.organizacao.id =
                    :idOrganizacao
              AND usuarioPerfil.usuarioOrganizacao.organizacao.id =
                    :idOrganizacao
              AND usuarioPerfil.status <> :statusRemovido
            ORDER BY usuarioPerfil.tipoAbrangencia
            """)
    List<String> listarTiposDasAtribuicoesNaoRemovidas(
            @Param("idPerfil")
            Long idPerfil,

            @Param("idOrganizacao")
            Long idOrganizacao,

            @Param("statusRemovido")
            StatusEnum statusRemovido
    );

    /**
     * Verifica a existência de uma atribuição na mesma
     * abrangência e com o status informado.
     *
     * Para verificar duplicidade de atribuições ativas,
     * o chamador deve informar StatusEnum.ATIVO.
     *
     * Não filtra a situação do usuário ou do perfil:
     * uma atribuição ativa continua ocupando a combinação
     * protegida pela restrição de unicidade do banco.
     *
     * Não substitui a autorização nem a validação do alvo.
     */
    @Query("""
            SELECT CASE
                    WHEN COUNT(usuarioPerfil) > 0
                    THEN true
                    ELSE false
                   END
            FROM UsuarioPerfilModel usuarioPerfil
            WHERE usuarioPerfil.usuarioOrganizacao.id =
                    :idUsuarioOrganizacao
              AND usuarioPerfil.usuarioOrganizacao.organizacao.id =
                    :idOrganizacao
              AND usuarioPerfil.perfil.id = :idPerfil
              AND usuarioPerfil.perfil.organizacao.id =
                    :idOrganizacao
              AND usuarioPerfil.tipoAbrangencia =
                    :tipoAbrangencia
              AND usuarioPerfil.idAlvoAbrangencia =
                    :idAlvo
              AND usuarioPerfil.status = :status
            """)
    boolean existeAtribuicaoNaAbrangencia(
            @Param("idUsuarioOrganizacao")
            Long idUsuarioOrganizacao,

            @Param("idPerfil")
            Long idPerfil,

            @Param("idOrganizacao")
            Long idOrganizacao,

            @Param("tipoAbrangencia")
            String tipoAbrangencia,

            @Param("idAlvo")
            Long idAlvo,

            @Param("status")
            StatusEnum status
    );
}