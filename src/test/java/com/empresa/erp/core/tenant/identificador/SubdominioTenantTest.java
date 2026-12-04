package com.empresa.erp.core.tenant.identificador;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.empresa.erp.core.exception.ValidacaoException;

/**
 * Valida a canonicalização e o formato de subdomínios associados a tenants.
 *
 * <p>Os cenários verificam as regras aprovadas sem consultar DNS ou banco de dados.</p>
 */
class SubdominioTenantTest {

    /**
     * Verifica a normalização de letras ASCII maiúsculas para minúsculas.
     */
    @Test
    @DisplayName("Normaliza letras ASCII maiúsculas para minúsculas")
    void normalizaLetrasAsciiParaMinusculas() {
        var subdominio = new SubdominioTenant("Cliente-ABC9");

        assertThat(subdominio.valor()).isEqualTo("cliente-abc9");
    }

    /**
     * Verifica a aceitação dos limites de tamanho e do hífen interno no rótulo LDH.
     */
    @Test
    @DisplayName("Aceita rótulos LDH com um e 63 caracteres")
    void aceitaRotulosLdhNosLimites() {
        assertThat(new SubdominioTenant("7").valor()).isEqualTo("7");

        var rotuloMaximo = "a".repeat(63);
        assertThat(new SubdominioTenant(rotuloMaximo).valor())
                .hasSize(63)
                .isEqualTo(rotuloMaximo);

        assertThat(new SubdominioTenant("a1-b2").valor()).isEqualTo("a1-b2");
    }

    /**
     * Verifica a rejeição de subdomínio nulo com a exceção de validação do sistema.
     */
    @Test
    @DisplayName("Rejeita subdomínio nulo")
    void rejeitaSubdominioNulo() {
        assertThatThrownBy(() -> new SubdominioTenant(null))
                .isInstanceOf(ValidacaoException.class)
                .hasMessage("Subdominio do tenant invalido.");
    }

    /**
     * Verifica a rejeição de entradas incompatíveis com as restrições aprovadas.
     */
    @Test
    @DisplayName("Rejeita entradas fora das restrições aprovadas")
    void rejeitaEntradasInvalidas() {
        var entradasInvalidas = List.of(
                "",
                "a".repeat(64),
                "-cliente",
                "cliente-",
                "cliente com espaco",
                "cliente.exemplo",
                "cliente_exemplo",
                "caf\u00E9",
                "\u212A",
                "xn--exemplo",
                "XN--exemplo"
        );

        for (var entrada : entradasInvalidas) {
            assertThatThrownBy(() -> new SubdominioTenant(entrada))
                    .as("Entrada inválida: <%s>", entrada)
                    .isInstanceOf(ValidacaoException.class);
        }
    }
}