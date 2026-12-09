package com.empresa.erp.core.tenant.conexao;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** Contrato reutilizável somente por fixtures do adaptador gerenciado. */
@org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable(named = "DPT_IT_CREDENCIAIS_GERENCIADAS", matches = "true")
public abstract class ContratoResolvedorCredencialGerenciadaTest {

    private static final String REFERENCIA = "fixture-credencial-a";
    private static final String OUTRA = "fixture-credencial-b";
    private static final String ANTERIOR = "versao-a1";
    private static final String ATUAL = "versao-a2";

    protected abstract ResolvedorCredencialBancoTenantPort resolvedor();

    protected abstract void publicar(String referencia, String versao, boolean vigente, boolean autorizada);

    protected abstract void revogar(String referencia, String versao);

    protected abstract void tornarFonteIndisponivel();

    protected abstract void restaurarFonte();

    @Test
    void rotacaoSoPreservaVersaoAnteriorEnquantoExplicitamenteAutorizada() {
        publicar(REFERENCIA, ANTERIOR, true, true);
        publicar(REFERENCIA, ATUAL, true, true);
        var resolvedor = resolvedor();
        assertEquals(ATUAL, resolvedor.resolver(REFERENCIA).orElseThrow().identificadorVersao());
        assertTrue(resolvedor.confirmarAutorizacao(REFERENCIA, ANTERIOR));
        revogar(REFERENCIA, ANTERIOR);
        assertFalse(resolvedor.confirmarAutorizacao(REFERENCIA, ANTERIOR));
        assertTrue(resolvedor.confirmarAutorizacao(REFERENCIA, ATUAL));
    }

    @Test
    void isoladamenteExistenciaDaVersaoNaoConcedeAutorizacao() {
        publicar(REFERENCIA, ATUAL, true, false);
        publicar(OUTRA, ATUAL, true, true);
        var resolvedor = resolvedor();
        assertTrue(resolvedor.resolver(REFERENCIA).isEmpty());
        assertFalse(resolvedor.confirmarAutorizacao(REFERENCIA, ATUAL));
        assertTrue(resolvedor.confirmarAutorizacao(OUTRA, ATUAL));
        assertTrue(resolvedor.resolver("fixture-inexistente").isEmpty());
    }

    @Test
    void indisponibilidadeNaoAutorizaVersaoAnteriormenteConfirmada() {
        publicar(REFERENCIA, ATUAL, true, true);
        var resolvedor = resolvedor();
        assertTrue(resolvedor.confirmarAutorizacao(REFERENCIA, ATUAL));
        tornarFonteIndisponivel();
        var falha = assertThrows(IllegalStateException.class,
                () -> resolvedor.confirmarAutorizacao(REFERENCIA, ATUAL));
        String mensagem = java.util.Objects.toString(falha.getMessage(), "");
        assertFalse(mensagem.contains(REFERENCIA) || mensagem.contains(ATUAL));
        assertThrows(IllegalStateException.class, () -> resolvedor.resolver(REFERENCIA));
        restaurarFonte();
        revogar(REFERENCIA, ATUAL);
        assertFalse(resolvedor.confirmarAutorizacao(REFERENCIA, ATUAL));
    }

    @Test
    void retiradaDaVersaoAtualNaoRestauraAnteriorRevogada() {
        publicar(REFERENCIA, ANTERIOR, true, true);
        publicar(REFERENCIA, ATUAL, true, true);
        revogar(REFERENCIA, ANTERIOR);
        revogar(REFERENCIA, ATUAL);
        var resolvedor = resolvedor();
        assertFalse(resolvedor.confirmarAutorizacao(REFERENCIA, ANTERIOR));
        assertFalse(resolvedor.confirmarAutorizacao(REFERENCIA, ATUAL));
        assertTrue(resolvedor.resolver(REFERENCIA).isEmpty());
    }
}
