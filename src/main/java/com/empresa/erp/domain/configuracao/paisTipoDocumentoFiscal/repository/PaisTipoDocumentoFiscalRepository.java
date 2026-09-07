package com.empresa.erp.domain.configuracao.paisTipoDocumentoFiscal.repository;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.empresa.erp.domain.base.model.StatusEnum;
import com.empresa.erp.domain.configuracao.paisTipoDocumentoFiscal.model.PaisTipoDocumentoFiscalId;
import com.empresa.erp.domain.configuracao.paisTipoDocumentoFiscal.model.PaisTipoDocumentoFiscalModel;
import com.empresa.erp.domain.configuracao.tipoDocumentoFiscal.record.ListaTipoDocumentoFiscalRecord;

public interface PaisTipoDocumentoFiscalRepository
        extends JpaRepository<
                PaisTipoDocumentoFiscalModel,
                PaisTipoDocumentoFiscalId
        > {

    @Query("""
            SELECT new com.empresa.erp.domain.configuracao.tipoDocumentoFiscal.record.ListaTipoDocumentoFiscalRecord(
                vinculo.tipoDocumentoFiscal.codigo,
                vinculo.tipoDocumentoFiscal.nome
            )
            FROM PaisTipoDocumentoFiscalModel vinculo
            WHERE vinculo.id.pais = :pais
            AND vinculo.status = :status
            AND vinculo.pais.status = :status
            AND vinculo.tipoDocumentoFiscal.status = :status
            ORDER BY vinculo.tipoDocumentoFiscal.nome ASC
            """)
    List<ListaTipoDocumentoFiscalRecord> listarPorPaisEStatus(
            @Param("pais") String pais,
            @Param("status") StatusEnum status
    );

    @Query("""
            SELECT COUNT(vinculo) > 0
            FROM PaisTipoDocumentoFiscalModel vinculo
            WHERE vinculo.id.pais = :pais
            AND vinculo.id.tipoDocumentoFiscal = :tipoDocumentoFiscal
            AND vinculo.status = :status
            AND vinculo.pais.status = :status
            AND vinculo.tipoDocumentoFiscal.status = :status
            """)
    boolean existsAtivoPorPaisETipoDocumentoFiscal(
            @Param("pais") String pais,
            @Param("tipoDocumentoFiscal") String tipoDocumentoFiscal,
            @Param("status") StatusEnum status
    );
}