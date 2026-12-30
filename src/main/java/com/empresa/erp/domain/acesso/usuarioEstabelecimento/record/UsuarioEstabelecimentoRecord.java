package com.empresa.erp.domain.acesso.usuarioEstabelecimento.record;

import com.empresa.erp.core.contrato.IdentificadorJson;

import jakarta.validation.constraints.NotNull;

public record UsuarioEstabelecimentoRecord(

        @NotNull(message = "{usuario.estabelecimento.usuario_empresa.obrigatorio}")
        @IdentificadorJson Long idUsuarioEmpresa,

        @NotNull(message = "{usuario.estabelecimento.estabelecimento.obrigatorio}")
        @IdentificadorJson Long idEstabelecimento

) {
}