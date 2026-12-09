package com.empresa.erp.domain.plataforma.tenant.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.empresa.erp.domain.plataforma.tenant.service.EvidenciaEncerramentoTenantPort.Alvo;
import com.empresa.erp.domain.plataforma.tenant.service.EvidenciaEncerramentoTenantPort.Tipo;
import com.empresa.erp.domain.plataforma.tenant.service.ExecutorRetiradaEncerramentoTenant.*;

class ExecutorRetiradaEncerramentoTenantTest {

    private static final Alvo ALVO = new Alvo(1, 2, 3, 4, 5, 6, 7, 8);
    private final RegistroIntencoes registro = mock(RegistroIntencoes.class);
    private final RetiradaIntegracao integracoes = mock(RetiradaIntegracao.class);
    private final RevogacaoAutorizacaoOperacional credenciais = mock(RevogacaoAutorizacaoOperacional.class);
    private final ExecutorRetiradaEncerramentoTenant executor =
            new ExecutorRetiradaEncerramentoTenant(registro, integracoes, credenciais);

    @Test
    void consultaMesmoDespachoDepoisDaFalhaDoCheckpointSemRepetirEfeito() {
        var recurso = new Recurso(ALVO, Tipo.INTEGRACAO, "fixture-integracao");
        var chave = UUID.fromString("00000000-0000-0000-0000-000000000001");
        var despacho = new Intencao(recurso, chave, true);
        var retomada = new Intencao(recurso, chave, false);
        var confirmado = new Efeito(Resultado.CONFIRMADO, "a".repeat(64));
        when(registro.reservar(recurso)).thenReturn(despacho, retomada);
        when(registro.vigente(despacho)).thenReturn(true);
        when(registro.vigente(retomada)).thenReturn(true);
        when(integracoes.retirar(despacho)).thenReturn(confirmado);
        when(integracoes.observar(retomada)).thenReturn(confirmado);
        when(registro.confirmar(despacho, confirmado)).thenThrow(new IllegalStateException("Falha sintetica."));
        when(registro.confirmar(retomada, confirmado)).thenReturn(true);

        assertThrows(IllegalStateException.class, () -> executor.executar(ALVO, Tipo.INTEGRACAO, recurso.referencia()));
        assertEquals(Resultado.CONFIRMADO, executor.executar(ALVO, Tipo.INTEGRACAO, recurso.referencia()));
        verify(integracoes).retirar(despacho);
        verify(integracoes, never()).retirar(retomada);
    }

    @Test
    void revisaoObsoletaNaoRevogaCredencial() {
        var recurso = new Recurso(ALVO, Tipo.CREDENCIAL, "fixture-runtime");
        var intencao = new Intencao(recurso, UUID.fromString("00000000-0000-0000-0000-000000000002"), true);
        when(registro.reservar(recurso)).thenReturn(intencao);

        assertEquals(Resultado.INELEGIVEL, executor.executar(ALVO, Tipo.CREDENCIAL, recurso.referencia()));
        verify(credenciais, never()).revogarAutorizacao(intencao);
    }
    @Test
    void segundaExecucaoObservaAMesmaIntencaoEnquantoDespachoEstaEmCurso() throws Exception {
        var recurso = new Recurso(ALVO, Tipo.INTEGRACAO, "fixture-concorrente");
        var chave = UUID.fromString("00000000-0000-0000-0000-000000000003");
        var despacho = new Intencao(recurso, chave, true);
        var observacao = new Intencao(recurso, chave, false);
        var confirmado = new Efeito(Resultado.CONFIRMADO, "a".repeat(64));
        var indeterminado = new Efeito(Resultado.INDETERMINADO, null);
        var entrou = new java.util.concurrent.CountDownLatch(1);
        var liberar = new java.util.concurrent.CountDownLatch(1);
        var segundos = java.util.concurrent.TimeUnit.SECONDS;

        when(registro.reservar(recurso)).thenReturn(despacho, observacao);
        when(registro.vigente(despacho)).thenReturn(true);
        when(registro.vigente(observacao)).thenReturn(true);
        when(registro.confirmar(despacho, confirmado)).thenReturn(true);
        when(integracoes.observar(observacao)).thenReturn(indeterminado);
        when(integracoes.retirar(despacho)).thenAnswer(chamada -> {
            entrou.countDown();
            org.junit.jupiter.api.Assertions.assertTrue(liberar.await(5, segundos));
            return confirmado;
        });

        var pool = java.util.concurrent.Executors.newSingleThreadExecutor();
        try {
            var primeiro = pool.submit(() -> executor.executar(ALVO, Tipo.INTEGRACAO, recurso.referencia()));
            org.junit.jupiter.api.Assertions.assertTrue(entrou.await(5, segundos));
            assertEquals(Resultado.RECONCILIACAO, executor.executar(ALVO, Tipo.INTEGRACAO, recurso.referencia()));
            liberar.countDown();
            assertEquals(Resultado.CONFIRMADO, primeiro.get(5, segundos));
            verify(integracoes).retirar(despacho);
            verify(integracoes, never()).retirar(observacao);
        } finally {
            liberar.countDown();
            pool.shutdownNow();
            org.junit.jupiter.api.Assertions.assertTrue(pool.awaitTermination(5, segundos));
        }
    }


    @Test
    void falhaAoPersistirIntencaoImpedeQualquerEfeitoExterno() {
        var recurso = new Recurso(ALVO, Tipo.INTEGRACAO, "fixture-falha-commit");
        when(registro.reservar(recurso)).thenThrow(new IllegalStateException("Falha sintetica de commit."));

        assertThrows(IllegalStateException.class, () -> executor.executar(ALVO, Tipo.INTEGRACAO, recurso.referencia()));
        org.mockito.Mockito.verifyNoInteractions(integracoes, credenciais);
    }

    @Test
    void efeitoConfirmadoComCheckpointObsoletoExigeReconciliacao() {
        var recurso = new Recurso(ALVO, Tipo.CREDENCIAL, "fixture-checkpoint-obsoleto");
        var despacho = new Intencao(recurso, UUID.fromString("00000000-0000-0000-0000-000000000004"), true);
        var efeito = new Efeito(Resultado.CONFIRMADO, "b".repeat(64));
        when(registro.reservar(recurso)).thenReturn(despacho);
        when(registro.vigente(despacho)).thenReturn(true);
        when(credenciais.revogarAutorizacao(despacho)).thenReturn(efeito);

        assertEquals(Resultado.RECONCILIACAO, executor.executar(ALVO, Tipo.CREDENCIAL, recurso.referencia()));
        verify(registro).confirmar(despacho, efeito);
        org.mockito.Mockito.verifyNoInteractions(integracoes);
    }

    @Test
    void falhaDaFronteiraExternaExigeObservacaoDaMesmaChave() {
        var recurso = new Recurso(ALVO, Tipo.INTEGRACAO, "fixture-retorno-indeterminado");
        var chave = UUID.fromString("00000000-0000-0000-0000-000000000005");
        var despacho = new Intencao(recurso, chave, true);
        var observacao = new Intencao(recurso, chave, false);
        var indeterminado = new Efeito(Resultado.INDETERMINADO, null);
        var confirmado = new Efeito(Resultado.CONFIRMADO, "c".repeat(64));
        when(registro.reservar(recurso)).thenReturn(despacho, observacao);
        when(registro.vigente(despacho)).thenReturn(true);
        when(registro.vigente(observacao)).thenReturn(true);
        when(integracoes.retirar(despacho)).thenThrow(new IllegalStateException("Efeito externo sem resposta."));
        when(registro.confirmar(despacho, indeterminado)).thenReturn(true);
        when(integracoes.observar(observacao)).thenReturn(confirmado);
        when(registro.confirmar(observacao, confirmado)).thenReturn(true);

        assertEquals(Resultado.INDETERMINADO, executor.executar(ALVO, Tipo.INTEGRACAO, recurso.referencia()));
        assertEquals(Resultado.CONFIRMADO, executor.executar(ALVO, Tipo.INTEGRACAO, recurso.referencia()));
        var ordem = org.mockito.Mockito.inOrder(integracoes, registro);
        ordem.verify(integracoes).retirar(despacho);
        ordem.verify(registro).confirmar(despacho, indeterminado);
        ordem.verify(integracoes).observar(observacao);
        ordem.verify(registro).confirmar(observacao, confirmado);
        verify(integracoes, never()).retirar(observacao);
    }

    @Test
    void observadoresConcorrentesNaoRepetemEfeitoEPerdedorRequerReconciliacao() throws Exception {
        var recurso = new Recurso(ALVO, Tipo.INTEGRACAO, "fixture-observadores");
        var intencao = new Intencao(recurso, UUID.fromString("00000000-0000-0000-0000-000000000006"), false);
        var confirmado = new Efeito(Resultado.CONFIRMADO, "d".repeat(64));
        var observando = new java.util.concurrent.CountDownLatch(2);
        var segundos = java.util.concurrent.TimeUnit.SECONDS;
        when(registro.reservar(recurso)).thenReturn(intencao);
        when(registro.vigente(intencao)).thenReturn(true);
        when(integracoes.observar(intencao)).thenAnswer(chamada -> {
            observando.countDown();
            org.junit.jupiter.api.Assertions.assertTrue(observando.await(5, segundos));
            return confirmado;
        });
        when(registro.confirmar(intencao, confirmado)).thenReturn(true, false);

        var pool = java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            var a = pool.submit(() -> executor.executar(ALVO, Tipo.INTEGRACAO, recurso.referencia()));
            var b = pool.submit(() -> executor.executar(ALVO, Tipo.INTEGRACAO, recurso.referencia()));
            assertEquals(java.util.Set.of(Resultado.CONFIRMADO, Resultado.RECONCILIACAO),
                    java.util.Set.of(a.get(8, segundos), b.get(8, segundos)));
            verify(integracoes, never()).retirar(intencao);
            verify(integracoes, org.mockito.Mockito.times(2)).observar(intencao);
        } finally {
            pool.shutdownNow();
            org.junit.jupiter.api.Assertions.assertTrue(pool.awaitTermination(8, segundos));
        }
    }
}
