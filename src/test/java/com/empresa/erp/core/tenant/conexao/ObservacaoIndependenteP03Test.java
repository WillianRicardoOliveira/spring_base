
package com.empresa.erp.core.tenant.conexao;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.charset.StandardCharsets;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import com.empresa.erp.domain.plataforma.tenant.model.OperacaoProvisionamentoTenantModel.Etapa;
import com.empresa.erp.domain.plataforma.tenant.provisionamento.EfeitosExternosProvisionamentoTenantPort.Identidade;
import com.empresa.erp.domain.plataforma.tenant.provisionamento.EfeitosExternosProvisionamentoTenantPort.EstadoEfeito;

class ObservacaoIndependenteP03Test {
    private static final Instant AGORA = Instant.parse("2026-12-08T13:00:30Z");
    private static final UUID INSTANCIA = UUID.fromString("4a8ac710-f309-11f1-9e36-ecc103c8e41e");
    private static final Identidade ID = new Identidade(9, 1, 2, Etapa.CRIAR_BANCO);

    private static byte[] dados(String modo, String recurso, String despacho, int geracao, String estado,
            boolean completo) {
        return """
                {"operacaoId":9,"tenantId":1,"localizacaoId":2,"servidorId":3,
                 "servidorUuid":"%s","banco":"erp_dpt_p03_a",
                 "referenciaObservador":"origem-obs","contaObservador":"operador@localhost",
                 "comprovacao":"%s","recursoId":%s,"chaveIntencao":%s,"geracaoDespacho":%d,
                 "atestadoEm":"2026-12-08T13:00:00Z","validoAte":"2026-12-08T13:01:00Z",
                 "observacao":{"versao":1,"origem":"inventario-p03","inventarioCompleto":%s,
                  "resultado":"%s","manifestoSha256":"%s"}}
                """.formatted(INSTANCIA, modo, recurso, despacho, geracao, completo, estado, "a".repeat(64))
                .getBytes(StandardCharsets.UTF_8);
    }

    @Test
    void autenticaSomenteEscopoValidoERecusaArquivoAdulterado() throws Exception {
        var chaves = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
        var sign = Signature.getInstance("Ed25519");
        byte[] bytes = dados("INTENCAO", "null", "null", 0, "AUSENTE_CONFIRMADO", true);
        sign.initSign(chaves.getPrivate());
        sign.update(bytes);
        byte[] assinatura = sign.sign();
        var prova = RegistroObservacaoProvisionamento.ArquivoProtegido.verificar(
                bytes, assinatura, chaves.getPublic(), ID, AGORA).orElseThrow();
        var destino = new MetadadosConexaoTenant(1L, 2L, 3L, "dpt-p02.test", 63267,
                "erp_dpt_p03_a", "runtime-a", "20");
        long limite = System.nanoTime() + 1_000_000_000L;
        assertEquals(EstadoEfeito.AUSENTE_CONFIRMADO, AdaptadorObservacaoProvisionamentoMySql.observarAssinada(
                destino, prova, "inventario-p03", INSTANCIA, AGORA, limite));
        assertEquals(EstadoEfeito.INDETERMINADO, AdaptadorObservacaoProvisionamentoMySql.observarAssinada(
                destino, prova, "inventario-p03", new UUID(0, 1), AGORA, limite));
        assertTrue(RegistroObservacaoProvisionamento.ArquivoProtegido.verificar(
                bytes, assinatura, chaves.getPublic(), ID, AGORA.plusSeconds(30)).isEmpty());
        assertTrue(RegistroObservacaoProvisionamento.ArquivoProtegido.verificar(
                bytes, assinatura, chaves.getPublic(), new Identidade(10, 1, 2, Etapa.CRIAR_BANCO), AGORA).isEmpty());
        assertThrows(IllegalStateException.class, () ->
                RegistroObservacaoProvisionamento.ArquivoProtegido.verificar(
                        dados("INTENCAO", "null", "null", 0, "AUSENTE_CONFIRMADO", false),
                        assinatura, chaves.getPublic(), ID, AGORA));
    }

    @Test
    void exigeDespachoNaPropriedadeERecusaInventarioIncompletoMesmoAssinado() throws Exception {
        var chaves = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
        var sign = Signature.getInstance("Ed25519");
        String recurso = "\"0d76107c-f309-11f1-9e36-ecc103c8e41e\"";
        byte[] semDespacho = dados("CRIACAO_CONFIRMADA", recurso, "null", 0, "CONCLUIDO_CONFIRMADO", true);
        sign.initSign(chaves.getPrivate());
        sign.update(semDespacho);
        byte[] assinatura = sign.sign();
        assertThrows(IllegalArgumentException.class, () -> RegistroObservacaoProvisionamento.ArquivoProtegido
                .verificar(semDespacho, assinatura, chaves.getPublic(), ID, AGORA));
        byte[] incompleto = dados("INTENCAO", "null", "null", 0, "AUSENTE_CONFIRMADO", false);
        sign.initSign(chaves.getPrivate());
        sign.update(incompleto);
        var prova = RegistroObservacaoProvisionamento.ArquivoProtegido.verificar(
                incompleto, sign.sign(), chaves.getPublic(), ID, AGORA).orElseThrow();
        var destino = new MetadadosConexaoTenant(1L, 2L, 3L, "dpt-p02.test", 63267,
                "erp_dpt_p03_a", "runtime-a", "20");
        assertEquals(EstadoEfeito.INDETERMINADO, AdaptadorObservacaoProvisionamentoMySql.observarAssinada(
                destino, prova, "inventario-p03", INSTANCIA, AGORA, System.nanoTime() + 1_000_000_000L));
    }
}

