package com.empresa.erp.core.tenant.identificador;

import java.util.Locale;
import java.util.regex.Pattern;

import com.empresa.erp.core.exception.ValidacaoException;

/**
 * Representa um subdomínio canônico associado à identificação de um tenant.
 *
 * <p>Normaliza letras ASCII para minúsculas e valida uma única etiqueta DNS.
 * A existência do tenant e a autenticação ou autorização do usuário são
 * verificações externas a este tipo.</p>
 *
 * @param valor - Subdomínio validado e armazenado em minúsculas.
 */
public record SubdominioTenant(String valor) {

    private static final int TAMANHO_MAXIMO = 63;

    private static final Pattern PADRAO =
            Pattern.compile("[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?");

    /**
     * Normaliza e valida o subdomínio informado.
     *
     * <p>Entrada Unicode, espaços, pontos, sublinhados, hífens nas
     * extremidades e rótulos com prefixo {@code xn--} são rejeitados.</p>
     *
     * @param valor - Subdomínio recebido.
     * @throws ValidacaoException Se o valor for nulo ou não atender ao formato aprovado.
     */
    public SubdominioTenant {
        if (valor == null || valor.chars().anyMatch(caractere -> caractere > 0x7F)) {
            throw new ValidacaoException("Subdominio do tenant invalido.");
        }

        valor = valor.toLowerCase(Locale.ROOT);

        if (valor.length() > TAMANHO_MAXIMO
                || valor.startsWith("xn--")
                || !PADRAO.matcher(valor).matches()) {
            throw new ValidacaoException("Subdominio do tenant invalido.");
        }
    }
}