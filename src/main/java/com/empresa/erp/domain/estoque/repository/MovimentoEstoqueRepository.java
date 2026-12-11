package com.empresa.erp.domain.estoque.repository;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.empresa.erp.domain.estoque.model.MovimentoEstoqueModel;
import com.empresa.erp.domain.estoque.model.MovimentoEstoqueModel.Tipo;

public interface MovimentoEstoqueRepository extends Repository<MovimentoEstoqueModel, Long> {

    @Transactional(transactionManager = "tenantTransactionManager", propagation = Propagation.MANDATORY)
    <S extends MovimentoEstoqueModel> S saveAndFlush(S movimento);

    @Transactional(transactionManager = "tenantTransactionManager", readOnly = true)
    Optional<MovimentoEstoqueModel> findByIdOrganizacaoAndChaveIdempotencia(Long idOrganizacao,
            UUID chaveIdempotencia);

    @Transactional(transactionManager = "tenantTransactionManager", readOnly = true)
    boolean existsByIdOrganizacaoAndIdProduto(Long idOrganizacao, Long idProduto);

    @Transactional(transactionManager = "tenantTransactionManager", readOnly = true)
    Optional<MovimentoEstoqueModel> findByIdAndIdOrganizacaoAndTipo(Long id, Long idOrganizacao, Tipo tipo);

    @Transactional(transactionManager = "tenantTransactionManager", readOnly = true)
    boolean existsByIdOrganizacaoAndIdMovimentoOriginal(Long idOrganizacao, Long idMovimentoOriginal);

    @Transactional(transactionManager = "tenantTransactionManager", readOnly = true)
    Page<MovimentoEstoqueModel> findByIdOrganizacaoAndIdEstabelecimentoAndIdProdutoOrderByRegistradoEmDescIdDesc(
            Long idOrganizacao, Long idEstabelecimento, Long idProduto, Pageable paginacao);

    @Transactional(transactionManager = "tenantTransactionManager", readOnly = true)
    @Query("""
            SELECT movimento.idMovimentoOriginal
            FROM MovimentoEstoqueModel movimento
            WHERE movimento.idOrganizacao = :idOrganizacao
              AND movimento.idEstabelecimento = :idEstabelecimento
              AND movimento.idProduto = :idProduto
              AND movimento.tipo = :tipo
              AND movimento.idMovimentoOriginal IN :idsEntradas
            """)
    List<Long> listarEntradasEstornadas(
            @Param("idOrganizacao") Long idOrganizacao,
            @Param("idEstabelecimento") Long idEstabelecimento,
            @Param("idProduto") Long idProduto,
            @Param("tipo") Tipo tipo,
            @Param("idsEntradas") Collection<Long> idsEntradas
    );

    @Transactional(transactionManager = "tenantTransactionManager", readOnly = true)
    @Query("""
            SELECT movimento FROM MovimentoEstoqueModel movimento
            WHERE movimento.idOrganizacao = :idOrganizacao
              AND movimento.idEstabelecimento = :idEstabelecimento
              AND movimento.idProduto = :idProduto
              AND (:inicio IS NULL OR movimento.registradoEm >= :inicio)
              AND (:fimExclusivo IS NULL OR movimento.registradoEm < :fimExclusivo)
              AND (:referencia IS NULL OR movimento.referenciaOrigem = :referencia OR EXISTS (
                    SELECT entrada.id FROM MovimentoEstoqueModel entrada
                    WHERE entrada.id = movimento.idMovimentoOriginal
                      AND entrada.idOrganizacao = movimento.idOrganizacao
                      AND entrada.idEstabelecimento = movimento.idEstabelecimento
                      AND entrada.idProduto = movimento.idProduto
                      AND entrada.referenciaOrigem = :referencia
              ))
            ORDER BY movimento.registradoEm DESC, movimento.id DESC
            """)
    Page<MovimentoEstoqueModel> pesquisarHistorico(
            @Param("idOrganizacao") Long idOrganizacao,
            @Param("idEstabelecimento") Long idEstabelecimento,
            @Param("idProduto") Long idProduto,
            @Param("referencia") String referencia,
            @Param("inicio") LocalDateTime inicio,
            @Param("fimExclusivo") LocalDateTime fimExclusivo,
            Pageable paginacao
    );

    @Transactional(transactionManager = "tenantTransactionManager", readOnly = true)
    @Query("""
            SELECT SUM(CASE WHEN movimento.tipo = :entrada
                            THEN movimento.quantidade ELSE -movimento.quantidade END)
            FROM MovimentoEstoqueModel movimento
            WHERE movimento.idOrganizacao = :idOrganizacao
              AND movimento.idEstabelecimento = :idEstabelecimento
              AND movimento.idProduto = :idProduto
            """)
    Optional<BigDecimal> consultarSaldoFisico(
            @Param("idOrganizacao") Long idOrganizacao,
            @Param("idEstabelecimento") Long idEstabelecimento,
            @Param("idProduto") Long idProduto,
            @Param("entrada") Tipo entrada
    );
}
