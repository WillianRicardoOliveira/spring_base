package com.empresa.erp.domain.plataforma.tenant.service;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import org.junit.jupiter.api.Test;

import com.empresa.erp.domain.plataforma.tenant.service.EvidenciaEncerramentoTenantPort.Alvo;
import com.empresa.erp.domain.plataforma.tenant.service.EvidenciasEncerramentoAssinadas.Registro;

import tools.jackson.databind.json.JsonMapper;

class EvidenciasEncerramentoAssinadasTest {

    private static final Alvo ALVO = new Alvo(1, 2, 3, 4, 5, 6, 7, 8);
    private static final Instant AGORA = Instant.parse("2026-12-07T12:00:00Z");
    private static final String FINALIDADE = "dpt-encerramento-inventario-v1";
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Test
    void inventarioSoAceitaAssinaturaDoEscopoEJanelaVigente() throws Exception {
        var chaves = KeyPairGenerator.getInstance("Ed25519");
        var inventario = chaves.generateKeyPair();
        var drenagem = chaves.generateKeyPair();
        assertNotNull(fontes(assinar(inventario, FINALIDADE, 30), inventario, drenagem).observarInventario(ALVO));
        assertNull(fontes(assinar(drenagem, FINALIDADE, 30), inventario, drenagem).observarInventario(ALVO));
        assertNull(fontes(assinar(inventario, FINALIDADE, 0), inventario, drenagem).observarInventario(ALVO));
        assertNull(fontes(assinar(inventario, "dpt-encerramento-drenagem-v1", 30), inventario, drenagem)
                .observarInventario(ALVO));
    }

    @Test
    void provaDeRevisaoAnteriorNaoEReaproveitada() throws Exception {
        var chaves = KeyPairGenerator.getInstance("Ed25519");
        var inventario = chaves.generateKeyPair();
        var drenagem = chaves.generateKeyPair();
        assertNull(fontes(assinar(inventario, FINALIDADE, 30), inventario, drenagem)
                .observarInventario(new Alvo(1, 2, 3, 4, 6, 6, 7, 8)));
    }

    private static EvidenciasEncerramentoAssinadas fontes(Registro registro, KeyPair inventario, KeyPair drenagem) {
        return new EvidenciasEncerramentoAssinadas(alvo -> registro, inventario.getPublic(),
                alvo -> null, drenagem.getPublic(), Clock.fixed(AGORA, ZoneOffset.UTC));
    }

    private static Registro assinar(KeyPair chaves, String finalidade, long validade) throws Exception {
        var evidencia = new ConfiguracaoEvidenciaEncerramentoTenant.Inventario(ALVO, true, java.util.List.of());
        var registro = new EvidenciasEncerramentoAssinadas.RegistroInventario(finalidade,
                AGORA.minusSeconds(30).getEpochSecond(), AGORA.plusSeconds(validade).getEpochSecond(), evidencia);
        byte[] dados = JSON.writeValueAsBytes(registro);
        var assinatura = Signature.getInstance("Ed25519");
        assinatura.initSign(chaves.getPrivate());
        assinatura.update(dados);
        return new Registro(dados, assinatura.sign());
    }
}
