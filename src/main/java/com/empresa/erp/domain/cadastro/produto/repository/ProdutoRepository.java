package com.empresa.erp.domain.cadastro.produto.repository;

import java.util.Optional;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.empresa.erp.domain.base.model.StatusEnum;
import com.empresa.erp.domain.cadastro.produto.model.ProdutoModel;

import jakarta.persistence.LockModeType;

/**
 * Acesso à persistência de produtos, com consultas restritas por organização
 * e situação para os fluxos do cadastro.
 */
public interface ProdutoRepository extends JpaRepository<ProdutoModel, Long> {

    /**
     * Lista os produtos da organização e situação informadas.
     *
     * @param idOrganizacao identificador da organização
     * @param status situação exigida
     * @param paginacao parâmetros de paginação e ordenação
     * @return página de produtos correspondentes
     */
    Page<ProdutoModel> findAllByOrganizacaoIdAndStatus(Long idOrganizacao, StatusEnum status, Pageable paginacao);

    /**
     * Pesquisa por código exato ou padrão de nome, mantendo os filtros organizacionais.
     *
     * @param idOrganizacao identificador da organização
     * @param status situação exigida
     * @param codigo código exato ou nulo quando o termo não representar um código válido
     * @param nome padrão LIKE preparado pelo serviço, com escape de literais por {@code !}
     * @param paginacao parâmetros de paginação e ordenação
     * @return página de produtos correspondentes
     */
    @Query("""
            SELECT produto FROM ProdutoModel produto
            WHERE produto.organizacao.id = :idOrganizacao AND produto.status = :status
              AND (produto.codigo = :codigo OR LOWER(produto.nome) LIKE LOWER(:nome) ESCAPE '!')
            """)
    Page<ProdutoModel> pesquisar(@Param("idOrganizacao") Long idOrganizacao,
            @Param("status") StatusEnum status, @Param("codigo") Long codigo,
            @Param("nome") String nome, Pageable paginacao);

    /**
     * Pesquisa produtos ativos com estoque habilitado na organização.
     */
    @Query("""
            SELECT produto FROM ProdutoModel produto
            WHERE produto.organizacao.id = :idOrganizacao
              AND produto.status = com.empresa.erp.domain.base.model.StatusEnum.ATIVO
              AND produto.estocavel = true
              AND (produto.codigo = :codigo OR LOWER(produto.nome) LIKE LOWER(:nome) ESCAPE '!')
            """)
    Page<ProdutoModel> pesquisarEstocaveis(@Param("idOrganizacao") Long idOrganizacao,
            @Param("codigo") Long codigo, @Param("nome") String nome, Pageable paginacao);

    /**
     * Consulta um produto pelo identificador, organização e situação.
     *
     * @param id identificador do produto
     * @param idOrganizacao identificador da organização
     * @param status situação exigida
     * @return produto correspondente ou {@link Optional#empty()} quando não encontrado
     */
    Optional<ProdutoModel> findByIdAndOrganizacaoIdAndStatus(Long id, Long idOrganizacao, StatusEnum status);

    /**
     * Consulta o produto com bloqueio pessimista de escrita na transação do consumidor.
     *
     * @param id identificador do produto
     * @param idOrganizacao identificador da organização
     * @param status situação exigida
     * @return produto correspondente ou {@link Optional#empty()} quando não encontrado
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT produto FROM ProdutoModel produto
            WHERE produto.id = :id AND produto.organizacao.id = :idOrganizacao
              AND produto.status = :status
            """)
    Optional<ProdutoModel> buscarParaAtualizacao(@Param("id") Long id,
            @Param("idOrganizacao") Long idOrganizacao, @Param("status") StatusEnum status);
}
