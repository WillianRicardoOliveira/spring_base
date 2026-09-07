package com.empresa.erp.domain.configuracao.paisTipoDocumentoFiscal.model;

import com.empresa.erp.domain.base.model.AuditoriaModel;
import com.empresa.erp.domain.base.model.StatusEnum;
import com.empresa.erp.domain.configuracao.pais.model.PaisModel;
import com.empresa.erp.domain.configuracao.tipoDocumentoFiscal.model.TipoDocumentoFiscalModel;

import jakarta.persistence.Column;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.MapsId;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Table(name = "pais_tipo_documento_fiscal")
@Entity(name = "PaisTipoDocumentoFiscalModel")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@EqualsAndHashCode(of = "id", callSuper = false)
public class PaisTipoDocumentoFiscalModel extends AuditoriaModel {

    @EmbeddedId
    private PaisTipoDocumentoFiscalId id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @MapsId("pais")
    @JoinColumn(name = "pais", nullable = false)
    private PaisModel pais;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @MapsId("tipoDocumentoFiscal")
    @JoinColumn(name = "tipo_documento_fiscal", nullable = false)
    private TipoDocumentoFiscalModel tipoDocumentoFiscal;

    @Enumerated(EnumType.ORDINAL)
    @Column(nullable = false)
    private StatusEnum status;

    public PaisTipoDocumentoFiscalModel(
            PaisModel pais,
            TipoDocumentoFiscalModel tipoDocumentoFiscal
    ) {
        this.pais = pais;
        this.tipoDocumentoFiscal = tipoDocumentoFiscal;
        this.id = new PaisTipoDocumentoFiscalId(
                pais.getCodigo(),
                tipoDocumentoFiscal.getCodigo()
        );
        this.status = StatusEnum.ATIVO;
    }
}