package com.empresa.erp.domain.acesso.abrangencia.record;

import java.util.regex.Pattern;

import com.empresa.erp.core.exception.ValidacaoException;

/**
 * Referência imutável a uma abrangência dentro de uma organização.
 *
 * Valida somente o formato dos dados.
 * Não comprova que o tipo é suportado, que o alvo existe
 * ou que o usuário possui acesso.
 */
public record ReferenciaAbrangencia(
        Long idOrganizacao,
        String tipo,
        Long idAlvo
) {

    private static final Pattern PADRAO_TIPO =
            Pattern.compile("[A-Z][A-Z0-9_]{0,49}");

    public ReferenciaAbrangencia {
        validarId(
                idOrganizacao,
                "Organizacao invalida."
        );

        if (tipo == null
                || !PADRAO_TIPO.matcher(tipo).matches()) {
            throw new ValidacaoException(
                    "Tipo de abrangencia invalido."
            );
        }

        validarId(
                idAlvo,
                "Alvo da abrangencia invalido."
        );
    }

    private static void validarId(
            Long id,
            String mensagem
    ) {
        if (id == null || id <= 0) {
            throw new ValidacaoException(mensagem);
        }
    }
}