package com.empresa.erp.domain.cadastro.marca.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.empresa.erp.domain.base.model.StatusEnum;
import com.empresa.erp.domain.cadastro.marca.model.MarcaModel;

import jakarta.persistence.LockModeType;

/**
 * Acesso à persistência de Marcas com consultas restritas por organização.
 *
 * <p>As regras de negócio são responsabilidade do serviço.</p>
 */
public interface MarcaRepository extends JpaRepository<MarcaModel, Long> {

    /**
     * Lista as Marcas da organização e situação informadas.
     *
     * @param idOrganizacao - Identificador da organização.
     * @param status - Situação utilizada para filtrar as Marcas.
     * @param paginacao - Parâmetros de paginação e ordenação.
     * @return Página de Marcas correspondentes.
     */
    Page<MarcaModel> findAllByOrganizacaoIdAndStatus(Long idOrganizacao, StatusEnum status, Pageable paginacao);

    /**
     * Pesquisa Marcas pelo nome, respeitando organização e situação.
     *
     * @param idOrganizacao - Identificador da organização.
     * @param status - Situação utilizada para filtrar as Marcas.
     * @param nome - Padrão LIKE preparado pelo serviço, utilizando {@code !} para escapar caracteres literais.
     * @param paginacao - Parâmetros de paginação e ordenação.
     * @return Página de Marcas correspondentes.
     */
    @Query("""
            SELECT
    			marca
    		FROM
    		 	MarcaModel AS marca
            WHERE
    			marca.organizacao.id = :idOrganizacao
    		AND
    		 	marca.status = :status
            AND
    			LOWER(marca.nome) LIKE LOWER(:nome) ESCAPE '!'
            """)
    Page<MarcaModel> pesquisar(@Param("idOrganizacao") Long idOrganizacao, @Param("status") StatusEnum status, @Param("nome") String nome, Pageable paginacao);

    /**
     * Consulta uma Marca pelo identificador e pela organização.
     *
     * @param id - Identificador da Marca.
     * @param idOrganizacao - Identificador da organização.
     * @return Marca correspondente ou Optional vazio quando não encontrada.
     */
    Optional<MarcaModel> findByIdAndOrganizacaoId(Long id, Long idOrganizacao);

    /**
     * Consulta uma Marca com bloqueio de escrita até o término da transação.
     *
     * @param id - Identificador da Marca.
     * @param idOrganizacao - Identificador da organização.
     * @return Marca correspondente ou Optional vazio quando não encontrada.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT
            	marca
            FROM
    		 	MarcaModel AS marca
            WHERE
    			marca.id = :id
    		AND
    			marca.organizacao.id = :idOrganizacao
            """)
    Optional<MarcaModel> buscarParaAtualizacao(@Param("id") Long id, @Param("idOrganizacao") Long idOrganizacao);

    /**
     * Consulta as Marcas da organização e situação informadas para compor as opções.
     *
     * @param idOrganizacao - Identificador da organização.
     * @param status - Situação exigida pelo serviço.
     * @return Lista de Marcas correspondentes ou lista vazia quando não encontradas.
     */
    List<MarcaModel> findAllByOrganizacaoIdAndStatus(Long idOrganizacao, StatusEnum status);

    /**
     * Conta Marcas ATIVAS ou INATIVAS com nome equivalente na organização, utilizando a mesma comparação do índice de unicidade.
     *
     * @param idOrganizacao - Identificador da organização.
     * @param nome - Nome normalizado e validado pelo Record.
     * @param ignorado - Identificador da Marca desconsiderada na renomeação, ou nulo na criação.
     * @return Quantidade de outras Marcas com nome equivalente.
     */
    @Query(value = """
            SELECT
                COUNT(*)
            FROM
                marca AS m
            WHERE
                m.id_organizacao = :idOrganizacao
            AND (
                CAST(
                    CASE
                        WHEN m.status IN (0, 1) THEN TRIM(m.nome)
                        ELSE NULL
                    END
                    AS CHAR(100) CHARACTER SET utf8mb4
                ) COLLATE utf8mb4_0900_ai_ci
            ) = (
                CAST(TRIM(:nome) AS CHAR(100) CHARACTER SET utf8mb4)
                COLLATE utf8mb4_0900_ai_ci
            )
            AND (:ignorado IS NULL OR m.id <> :ignorado)
            """, nativeQuery = true)
    long contarNomesReservados(@Param("idOrganizacao") Long idOrganizacao, @Param("nome") String nome, @Param("ignorado") Long ignorado);
    
}
