package com.empresa.erp.domain.acesso.usuarioSessao.service;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.Test;

import com.empresa.erp.domain.plataforma.tenant.service.DiarioRevogacaoTenant;

class ProdutorLogoutTenantTest {

    private final DiarioRevogacaoTenant diario = mock(DiarioRevogacaoTenant.class);
    private final ProdutorLogoutTenant.Assinador assinador = mock(ProdutorLogoutTenant.Assinador.class);
    private final ProdutorLogoutTenant produtor = new ProdutorLogoutTenant(diario, assinador);

    @Test
    void recuperacaoDoLotePreservaOperadorDistintoDoTitular() {
        when(diario.registrar(any(), any())).thenReturn(java.util.OptionalLong.of(11));
        var reservado = produtor.reservar(1, 2, 3, 4, 5);
        when(diario.listarLogoutPendente(1, 0, 8)).thenReturn(
                java.util.List.of(new DiarioRevogacaoTenant.LogoutPendente(11, 2, 3, 4, 5, reservado.id(), reservado.digest())));
        byte[] assinatura = {1};
        when(assinador.recibo(any(), any())).thenReturn(assinatura);
        when(diario.reconciliar(eq(reservado), eq(produtor.recibo(reservado)), eq(assinatura))).thenReturn(true);

        var lote = produtor.recuperarPagina(1, 0, 8, evento -> {
            org.junit.jupiter.api.Assertions.assertEquals(reservado, evento);
            return ProdutorLogoutTenant.LeituraRecibo.valido(evento, produtor.recibo(evento));
        });
        org.junit.jupiter.api.Assertions.assertEquals(1, lote.confirmados());
        verify(diario).registrar(eq(reservado), any());
    }

    @Test
    void falhaNoPrimeiroCheckpointNaoRetemOsDemaisItensDaPagina() {
        when(diario.registrar(any(), any())).thenReturn(java.util.OptionalLong.of(11));
        var primeiro = produtor.reservar(1, 2, 3, 4);
        var segundo = produtor.reservar(1, 2, 5, 4);
        when(diario.listarLogoutPendente(1, 0, 2)).thenReturn(java.util.List.of(
                new DiarioRevogacaoTenant.LogoutPendente(11, 2, 3, 4, 2, primeiro.id(), primeiro.digest()),
                new DiarioRevogacaoTenant.LogoutPendente(12, 2, 5, 4, 2, segundo.id(), segundo.digest())));
        when(diario.reconciliar(eq(primeiro), any(), any())).thenThrow(new IllegalStateException("Falha do checkpoint."));
        when(diario.reconciliar(eq(segundo), any(), any())).thenReturn(true);
        when(diario.listarLogoutPendente(1, 12, 2)).thenReturn(java.util.List.of());
        ProdutorLogoutTenant.LeitorRecibo leitor = evento ->
                ProdutorLogoutTenant.LeituraRecibo.valido(evento, produtor.recibo(evento));

        var resultado = produtor.recuperarPagina(1, 0, 2, leitor);
        org.junit.jupiter.api.Assertions.assertEquals(12, resultado.cursor());
        org.junit.jupiter.api.Assertions.assertEquals(1, resultado.falhas());
        org.junit.jupiter.api.Assertions.assertEquals(1, resultado.confirmados());
        org.junit.jupiter.api.Assertions.assertEquals(0, produtor.recuperarPagina(1, 12, 2, leitor).cursor());
    }

    @Test
    void reprocessaPaginaAposFalhaNoCheckpointSemNovaIntencao() {
        when(diario.registrar(any(), any())).thenReturn(java.util.OptionalLong.of(11));
        var reservado = produtor.reservar(1, 2, 3, 4);
        org.mockito.Mockito.clearInvocations(diario);
        var pendencia = new DiarioRevogacaoTenant.LogoutPendente(11, 2, 3, 4, 2, reservado.id(), reservado.digest());
        when(diario.listarLogoutPendente(1, 0, 8)).thenReturn(java.util.List.of(pendencia));
        byte[] prova = {1};
        when(assinador.recibo(any(), any())).thenReturn(prova);
        when(diario.reconciliar(any(), any(), eq(prova)))
                .thenThrow(new IllegalStateException("Falha de checkpoint simulada.")).thenReturn(true);
        ProdutorLogoutTenant.LeitorRecibo leitor = evento -> ProdutorLogoutTenant.LeituraRecibo.valido(evento, produtor.recibo(evento));

        org.junit.jupiter.api.Assertions.assertEquals(0, produtor.recuperarPagina(1, 0, 8, leitor).confirmados());
        var retomada = produtor.recuperarPagina(1, 0, 8, leitor);
        org.junit.jupiter.api.Assertions.assertEquals(1, retomada.confirmados());
        verify(diario, never()).registrar(any(), any());
    }

    @Test
    void rejeitaIntencaoCentralDivergenteAntesDeConsultarRecibo() {
        when(diario.listarLogoutPendente(1, 0, 8)).thenReturn(java.util.List.of(
                new DiarioRevogacaoTenant.LogoutPendente(11, 2, 3, 4, 2,
                        java.util.UUID.randomUUID(), "0".repeat(64))));
        var leitor = mock(ProdutorLogoutTenant.LeitorRecibo.class);
        org.junit.jupiter.api.Assertions.assertEquals(0, produtor.recuperarPagina(1, 0, 8, leitor).confirmados());
        verify(leitor, never()).ler(any());
        verify(diario, never()).reconciliar(any(), any(), any());
    }

    @Test
    void recuperaReciboSemRecriarIntencao() {
        byte[] prova = {1};
        when(assinador.recibo(any(), any())).thenReturn(prova);
        when(diario.reconciliar(any(), any(), eq(prova))).thenReturn(true);
        ProdutorLogoutTenant.LeitorRecibo leitor = evento -> ProdutorLogoutTenant.LeituraRecibo.valido(evento, produtor.recibo(evento));

        assertTrue(produtor.recuperar(1, 2, 3, 4, leitor));
        assertTrue(produtor.recuperar(1, 2, 3, 4, leitor));
        verify(diario, times(2)).reconciliar(any(), any(), eq(prova));
        verify(diario, never()).registrar(any(), any());
    }

    @Test
    void indisponibilidadeNaoMudaOEstadoDaIntencao() {
        assertFalse(produtor.recuperar(1, 2, 3, 4, evento ->
                ProdutorLogoutTenant.LeituraRecibo.semRecibo(ProdutorLogoutTenant.EstadoLeitura.INDISPONIVEL)));
        verify(diario, never()).marcarRevogacaoIndeterminada(any());
        verify(diario, never()).reconciliar(any(), any(), any());
    }

    @Test
    void descartaReciboAusenteOuDivergente() {
        assertFalse(produtor.recuperar(1, 2, 3, 4, evento -> ProdutorLogoutTenant.LeituraRecibo.semRecibo(ProdutorLogoutTenant.EstadoLeitura.AUSENTE)));
        assertFalse(produtor.recuperar(1, 2, 3, 4, evento -> ProdutorLogoutTenant.LeituraRecibo.valido(evento, "0".repeat(64))));
        verify(diario, never()).reconciliar(any(), any(), any());
    }
}
