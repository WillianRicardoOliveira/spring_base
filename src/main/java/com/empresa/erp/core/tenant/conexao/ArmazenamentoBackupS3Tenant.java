package com.empresa.erp.core.tenant.conexao;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Objects;

import com.empresa.erp.core.tenant.conexao.PreflightBackupTenant.Identidade;

import software.amazon.awssdk.core.retry.RetryPolicy;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.ChecksumMode;
import software.amazon.awssdk.services.s3.model.HeadObjectRequest;
import software.amazon.awssdk.services.s3.model.ObjectLockMode;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.ServerSideEncryption;

/** Publica cada backup como versão S3 imutável, sem selecionar identidade ou destino pelo chamador. */
public final class ArmazenamentoBackupS3Tenant implements ExportarBackupMySqlShellTenant.Armazenamento {
    private static final long LIMITE_PUT_OBJECT = 5_000_000_000L;
    private static final Duration PRAZO_MAXIMO_CHAMADA = Duration.ofSeconds(30);

    private final S3Client s3;
    private final Objeto objeto;

    public ArmazenamentoBackupS3Tenant(S3Client s3, Objeto objeto) {
        this.s3 = Objects.requireNonNull(s3);
        this.objeto = Objects.requireNonNull(objeto);
    }

    @Override
    public String publicar(Identidade origem, Path pacote, long tamanho, String sha256, long prazo) throws IOException {
        if (origem == null || pacote == null || !pacote.isAbsolute() || tamanho <= 0
                || tamanho > LIMITE_PUT_OBJECT || sha256 == null || !sha256.matches("[0-9a-f]{64}")
                || prazo - System.nanoTime() <= 0 || Thread.currentThread().isInterrupted()) {
            throw new IOException("Publicacao de backup inelegivel.");
        }

        final Path arquivo;
        try {
            arquivo = pacote.toRealPath(LinkOption.NOFOLLOW_LINKS);
            if (!Files.isRegularFile(arquivo, LinkOption.NOFOLLOW_LINKS) || Files.size(arquivo) != tamanho) {
                throw new IOException("Pacote de backup divergente.");
            }
        } catch (IOException falha) {
            throw new IOException("Pacote de backup indisponivel.");
        }

        exigirPrazo(prazo);
        String digest = sha256(arquivo, tamanho, prazo);
        if (!MessageDigest.isEqual(HexFormat.of().parseHex(digest), HexFormat.of().parseHex(sha256))) {
            throw new IOException("Integridade do pacote nao confirmada.");
        }

        Instant agora = Instant.now();
        Instant retencao;
        try {
            retencao = agora.plus(objeto.retencao()).truncatedTo(ChronoUnit.SECONDS);
        } catch (RuntimeException falha) {
            throw new IOException("Retencao do backup invalida.");
        }
        String chave = chave(origem);
        String checksum = Base64.getEncoder().encodeToString(HexFormat.of().parseHex(sha256));
        String versao;
        try {
            Duration prazoPut = limite(prazo);
            var resposta = s3.putObject(PutObjectRequest.builder()
                            .bucket(objeto.bucket()).key(chave).expectedBucketOwner(objeto.conta())
                            .contentLength(tamanho).contentType("application/zip")
                            .checksumSHA256(checksum).objectLockMode(ObjectLockMode.COMPLIANCE)
                            .objectLockRetainUntilDate(retencao)
                            .serverSideEncryption(ServerSideEncryption.AWS_KMS).ssekmsKeyId(objeto.chaveKms())
                            .metadata(java.util.Map.of("sha256", sha256))
                            .overrideConfiguration(config -> config.apiCallTimeout(prazoPut)
                                    .retryPolicy(RetryPolicy.none()))
                            .build(),
                    RequestBody.fromFile(arquivo));
            versao = resposta.versionId();
            exigirPrazo(prazo);
            if (versao == null || versao.isBlank() || "null".equals(versao)) {
                throw new IOException("Versao imutavel nao confirmada.");
            }

            Duration prazoHead = limite(prazo);
            var confirmacao = s3.headObject(HeadObjectRequest.builder()
                    .bucket(objeto.bucket()).key(chave).versionId(versao)
                    .expectedBucketOwner(objeto.conta()).checksumMode(ChecksumMode.ENABLED)
                    .overrideConfiguration(config -> config.apiCallTimeout(prazoHead)
                            .retryPolicy(RetryPolicy.none()))
                    .build());
            exigirPrazo(prazo);
            if (!versao.equals(confirmacao.versionId()) || confirmacao.contentLength() == null
                    || confirmacao.contentLength() != tamanho || !checksum.equals(confirmacao.checksumSHA256())
                    || confirmacao.objectLockMode() != ObjectLockMode.COMPLIANCE
                    || confirmacao.objectLockRetainUntilDate() == null
                    || confirmacao.objectLockRetainUntilDate().isBefore(retencao)
                    || confirmacao.serverSideEncryption() != ServerSideEncryption.AWS_KMS
                    || !objeto.chaveKms().equals(confirmacao.ssekmsKeyId())) {
                throw new IOException("Versao ou retencao imutavel nao confirmada.");
            }
            return versao;
        } catch (IOException falha) {
            throw falha;
        } catch (RuntimeException falha) {
            throw new IOException("Armazenamento imutavel indisponivel.");
        }
    }

    private String chave(Identidade origem) {
        String prefixo = objeto.prefixo().isEmpty() ? "" : objeto.prefixo() + "/";
        return prefixo + "tenant-" + origem.tenant() + "/localizacao-" + origem.localizacao() + "/backup.zip";
    }

    private static String sha256(Path arquivo, long limite, long prazo) throws IOException {
        final MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException falha) {
            throw new IllegalStateException("SHA-256 indisponivel.");
        }
        long total = 0;
        try (InputStream entrada = Files.newInputStream(arquivo, LinkOption.NOFOLLOW_LINKS)) {
            byte[] bloco = new byte[64 * 1024];
            int lidos;
            while ((lidos = entrada.read(bloco)) != -1) {
                exigirPrazo(prazo);
                if (lidos > limite - total) {
                    throw new IOException("Tamanho do pacote divergente.");
                }
                total += lidos;
                digest.update(bloco, 0, lidos);
            }
        }
        exigirPrazo(prazo);
        if (total != limite) {
            throw new IOException("Tamanho do pacote divergente.");
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    private static Duration limite(long prazo) throws IOException {
        long restante = prazo - System.nanoTime();
        if (restante <= 0 || Thread.currentThread().isInterrupted()) {
            throw new IOException("Prazo de publicacao expirado.");
        }
        Duration restanteDuracao = Duration.ofNanos(restante);
        return restanteDuracao.compareTo(PRAZO_MAXIMO_CHAMADA) > 0 ? PRAZO_MAXIMO_CHAMADA : restanteDuracao;
    }

    private static void exigirPrazo(long prazo) throws IOException {
        if (prazo - System.nanoTime() <= 0 || Thread.currentThread().isInterrupted()) {
            throw new IOException("Prazo de publicacao expirado.");
        }
    }

    public record Objeto(String conta, String bucket, String prefixo, Duration retencao, String chaveKms) {
        public Objeto {
            if (conta == null || !conta.matches("[0-9]{12}") || bucket == null
                    || !bucket.matches("[a-z0-9][a-z0-9.-]{1,61}[a-z0-9]")
                    || prefixo == null || (!prefixo.isEmpty() && (!prefixo.matches("[A-Za-z0-9/_=-]{1,512}")
                            || prefixo.startsWith("/") || prefixo.endsWith("/") || prefixo.contains("//")
                            || java.util.Arrays.stream(prefixo.split("/")).anyMatch(
                                    parte -> ".".equals(parte) || "..".equals(parte)))
                    || retencao == null || retencao.compareTo(Duration.ofSeconds(1)) < 0
                    || chaveKms == null || !chaveKms.matches(
                            "arn:[a-z0-9-]+:kms:[a-z0-9-]+:[0-9]{12}:key/[A-Fa-f0-9-]{36}")) {
                throw new IllegalArgumentException("Destino de backup imutavel invalido.");
            }
        }
    }
}
