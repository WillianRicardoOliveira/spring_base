package com.empresa.erp.domain.acesso.usuarioEmpresa.record;

import com.empresa.erp.core.contrato.IdentificadorJson;

import jakarta.validation.constraints.NotNull;

public record AtualizaUsuarioEmpresaRecord(

        @NotNull(message = "{usuario.empresa.id.obrigatorio}")
        @IdentificadorJson Long id,

        @NotNull(message = "{usuario.empresa.todos_estabelecimentos.obrigatorio}")
        Boolean todosEstabelecimentos

) {
}