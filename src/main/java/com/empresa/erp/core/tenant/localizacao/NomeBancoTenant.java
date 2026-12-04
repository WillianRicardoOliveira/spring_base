package com.empresa.erp.core.tenant.localizacao;

import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

import com.empresa.erp.core.exception.ValidacaoException;

/**
 * Representa o nome canônico de um banco de dados de tenant.
 *
 * <p>Valida e normaliza somente o identificador. Não verifica existência,
 * autorização, conexão ou segurança de uma operação SQL que o utilize.</p>
 *
 * @param valor - Nome ASCII validado e armazenado em minúsculas.
 */
public record NomeBancoTenant(String valor) {

    private static final Pattern PADRAO =
            Pattern.compile("[a-z][a-z0-9_]{0,63}");

    private static final Set<String> NOMES_RESERVADOS = Set.of(
            "information_schema",
            "mysql",
            "performance_schema",
            "sys");

    /**
     * Normaliza e valida o nome do banco de dados.
     *
     * @param valor - Nome recebido da plataforma.
     * @throws ValidacaoException Se o nome for nulo, não atender ao formato ou
     *                            corresponder a um schema de sistema.
     */
    public NomeBancoTenant {
        if (valor == null || valor.chars().anyMatch(caractere -> caractere > 0x7F)) {
            throw new ValidacaoException("Nome do banco do tenant invalido.");
        }

        valor = valor.toLowerCase(Locale.ROOT);

        if (!PADRAO.matcher(valor).matches()
                || NOMES_RESERVADOS.contains(valor)) {
            throw new ValidacaoException("Nome do banco do tenant invalido.");
        }
    }
}
