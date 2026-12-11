package com.empresa.erp.domain.plataforma.acesso.perfilPermissao.repository;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import com.empresa.erp.domain.acesso.permissao.model.EscopoPermissaoEnum;
import com.empresa.erp.domain.acesso.permissao.model.PermissaoModel;
import com.empresa.erp.domain.base.model.StatusEnum;

import com.empresa.erp.domain.plataforma.acesso.perfilPermissao.model.PerfilPlataformaPermissaoModel;

public interface PerfilPlataformaPermissaoRepository
        extends JpaRepository<
                PerfilPlataformaPermissaoModel,
                Long
        > {

    @Transactional(transactionManager = "plataformaTransactionManager", readOnly = true)
    @Query("""
            select p from PermissaoModel p
            where p.sistema = true and p.escopo = :escopo and p.status = :status
            order by p.id
            """)
    List<PermissaoModel> buscarPermissoesDeSistema(
            @Param("escopo") EscopoPermissaoEnum escopo,
            @Param("status") StatusEnum status
    );
}