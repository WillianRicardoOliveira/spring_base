package com.empresa.erp.domain.plataforma.tenant.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.Set;
import java.util.stream.Collectors;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;

class MonitorEncerramentoTenantTest {

    private SimpleMeterRegistry registry;
    private MonitorEncerramentoTenant monitor;

    @BeforeEach
    void configurar() {
        registry = new SimpleMeterRegistry();
        monitor = new MonitorEncerramentoTenant(registry);
    }

    @Test
    void registraSomenteTagsDeEtapaESituacaoComCardinalidadeLimitada() {
        assertEquals(35, registry.getMeters().size());

        var tags = registry.get(
                "erp.dpt.encerramento.eventos")
                .tag("etapa", MonitorEncerramentoTenant.Etapa.RETIRADA.name())
                .tag("situacao", MonitorEncerramentoTenant.Situacao.CONFIRMADO.name())
                .functionCounter()
                .getId()
                .getTags()
                .stream()
                .map(tag -> tag.getKey())
                .collect(Collectors.toSet());

        assertEquals(Set.of("etapa", "situacao"), tags);
    }

    @Test
    void registraSucessoSemAlterarResultadoDaOperacao() {
        var resultado = new Object();

        var observado = monitor.observar(
                MonitorEncerramentoTenant.Etapa.RETIRADA,
                () -> resultado,
                ignorado -> MonitorEncerramentoTenant.Situacao.CONFIRMADO);

        assertSame(resultado, observado);
        assertEquals(1L, monitor.total(
                MonitorEncerramentoTenant.Etapa.RETIRADA,
                MonitorEncerramentoTenant.Situacao.CONFIRMADO));
        assertEquals(1.0d, contador(
                MonitorEncerramentoTenant.Etapa.RETIRADA,
                MonitorEncerramentoTenant.Situacao.CONFIRMADO), 0.0d);
    }

    @Test
    void registraFalhaAntesDeRelancarExcecao() {
        var falha = new IllegalStateException("Falha sintética.");

        var lancada = assertThrows(IllegalStateException.class, () ->
                monitor.observar(
                        MonitorEncerramentoTenant.Etapa.RECONCILIACAO,
                        () -> {
                            throw falha;
                        },
                        ignorado -> MonitorEncerramentoTenant.Situacao.CONFIRMADO));

        assertSame(falha, lancada);
        assertEquals(1L, monitor.total(
                MonitorEncerramentoTenant.Etapa.RECONCILIACAO,
                MonitorEncerramentoTenant.Situacao.FALHA));
    }

    @Test
    void registraRejeicaoAntesDeRelancarExcecao() {
        var falha = new AccessDeniedException("Acesso negado.");

        var lancada = assertThrows(AccessDeniedException.class, () ->
                monitor.observar(
                        MonitorEncerramentoTenant.Etapa.RECONCILIACAO,
                        () -> {
                            throw falha;
                        },
                        ignorado -> MonitorEncerramentoTenant.Situacao.CONFIRMADO));

        assertSame(falha, lancada);
        assertEquals(1L, monitor.total(
                MonitorEncerramentoTenant.Etapa.RECONCILIACAO,
                MonitorEncerramentoTenant.Situacao.REJEITADO));
    }

    @Test
    void falhaDeClassificacaoPreservaResultadoENaoRegistraResultadoIncorreto() {
        var resultado = new Object();

        var observado = monitor.observar(
                MonitorEncerramentoTenant.Etapa.RECONCILIACAO,
                () -> resultado,
                ignorado -> {
                    throw new IllegalStateException("Classificação indisponível.");
                });

        assertSame(resultado, observado);
        assertEquals(0L, monitor.total(
                MonitorEncerramentoTenant.Etapa.RECONCILIACAO,
                MonitorEncerramentoTenant.Situacao.CONFIRMADO));
        assertEquals(0L, monitor.total(
                MonitorEncerramentoTenant.Etapa.RECONCILIACAO,
                MonitorEncerramentoTenant.Situacao.FALHA));
        assertEquals(1L, monitor.total(
                MonitorEncerramentoTenant.Etapa.RECONCILIACAO,
                MonitorEncerramentoTenant.Situacao.FALHA_CLASSIFICACAO));
        assertEquals(1.0d, contador(
                MonitorEncerramentoTenant.Etapa.RECONCILIACAO,
                MonitorEncerramentoTenant.Situacao.FALHA_CLASSIFICACAO), 0.0d);
    }

    private double contador(
            MonitorEncerramentoTenant.Etapa etapa,
            MonitorEncerramentoTenant.Situacao situacao) {
        return registry.get("erp.dpt.encerramento.eventos")
                .tag("etapa", etapa.name())
                .tag("situacao", situacao.name())
                .functionCounter()
                .count();
    }
}
