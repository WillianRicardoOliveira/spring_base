package com.empresa.erp.domain.usuario.service;

import static org.junit.jupiter.api.Assertions.*;

import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.empresa.erp.domain.plataforma.tenant.service.DiarioRevogacaoTenant.Evento;
import com.empresa.erp.domain.plataforma.tenant.service.DiarioRevogacaoTenant.Origem;
import com.empresa.erp.domain.plataforma.tenant.service.DiarioRevogacaoTenant.Tipo;

class EvidenciaAlteracaoCredencialTest {
    @Test
    void recusaIntencaoObsoletaEOEscopoDivergente() {
        Evento original = evento(4);
        assertTrue(EvidenciaAlteracaoCredencial.permiteAlteracao(original, 1, 2, 4));
        assertFalse(EvidenciaAlteracaoCredencial.permiteAlteracao(original, 1, 2, 5));
        assertFalse(EvidenciaAlteracaoCredencial.permiteAlteracao(original, 2, 2, 4));
        assertFalse(EvidenciaAlteracaoCredencial.permiteAlteracao(original, 1, 3, 4));
        assertFalse(EvidenciaAlteracaoCredencial.permiteAlteracao(evento(Long.MAX_VALUE), 1, 2, Long.MAX_VALUE));
    }

    @Test
    void comprovanteExigeIncrementoExatoEVinculoComIntencaoOriginal() {
        Evento original = evento(4);
        String recibo = EvidenciaAlteracaoCredencial.comprovante(original, 5);
        assertTrue(EvidenciaAlteracaoCredencial.comprovanteCorresponde(original, recibo));
        assertFalse(EvidenciaAlteracaoCredencial.comprovanteCorresponde(evento(4), recibo));
        assertThrows(IllegalArgumentException.class, () -> EvidenciaAlteracaoCredencial.comprovante(original, 6));
    }

    @Test
    void recuperaDuasVezesOMesmoReciboESuspendeConfirmacaoQuandoEleDiverge() {
        var diario = org.mockito.Mockito.mock(com.empresa.erp.domain.plataforma.tenant.service.DiarioRevogacaoTenant.class);
        var leitor = org.mockito.Mockito.mock(RecuperacaoAlteracaoCredencialTenant.LeituraAutorizada.class);
        var assinador = org.mockito.Mockito.mock(RecuperacaoAlteracaoCredencialTenant.Assinador.class);
        var recuperacao = new RecuperacaoAlteracaoCredencialTenant(diario, leitor, assinador);
        Evento original = evento(4);
        String digest = EvidenciaAlteracaoCredencial.comprovante(original, 5);
        byte[] prova = {1};
        org.mockito.Mockito.when(diario.consultarAlteracaoCredencial(original.tenant(), original.id()))
                .thenReturn(java.util.Optional.of(original));
        org.mockito.Mockito.when(leitor.ler(original)).thenReturn(java.util.Optional.of(digest),
                java.util.Optional.of(digest), java.util.Optional.of("0".repeat(64)));
        org.mockito.Mockito.when(assinador.recibo(original, digest)).thenReturn(prova);
        org.mockito.Mockito.when(diario.reconciliar(original, digest, prova)).thenReturn(true);

        assertTrue(recuperacao.recuperar(original.tenant(), original.id()));
        assertTrue(recuperacao.recuperar(original.tenant(), original.id()));
        assertFalse(recuperacao.recuperar(original.tenant(), original.id()));
        org.mockito.Mockito.verify(assinador, org.mockito.Mockito.times(2)).recibo(original, digest);
        org.mockito.Mockito.verify(diario, org.mockito.Mockito.times(2)).reconciliar(original, digest, prova);
        org.mockito.Mockito.verify(diario, org.mockito.Mockito.never())
                .registrar(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
    }

    @Test
    void idempotenciaDaIntencaoIncluiOperacaoEscopoAtorERevisao() {
        var operacao = UUID.randomUUID();
        var original = EvidenciaAlteracaoCredencial.intencao(operacao, 1, 2, 2, 4);
        assertEquals(original, EvidenciaAlteracaoCredencial.intencao(operacao, 1, 2, 2, 4));
        assertNotEquals(original.id(), EvidenciaAlteracaoCredencial.intencao(operacao, 1, 2, 9, 4).id());
        assertNotEquals(original.id(), EvidenciaAlteracaoCredencial.intencao(operacao, 1, 2, 2, 5).id());
    }

    @Test
    void exigeRedefinicaoSeRevisaoOuEstadoRestauradoNaoForemComprovados() {
        assertTrue(EvidenciaAlteracaoCredencial.exigeRedefinicaoSegura(3L, 4L, true));
        assertTrue(EvidenciaAlteracaoCredencial.exigeRedefinicaoSegura(4L, null, true));
        assertTrue(EvidenciaAlteracaoCredencial.exigeRedefinicaoSegura(4L, 4L, false));
        assertFalse(EvidenciaAlteracaoCredencial.exigeRedefinicaoSegura(4L, 4L, true));
    }

    private static Evento evento(long revisao) {
        return new Evento(1, UUID.randomUUID(), Tipo.CREDENCIAL_USUARIO, 2, null, null,
                Origem.EMPRESARIAL, null, 2L, null, revisao, "a".repeat(64));
    }
}
