package com.empresa.erp.domain.plataforma.tenant.service;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.empresa.erp.domain.plataforma.tenant.service.ControlePosseManutencaoTenant.Estado;
import com.empresa.erp.domain.plataforma.tenant.service.ControlePosseManutencaoTenant.Posse;
import com.empresa.erp.domain.plataforma.tenant.service.ControlePosseManutencaoTenant.Situacao;

class ControlePosseManutencaoTenantTest {

    private static final Instant AGORA = Instant.parse("2026-12-07T13:00:00Z");
    private static final UUID EXECUTOR = UUID.fromString("00000000-0000-0000-0000-000000000001");

    @Test
    void expiracaoExigeReconciliacaoSemNovaPosseAutomatica() {
        var posse = new Posse(3, 8, 2, EXECUTOR, "APLICACAO", AGORA);
        var expirada = new Estado(8, Situacao.EM_EXECUCAO, AGORA.plusSeconds(30), posse);
        assertTrue(ControlePosseManutencaoTenant.exigeReconciliacao(expirada, AGORA));
        assertFalse(ControlePosseManutencaoTenant.aceitaCheckpoint(expirada, posse, AGORA));
        assertFalse(ControlePosseManutencaoTenant.podeAdquirir(expirada, 8, AGORA));
        assertFalse(ControlePosseManutencaoTenant.podeAdquirir(
                new Estado(9, Situacao.RECONCILIACAO, AGORA.plusSeconds(30), null), 9, AGORA));
    }

    @Test
    void checkpointExigeTodosOsCamposDaPosseVigente() {
        var expira = AGORA.plusSeconds(10);
        var vigente = new Posse(3, 8, 2, EXECUTOR, "APLICACAO", expira);
        var estado = new Estado(8, Situacao.EM_EXECUCAO, expira, vigente);
        assertTrue(ControlePosseManutencaoTenant.aceitaCheckpoint(estado, vigente, AGORA));
        for (var anterior : java.util.List.of(
                new Posse(4, 8, 2, EXECUTOR, "APLICACAO", expira),
                new Posse(3, 7, 2, EXECUTOR, "APLICACAO", expira),
                new Posse(3, 8, 1, EXECUTOR, "APLICACAO", expira),
                new Posse(3, 8, 2, UUID.randomUUID(), "APLICACAO", expira),
                new Posse(3, 8, 2, EXECUTOR, "DRENAGEM", expira))) {
            assertFalse(ControlePosseManutencaoTenant.aceitaCheckpoint(estado, anterior, AGORA));
        }
    }
}
