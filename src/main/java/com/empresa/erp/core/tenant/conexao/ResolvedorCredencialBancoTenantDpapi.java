package com.empresa.erp.core.tenant.conexao;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.SeekableByteChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.Arrays;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;

import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Fonte local somente de leitura para o desenvolvimento Windows. O operador
 * provisiona o diretório com ACL restrita e publica os registros protegidos
 * por DPAPI CurrentUser sob a identidade Windows dedicada ao ERP.
 *
 * <p>Os nomes opacos são derivados de SHA-256 dos identificadores UTF-8.
 * A autorização fica em {@code <hash-referencia>.autorizacao.dpapi}.
 * Cada credencial fica em
 * {@code <hash-referencia>.<hash-versao>.credencial.dpapi}. O conteúdo de cada
 * arquivo é o blob binário DPAPI sem entropia adicional. Os objetos JSON
 * descriptografados identificam a referência e, na credencial, a versão.
 * A segurança contra substituição concorrente de caminhos pressupõe que a
 * identidade da aplicação e usuários não autorizados não possam modificar
 * o diretório, seus ancestrais ou os registros.</p>
 */
public final class ResolvedorCredencialBancoTenantDpapi implements ResolvedorCredencialBancoTenantPort {

    private static final Path POWERSHELL = Path.of(
            "C:/Windows/System32/WindowsPowerShell/v1.0/powershell.exe");
    private static final int LIMITE_BLOB = 64 * 1024;
    private static final int LIMITE_JSON = 32 * 1024;
    private static final Set<String> CAMPOS_AUTORIZACAO =
            Set.of("referencia", "versaoVigente", "versoesAutorizadas");
    private static final Set<String> CAMPOS_CREDENCIAL =
            Set.of("referencia", "versao", "usuario", "senha");
    private static final JsonMapper JSON = JsonMapper.builder()
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .disable(StreamReadFeature.INCLUDE_SOURCE_IN_LOCATION)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .build();

    // Comando constante. Apenas o blob cifrado atravessa a entrada padrão.
    private static final String DESPROTEGER = """
            $ErrorActionPreference = 'Stop'
            $entrada = [IO.MemoryStream]::new()
            $claro = $null
            try {
                Add-Type -AssemblyName System.Security
                [Console]::OpenStandardInput().CopyTo($entrada)
                $claro = [Security.Cryptography.ProtectedData]::Unprotect(
                    $entrada.ToArray(), $null,
                    [Security.Cryptography.DataProtectionScope]::CurrentUser)
                if ($claro.Length -gt 32768) { exit 2 }
                $saida = [Console]::OpenStandardOutput()
                $saida.Write($claro, 0, $claro.Length)
                $saida.Flush()
            } finally {
                if ($null -ne $claro) { [Array]::Clear($claro, 0, $claro.Length) }
                $entrada.Dispose()
            }
            """;

    private final Path diretorio;
    private final long prazoNanos;
    private final Semaphore vagas;

    ResolvedorCredencialBancoTenantDpapi(Path diretorio, Duration prazo, int concorrencia) {
        if (!System.getProperty("os.name", "").startsWith("Windows")
                || diretorio == null || !diretorio.isAbsolute()
                || !POWERSHELL.getRoot().equals(diretorio.getRoot())
                || !diretorio.equals(diretorio.normalize())
                || !diretorio.toString().matches("(?s)^[A-Za-z]:[\\\\/][^:]+$")
                || diretorio.startsWith(Path.of("").toAbsolutePath())
                || prazo == null || prazo.isZero() || prazo.isNegative()
                || prazo.compareTo(Duration.ofMillis(Integer.MAX_VALUE)) > 0
                || concorrencia <= 0) {
            throw new IllegalArgumentException("Configuracao DPAPI de desenvolvimento invalida.");
        }
        this.diretorio = diretorio;
        this.prazoNanos = prazo.toNanos();
        this.vagas = new Semaphore(concorrencia);
    }

    @Override
    public Optional<CredencialBancoTenant> resolver(String referenciaSegredo) {
        if (!referenciaValida(referenciaSegredo)) {
            return Optional.empty();
        }
        return executar(processos -> {
            String chave = hash(referenciaSegredo);
            var autorizacao = lerAutorizacao(referenciaSegredo, chave, processos);
            if (autorizacao.isEmpty()) {
                return Optional.empty();
            }
            String versao = autorizacao.orElseThrow().vigente();
            var registro = lerRegistro(chave + "." + hash(versao) + ".credencial.dpapi",
                    CAMPOS_CREDENCIAL, processos);
            if (registro.isEmpty()) {
                return Optional.empty();
            }
            JsonNode dados = registro.orElseThrow();
            if (!referenciaSegredo.equals(texto(dados, "referencia"))
                    || !versao.equals(texto(dados, "versao"))) {
                throw indisponivel();
            }
            var credencial = new CredencialBancoTenant(
                    texto(dados, "usuario"), texto(dados, "senha"), versao);
            return lerAutorizacao(referenciaSegredo, chave, processos)
                    .filter(atual -> versao.equals(atual.vigente()))
                    .map(atual -> credencial);
        });
    }

    @Override
    public boolean confirmarAutorizacao(String referenciaSegredo, String identificadorVersao) {
        if (!referenciaValida(referenciaSegredo) || !versaoValida(identificadorVersao)) {
            return false;
        }
        return executar(processos -> lerAutorizacao(referenciaSegredo, hash(referenciaSegredo), processos)
                .map(autorizacao -> autorizacao.versoes().contains(identificadorVersao))
                .orElse(false));
    }

    Optional<ChaveConviteProvisionamentoPort.Chave> resolverChaveConvite(String referencia, String versaoSolicitada) {
        if (!"dpt:convite:aes-gcm".equals(referencia) || versaoSolicitada != null
                && !versaoSolicitada.matches("[A-Za-z0-9._-]{1,100}")) {
            return Optional.empty();
        }
        return executar(processos -> {
            String chave = hash(referencia);
            var autorizacao = lerAutorizacao(referencia, chave, processos).orElse(null);
            if (autorizacao == null) {
                return Optional.empty();
            }
            String versao = versaoSolicitada == null ? autorizacao.vigente() : versaoSolicitada;
            if (!versao.matches("[A-Za-z0-9._-]{1,100}") || !autorizacao.versoes().contains(versao)) {
                return Optional.empty();
            }
            var registro = lerRegistro(chave + "." + hash(versao) + ".chave.dpapi",
                    Set.of("referencia", "versao", "material"), processos).orElseThrow();
            if (!referencia.equals(texto(registro, "referencia")) || !versao.equals(texto(registro, "versao"))) {
                throw indisponivel();
            }
            byte[] bytes = java.util.Base64.getDecoder().decode(texto(registro, "material"));
            try {
                if (bytes.length != 32) {
                    throw indisponivel();
                }
                return lerAutorizacao(referencia, chave, processos)
                        .filter(atual -> atual.versoes().contains(versao)
                                && (versaoSolicitada != null || atual.vigente().equals(versao)))
                        .map(atual -> new ChaveConviteProvisionamentoPort.Chave(
                                versao, new javax.crypto.spec.SecretKeySpec(bytes, "AES")));
            } finally {
                Arrays.fill(bytes, (byte) 0);
            }
        });
    }

    private Optional<Autorizacao> lerAutorizacao(String referencia, String chave,
            AtomicReference<Process> processos) throws Exception {
        var registro = lerRegistro(chave + ".autorizacao.dpapi", CAMPOS_AUTORIZACAO, processos);
        if (registro.isEmpty()) {
            return Optional.empty();
        }
        JsonNode dados = registro.orElseThrow();
        if (!referencia.equals(texto(dados, "referencia"))) {
            throw indisponivel();
        }
        JsonNode lista = dados.get("versoesAutorizadas");
        JsonNode campoVigente = dados.get("versaoVigente");
        if (campoVigente.isNull() && lista.isArray() && lista.isEmpty()) {
            return Optional.empty();
        }
        String vigente = texto(dados, "versaoVigente");
        if (!lista.isArray() || !versaoValida(vigente)) {
            throw indisponivel();
        }
        Set<String> versoes = new HashSet<>();
        for (JsonNode item : lista) {
            if (!item.isString() || !versaoValida(item.stringValue()) || !versoes.add(item.stringValue())) {
                throw indisponivel();
            }
        }
        if (!versoes.contains(vigente)) {
            throw indisponivel();
        }
        return Optional.of(new Autorizacao(vigente, Set.copyOf(versoes)));
    }

    private Optional<JsonNode> lerRegistro(String nome, Set<String> campos,
            AtomicReference<Process> processos) throws Exception {
        verificarDiretorio();
        Path arquivo = diretorio.resolve(nome);
        var criptografado = lerBlob(arquivo);
        if (criptografado.isEmpty()) {
            return Optional.empty();
        }
        byte[] claro = desproteger(criptografado.orElseThrow(), processos);
        try {
            JsonNode registro = JSON.readTree(claro);
            if (!registro.isObject() || !registro.properties().stream()
                    .map(java.util.Map.Entry::getKey).collect(java.util.stream.Collectors.toSet()).equals(campos)) {
                throw indisponivel();
            }
            return Optional.of(registro);
        } finally {
            Arrays.fill(claro, (byte) 0);
        }
    }

    private void verificarDiretorio() throws IOException {
        Path atual = diretorio.getRoot();
        verificarCaminho(atual, true);
        for (Path parte : diretorio) {
            atual = atual.resolve(parte);
            verificarCaminho(atual, true);
        }
        if (Files.isWritable(diretorio)) {
            throw indisponivel();
        }
    }

    private static void verificarCaminho(Path caminho, boolean diretorio) throws IOException {
        var atributos = Files.readAttributes(caminho, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        if ((diretorio ? !atributos.isDirectory() : !atributos.isRegularFile())
                || atributos.isSymbolicLink() || atributos.isOther()
                || !caminho.equals(caminho.toRealPath())) {
            throw indisponivel();
        }
    }

    private static Optional<byte[]> lerBlob(Path arquivo) throws IOException {
        try {
            verificarCaminho(arquivo, false);
        } catch (java.nio.file.NoSuchFileException ausente) {
            return Optional.empty();
        }
        if (Files.isWritable(arquivo)) {
            throw indisponivel();
        }
        try (SeekableByteChannel canal = Files.newByteChannel(
                arquivo, Set.of(StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS))) {
            ByteBuffer buffer = ByteBuffer.allocate(LIMITE_BLOB + 1);
            while (buffer.hasRemaining() && canal.read(buffer) >= 0) {
                // O buffer limita a leitura mesmo se o arquivo crescer.
            }
            if (buffer.position() == 0 || buffer.position() > LIMITE_BLOB) {
                throw indisponivel();
            }
            return Optional.of(Arrays.copyOf(buffer.array(), buffer.position()));
        }
    }

    private static byte[] desproteger(byte[] blob, AtomicReference<Process> processos) throws Exception {
        verificarCaminho(POWERSHELL, false);
        if (Thread.currentThread().isInterrupted()) {
            throw new InterruptedException();
        }
        ProcessBuilder builder = new ProcessBuilder(POWERSHELL.toString(),
                "-NoLogo", "-NoProfile", "-NonInteractive", "-Command", DESPROTEGER)
                .directory(POWERSHELL.getParent().toFile())
                .redirectError(ProcessBuilder.Redirect.DISCARD);
        // O processo auxiliar não precisa herdar segredos do ambiente do ERP.
        builder.environment().keySet().removeIf(chave -> !Set.of(
                "SYSTEMROOT", "WINDIR", "USERPROFILE", "APPDATA", "LOCALAPPDATA", "TEMP", "TMP")
                .contains(chave.toUpperCase(java.util.Locale.ROOT)));
        Process processo = builder.start();
        processos.set(processo);
        byte[] claro = null;
        try {
            if (Thread.currentThread().isInterrupted()) {
                throw new InterruptedException();
            }
            try (var entrada = processo.getOutputStream()) {
                entrada.write(blob);
            }
            try (var saida = processo.getInputStream()) {
                claro = saida.readNBytes(LIMITE_JSON + 1);
            }
            if (claro.length == 0 || claro.length > LIMITE_JSON || processo.waitFor() != 0) {
                throw indisponivel();
            }
            byte[] resultado = claro;
            claro = null;
            return resultado;
        } finally {
            if (claro != null) {
                Arrays.fill(claro, (byte) 0);
            }
            if (processo.isAlive()) {
                processo.destroyForcibly();
            }
            if (!processo.isAlive()) {
                processos.compareAndSet(processo, null);
            }
        }
    }

    private <T> T executar(Operacao<T> operacao) {
        if (!vagas.tryAcquire()) {
            throw indisponivel();
        }
        long inicio = System.nanoTime();
        var processos = new AtomicReference<Process>();
        Callable<T> chamada = () -> operacao.executar(processos);
        FutureTask<T> tarefa = new FutureTask<>(chamada);
        try {
            Thread worker = new Thread(() -> {
                try {
                    tarefa.run();
                } finally {
                    Process processo = processos.get();
                    if (processo == null || !processo.isAlive()) {
                        vagas.release();
                    } else {
                        processo.onExit().thenRun(vagas::release);
                    }
                }
            }, "dpt-dpapi");
            worker.setDaemon(true);
            worker.start();
        } catch (RuntimeException | Error falha) {
            vagas.release();
            if (falha instanceof Error erro) {
                throw erro;
            }
            throw indisponivel();
        }
        try {
            T resultado = tarefa.get(Math.max(0, prazoNanos - (System.nanoTime() - inicio)), TimeUnit.NANOSECONDS);
            if (System.nanoTime() - inicio >= prazoNanos) {
                throw indisponivel();
            }
            return resultado;
        } catch (InterruptedException falha) {
            cancelar(tarefa, processos);
            Thread.currentThread().interrupt();
            throw indisponivel();
        } catch (TimeoutException falha) {
            cancelar(tarefa, processos);
            throw indisponivel();
        } catch (ExecutionException falha) {
            throw indisponivel();
        }
    }

    private static void cancelar(FutureTask<?> tarefa, AtomicReference<Process> processos) {
        tarefa.cancel(true);
        Process processo = processos.get();
        if (processo != null) {
            try {
                processo.destroyForcibly();
            } catch (RuntimeException falha) {
                // A thread proprietária também tenta encerrar o processo.
            }
        }
    }

    private static String texto(JsonNode registro, String campo) {
        JsonNode valor = registro.get(campo);
        if (valor == null || !valor.isString()) {
            throw indisponivel();
        }
        return valor.stringValue();
    }

    private static boolean referenciaValida(String referencia) {
        return referencia != null && !referencia.isBlank() && referencia.length() <= 255
                && referencia.chars().allMatch(caractere -> caractere >= 0x20 && caractere <= 0x7e);
    }

    private static boolean versaoValida(String versao) {
        return versao != null && !versao.isBlank() && versao.length() <= 255
                && StandardCharsets.UTF_8.newEncoder().canEncode(versao)
                && versao.chars().noneMatch(Character::isISOControl);
    }

    private static String hash(String valor) throws java.security.NoSuchAlgorithmException {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(valor.getBytes(StandardCharsets.UTF_8)));
    }

    private static IllegalStateException indisponivel() {
        return new IllegalStateException("Fonte de credenciais empresariais indisponivel.");
    }

    private record Autorizacao(String vigente, Set<String> versoes) {

        @Override
        public String toString() {
            return "Autorizacao[conteudo=REDACTED]";
        }
    }

    @FunctionalInterface
    private interface Operacao<T> {
        T executar(AtomicReference<Process> processos) throws Exception;
    }
}
