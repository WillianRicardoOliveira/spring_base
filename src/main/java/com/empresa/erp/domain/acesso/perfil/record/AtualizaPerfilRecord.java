package com.empresa.erp.domain.acesso.perfil.record;

import com.empresa.erp.core.contrato.IdentificadorJson;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

public record AtualizaPerfilRecord(
    @NotNull
    @IdentificadorJson Long id,
    @NotBlank(message = "{perfil.nome.obrigatorio}")
    String nome,
    String descricao
) {}