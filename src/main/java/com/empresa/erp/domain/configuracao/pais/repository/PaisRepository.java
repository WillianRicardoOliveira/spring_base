package com.empresa.erp.domain.configuracao.pais.repository;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

import com.empresa.erp.domain.base.model.StatusEnum;
import com.empresa.erp.domain.configuracao.pais.model.PaisModel;

public interface PaisRepository
        extends JpaRepository<PaisModel, String> {

    List<PaisModel> findAllByStatusOrderByNomeAsc(
            StatusEnum status
    );

    boolean existsByCodigoAndStatus(
            String codigo,
            StatusEnum status
    );
}