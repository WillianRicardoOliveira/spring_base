package com.empresa.erp.core.tenant.conexao;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.empresa.erp.domain.plataforma.tenant.service.PosseManutencaoTenantRepository.Chave;
import com.empresa.erp.domain.plataforma.tenant.service.PosseManutencaoTenantRepository.IntencaoObservada;

class ReciboRestauracaoAssinadoTest {
    private final UUID despacho = UUID.randomUUID();
    private final byte[] requisicao = requisicao("djE", 27);
    private final IntencaoObservada original = intencao(1, despacho, "RESTAURACAO");

    @Test
    void confirmaApenasOReciboDaIntencaoOriginal() throws Exception {
        var par = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
        var recibo = assinar(par, original, requisicao);
        var verificador = new ReciboRestauracaoAssinado(par.getPublic(), id -> recibo);

        assertEquals(ReciboRestauracaoAssinado.sha256(recibo.dados()), verificador.confirmar(original));
        assertNull(verificador.confirmar(intencao(2, despacho, "RESTAURACAO")));
        assertNull(verificador.confirmar(intencao(1, UUID.randomUUID(), "RESTAURACAO")));
        assertNull(verificador.confirmar(intencao(1, despacho, "APLICACAO")));
    }

    @Test
    void rejeitaVersaoOuDestinoDiferenteMesmoComAssinaturaValida() throws Exception {
        var par = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
        for (byte[] divergente : new byte[][] {requisicao("djI", 27), requisicao("djE", 28)}) {
            var recibo = assinar(par, original, divergente);
            assertNull(new ReciboRestauracaoAssinado(par.getPublic(), id -> recibo).confirmar(original));
        }
    }

    @Test
    void rejeitaAssinaturaAdulterada() throws Exception {
        var par = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
        var recibo = assinar(par, original, requisicao);
        recibo.assinatura()[0] ^= 1;
        assertNull(new ReciboRestauracaoAssinado(par.getPublic(), id -> recibo).confirmar(original));
    }

    private IntencaoObservada intencao(long tenant, UUID id, String etapa) {
        return new IntencaoObservada(new Chave(tenant, 2, 9), id, 3, 5, etapa,
                ReciboRestauracaoAssinado.sha256(requisicao), "a".repeat(64));
    }

    private static byte[] requisicao(String versao, long destino) {
        return String.join("\n", "dpt-restauracao-requisicao-v1", "VERSIONADO", versao, "b".repeat(64),
                "1", Long.toString(destino), "f722d589-493d-480e-aad7-e045a819aeb2", "tenant_candidato")
                .getBytes(StandardCharsets.UTF_8);
    }

    private static ReciboRestauracaoAssinado.Recibo assinar(KeyPair par, IntencaoObservada intencao,
            byte[] requisicao) throws Exception {
        byte[] dados = ReciboRestauracaoAssinado.conteudo(intencao, requisicao);
        var assinador = Signature.getInstance("Ed25519");
        assinador.initSign(par.getPrivate());
        assinador.update(dados);
        return new ReciboRestauracaoAssinado.Recibo(dados, assinador.sign());
    }
}
