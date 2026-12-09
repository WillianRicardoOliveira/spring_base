package com.empresa.erp.domain.plataforma.tenant.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

class ReativacaoTenantServiceTest {

    private static final ReativacaoTenantCatalogo.Intencao INTENCAO =
            new ReativacaoTenantCatalogo.Intencao(10, 3, 20, 4, 5, 2);

    private final ReativacaoTenantCatalogo catalogo = mock(ReativacaoTenantCatalogo.class);
    private final AberturaEmissaoReativacaoPort abertura = mock(AberturaEmissaoReativacaoPort.class);
    private final ReativacaoTenantService servico = new ReativacaoTenantService(catalogo, new ObjectProvider<>() {
        @Override
        public AberturaEmissaoReativacaoPort getObject() {
            return abertura;
        }
    });

    @Test
    void mantemBloqueadoSemProntidaoEmpresarialConfirmada() {
        when(catalogo.admitir(10, 3)).thenReturn(INTENCAO);

        assertEquals(ReativacaoTenantService.Resultado.PENDENTE, servico.reativar(10, 3));

        var ordem = inOrder(catalogo, abertura);
        ordem.verify(catalogo).admitir(10, 3);
        ordem.verify(abertura).confirmarProntidaoEAbrir(INTENCAO);
        verifyNoMoreInteractions(catalogo, abertura);
    }

    @Test
    void retomaComMesmaIntencaoAposCheckpointNaoConfirmado() {
        when(catalogo.admitir(10, 3)).thenReturn(INTENCAO, INTENCAO, null);
        when(abertura.confirmarProntidaoEAbrir(INTENCAO)).thenReturn(true);
        when(catalogo.concluir(INTENCAO)).thenReturn(false, true);
        when(catalogo.jaConcluida(10, 3)).thenReturn(true);

        assertEquals(ReativacaoTenantService.Resultado.PENDENTE, servico.reativar(10, 3));
        assertEquals(ReativacaoTenantService.Resultado.REATIVADO, servico.reativar(10, 3));
        assertEquals(ReativacaoTenantService.Resultado.REATIVADO, servico.reativar(10, 3));

        var ordem = inOrder(catalogo, abertura);
        for (int tentativa = 0; tentativa < 2; tentativa++) {
            ordem.verify(catalogo).admitir(10, 3);
            ordem.verify(abertura).confirmarProntidaoEAbrir(INTENCAO);
            ordem.verify(catalogo).concluir(INTENCAO);
        }
        ordem.verify(catalogo).admitir(10, 3);
        ordem.verify(catalogo).jaConcluida(10, 3);
        verifyNoMoreInteractions(catalogo, abertura);
    }

    @Test
    void revisaoObsoletaNaoAbreEmissao() {
        assertEquals(ReativacaoTenantService.Resultado.INELEGIVEL, servico.reativar(10, 2));
        verifyNoInteractions(abertura);
    }
}
