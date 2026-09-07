package com.empresa.erp.domain.configuracao.paisTipoDocumentoFiscal.model;

import java.io.Serializable;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Embeddable
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
@EqualsAndHashCode
public class PaisTipoDocumentoFiscalId
        implements Serializable {

    @Column(name = "pais", nullable = false, length = 2)
    private String pais;

    @Column(
            name = "tipo_documento_fiscal",
            nullable = false,
            length = 30
    )
    private String tipoDocumentoFiscal;
}