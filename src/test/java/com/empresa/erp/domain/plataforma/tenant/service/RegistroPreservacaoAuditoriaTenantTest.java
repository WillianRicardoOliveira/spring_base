package com.empresa.erp.domain.plataforma.tenant.service;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class RegistroPreservacaoAuditoriaTenantTest {
    @Test
    void ordemRemanescentePrevaleceMesmoSobreInventarioIncompleto() {
        assertEquals(PoliticaRetencaoAuditoriaTenant.Preservacao.ATIVA,
                RegistroPreservacaoAuditoriaTenant.avaliarOrdens(false, true));
    }

    @Test
    void ausenciaLocalNaoComprovaAusenciaAposRestauracao() {
        assertEquals(PoliticaRetencaoAuditoriaTenant.Preservacao.INDETERMINADA,
                RegistroPreservacaoAuditoriaTenant.avaliarOrdens(false, false));
        assertEquals(PoliticaRetencaoAuditoriaTenant.Preservacao.AUSENCIA_COMPROVADA,
                RegistroPreservacaoAuditoriaTenant.avaliarOrdens(true, false));
    }
}
