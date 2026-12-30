package com.empresa.erp.core.tenant.conexao;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mockStatic;

import java.nio.charset.StandardCharsets;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.HexFormat;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.env.MapPropertySource;

import com.empresa.erp.core.tenant.conexao.FonteCredenciaisTenantGerenciadasPort.Escopo;
import com.empresa.erp.core.tenant.conexao.RegistroObservacaoProvisionamento.ArquivoProtegido;

class ClienteCredenciaisVolumeProtegidoTest {
    @TempDir
    Path volume;

    @org.junit.jupiter.api.Tag("integracao-interna")
    @Test
    void recusaLinkSimbolicoQuandoPermitidoPeloSistema() throws Exception {
        var alvo = java.nio.file.Files.writeString(volume.resolve("alvo.json"), "{}");
        var link = volume.resolve("atalho.json");
        try {
            java.nio.file.Files.createSymbolicLink(link, alvo);
        } catch (java.nio.file.FileSystemException | UnsupportedOperationException indisponivel) {
            org.junit.jupiter.api.Assumptions.assumeTrue(false, "Criação de link indisponível neste ambiente");
        }
        assertThrows(IllegalStateException.class, () -> ArquivoProtegido.lerProtegido(link, 8192));
    }

    @org.junit.jupiter.api.Tag("integracao-interna")
    @Test
    void exigeDiretorioAbsolutoERecusaDiretorioGravavel() {
        assertThrows(IllegalStateException.class, () -> new ClienteCredenciaisVolumeProtegido(Path.of("relativo")));
        assertThrows(IllegalStateException.class, () -> new ClienteCredenciaisVolumeProtegido(volume));
    }

    @org.junit.jupiter.api.Tag("integracao-interna")
    @Test
    void exigeOptInERecusaPerfilCompartilhado() {
        try (var contexto = new AnnotationConfigApplicationContext()) {
            contexto.register(ConfiguracaoCredenciaisVolumeProtegido.class);
            contexto.refresh();
            assertTrue(contexto.getBeansOfType(FonteCredenciaisTenantGerenciadasPort.class).isEmpty());
        }
        try (var contexto = new AnnotationConfigApplicationContext()) {
            contexto.getEnvironment().setActiveProfiles("prod");
            contexto.getEnvironment().getPropertySources().addFirst(new MapPropertySource("teste", Map.of(
                    "app.tenant.credenciais.fornecedor", "volume-protegido")));
            contexto.register(ConfiguracaoCredenciaisVolumeProtegido.class);
            assertThrows(org.springframework.beans.BeansException.class, contexto::refresh);
        }
    }

    @Test
    void rotacaoRevogaVersaoAnteriorESegregaEscopo() throws Exception {
        String ref = "../tenant:a";
        String nome = hash(ref);
        Path runtime = volume.resolve("runtime");
        Path arquivo = runtime.resolve(nome + ".autorizacao.json");
        Path segredoV1 = runtime.resolve(nome + "." + hash("v1") + ".credencial.json");
        Path segredoV2 = runtime.resolve(nome + "." + hash("v2") + ".credencial.json");
        Path migration = volume.resolve("migracao").resolve(nome + ".autorizacao.json");
        try (var leitura = mockStatic(ArquivoProtegido.class)) {
            var fonte = fonte();
            var runtimePort = fonte.obter(Escopo.RUNTIME);
            leitura.when(() -> ArquivoProtegido.lerProtegido(arquivo, 8192))
                    .thenAnswer(invocacao -> metadata("RUNTIME", ref, "v1"));
            leitura.when(() -> ArquivoProtegido.lerProtegido(segredoV1, 8192))
                    .thenAnswer(invocacao -> credencial(ref, "v1"));
            leitura.when(() -> ArquivoProtegido.lerProtegido(migration, 8192))
                    .thenThrow(new NoSuchFileException("metadados"));
            assertEquals("v1", runtimePort.resolver(ref).orElseThrow().identificadorVersao());
            assertTrue(fonte.obter(Escopo.MIGRACAO).resolver(ref).isEmpty());

            leitura.when(() -> ArquivoProtegido.lerProtegido(arquivo, 8192))
                    .thenAnswer(invocacao -> metadata("RUNTIME", ref, "v2"));
            leitura.when(() -> ArquivoProtegido.lerProtegido(segredoV2, 8192))
                    .thenAnswer(invocacao -> credencial(ref, "v2"));
            assertFalse(runtimePort.confirmarAutorizacao(ref, "v1"));
            assertTrue(runtimePort.confirmarAutorizacao(ref, "v2"));
            leitura.verify(() -> ArquivoProtegido.lerProtegido(segredoV2, 8192), org.mockito.Mockito.never());
            assertEquals("v2", runtimePort.resolver(ref).orElseThrow().identificadorVersao());

            leitura.when(() -> ArquivoProtegido.lerProtegido(arquivo, 8192))
                    .thenAnswer(invocacao -> ("{\"escopo\":\"RUNTIME\",\"referencia\":\"" + ref
                            + "\",\"vigente\":null,\"autorizadas\":[]}").getBytes(StandardCharsets.UTF_8));
            assertTrue(runtimePort.resolver(ref).isEmpty());
            assertFalse(runtimePort.confirmarAutorizacao(ref, "v2"));
        }
    }

    @Test
    void rejeitaMetadadosComVinculoDivergenteEVersaoTrocadaDuranteLeitura() throws Exception {
        String ref = "tenant-a";
        String nome = hash(ref);
        Path runtime = volume.resolve("runtime");
        Path arquivo = runtime.resolve(nome + ".autorizacao.json");
        Path segredo = runtime.resolve(nome + "." + hash("v1") + ".credencial.json");
        try (var leitura = mockStatic(ArquivoProtegido.class)) {
            var porta = fonte().obter(Escopo.RUNTIME);
            leitura.when(() -> ArquivoProtegido.lerProtegido(arquivo, 8192))
                    .thenAnswer(invocacao -> metadata("MIGRACAO", ref, "v1"));
            assertThrows(IllegalStateException.class, () -> porta.resolver(ref));
            leitura.when(() -> ArquivoProtegido.lerProtegido(arquivo, 8192))
                    .thenAnswer(invocacao -> metadata("RUNTIME", ref, "v1"))
                    .thenAnswer(invocacao -> metadata("RUNTIME", ref, "v2"));
            leitura.when(() -> ArquivoProtegido.lerProtegido(segredo, 8192))
                    .thenAnswer(invocacao -> credencial(ref, "v1"));
            assertThrows(IllegalStateException.class, () -> porta.resolver(ref));
        }
    }

    private FonteCredenciaisWorkload fonte() {
        return new FonteCredenciaisWorkload(new ClienteCredenciaisVolumeProtegido(volume), Duration.ofSeconds(5));
    }

    private static String hash(String valor) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(valor.getBytes(StandardCharsets.UTF_8)));
    }

    private static byte[] metadata(String escopo, String referencia, String versao) {
        return ("{\"escopo\":\"%s\",\"referencia\":\"%s\",\"vigente\":\"%s\",\"autorizadas\":[\"%s\"]}"
                .formatted(escopo, referencia, versao, versao)).getBytes(StandardCharsets.UTF_8);
    }

    private static byte[] credencial(String referencia, String versao) {
        return ("{\"escopo\":\"RUNTIME\",\"referencia\":\"%s\",\"versao\":\"%s\","
                + "\"usuario\":\"sintetico\",\"senha\":\"fixture\"}").formatted(referencia, versao)
                .getBytes(StandardCharsets.UTF_8);
    }
}
