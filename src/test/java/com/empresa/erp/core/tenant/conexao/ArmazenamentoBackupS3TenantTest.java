package com.empresa.erp.core.tenant.conexao;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;

import com.empresa.erp.core.tenant.conexao.PreflightBackupTenant.Identidade;

import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.ChecksumMode;
import software.amazon.awssdk.services.s3.model.HeadObjectRequest;
import software.amazon.awssdk.services.s3.model.HeadObjectResponse;
import software.amazon.awssdk.services.s3.model.ObjectLockMode;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.PutObjectResponse;
import software.amazon.awssdk.services.s3.model.ServerSideEncryption;

class ArmazenamentoBackupS3TenantTest {
    private static final String CONTA = "123456789012";
    private static final String BUCKET = "erp-backups-fixture";
    private static final String PREFIXO = "backups/tenant";
    private static final String KMS = "arn:aws:kms:us-east-1:123456789012:key/12345678-1234-1234-1234-123456789012";
    private static final String VERSAO = "versao-imutavel-fixture";
    private static final Identidade ORIGEM = new Identidade(7, 11,
            java.util.UUID.fromString("12345678-1234-1234-1234-123456789012"), "erp_tenant_7");
    private static final byte[] PACOTE = "conteudo-sintetico-do-backup".getBytes(java.nio.charset.StandardCharsets.UTF_8);

    @TempDir
    Path diretorio;

    private final S3Client s3 = mock(S3Client.class);

    @Test
    void publicaEConfirmaVersaoChecksumRetencaoEChaveDeCriptografia() throws Exception {
        Path arquivo = arquivoPacote();
        String sha256 = sha256(PACOTE);
        String checksum = Base64.getEncoder().encodeToString(HexFormat.of().parseHex(sha256));
        when(s3.putObject(any(PutObjectRequest.class), any(RequestBody.class)))
                .thenReturn(PutObjectResponse.builder().versionId(VERSAO).build());
        when(s3.headObject(any(HeadObjectRequest.class))).thenReturn(confirmacao(PACOTE.length, checksum));

        String versao = armazenamento().publicar(ORIGEM, arquivo, PACOTE.length, sha256, prazo());

        assertEquals(VERSAO, versao);
        var putCaptor = ArgumentCaptor.forClass(PutObjectRequest.class);
        verify(s3).putObject(putCaptor.capture(), any(RequestBody.class));
        var put = putCaptor.getValue();
        assertEquals(BUCKET, put.bucket());
        assertEquals(CONTA, put.expectedBucketOwner());
        assertEquals("backups/tenant/tenant-7/localizacao-11/backup.zip", put.key());
        assertEquals(checksum, put.checksumSHA256());
        assertEquals(ObjectLockMode.COMPLIANCE, put.objectLockMode());
        assertTrue(put.objectLockRetainUntilDate().isAfter(Instant.now()));
        assertEquals(ServerSideEncryption.AWS_KMS, put.serverSideEncryption());
        assertEquals(KMS, put.ssekmsKeyId());
        assertEquals(sha256, put.metadata().get("sha256"));

        var headCaptor = ArgumentCaptor.forClass(HeadObjectRequest.class);
        verify(s3).headObject(headCaptor.capture());
        assertEquals(BUCKET, headCaptor.getValue().bucket());
        assertEquals(CONTA, headCaptor.getValue().expectedBucketOwner());
        assertEquals(put.key(), headCaptor.getValue().key());
        assertEquals(VERSAO, headCaptor.getValue().versionId());
        assertEquals(ChecksumMode.ENABLED, headCaptor.getValue().checksumMode());
    }

    @Test
    void recusaDigestDivergenteAntesDeAcessarS3() throws Exception {
        Path arquivo = arquivoPacote();

        assertThrows(IOException.class,
                () -> armazenamento().publicar(ORIGEM, arquivo, PACOTE.length, "0".repeat(64), prazo()));

        verifyNoInteractions(s3);
    }

    @Test
    void recusaConfirmacaoSemRetencaoImutavel() throws Exception {
        Path arquivo = arquivoPacote();
        String sha256 = sha256(PACOTE);
        when(s3.putObject(any(PutObjectRequest.class), any(RequestBody.class)))
                .thenReturn(PutObjectResponse.builder().versionId(VERSAO).build());
        when(s3.headObject(any(HeadObjectRequest.class))).thenReturn(HeadObjectResponse.builder()
                .versionId(VERSAO).contentLength((long) PACOTE.length)
                .checksumSHA256(Base64.getEncoder().encodeToString(HexFormat.of().parseHex(sha256)))
                .objectLockMode(ObjectLockMode.GOVERNANCE)
                .objectLockRetainUntilDate(Instant.now().plus(Duration.ofDays(30)))
                .serverSideEncryption(ServerSideEncryption.AWS_KMS).ssekmsKeyId(KMS).build());

        assertThrows(IOException.class,
                () -> armazenamento().publicar(ORIGEM, arquivo, PACOTE.length, sha256, prazo()));

        verify(s3).putObject(any(PutObjectRequest.class), any(RequestBody.class));
        verify(s3).headObject(any(HeadObjectRequest.class));
    }

    @Test
    void recusaTamanhoAcimaDoPutObjectAntesDeAcessarS3() {
        assertThrows(IOException.class,
                () -> armazenamento().publicar(ORIGEM, diretorio.resolve("inexistente.zip"),
                        5_000_000_001L, "0".repeat(64), prazo()));

        verifyNoInteractions(s3);
    }

    @Test
    void recusaDestinoSemChaveKmsImutavel() {
        assertThrows(IllegalArgumentException.class,
                () -> new ArmazenamentoBackupS3Tenant.Objeto(CONTA, BUCKET, PREFIXO,
                        Duration.ofDays(30), "alias/chave-nao-fixada"));
        verifyNoInteractions(s3);
    }

    private ArmazenamentoBackupS3Tenant armazenamento() {
        return new ArmazenamentoBackupS3Tenant(s3,
                new ArmazenamentoBackupS3Tenant.Objeto(CONTA, BUCKET, PREFIXO, Duration.ofDays(30), KMS));
    }

    private Path arquivoPacote() throws IOException {
        Path arquivo = diretorio.resolve("backup.zip");
        return Files.write(arquivo, PACOTE);
    }

    private static HeadObjectResponse confirmacao(long tamanho, String checksum) {
        return HeadObjectResponse.builder().versionId(VERSAO).contentLength(tamanho).checksumSHA256(checksum)
                .objectLockMode(ObjectLockMode.COMPLIANCE)
                .objectLockRetainUntilDate(Instant.now().plus(Duration.ofDays(31)))
                .serverSideEncryption(ServerSideEncryption.AWS_KMS).ssekmsKeyId(KMS).build();
    }

    private static String sha256(byte[] conteudo) throws Exception {
        return HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(conteudo));
    }

    private static long prazo() {
        return System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
    }
}
