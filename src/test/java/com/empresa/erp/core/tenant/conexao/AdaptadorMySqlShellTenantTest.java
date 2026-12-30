package com.empresa.erp.core.tenant.conexao;

import static org.junit.jupiter.api.Assertions.*;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.empresa.erp.core.tenant.conexao.PreflightBackupTenant.Identidade;
import com.empresa.erp.domain.plataforma.tenant.service.PosseManutencaoTenantRepository.DestinoObservacaoRestauracao;

class AdaptadorMySqlShellTenantTest {
    @TempDir
    Path pasta;
    private final Identidade identidade = new Identidade(1, 2, UUID.randomUUID(), "erp_origem");

    @Test
    void usaSomenteStdinParaSenhaEExigeTls() throws Exception {
        var argumentos = new AtomicReference<List<String>>();
        var senha = "senha-sintetica".toCharArray();
        var processo = new Simulado("DPT_MYSQLSH_CONCLUIDO\n", "", false);
        var adaptador = adaptador(comando -> {
            argumentos.set(comando.command());
            return processo;
        }, senha, null);

        Path raiz;
        try (var resultado = adaptador.dumpSchemas(identidade, ExportarBackupMySqlShellTenant.OPCOES_DUMP, prazo())) {
            assertEquals(Set.of("produto"), resultado.tabelasCobertas());
            raiz = resultado.diretorio().getParent();
            assertTrue(Files.isDirectory(raiz));
        }
        assertTrue(Files.notExists(raiz));
        assertTrue(argumentos.get().contains("--ssl-mode=VERIFY_IDENTITY"));
        assertTrue(argumentos.get().contains("--credential-store-helper=<disabled>"));
        assertTrue(argumentos.get().contains("--passwords-from-stdin"));
        assertFalse(argumentos.get().contains("--no-wizard"));
        assertFalse(argumentos.get().contains("--disable-plugins"));
        assertTrue(argumentos.get().contains("--log-level=none"));
        assertTrue(argumentos.get().stream().noneMatch(a -> a.contains("senha-sintetica")));
        assertEquals("senha-sintetica\n", processo.entrada.toString(StandardCharsets.UTF_8));
        assertArrayEquals(new char[senha.length], senha);
    }

    @Test
    void naoRemoveDiretorioQueSubstituiuRaizOriginal() throws Exception {
        var adaptador = adaptador(comando -> new Simulado("DPT_MYSQLSH_CONCLUIDO\n", "", false),
                "sintetica".toCharArray(), null);
        Path alheio;
        try (var dump = adaptador.dumpSchemas(identidade, ExportarBackupMySqlShellTenant.OPCOES_DUMP, prazo())) {
            Path raiz = dump.diretorio().getParent();
            Files.move(raiz, raiz.resolveSibling("original"));
            alheio = Files.createFile(Files.createDirectory(raiz).resolve("alheio"));
        }
        assertTrue(Files.isRegularFile(alheio));
    }

    @Test
    void recusaAvisosEAusenciaDeConfirmacao() throws Exception {
        for (var processo : List.of(new Simulado("Warning: inconsistente\nDPT_MYSQLSH_CONCLUIDO\n", "", false),
                new Simulado("", "", false), new Simulado("DPT_MYSQLSH_CONCLUIDO\n", "falha sensivel", false))) {
            var adaptador = adaptador(comando -> processo, "sintetica".toCharArray(), null);
            var falha = assertThrows(IOException.class, () ->
                    adaptador.dumpSchemas(identidade, ExportarBackupMySqlShellTenant.OPCOES_DUMP, prazo()));
            assertFalse(falha.getMessage().contains("falha sensivel"));
            try (var arquivos = Files.list(pasta)) {
                assertTrue(arquivos.noneMatch(p -> p.getFileName().toString().startsWith("dpt-")));
            }
        }
    }

    @Test
    void encerraProcessoSemConclusaoNoPrazo() throws Exception {
        var processo = new Simulado("", "", true);
        var adaptador = adaptador(comando -> processo, "sintetica".toCharArray(), null);
        assertThrows(IOException.class, () ->
                adaptador.dumpSchemas(identidade, ExportarBackupMySqlShellTenant.OPCOES_DUMP, prazo()));
        assertTrue(processo.encerrado);
    }

    @Test
    void preservaTemporariosQuandoEncerramentoNaoConfirmado() throws Exception {
        var processo = new Simulado("", "", true) {
            @Override public boolean waitFor(long tempo, TimeUnit unidade) { throw new IllegalStateException(); }
            @Override public void destroy() { }
        };
        var raiz = new AtomicReference<Path>();
        var adaptador = adaptador(comando -> {
            raiz.set(Path.of(comando.environment().get("MYSQLSH_USER_CONFIG_HOME")).getParent());
            return processo;
        }, "sintetica".toCharArray(), null);
        assertThrows(IOException.class, () ->
                adaptador.dumpSchemas(identidade, ExportarBackupMySqlShellTenant.OPCOES_DUMP, prazo()));
        assertTrue(processo.isAlive());
        assertTrue(Files.isDirectory(raiz.get()));
    }

    @Test
    void naoIniciaBinarioComDigestDivergente() throws Exception {
        var adaptador = adaptador(comando -> fail("binario divergente iniciado"), "sintetica".toCharArray(),
                "0".repeat(64));
        assertThrows(IOException.class, () ->
                adaptador.dumpSchemas(identidade, ExportarBackupMySqlShellTenant.OPCOES_DUMP, prazo()));
    }

    @Test
    void recusaOpcaoQueHabilitariaEscrita() throws Exception {
        var adaptador = adaptador(comando -> fail("processo indevido"), "sintetica".toCharArray(), null);
        var opcoes = new java.util.HashMap<>(ExportarBackupMySqlShellTenant.OPCOES_CONFERENCIA);
        opcoes.put("loadData", true);
        var intencao = new com.empresa.erp.domain.plataforma.tenant.service.PosseManutencaoTenantRepository.IntencaoObservada(
                new com.empresa.erp.domain.plataforma.tenant.service.PosseManutencaoTenantRepository.Chave(1, 1, 1),
                UUID.randomUUID(), 1, 1, "RESTAURACAO", "a".repeat(64), "b".repeat(64));
        var candidato = new DestinoObservacaoRestauracao(intencao, 2, 1, "localhost", 3306, "erp_origem", 1, 1);
        assertNull(adaptador.verificar(candidato, opcoes, prazo()));
    }

    private AdaptadorMySqlShellTenant adaptador(AdaptadorMySqlShellTenant.Processos processos,
            char[] senha, String digest) throws IOException {
        Path binario = Files.write(pasta.resolve("mysqlsh.exe"), new byte[]{1}).toRealPath();
        Path ca = Files.write(pasta.resolve("ca.pem"), new byte[]{2}).toRealPath();
        var ambiente = new AdaptadorMySqlShellTenant.Ambiente(binario,
                digest == null ? ReciboRestauracaoAssinado.sha256(new byte[]{1}) : digest, "8.4.0", ca, pasta.toRealPath(), 100_000);
        var fontes = new AdaptadorMySqlShellTenant.Fontes() {
            @Override
            public AdaptadorMySqlShellTenant.Acesso exportacao(Identidade origem, long prazo) {
                return new AdaptadorMySqlShellTenant.Acesso(origem, "localhost", 3306, "exportador",
                        "exportador@localhost", () -> senha, false, null);
            }

            @Override
            public AdaptadorMySqlShellTenant.Verificacao verificacao(DestinoObservacaoRestauracao candidato, long prazo) {
                return fail("leitura do candidato indevida");
            }
        };
        return new AdaptadorMySqlShellTenant(ambiente, fontes, (metadado, schema, prazo) -> Set.of("produto"),
                comando -> {
                    var ambienteFilho = comando.environment();
                    assertTrue(Set.of("MYSQLSH_USER_CONFIG_HOME", "SystemRoot").containsAll(ambienteFilho.keySet()));
                    Path configuracao = Path.of(ambienteFilho.get("MYSQLSH_USER_CONFIG_HOME"));
                    assertTrue(Files.isDirectory(configuracao));
                    assertEquals(pasta.toRealPath(), configuracao.getParent().getParent());
                    return comando.command().contains("--version") ? new Simulado("C:\\lab\\bin\\mysqlsh.exe Ver 8.4.0\n", "", false)
                            : processos.iniciar(comando);
                });
    }

    private static long prazo() {
        return System.nanoTime() + 5_000_000_000L;
    }

    private static class Simulado extends Process {
        private final ByteArrayOutputStream entrada = new ByteArrayOutputStream();
        private final ByteArrayInputStream saida;
        private final ByteArrayInputStream erros;
        private final boolean timeout;
        private boolean encerrado;

        private Simulado(String saida, String erros, boolean timeout) {
            this.saida = new ByteArrayInputStream(saida.getBytes(StandardCharsets.UTF_8));
            this.erros = new ByteArrayInputStream(erros.getBytes(StandardCharsets.UTF_8));
            this.timeout = timeout;
        }

        @Override public ByteArrayOutputStream getOutputStream() { return entrada; }
        @Override public ByteArrayInputStream getInputStream() { return saida; }
        @Override public ByteArrayInputStream getErrorStream() { return erros; }
        @Override public int waitFor() { return 0; }
        @Override public boolean waitFor(long tempo, TimeUnit unidade) { return !timeout; }
        @Override public int exitValue() { return 0; }
        @Override public boolean isAlive() { return timeout && !encerrado; }
        @Override public Stream<ProcessHandle> descendants() { return Stream.empty(); }
        @Override public void destroy() { encerrado = true; }
    }
}
