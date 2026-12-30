package com.empresa.erp.domain.configuracao.estabelecimento.record;

import com.empresa.erp.core.contrato.IdentificadorJson;

import com.empresa.erp.domain.base.model.StatusEnum;
import com.empresa.erp.domain.configuracao.empresa.model.TipoDocumentoFiscalEnum;
import com.empresa.erp.domain.configuracao.estabelecimento.model.EstabelecimentoModel;
import com.empresa.erp.domain.configuracao.estabelecimento.model.TipoEstabelecimentoEnum;

public record ListaEstabelecimentoRecord(
        @IdentificadorJson Long id,
        @IdentificadorJson Long idEmpresa,
        String empresa,
        String nome,
        TipoEstabelecimentoEnum tipo,
        String pais,
        TipoDocumentoFiscalEnum tipoDocumentoFiscal,
        String documentoFiscal,
        StatusEnum status
) {

    public ListaEstabelecimentoRecord(
            EstabelecimentoModel estabelecimento
    ) {
        this(
                estabelecimento.getId(),
                estabelecimento.getEmpresa().getId(),
                estabelecimento.getEmpresa().getNome(),
                estabelecimento.getNome(),
                estabelecimento.getTipo(),
                estabelecimento.getPais(),
                estabelecimento.getTipoDocumentoFiscal(),
                estabelecimento.getDocumentoFiscal(),
                estabelecimento.getStatus()
        );
    }
}