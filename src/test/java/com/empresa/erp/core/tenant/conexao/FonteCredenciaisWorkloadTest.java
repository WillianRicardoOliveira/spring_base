package com.empresa.erp.core.tenant.conexao;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Duration;

import org.junit.jupiter.api.Test;

import com.empresa.erp.core.tenant.conexao.FonteCredenciaisTenantGerenciadasPort.Escopo;
import com.empresa.erp.core.tenant.conexao.FonteCredenciaisWorkload.Autorizacao;
import com.empresa.erp.core.tenant.conexao.FonteCredenciaisWorkload.Cliente;

class FonteCredenciaisWorkloadTest {

    private final Cliente cliente = mock(Cliente.class);
    private final ResolvedorCredencialBancoTenantPort runtime =
            new FonteCredenciaisWorkload(cliente, Duration.ofSeconds(1)).obter(Escopo.RUNTIME);

    @Test
    void autorizacaoPorVersaoNaoLeSegredoNemMantemCache() {
        when(cliente.confirmar(eq(Escopo.RUNTIME), eq("fixture-a"), eq("v1"), anyLong()))
                .thenReturn(new Autorizacao(Escopo.RUNTIME, "fixture-a", "v1", true),
                        new Autorizacao(Escopo.RUNTIME, "fixture-a", "v1", false));

        assertTrue(runtime.confirmarAutorizacao("fixture-a", "v1"));
        assertFalse(runtime.confirmarAutorizacao("fixture-a", "v1"));
        verify(cliente, never()).lerVigenteAutorizada(eq(Escopo.RUNTIME), eq("fixture-a"), anyLong());
    }

    @Test
    void escopoDivergenteFalhaSemExporDetalhes() {
        when(cliente.confirmar(eq(Escopo.RUNTIME), eq("fixture-a"), eq("v1"), anyLong()))
                .thenReturn(new Autorizacao(Escopo.REVOGACAO, "fixture-a", "v1", true));

        var falha = assertThrows(IllegalStateException.class, () -> runtime.confirmarAutorizacao("fixture-a", "v1"));
        assertFalse(falha.getMessage().contains("fixture-a"));
        assertNull(falha.getCause());
    }

    @Test
    void rejeitaVersaoOuReferenciaDivergenteSemTentarOutraFonte() {
        when(cliente.confirmar(eq(Escopo.RUNTIME), eq("fixture-a"), eq("v2"), anyLong()))
                .thenReturn(new Autorizacao(Escopo.RUNTIME, "fixture-b", "v1", true));
        assertThrows(IllegalStateException.class, () -> runtime.confirmarAutorizacao("fixture-a", "v2"));
        verify(cliente, never()).lerVigenteAutorizada(eq(Escopo.RUNTIME), eq("fixture-a"), anyLong());
    }

    @Test
    void indisponibilidadeNaoAutorizaVersaoAntesAceita() {
        when(cliente.confirmar(eq(Escopo.RUNTIME), eq("fixture-a"), eq("v1"), anyLong()))
                .thenReturn(new Autorizacao(Escopo.RUNTIME, "fixture-a", "v1", true))
                .thenThrow(new IllegalStateException("segredo-ficticio"));
        assertTrue(runtime.confirmarAutorizacao("fixture-a", "v1"));
        var falha = assertThrows(IllegalStateException.class, () -> runtime.confirmarAutorizacao("fixture-a", "v1"));
        assertFalse(falha.getMessage().contains("segredo-ficticio"));
        assertNull(falha.getCause());
    }
}
