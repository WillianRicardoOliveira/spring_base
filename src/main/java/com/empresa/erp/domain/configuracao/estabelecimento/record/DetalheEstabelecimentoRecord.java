package com.empresa.erp.domain.configuracao.estabelecimento.record;

import com.empresa.erp.core.contrato.IdentificadorJson;

import com.empresa.erp.domain.base.model.StatusEnum;
import com.empresa.erp.domain.base.record.AuditoriaRecord;
import com.empresa.erp.domain.configuracao.empresa.model.TipoDocumentoFiscalEnum;
import com.empresa.erp.domain.configuracao.estabelecimento.model.EstabelecimentoModel;
import com.empresa.erp.domain.configuracao.estabelecimento.model.TipoEstabelecimentoEnum;

public record DetalheEstabelecimentoRecord(
        @IdentificadorJson Long id,
        @IdentificadorJson Long idEmpresa,
        String empresa,
        String nome,
        TipoEstabelecimentoEnum tipo,
        String pais,
        TipoDocumentoFiscalEnum tipoDocumentoFiscal,
        String documentoFiscal,
        String inscricaoEstadual,
        String inscricaoMunicipal,
        StatusEnum status,
        AuditoriaRecord auditoria
) {

    public DetalheEstabelecimentoRecord(
            Long id,
            Long idEmpresa,
            String empresa,
            String nome,
            TipoEstabelecimentoEnum tipo,
            String pais,
            TipoDocumentoFiscalEnum tipoDocumentoFiscal,
            String documentoFiscal,
            String inscricaoEstadual,
            String inscricaoMunicipal,
            StatusEnum status
    ) {
        this(
                id,
                idEmpresa,
                empresa,
                nome,
                tipo,
                pais,
                tipoDocumentoFiscal,
                documentoFiscal,
                inscricaoEstadual,
                inscricaoMunicipal,
                status,
                null
        );
    }

    public DetalheEstabelecimentoRecord(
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
                estabelecimento.getInscricaoEstadual(),
                estabelecimento.getInscricaoMunicipal(),
                estabelecimento.getStatus(),
                new AuditoriaRecord(estabelecimento)
        );
    }
}