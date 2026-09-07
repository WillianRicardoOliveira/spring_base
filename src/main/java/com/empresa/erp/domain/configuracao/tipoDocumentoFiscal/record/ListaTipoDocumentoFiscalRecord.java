package com.empresa.erp.domain.configuracao.tipoDocumentoFiscal.record;

import com.empresa.erp.domain.configuracao.tipoDocumentoFiscal.model.TipoDocumentoFiscalModel;

public record ListaTipoDocumentoFiscalRecord(
        String codigo,
        String nome
) {

    public ListaTipoDocumentoFiscalRecord(
            TipoDocumentoFiscalModel dados
    ) {
        this(
                dados.getCodigo(),
                dados.getNome()
        );
    }
}