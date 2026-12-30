package com.empresa.erp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.abort;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.ActiveProfiles;

@ActiveProfiles("test")
@org.junit.jupiter.api.Tag("integracao-externa")
class ApplicationContextTest {

    @BeforeAll
    static void exigirInfraestruturaIsolada() {
        abort("Carregamento do contexto sem infraestrutura isolada autorizada.");
    }

    @Test
    @DisplayName("Deve carregar contexto da aplicacao com profile de teste")
    void deveCarregarContextoDaAplicacaoComProfileDeTeste(
            ApplicationContext contexto) {
        assertThat(contexto.getEnvironment().getActiveProfiles())
                .containsExactly("test");
    }
}