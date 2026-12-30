package com.empresa.erp.domain.acesso.abrangencia.record;

import com.empresa.erp.core.contrato.IdentificadorJson;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;

/**
 * Dados de entrada da abrangência de uma atribuição.
 *
 * A organização deve ser obtida pelo serviço a partir
 * do contexto organizacional da requisição.
 *
 * As anotações validam somente o formato dos dados.
 * Tipo suportado, alvo, compatibilidade e autorização
 * devem ser verificados pelos serviços responsáveis.
 */
public record AbrangenciaAtribuicaoRecord(

        @NotBlank(
                message = "Tipo de abrangencia obrigatorio."
        )
        @Pattern(
                regexp = "[A-Z][A-Z0-9_]{0,49}",
                message = "Tipo de abrangencia invalido."
        )
        String tipo,

        @NotNull(
                message = "Alvo da abrangencia obrigatorio."
        )
        @Positive(
                message = "Alvo da abrangencia deve ser positivo."
        )
        @IdentificadorJson Long idAlvo

) {
}