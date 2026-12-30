package com.empresa.erp.domain.acesso.usuarioEmpresa.record;

import com.empresa.erp.core.contrato.IdentificadorJson;

import jakarta.validation.constraints.NotNull;

public record UsuarioEmpresaRecord(

        @NotNull(message = "{usuario.empresa.usuario.obrigatorio}")
        @IdentificadorJson Long idUsuario,

        @NotNull(message = "{usuario.empresa.empresa.obrigatoria}")
        @IdentificadorJson Long idEmpresa,

        @NotNull(message = "{usuario.empresa.todos_estabelecimentos.obrigatorio}")
        Boolean todosEstabelecimentos

) {
}