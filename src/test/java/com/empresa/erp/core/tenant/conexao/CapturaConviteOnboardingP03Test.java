package com.empresa.erp.core.tenant.conexao;

import static org.junit.jupiter.api.Assertions.*;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

import org.junit.jupiter.api.Test;

class CapturaConviteOnboardingP03Test {

    @org.junit.jupiter.api.Tag("integracao-interna")
    @Test
    void registraTransporteSomenteQuandoPerfilTestesEstaAtivo() {
        try (var contexto = new org.springframework.context.annotation.AnnotationConfigApplicationContext()) {
            contexto.register(CapturaConviteOnboardingP03.class);
            contexto.refresh();
            assertTrue(contexto.getBeansOfType(EntregaConviteProvisionamentoPort.class).isEmpty());
        }
        try (var contexto = new org.springframework.context.annotation.AnnotationConfigApplicationContext()) {
            contexto.getEnvironment().setActiveProfiles("test");
            contexto.register(CapturaConviteOnboardingP03.class);
            contexto.refresh();
            assertInstanceOf(CapturaConviteOnboardingP03.Caixa.class,
                    contexto.getBean(EntregaConviteProvisionamentoPort.class));
        }
    }

    @Test
    void separaOperacoesEDespachosSemGravarOuEnviarConvites() {
        var caixa = new CapturaConviteOnboardingP03.Caixa();
        var a = UUID.randomUUID();
        var b = UUID.randomUUID();
        var expira = LocalDateTime.now(ZoneOffset.UTC).plusMinutes(2);
        String emailA = "administrador-a@onboarding.invalid";
        String emailB = "administrador-b@onboarding.invalid";
        String tokenA = "a".repeat(43);
        String tokenB = "b".repeat(43);
        var confirmado = EntregaConviteProvisionamentoPort.Resultado.CONFIRMADO;
        var recusado = EntregaConviteProvisionamentoPort.Resultado.RECUSADO;
        assertEquals(confirmado, caixa.entregar(a, 1, "a", emailA, "A", tokenA, expira, 1000));
        assertEquals(confirmado, caixa.entregar(a, 1, "a", emailA, "A", tokenA, expira, 1000));
        assertEquals(recusado, caixa.entregar(b, 1, "a", emailA, "A", tokenB, expira, 1000));
        assertEquals(recusado, caixa.entregar(a, 2, "b", emailB, "B", tokenB, expira, 1000));
        assertEquals(confirmado, caixa.entregar(b, 2, "b", emailB, "B", tokenB, expira, 1000));
        assertTrue(caixa.token(1, a, "a", emailA).filter(tokenA::equals).isPresent());
        assertTrue(caixa.token(2, b, "b", emailB).filter(tokenB::equals).isPresent());
        assertTrue(caixa.token(2, a, "a", emailA).isEmpty());
        assertTrue(caixa.token(1, a, "b", emailB).isEmpty());
        caixa.limpar();
        assertTrue(caixa.token(1, a, "a", emailA).isEmpty());
    }
}


