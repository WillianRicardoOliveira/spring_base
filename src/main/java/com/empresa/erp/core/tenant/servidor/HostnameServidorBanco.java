package com.empresa.erp.core.tenant.servidor;

import java.util.Locale;
import java.util.regex.Pattern;

import com.empresa.erp.core.exception.ValidacaoException;

/**
 * Representa o hostname DNS canônico de um servidor de banco autorizado
 * pela plataforma.
 *
 * <p>Valida somente a forma lexical. Não consulta DNS nem comprova que o
 * destino resolvido é seguro, disponível ou autorizado para conexão.</p>
 *
 * @param valor - Hostname DNS ASCII validado e normalizado em minúsculas.
 */
public record HostnameServidorBanco(String valor) {

    private static final int TAMANHO_MAXIMO = 253;
    private static final int TAMANHO_MAXIMO_ROTULO = 63;

    private static final Pattern PADRAO_ROTULO = Pattern.compile("[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?");

    private static final Pattern PADRAO_NUMERICO = Pattern.compile("[0-9.]+");

    /**
     * Normaliza e valida a forma DNS do hostname, sem resolução de rede.
     *
     * <p>A forma armazenada não inclui o ponto raiz terminal. Hostnames
     * compostos exclusivamente por números e pontos são rejeitados.</p>
     *
     * @param valor - Hostname recebido do cadastro administrado pela plataforma.
     * @throws ValidacaoException Se o hostname for nulo ou não atender ao formato aprovado.
     */
    public HostnameServidorBanco {
        if (valor == null || valor.chars().anyMatch(caractere -> caractere > 0x7F)) {
            throw new ValidacaoException("Hostname do servidor de banco invalido.");
        }

        valor = valor.toLowerCase(Locale.ROOT);

        if (valor.isEmpty()
                || valor.length() > TAMANHO_MAXIMO
                || PADRAO_NUMERICO.matcher(valor).matches()) {
            throw new ValidacaoException("Hostname do servidor de banco invalido.");
        }

        for (String rotulo : valor.split("\\.", -1)) {
            if (rotulo.length() > TAMANHO_MAXIMO_ROTULO
                    || !PADRAO_ROTULO.matcher(rotulo).matches()) {
                throw new ValidacaoException("Hostname do servidor de banco invalido.");
            }
        }
    }
}
