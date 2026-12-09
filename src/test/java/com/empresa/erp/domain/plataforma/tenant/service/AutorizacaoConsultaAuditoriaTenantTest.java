package com.empresa.erp.domain.plataforma.tenant.service;

import static org.junit.jupiter.api.Assertions.*;
import static com.empresa.erp.domain.plataforma.tenant.service.AutorizacaoConsultaAuditoriaTenant.*;

import java.time.Instant;
import java.util.Set;
import org.junit.jupiter.api.Test;

class AutorizacaoConsultaAuditoriaTenantTest {
    static final Instant INICIO = Instant.parse("2026-01-01T00:00:00Z");
    static final Instant FIM = INICIO.plusSeconds(3600);
    static final Consulta CONSULTA = new Consulta(7, Trilha.MANUTENCAO, Finalidade.AUDITORIA,
            INICIO, FIM, Set.of(Campo.RESULTADO), 25);
    static final Escopo ESCOPO = new Escopo(3, 7, Trilha.MANUTENCAO, Finalidade.AUDITORIA,
            INICIO, FIM, Set.of(Campo.RESULTADO), FIM);

    @Test
    void exigeAutoridadeSegregadaVinculadaAoAtorETenant() {
        assertTrue(permite(3, true, true, false, ESCOPO, CONSULTA, INICIO));
        assertFalse(permite(3, true, true, true, ESCOPO, CONSULTA, INICIO));
        assertFalse(permite(3, false, true, false, ESCOPO, CONSULTA, INICIO));
        assertFalse(permite(3, true, false, false, ESCOPO, CONSULTA, INICIO));
        assertFalse(permite(4, true, true, false, ESCOPO, CONSULTA, INICIO));
        assertFalse(permite(3, true, true, false, ESCOPO,
                new Consulta(8, Trilha.MANUTENCAO, Finalidade.AUDITORIA,
                        INICIO, FIM, Set.of(Campo.RESULTADO), 25), INICIO));
        assertFalse(permite(3, true, true, false, ESCOPO, CONSULTA, FIM));
    }

    @Test
    void rejeitaPeriodoFinalidadeECamposForaDaAutorizacao() {
        for (Consulta consulta : java.util.List.of(
                new Consulta(7, Trilha.MANUTENCAO, Finalidade.AUDITORIA, INICIO, FIM.plusSeconds(1),
                        Set.of(Campo.RESULTADO), 25),
                new Consulta(7, Trilha.MANUTENCAO, Finalidade.INCIDENTE, INICIO, FIM, Set.of(Campo.RESULTADO), 25),
                new Consulta(7, Trilha.MANUTENCAO, Finalidade.AUDITORIA, INICIO, FIM, Set.of(Campo.ATOR_ID), 25))) {
            assertFalse(permite(3, true, true, false, ESCOPO, consulta, INICIO));
        }
        assertThrows(IllegalArgumentException.class, () -> new Consulta(7, Trilha.MANUTENCAO,
                Finalidade.AUDITORIA, INICIO, FIM, Set.of(Campo.RESULTADO), 101));
    }
}
