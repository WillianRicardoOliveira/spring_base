package com.empresa.erp.domain.acesso.permissao.record;

import com.empresa.erp.core.contrato.IdentificadorJson;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

public record AtualizaPermissaoRecord(
    @NotNull
    @IdentificadorJson Long id,
    @NotBlank(message = "{permissao.nome.obrigatorio}")
    String nome,
    @NotBlank(message = "{permissao.chave.obrigatoria}")
    String chave,
    String descricao
) {}