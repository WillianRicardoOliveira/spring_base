package com.empresa.erp.domain.plataforma.organizacao.convite.record;

import com.empresa.erp.core.contrato.IdentificadorJson;

import com.empresa.erp.domain.organizacao.model.OrganizacaoModel;

public record ResultadoAceiteConviteOrganizacaoRecord(
        @IdentificadorJson Long idOrganizacao,
        String nomeOrganizacao
) {

    public ResultadoAceiteConviteOrganizacaoRecord(
            OrganizacaoModel organizacao
    ) {
        this(
                organizacao.getId(),
                organizacao.getNome()
        );
    }
}