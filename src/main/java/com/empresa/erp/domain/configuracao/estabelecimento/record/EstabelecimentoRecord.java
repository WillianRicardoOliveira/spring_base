package com.empresa.erp.domain.configuracao.estabelecimento.record;

import com.empresa.erp.core.contrato.IdentificadorJson;

import com.empresa.erp.domain.configuracao.empresa.model.TipoDocumentoFiscalEnum;
import com.empresa.erp.domain.configuracao.estabelecimento.model.TipoEstabelecimentoEnum;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record EstabelecimentoRecord(

        @NotNull(message = "{estabelecimento.empresa.obrigatoria}")
        @IdentificadorJson Long idEmpresa,

        @NotBlank(message = "{estabelecimento.nome.obrigatorio}")
        @Size(max = 100, message = "{estabelecimento.nome.tamanho}")
        String nome,

        @NotNull(message = "{estabelecimento.tipo.obrigatorio}")
        TipoEstabelecimentoEnum tipo,

        @NotBlank(message = "{estabelecimento.pais.obrigatorio}")
        @Size(min = 2, max = 2, message = "{estabelecimento.pais.tamanho}")
        String pais,

        TipoDocumentoFiscalEnum tipoDocumentoFiscal,

        @Size(
                max = 30,
                message = "{estabelecimento.documento_fiscal.tamanho}"
        )
        String documentoFiscal,

        @Size(
                max = 30,
                message = "{estabelecimento.inscricao_estadual.tamanho}"
        )
        String inscricaoEstadual,

        @Size(
                max = 30,
                message = "{estabelecimento.inscricao_municipal.tamanho}"
        )
        String inscricaoMunicipal

) {
}