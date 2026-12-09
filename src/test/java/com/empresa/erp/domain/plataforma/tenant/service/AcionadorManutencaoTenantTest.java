package com.empresa.erp.domain.plataforma.tenant.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.empresa.erp.domain.plataforma.tenant.service.AcionadorManutencaoTenant.PlanoEvolucao;
import com.empresa.erp.domain.plataforma.tenant.service.AcionadorManutencaoTenant.Resultado;
import com.empresa.erp.domain.plataforma.tenant.service.PosseManutencaoTenantRepository.Chave;
import com.empresa.erp.domain.plataforma.tenant.service.PosseManutencaoTenantRepository.Posse;

class AcionadorManutencaoTenantTest {
    private final PosseManutencaoTenantRepository catalogo = mock(PosseManutencaoTenantRepository.class);
    private final AcionadorManutencaoTenant acionador = new AcionadorManutencaoTenant(catalogo);
    private final Posse posse = new Posse(new Chave(1, 2, 3), UUID.randomUUID(), 1, "APLICACAO");
    private final PlanoEvolucao plano = new PlanoEvolucao(posse, "tenant_isolado", "11", "12",
            "a".repeat(64), "b".repeat(64));

    @Test
    void restauraCheckpointSomentePeloDespachoOriginal() {
        var despacho = UUID.randomUUID();
        var chave = posse.chave();
        var revisada = new Chave(chave.tenant(), chave.operacao(), chave.revisao() + 1);
        when(catalogo.verificadorRestauracaoDisponivel()).thenReturn(true);
        when(catalogo.expirarRestauracao(chave, despacho)).thenReturn(true);
        when(catalogo.reconciliarRestauracao(revisada, despacho)).thenReturn(true);

        assertEquals(Resultado.CHECKPOINT, acionador.retomarRestauracao(chave, despacho));
        verify(catalogo).reconciliarRestauracao(chave, despacho);
        verify(catalogo).reconciliarRestauracao(revisada, despacho);
        verify(catalogo, never()).reconciliar(any(), any());
        verify(catalogo, never()).registrarIntencao(any(), any(), any(), any());
    }

    @Test
    void recusaRetomadaDeRestauracaoSemVerificadorDaEtapa() {
        var despacho = UUID.randomUUID();

        assertEquals(Resultado.INELEGIVEL, acionador.retomarRestauracao(posse.chave(), despacho));
        verify(catalogo, never()).expirarRestauracao(any(), any());
        verify(catalogo, never()).reconciliarRestauracao(any(), any());
    }

    @Test
    void recusaDespachoSemObservadorObrigatorio() {
        var executor = mock(AcionadorManutencaoTenant.Evolucao.class);

        assertEquals(Resultado.INELEGIVEL, acionador.evoluir(posse, plano, executor));
        verify(catalogo, never()).registrarIntencao(any(), any(), any(), any());
        verify(executor, never()).aplicar(any(), any(), any());
    }

    @Test
    void falhaDePersistenciaDoCheckpointImpedeConclusao() {
        when(catalogo.observadorEvolucaoDisponivel()).thenReturn(true);
        when(catalogo.verificadorDisponivel()).thenReturn(true);
        when(catalogo.registrarIntencao(eq(posse), any(), eq(plano.digest()), eq(plano.atestado())))
                .thenReturn(true);
        when(catalogo.despachoVigente(any(), any())).thenReturn(true);
        var executor = mock(AcionadorManutencaoTenant.Evolucao.class);
        String recibo = "d".repeat(64);
        when(executor.aplicar(eq(plano), any(), any())).thenReturn(recibo);
        when(catalogo.autenticarRecibo(any(), eq(recibo))).thenReturn(true);
        when(catalogo.confirmarEfeito(any(), any(), eq(recibo)))
                .thenThrow(new IllegalStateException("Falha na persistencia do checkpoint"));

        org.junit.jupiter.api.Assertions.assertThrows(IllegalStateException.class,
                () -> acionador.evoluir(posse, plano, executor));
        verify(catalogo, never()).concluirEvolucaoValidada(any(), any(), any());
    }

    @Test
    void reciboIncompativelNaoCriaCheckpointNemConcluiOperacao() {
        when(catalogo.observadorEvolucaoDisponivel()).thenReturn(true);
        when(catalogo.verificadorDisponivel()).thenReturn(true);
        when(catalogo.registrarIntencao(eq(posse), any(), eq(plano.digest()), eq(plano.atestado())))
                .thenReturn(true);
        when(catalogo.despachoVigente(any(), any())).thenReturn(true);
        var executor = mock(AcionadorManutencaoTenant.Evolucao.class);
        String recibo = "d".repeat(64);
        when(executor.aplicar(eq(plano), any(), any())).thenReturn(recibo);

        assertEquals(Resultado.RECONCILIACAO, acionador.evoluir(posse, plano, executor));
        verify(catalogo).autenticarRecibo(any(), eq(recibo));
        verify(catalogo, never()).confirmarEfeito(any(), any(), any());
        verify(catalogo, never()).concluirEvolucaoValidada(any(), any(), any());
    }

    @Test
    void falhaIndeterminadaPreservaDespachoSemCriarCheckpoint() {
        when(catalogo.observadorEvolucaoDisponivel()).thenReturn(true);
        when(catalogo.verificadorDisponivel()).thenReturn(true);
        when(catalogo.registrarIntencao(eq(posse), any(), eq(plano.digest()), eq(plano.atestado())))
                .thenReturn(true, false);
        when(catalogo.despachoVigente(any(), any())).thenReturn(true);
        var executor = mock(AcionadorManutencaoTenant.Evolucao.class);
        when(executor.aplicar(eq(plano), any(), any())).thenThrow(new IllegalStateException("Efeito indeterminado"));

        assertEquals(Resultado.RECONCILIACAO, acionador.evoluir(posse, plano, executor));
        assertEquals(Resultado.INELEGIVEL, acionador.evoluir(posse, plano, executor));
        verify(executor).aplicar(eq(plano), any(), any());
        verify(catalogo, never()).confirmarEfeito(any(), any(), any());
    }

    @Test
    void repeteConclusaoConfirmadaSemAlterarOperacao() {
        var despacho = UUID.randomUUID();
        when(catalogo.conclusaoEvolucaoConfirmada(posse.chave(), despacho)).thenReturn(true);

        assertEquals(Resultado.CONCLUIDA, acionador.retomarConclusaoEvolucao(posse.chave(), despacho));
        verify(catalogo, never()).retomarConclusaoEvolucao(any(), any());
        verify(catalogo, never()).encaminharConclusaoExpirada(any(), any());
        verify(catalogo, never()).registrarIntencao(any(), any(), any(), any());
    }

    @Test
    void checkpointExpiradoSegueParaReconciliacaoSemRedespacho() {
        var despacho = UUID.randomUUID();

        assertEquals(Resultado.RECONCILIACAO, acionador.retomarConclusaoEvolucao(posse.chave(), despacho));
        verify(catalogo).encaminharConclusaoExpirada(posse.chave(), despacho);
        verify(catalogo, never()).registrarIntencao(any(), any(), any(), any());
    }

    @Test
    void retomaConclusaoSemAdquirirNovaPosseOuRegistrarIntencao() {
        var despacho = UUID.randomUUID();
        when(catalogo.verificadorDisponivel()).thenReturn(true);
        when(catalogo.retomarConclusaoEvolucao(posse.chave(), despacho)).thenReturn(true);

        assertEquals(Resultado.CONCLUIDA, acionador.retomarConclusaoEvolucao(posse.chave(), despacho));
        verify(catalogo, never()).adquirirEvolucao(any(), any(), org.mockito.ArgumentMatchers.anyInt());
        verify(catalogo, never()).registrarIntencao(any(), any(), any(), any());
    }

    @Test
    void retomadaConciliaDespachoOriginalNaRevisaoAposExpiracao() {
        var chave = posse.chave();
        var revisada = new Chave(chave.tenant(), chave.operacao(), chave.revisao() + 1);
        var despacho = UUID.randomUUID();
        when(catalogo.verificadorDisponivel()).thenReturn(true);
        when(catalogo.expirarEvolucao(chave, despacho)).thenReturn(true);
        when(catalogo.reconciliar(revisada, despacho)).thenReturn(true);

        assertEquals(Resultado.CHECKPOINT, acionador.retomarEvolucao(chave, despacho));
        verify(catalogo, never()).registrarIntencao(any(), any(), any(), any());
        verify(catalogo).reconciliar(chave, despacho);
        verify(catalogo).reconciliar(revisada, despacho);
    }

    @Test
    void rejeitaDespachoObsoletoAntesDoEfeito() {
        when(catalogo.observadorEvolucaoDisponivel()).thenReturn(true);
        when(catalogo.verificadorDisponivel()).thenReturn(true);
        when(catalogo.registrarIntencao(eq(posse), any(), eq(plano.digest()), eq(plano.atestado())))
                .thenReturn(true);
        var executor = mock(AcionadorManutencaoTenant.Evolucao.class);

        assertEquals(Resultado.RECONCILIACAO, acionador.evoluir(posse, plano, executor));
        verify(executor, never()).aplicar(any(), any(), any());
        verify(catalogo, never()).confirmarEfeito(any(), any(), any());
    }

    @Test
    void checkpointPerdidoNaoRedespachaQuandoIntencaoJaExiste() {
        when(catalogo.observadorEvolucaoDisponivel()).thenReturn(true);
        when(catalogo.verificadorDisponivel()).thenReturn(true);
        when(catalogo.registrarIntencao(eq(posse), any(), eq(plano.digest()), eq(plano.atestado())))
                .thenReturn(true, false);
        when(catalogo.despachoVigente(any(), any())).thenReturn(true);
        String recibo = "c".repeat(64);
        when(catalogo.autenticarRecibo(any(), eq(recibo))).thenReturn(true);
        var executor = mock(AcionadorManutencaoTenant.Evolucao.class);
        when(executor.aplicar(eq(plano), any(), any())).thenReturn(recibo);

        assertEquals(Resultado.RECONCILIACAO, acionador.evoluir(posse, plano, executor));
        assertEquals(Resultado.INELEGIVEL, acionador.evoluir(posse, plano, executor));
        verify(executor).aplicar(eq(plano), any(), any());
    }

    @Test
    void retomadaSemHistoricoAtualNaoConcluiNemRegistraNovoDespacho() {
        var despacho = UUID.randomUUID();
        var chave = posse.chave();
        when(catalogo.conclusaoEvolucaoConfirmada(chave, despacho)).thenReturn(false);
        when(catalogo.retomarConclusaoEvolucao(chave, despacho)).thenReturn(false);

        assertEquals(Resultado.RECONCILIACAO, acionador.retomarConclusaoEvolucao(chave, despacho));
        verify(catalogo).retomarConclusaoEvolucao(chave, despacho);
        verify(catalogo, never()).registrarIntencao(any(), any(), any(), any());
        verify(catalogo, never()).confirmarEfeito(any(), any(), any());
        verify(catalogo, never()).concluirEvolucaoValidada(any(), any(), any());
    }
}
