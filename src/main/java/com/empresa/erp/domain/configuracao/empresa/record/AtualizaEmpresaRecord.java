package com.empresa.erp.domain.configuracao.empresa.record;

import com.empresa.erp.core.contrato.IdentificadorJson;

import com.empresa.erp.domain.configuracao.empresa.model.TipoDocumentoFiscalEnum;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record AtualizaEmpresaRecord(

        @NotNull(message = "{empresa.id.obrigatorio}")
        @IdentificadorJson Long id,

        @IdentificadorJson Long idEmpresaControladora,

        @NotBlank(message = "{empresa.nome.obrigatorio}")
        @Size(max = 100, message = "{empresa.nome.tamanho}")
        String nome,

        @NotBlank(message = "{empresa.razao_social.obrigatoria}")
        @Size(max = 150, message = "{empresa.razao_social.tamanho}")
        String razaoSocial,

        @NotBlank(message = "{empresa.pais.obrigatorio}")
        @Size(min = 2, max = 2, message = "{empresa.pais.tamanho}")
        String pais,

        @NotNull(message = "{empresa.tipo_documento_fiscal.obrigatorio}")
        TipoDocumentoFiscalEnum tipoDocumentoFiscal,

        @NotBlank(message = "{empresa.documento_fiscal.obrigatorio}")
        @Size(max = 30, message = "{empresa.documento_fiscal.tamanho}")
        String documentoFiscal,

        @Size(max = 30, message = "{empresa.inscricao_estadual.tamanho}")
        String inscricaoEstadual,

        @Size(max = 30, message = "{empresa.inscricao_municipal.tamanho}")
        String inscricaoMunicipal

) {
}