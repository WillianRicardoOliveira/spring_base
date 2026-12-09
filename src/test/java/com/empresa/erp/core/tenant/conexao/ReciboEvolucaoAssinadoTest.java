package com.empresa.erp.core.tenant.conexao;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.empresa.erp.domain.plataforma.tenant.service.PosseManutencaoTenantRepository.Chave;
import com.empresa.erp.domain.plataforma.tenant.service.PosseManutencaoTenantRepository.IntencaoObservada;

class ReciboEvolucaoAssinadoTest {
    @Test
    void vinculaIntencaoEDigestObservadoSemConfundirRevisaoAtualComDespacho() {
        var despacho = UUID.randomUUID();
        var intencao = intencao(1, 2, 4, despacho, 5, 3, "b");
        String historico = "c".repeat(64);
        byte[] prefixo = ReciboEvolucaoAssinado.prefixo(intencao);
        byte[] dados = Arrays.copyOf(prefixo, prefixo.length + 64);
        System.arraycopy(historico.getBytes(StandardCharsets.US_ASCII), 0, dados, prefixo.length, 64);

        assertTrue(ReciboEvolucaoAssinado.conteudoCorresponde(intencao, dados, historico));
        assertTrue(ReciboEvolucaoAssinado.conteudoCorresponde(intencao(1, 2, 8, despacho, 5, 3, "b"), dados, historico));
        assertFalse(ReciboEvolucaoAssinado.conteudoCorresponde(intencao, dados, "d".repeat(64)));
        assertFalse(ReciboEvolucaoAssinado.conteudoCorresponde(intencao(2, 2, 4, despacho, 5, 3, "b"), dados, historico));
        assertFalse(ReciboEvolucaoAssinado.conteudoCorresponde(intencao(1, 3, 4, despacho, 5, 3, "b"), dados, historico));
        assertFalse(ReciboEvolucaoAssinado.conteudoCorresponde(intencao(1, 2, 4, UUID.randomUUID(), 5, 3, "b"), dados, historico));
        assertFalse(ReciboEvolucaoAssinado.conteudoCorresponde(intencao(1, 2, 4, despacho, 6, 3, "b"), dados, historico));
        assertFalse(ReciboEvolucaoAssinado.conteudoCorresponde(intencao(1, 2, 4, despacho, 5, 4, "b"), dados, historico));
        assertFalse(ReciboEvolucaoAssinado.conteudoCorresponde(intencao(1, 2, 4, despacho, 5, 3, "d"), dados, historico));
    }

    private static IntencaoObservada intencao(long tenant, long operacao, long revisao, UUID despacho,
            long geracao, long revisaoDespacho, String destino) {
        return new IntencaoObservada(new Chave(tenant, operacao, revisao), despacho, geracao, revisaoDespacho,
                "APLICACAO", "a".repeat(64), destino.repeat(64));
    }
}
