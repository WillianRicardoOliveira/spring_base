package com.empresa.erp.core.tenant.conexao;

import static org.junit.jupiter.api.Assertions.*;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.empresa.erp.core.tenant.conexao.PreflightBackupTenant.*;
import tools.jackson.databind.json.JsonMapper;

class ExportarBackupMySqlShellTenantTest {
    @TempDir
    Path pasta;
    private final Identidade origem = new Identidade(1, 1, UUID.randomUUID(), "erp_origem");
    private final Identidade destino = new Identidade(1, 2, UUID.randomUUID(), "erp_candidato");
    private final long prazo = System.nanoTime() + 10_000_000_000L;
    private static final long LIMITE = 100_000;

    @Test
    void autenticaPacoteNativoComChecksumsDaMesmaExportacao() throws Exception {
        var bytes = new AtomicReference<byte[]>();
        criarDump();
        var exportar = new ExportarBackupMySqlShellTenant((alvo, opcoes, expira) -> {
            assertEquals(origem, alvo);
            assertEquals(Boolean.TRUE, opcoes.get("consistent"));
            assertEquals(Boolean.TRUE, opcoes.get("checksum"));
            assertEquals(Boolean.FALSE, opcoes.get("skipConsistencyChecks"));
            return new ExportarBackupMySqlShellTenant.Dump(alvo, pasta.toRealPath(), Set.of("produto"), true);
        }, (alvo, pacote, tamanho, sha, expira) -> {
            bytes.set(Files.readAllBytes(pacote));
            assertEquals(tamanho, bytes.get().length);
            assertEquals(sha, ReciboRestauracaoAssinado.sha256(bytes.get()));
            return "versao-1";
        });

        var manifesto = new GerarCompromissoBackupTenant()
                .gerarNativo(exportar, origem, "11", Set.of("produto"), LIMITE, prazo);
        assertEquals("versao-1", manifesto.versaoObjeto());
        assertEquals(ExportarBackupMySqlShellTenant.PERFIL, manifesto.perfilConteudo());
        assertTrue(verificar(manifesto, bytes.get()));
        var divergente = new Manifesto(manifesto.finalidade(), origem, manifesto.versaoFlyway(), true,
                manifesto.tamanho(), manifesto.sha256(), "f".repeat(64), manifesto.versaoObjeto(), manifesto.perfilConteudo());
        assertFalse(verificar(divergente, bytes.get()));
    }

    @Test
    void liberaDumpDepoisDaPublicacaoMesmoEmFalha() throws Exception {
        criarDump();
        for (boolean falhar : new boolean[]{false, true}) {
            var liberado = new java.util.concurrent.atomic.AtomicBoolean();
            var dump = new ExportarBackupMySqlShellTenant.Dump(origem, pasta.toRealPath(), Set.of("produto"),
                    true, () -> assertTrue(liberado.compareAndSet(false, true)));
            var falha = new IOException("Publicacao recusada.");
            var exportar = new ExportarBackupMySqlShellTenant((alvo, opcoes, expira) -> dump,
                    (alvo, pacote, tamanho, sha, expira) -> {
                        assertFalse(liberado.get());
                        assertTrue(Files.isRegularFile(pacote));
                        if (falhar) {
                            throw falha;
                        }
                        return "versao-1";
                    });
            if (falhar) {
                assertSame(falha, assertThrows(IOException.class,
                        () -> exportar.exportar(origem, Set.of("produto"), LIMITE, prazo)));
            } else {
                assertEquals("versao-1", exportar.exportar(origem, Set.of("produto"), LIMITE, prazo)
                        .artefato().versao());
            }
            assertTrue(liberado.get());
            assertTrue(Files.isRegularFile(pasta.resolve("@.checksums.json")));
        }
    }

    @Test
    void naoPublicaDumpComAvisoOuCoberturaIncompleta() throws Exception {
        criarDump();
        for (var dump : Set.of(new ExportarBackupMySqlShellTenant.Dump(origem, pasta.toRealPath(), Set.of("produto"), false),
                new ExportarBackupMySqlShellTenant.Dump(origem, pasta.toRealPath(), Set.of("outro"), true))) {
            var exportar = exportadorSemPublicacao(dump);
            assertThrows(IOException.class, () -> exportar.exportar(origem, Set.of("produto"), LIMITE, prazo));
        }
    }

    @Test
    void naoPublicaSemMetadadosDeChecksums() throws Exception {
        Files.writeString(pasta.resolve("@.json"), "{}");
        Files.writeString(pasta.resolve("@.done.json"), "{}");
        var exportar = exportadorSemPublicacao(
                new ExportarBackupMySqlShellTenant.Dump(origem, pasta.toRealPath(), Set.of("produto"), true));
        assertThrows(IOException.class, () -> exportar.exportar(origem, Set.of("produto"), LIMITE, prazo));
    }

    @Test
    void verificacaoNativaSomenteLeituraEImportacaoSemFallback() {
        var opcoes = ExportarBackupMySqlShellTenant.OPCOES_CONFERENCIA;
        assertEquals(true, opcoes.get("checksum"));
        for (String chave : Set.of("loadDdl", "loadData", "loadUsers", "loadIndexes")) {
            assertEquals(false, opcoes.get(chave));
        }
        assertEquals("off", opcoes.get("updateGtidSet"));
        assertEquals("", opcoes.get("progressFile"));
        RestaurarBackupTenant.Importador anterior = (id, candidato, dados, vigente) -> fail("fallback");
        assertThrows(IOException.class, () -> anterior.importarNativo(UUID.randomUUID(), destino,
                new ByteArrayInputStream(new byte[0]), () -> true));
    }

    private void criarDump() throws IOException {
        Files.writeString(pasta.resolve("@.json"), "{}");
        Files.writeString(pasta.resolve("@.done.json"), "{}");
        Files.writeString(pasta.resolve("@.checksums.json"), "{\"checksum\":\"abc\"}");
        Files.writeString(pasta.resolve("erp_origem@produto.tsv"), "1\tp\n");
    }

    private ExportarBackupMySqlShellTenant exportadorSemPublicacao(ExportarBackupMySqlShellTenant.Dump dump) {
        return new ExportarBackupMySqlShellTenant((alvo, opcoes, expira) -> dump,
                (alvo, pacote, tamanho, sha, expira) -> fail("publicacao nao autorizada"));
    }

    private boolean verificar(Manifesto manifesto, byte[] bytes) throws Exception {
        var chaves = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
        byte[] dados = JsonMapper.builder().build().writeValueAsBytes(manifesto);
        Signature assinatura = Signature.getInstance("Ed25519");
        assinatura.initSign(chaves.getPrivate());
        assinatura.update(dados);
        return new PreflightBackupTenant().verificarVersao(new Plano(origem, destino, "11"),
                new ObservacaoDestino(destino, true, true), chaves.getPublic(), dados, assinatura.sign(),
                manifesto.versaoObjeto(), (versao, expira) -> new ByteArrayInputStream(bytes), LIMITE, prazo).isPresent();
    }
}
