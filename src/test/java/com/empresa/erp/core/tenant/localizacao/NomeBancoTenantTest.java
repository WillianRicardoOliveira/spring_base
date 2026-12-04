package com.empresa.erp.core.tenant.localizacao;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.empresa.erp.core.exception.ValidacaoException;

/**
 * Valida a normalização e o formato dos nomes de bancos de dados de tenants.
 *
 * <p>Os cenários não consultam banco de dados nem rede.</p>
 */
class NomeBancoTenantTest {

    /**
     * Verifica a normalização de letras ASCII maiúsculas para minúsculas.
     */
    @Test
    @DisplayName("Normaliza letras ASCII maiúsculas para minúsculas")
    void normalizaLetrasAsciiParaMinusculas() {
        var nomeBanco = new NomeBancoTenant("Tenant_ABC9");

        assertThat(nomeBanco.valor()).isEqualTo("tenant_abc9");
    }

    /**
     * Verifica a aceitação dos limites de tamanho e do formato válido.
     */
    @Test
    @DisplayName("Aceita nomes válidos com um e 64 caracteres")
    void aceitaNomesValidosNosLimites() {
        assertThat(new NomeBancoTenant("a").valor()).isEqualTo("a");

        var nomeMaximo = "a" + "b".repeat(63);
        assertThat(new NomeBancoTenant(nomeMaximo).valor())
                .hasSize(64)
                .isEqualTo(nomeMaximo);

        assertThat(new NomeBancoTenant("tenant_01").valor())
                .isEqualTo("tenant_01");
    }

    /**
     * Verifica a rejeição de nome nulo com a exceção de validação do sistema.
     */
    @Test
    @DisplayName("Rejeita nome nulo")
    void rejeitaNomeNulo() {
        assertThatThrownBy(() -> new NomeBancoTenant(null))
                .isInstanceOf(ValidacaoException.class)
                .hasMessage("Nome do banco do tenant invalido.");
    }

    /**
     * Verifica a rejeição de entradas incompatíveis com o formato aprovado.
     */
    @Test
    @DisplayName("Rejeita nomes fora do formato aprovado")
    void rejeitaNomesInvalidos() {
        var entradasInvalidas = List.of(
                "",
                "a".repeat(65),
                "1tenant",
                "_tenant",
                "tenant-banco",
                "tenant.banco",
                "tenant banco",
                "caf\u00E9"
        );

        for (var entrada : entradasInvalidas) {
            assertThatThrownBy(() -> new NomeBancoTenant(entrada))
                    .as("Nome inválido: <%s>", entrada)
                    .isInstanceOf(ValidacaoException.class)
                    .hasMessage("Nome do banco do tenant invalido.");
        }
    }

    /**
     * Verifica que os quatro schemas de sistema são rejeitados sem distinção
     * entre letras minúsculas e maiúsculas.
     */
    @Test
    @DisplayName("Rejeita schemas de sistema em qualquer combinação de caixa")
    void rejeitaSchemasDeSistemaIndependentementeDeMaiusculas() {
        var nomesReservados = List.of(
                "information_schema",
                "INFORMATION_SCHEMA",
                "Information_Schema",
                "mysql",
                "MYSQL",
                "MySQL",
                "performance_schema",
                "PERFORMANCE_SCHEMA",
                "Performance_Schema",
                "sys",
                "SYS",
                "Sys"
        );

        for (var entrada : nomesReservados) {
            assertThatThrownBy(() -> new NomeBancoTenant(entrada))
                    .as("Schema de sistema: <%s>", entrada)
                    .isInstanceOf(ValidacaoException.class)
                    .hasMessage("Nome do banco do tenant invalido.");
        }
    }
}
