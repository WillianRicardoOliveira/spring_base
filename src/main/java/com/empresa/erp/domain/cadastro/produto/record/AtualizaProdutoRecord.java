package com.empresa.erp.domain.cadastro.produto.record;

import com.empresa.erp.core.contrato.IdentificadorJson;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

/**
 * Dados de entrada para a edição de um produto.
 *
 * <p>A elegibilidade da Unidade de Medida é validada pelo serviço.</p>
 *
 * @param id identificador do produto
 * @param nome nome do produto
 * @param descricao descrição complementar opcional
 * @param unidadeMedida identificador da Unidade de Medida a associar
 */
public record AtualizaProdutoRecord(
        @NotNull @IdentificadorJson Long id,
        @NotBlank(message = "O nome do produto e obrigatorio.")
        @Size(max = 100, message = "O nome do produto deve ter ate 100 caracteres.")
        String nome,
        @Size(max = 250, message = "A descricao deve ter ate 250 caracteres.")
        String descricao,
        @NotNull(message = "A Unidade de Medida e obrigatoria.")
        @Positive(message = "O identificador da Unidade de Medida deve ser positivo.")
        @IdentificadorJson Long unidadeMedida
) {}
