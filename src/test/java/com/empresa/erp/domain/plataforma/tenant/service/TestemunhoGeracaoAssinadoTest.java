package com.empresa.erp.domain.plataforma.tenant.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.security.KeyPairGenerator;
import java.security.Signature;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;

import com.empresa.erp.domain.plataforma.tenant.service.ReservaGeracaoRecuperacaoTenant.Marco;
import com.empresa.erp.domain.plataforma.tenant.service.TestemunhoGeracaoAssinado.Resposta;

class TestemunhoGeracaoAssinadoTest {

    @Test
    void rejeitaRepeticaoDeRespostaAssinadaParaOutroDesafio() throws Exception {
        var agora = Instant.parse("2026-12-07T13:00:00Z");
        var par = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
        var marco = new Marco(1, UUID.fromString("00000000-0000-0000-0000-000000000003"), 1, 8, 9);
        var anterior = new AtomicReference<Resposta>();
        var transporte = new TestemunhoGeracaoAssinado.Transporte() {
            @Override
            public Resposta consultar(long tenant, UUID desafio) {
                if (anterior.get() != null) {
                    return anterior.get();
                }
                try {
                    var semAssinatura = new Resposta(marco, 0, 0, agora.getEpochSecond(), desafio, new byte[64]);
                    var assinatura = Signature.getInstance("Ed25519");
                    assinatura.initSign(par.getPrivate());
                    assinatura.update(TestemunhoGeracaoAssinado.mensagem((byte) 1, semAssinatura));
                    var resposta = new Resposta(marco, 0, 0, agora.getEpochSecond(), desafio, assinatura.sign());
                    anterior.set(resposta);
                    return resposta;
                } catch (java.security.GeneralSecurityException falha) {
                    throw new AssertionError(falha);
                }
            }

            @Override
            public Resposta confirmar(Marco anterior, Marco reserva, long operacao, long revisao, UUID desafio) {
                throw new AssertionError("O teste nao confirma reservas.");
            }
        };
        var testemunho = new TestemunhoGeracaoAssinado(transporte, par.getPublic(), Clock.fixed(agora, ZoneOffset.UTC));

        assertEquals(marco, testemunho.consultar(1));
        assertNull(testemunho.consultar(1));
        org.junit.jupiter.api.Assertions.assertFalse(testemunho.confirmaDesfechos(marco, 7, 2, "0".repeat(64)));
    }
}
