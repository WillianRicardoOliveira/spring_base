package com.empresa.erp.domain.cadastro.produto.repository;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.empresa.erp.domain.cadastro.produto.model.ProdutoSequenciaModel;

import jakarta.persistence.LockModeType;

public interface ProdutoSequenciaRepository extends JpaRepository<ProdutoSequenciaModel, Long> {

    @Modifying
    @Query(value = """
            INSERT INTO produto_sequencia (id_organizacao, ultimo_codigo) VALUES (:idOrganizacao, 0)
            ON DUPLICATE KEY UPDATE id_organizacao = :idOrganizacao
            """, nativeQuery = true)
    void inicializar(@Param("idOrganizacao") Long idOrganizacao);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT sequencia FROM ProdutoSequenciaModel sequencia WHERE sequencia.idOrganizacao = :idOrganizacao")
    Optional<ProdutoSequenciaModel> buscarParaAtualizacao(@Param("idOrganizacao") Long idOrganizacao);
}
