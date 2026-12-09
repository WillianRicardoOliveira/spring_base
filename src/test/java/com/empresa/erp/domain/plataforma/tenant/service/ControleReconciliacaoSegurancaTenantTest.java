package com.empresa.erp.domain.plataforma.tenant.service;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.EnumSet;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.empresa.erp.domain.plataforma.tenant.service.ControleReconciliacaoSegurancaTenant.Categoria;
import com.empresa.erp.domain.plataforma.tenant.service.ControleReconciliacaoSegurancaTenant.Evidencia;
import com.empresa.erp.domain.plataforma.tenant.service.ControleReconciliacaoSegurancaTenant.Marco;

class ControleReconciliacaoSegurancaTenantTest {

    private static final UUID ANCORA = UUID.fromString("00000000-0000-0000-0000-000000000707");
    private static final Marco RESERVADO = new Marco(1, 2, 3, 14, 20, ANCORA);

    @Test
    void rejeitaRevisaoRegressivaOuIdentidadeRecriadaMesmoComCoberturaCompleta() {
        var vinculo = new ControleReconciliacaoSegurancaTenant.IdentidadeVinculo(10, 12, 14);
        var outro = new ControleReconciliacaoSegurancaTenant.IdentidadeVinculo(10, 12, 15);
        var pisos = java.util.Map.of(vinculo, 3L);
        org.junit.jupiter.api.Assertions.assertFalse(new ControleReconciliacaoSegurancaTenant.RevisoesVinculo(
                pisos, java.util.Map.of(vinculo, 2L)).semRegressao());
        org.junit.jupiter.api.Assertions.assertFalse(new ControleReconciliacaoSegurancaTenant.RevisoesVinculo(
                pisos, java.util.Map.of(outro, 4L)).semRegressao());
        org.junit.jupiter.api.Assertions.assertTrue(new ControleReconciliacaoSegurancaTenant.RevisoesVinculo(
                pisos, java.util.Map.of(vinculo, 4L)).semRegressao());
    }

    @Test
    void sequenciaCompletaNaoSubstituiCoberturaNemResolveIntencaoPendente() {
        var cobertura = EnumSet.allOf(Categoria.class);
        assertTrue(ControleReconciliacaoSegurancaTenant.podeConfirmar(RESERVADO, RESERVADO,
                evidenciar(cobertura, 0, 8, 14)));
        assertFalse(ControleReconciliacaoSegurancaTenant.podeConfirmar(RESERVADO, RESERVADO,
                evidenciar(cobertura, 1, 8, 14)));
        cobertura.remove(Categoria.CREDENCIAIS);
        assertFalse(ControleReconciliacaoSegurancaTenant.podeConfirmar(RESERVADO, RESERVADO,
                evidenciar(cobertura, 0, 8, 14)));
    }

    @Test
    void rejeitaMarcoRegredidoEReutilizacaoDaGeracaoRestaurada() {
        var cobertura = EnumSet.allOf(Categoria.class);
        var regredido = new Marco(1, 2, 3, 13, 19, ANCORA);
        assertFalse(ControleReconciliacaoSegurancaTenant.podeConfirmar(regredido, RESERVADO,
                evidenciar(cobertura, 0, 8, 13)));
        assertFalse(ControleReconciliacaoSegurancaTenant.podeConfirmar(RESERVADO, RESERVADO,
                evidenciar(cobertura, 0, 14, 14)));
    }

    private static Evidencia evidenciar(EnumSet<Categoria> cobertura, long pendentes, long backup, long destino) {
        return new Evidencia(1, 2, 3, backup, destino, 8, 20, ANCORA, "a".repeat(64), 5, ANCORA, cobertura, pendentes, true,
                new ControleReconciliacaoSegurancaTenant.RevisoesVinculo(java.util.Map.of(), java.util.Map.of()));
    }
}
