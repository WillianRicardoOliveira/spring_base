package com.empresa.erp.core.tenant.servidor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.empresa.erp.core.exception.ValidacaoException;

/**
 * Valida a canonicalização e a forma lexical de hostnames DNS de servidores
 * de banco.
 *
 * <p>Os cenários não consultam DNS, banco de dados ou rede.</p>
 */
class HostnameServidorBancoTest {

    /**
     * Verifica a normalização de letras ASCII maiúsculas para minúsculas.
     */
    @Test
    @DisplayName("Normaliza hostname ASCII para minúsculas")
    void normalizaHostnameAsciiParaMinusculas() {
        var hostname = new HostnameServidorBanco("DB-01.Exemplo.COM");

        assertThat(hostname.valor()).isEqualTo("db-01.exemplo.com");
    }

    /**
     * Verifica a aceitação de rótulos numéricos e de sintaxe punycode ASCII.
     */
    @Test
    @DisplayName("Aceita hostname LDH, rótulo numérico e punycode ASCII")
    void aceitaHostnamesLdhERotulosAscii() {
        assertThat(new HostnameServidorBanco("a").valor()).isEqualTo("a");

        assertThat(new HostnameServidorBanco("db01.123.example").valor())
                .isEqualTo("db01.123.example");

        assertThat(new HostnameServidorBanco("xn--bcher-kva.example").valor())
                .isEqualTo("xn--bcher-kva.example");
    }

    /**
     * Verifica os limites máximos de rótulo e de hostname.
     */
    @Test
    @DisplayName("Aceita rótulos de 63 caracteres e hostname de 253 caracteres")
    void aceitaLimitesDeTamanho() {
        var rotuloMaximo = "a".repeat(63);
        assertThat(new HostnameServidorBanco(rotuloMaximo + ".example").valor())
                .isEqualTo(rotuloMaximo + ".example");

        var hostnameMaximo = String.join(".",
                "a".repeat(63),
                "b".repeat(63),
                "c".repeat(63),
                "d".repeat(61));

        assertThat(new HostnameServidorBanco(hostnameMaximo).valor())
                .hasSize(253)
                .isEqualTo(hostnameMaximo);
    }

    /**
     * Verifica a rejeição de hostname nulo com a exceção de validação do sistema.
     */
    @Test
    @DisplayName("Rejeita hostname nulo")
    void rejeitaHostnameNulo() {
        assertThatThrownBy(() -> new HostnameServidorBanco(null))
                .isInstanceOf(ValidacaoException.class)
                .hasMessage("Hostname do servidor de banco invalido.");
    }

    /**
     * Verifica a rejeição de entradas incompatíveis com as restrições aprovadas.
     */
    @Test
    @DisplayName("Rejeita hostnames fora das restrições aprovadas")
    void rejeitaHostnamesInvalidos() {
        var hostname254 = String.join(".",
                "a".repeat(63),
                "b".repeat(63),
                "c".repeat(63),
                "d".repeat(62));

        var entradasInvalidas = List.of(
                "",
                hostname254,
                "a".repeat(64) + ".example",
                ".db.example",
                "db..example",
                "db.example.",
                "-db.example",
                "db-.example",
                "db host.example",
                "café.example",
                "123",
                "127.0.0.1",
                "2001:db8::1",
                "[2001:db8::1]",
                "db_host.example"
        );

        for (var entrada : entradasInvalidas) {
            assertThatThrownBy(() -> new HostnameServidorBanco(entrada))
                    .as("Hostname inválido: <%s>", entrada)
                    .isInstanceOf(ValidacaoException.class);
        }
    }
}
