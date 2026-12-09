package com.empresa.erp.domain.plataforma.tenant.service;

import static org.junit.jupiter.api.Assertions.*;

import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.empresa.erp.domain.plataforma.tenant.service.AutorizacoesEfetivasRecuperacao.*;

class AutorizacoesEfetivasRecuperacaoTest {
    @Test
    void exigeIgualdadeDeEscopoSuperficiesEConcessoes() {
        var marco = new ControleReconciliacaoSegurancaTenant.Marco(1, 2, 3, 4, 0, UUID.randomUUID());
        var escopo = new Escopo(marco, 3, UUID.randomUUID());
        var completa = EnumSet.allOf(Superficie.class);
        var organizacao = new Abrangencia(Tipo.ORGANIZACAO, 7);
        var primeira = new Concessao(1, 7, 2, 3, "ACESSO_PERFIL_LISTAR", Superficie.ORGANIZACAO,
                organizacao, organizacao);
        var segunda = new Concessao(1, 7, 2, 5, "ACESSO_EMPRESA_LISTAR", Superficie.RECURSO,
                organizacao, new Abrangencia(Tipo.EMPRESA, 8));
        var esperada = new Leitura(escopo, true, completa, List.of(primeira, segunda));
        assertTrue(AutorizacoesEfetivasRecuperacao.conferem(esperada,
                new Leitura(escopo, true, completa, List.of(segunda, primeira))));
        assertFalse(AutorizacoesEfetivasRecuperacao.conferem(esperada,
                new Leitura(escopo, true, completa, List.of(primeira))));
        assertFalse(AutorizacoesEfetivasRecuperacao.conferem(esperada,
                new Leitura(escopo, false, completa, esperada.concessoes())));
        assertFalse(AutorizacoesEfetivasRecuperacao.conferem(esperada,
                new Leitura(escopo, true, Set.of(Superficie.ORGANIZACAO), esperada.concessoes())));
        assertFalse(AutorizacoesEfetivasRecuperacao.conferem(esperada,
                new Leitura(new Escopo(marco, 4, escopo.instancia()), true, completa, esperada.concessoes())));
    }
}
