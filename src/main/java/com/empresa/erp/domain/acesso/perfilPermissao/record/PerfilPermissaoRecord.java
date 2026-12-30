package com.empresa.erp.domain.acesso.perfilPermissao.record;

import com.empresa.erp.core.contrato.IdentificadorJson;

import jakarta.validation.constraints.NotNull;

public record PerfilPermissaoRecord(
    @NotNull(message = "{perfil.permissao.perfil.obrigatorio}")
    @IdentificadorJson Long idPerfil,
    @NotNull(message = "{perfil.permissao.permissao.obrigatoria}")
    @IdentificadorJson Long idPermissao
) {}