package com.empresa.erp.core.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class VerificarArtefatoTest {
    @TempDir Path pasta;
    private static final String CONFIG = "api.security.token.secret=${JWT_SECRET}\n";

    @Test
    void vinculaDigestAoPacoteComReferenciasExternas() throws Exception {
        var jar = criar("application-local.properties", "app.tenant.pools.parametros-pool.truststore-senha=${SENHA}");
        assertEquals(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(jar))),
                VerificarArtefato.verificar(jar));
    }

    @Test
    void recusaConfiguracaoPrivadaOuTeste() throws Exception {
        for (String valor : new String[]{"literal", "${SENHA:literal}", "${SENHA:}"}) {
            var jar = criar("application-local.properties", "app.datasource.plataforma.password=" + valor);
            assertThrows(IOException.class, () -> VerificarArtefato.verificar(jar));
        }
        var jar = criar("application-test.properties", "");
        assertThrows(IOException.class, () -> VerificarArtefato.verificar(jar));
    }

    @Test
    void recusaMarcadorChavePrivadaEArquivoIncompleto() throws Exception {
        for (String valor : new String[]{"ERP_MARCADOR_CONFIDENCIAL_073", "-----BEGIN PRIVATE KEY-----"}) {
            var jar = criar("com/empresa/erp/Exemplo.class", valor);
            assertThrows(IOException.class, () -> VerificarArtefato.verificar(jar));
        }
        var incompleto = Files.writeString(pasta.resolve("incompleto.jar"), "incompleto");
        assertThrows(IOException.class, () -> VerificarArtefato.verificar(incompleto));
    }

    @Test
    void recusaChaveEmMetadados() throws Exception {
        var jar = criar("META-INF/arquivo.p12", "simulado");
        assertThrows(IOException.class, () -> VerificarArtefato.verificar(jar));
    }

    private Path criar(String nome, String conteudo) throws IOException {
        Path caminho = Files.createTempFile(pasta, "erp-", ".jar");
        try (var jar = new JarOutputStream(Files.newOutputStream(caminho))) {
            adicionar(jar, "META-INF/MANIFEST.MF", "Manifest-Version: 1.0\n\n");
            adicionar(jar, "BOOT-INF/classes/com/empresa/erp/Application.class", "simulado");
            adicionar(jar, "BOOT-INF/classes/application.properties", CONFIG);
            adicionar(jar, "BOOT-INF/classes/" + nome, conteudo);
        }
        return caminho;
    }

    private void adicionar(JarOutputStream jar, String nome, String valor) throws IOException {
        jar.putNextEntry(new JarEntry(nome));
        jar.write(valor.getBytes(StandardCharsets.UTF_8));
        jar.closeEntry();
    }
}
