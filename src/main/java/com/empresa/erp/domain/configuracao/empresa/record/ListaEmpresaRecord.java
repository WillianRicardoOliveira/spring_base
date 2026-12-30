package com.empresa.erp.domain.configuracao.empresa.record;

import com.empresa.erp.core.contrato.IdentificadorJson;

import com.empresa.erp.domain.base.model.StatusEnum;
import com.empresa.erp.domain.configuracao.empresa.model.EmpresaModel;
import com.empresa.erp.domain.configuracao.empresa.model.TipoDocumentoFiscalEnum;

public record ListaEmpresaRecord(
        @IdentificadorJson Long id,
        @IdentificadorJson Long idEmpresaControladora,
        String empresaControladora,
        String nome,
        String razaoSocial,
        String pais,
        TipoDocumentoFiscalEnum tipoDocumentoFiscal,
        String documentoFiscal,
        StatusEnum status
) {

    public ListaEmpresaRecord(EmpresaModel empresa) {
        this(
                empresa.getId(),
                empresa.getEmpresaControladora() == null
                        ? null
                        : empresa.getEmpresaControladora().getId(),
                empresa.getEmpresaControladora() == null
                        ? null
                        : empresa.getEmpresaControladora().getNome(),
                empresa.getNome(),
                empresa.getRazaoSocial(),
                empresa.getPais(),
                empresa.getTipoDocumentoFiscal(),
                empresa.getDocumentoFiscal(),
                empresa.getStatus()
        );
    }
}