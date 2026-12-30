package com.empresa.erp.core.persistencia.plataforma.config;

import static org.junit.jupiter.api.Assertions.*;
import static com.empresa.erp.core.persistencia.plataforma.config.InventarioHistoricoFlywayPiloto.*;

import java.nio.charset.StandardCharsets;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.util.Map;
import org.junit.jupiter.api.Test;

class InventarioHistoricoFlywayPilotoTest {
    @Test
    void separaAusenciaComprovadaDeHistoricoParcialERejeitaAlteracao() throws Exception {
        var chaves = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
        var alvo = new Alvo("isolado", "mysql-a", "erp_central", Trilha.PLATAFORMA);
        var manifesto = Map.of("1", new Esperada("V0001__base.sql", -123, "a".repeat(64)),
                "2", new Esperada("V0002__eventos.sql", 456, "b".repeat(64)));
        for (String classe : new String[]{"COMPLETO", "PARCIAL"}) {
            byte[] dados = ("dpt-historico-flyway-v1|isolado|mysql-a|erp_central|PLATAFORMA|" + classe
                    + "\n1|1|V0001__base.sql|-123|SUCCESS\n").getBytes(StandardCharsets.US_ASCII);
            var assinador = Signature.getInstance("Ed25519");
            assinador.initSign(chaves.getPrivate());
            assinador.update(dados);
            byte[] assinatura = assinador.sign();
            var resultado = conferir(dados, assinatura, chaves.getPublic(), alvo, manifesto);
            assertEquals(Resultado.APLICADA, resultado.get("1"));
            assertEquals(classe.equals("COMPLETO") ? Resultado.AUSENTE_COMPROVADA : Resultado.EVIDENCIA_INSUFICIENTE,
                    resultado.get("2"));
            assertThrows(IllegalArgumentException.class,
                    () -> conferir(dados, assinatura, chaves.getPublic(),
                            new Alvo("outro", "mysql-a", "erp_central", Trilha.PLATAFORMA), manifesto));
            dados[0] ^= 1;
            assertThrows(IllegalArgumentException.class, () -> conferir(dados, assinatura, chaves.getPublic(), alvo, manifesto));
        }
    }

    @org.junit.jupiter.api.Tag("integracao-interna")
    @Test
    void sha256DosBytesEmpacotadosDetectaTrocaMesmoComMesmoChecksumDeManifesto() throws Exception {
        String script = "V0001__create_platform_schema.sql";
        byte[] arquivo;
        try (var recurso = getClass().getResourceAsStream("/db/migration-platform/" + script)) {
            assertNotNull(recurso);
            arquivo = recurso.readAllBytes();
        }
        String hash = java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(arquivo));
        var manifesto = Map.of("1", new Esperada(script, 123, hash));
        assertDoesNotThrow(() -> conferirArtefatos(manifesto, Map.of(script, arquivo)));
        byte[] alterado = arquivo.clone();
        alterado[alterado.length - 1] ^= 1;
        assertThrows(IllegalArgumentException.class, () -> conferirArtefatos(manifesto, Map.of(script, alterado)));
        assertThrows(IllegalArgumentException.class, () -> conferirArtefatos(manifesto, Map.of()));
    }
}
