package com.empresa.erp.core.tenant.conexao;

import java.io.IOException;
import java.io.InputStream;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;

import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.ObjectLockMode;

/** Instância vinculada a um único objeto autorizado pelo catálogo. */
public final class FonteBackupS3Tenant implements PreflightBackupTenant.FonteImutavel {
    private final S3Client s3;
    private final Objeto objeto;

    public FonteBackupS3Tenant(S3Client s3, Objeto objeto) {
        this.s3 = Objects.requireNonNull(s3);
        this.objeto = Objects.requireNonNull(objeto);
    }

    @Override
    public InputStream abrirVersaoExata(String versao, long limiteNanos) throws IOException {
        long restante = limiteNanos - System.nanoTime();
        if (!objeto.versao().equals(versao) || restante <= 0 || Thread.currentThread().isInterrupted()) {
            throw new IOException("Versao de backup inelegivel.");
        }
        try {
            Duration prazo = Duration.ofNanos(restante).compareTo(Duration.ofSeconds(30)) > 0
                    ? Duration.ofSeconds(30) : Duration.ofNanos(restante);
            var fluxo = s3.getObject(GetObjectRequest.builder()
                    .bucket(objeto.bucket()).key(objeto.chave()).versionId(versao)
                    .expectedBucketOwner(objeto.conta())
                    .overrideConfiguration(config -> config.apiCallTimeout(prazo)).build());
            var resposta = fluxo.response();
            if (!versao.equals(resposta.versionId()) || resposta.objectLockMode() != ObjectLockMode.COMPLIANCE
                    || resposta.objectLockRetainUntilDate() == null
                    || !resposta.objectLockRetainUntilDate().isAfter(Instant.now())
                    || limiteNanos - System.nanoTime() <= 0) {
                fluxo.abort();
                throw new IOException("Protecao da versao de backup nao comprovada.");
            }
            return fluxo;
        } catch (RuntimeException falha) {
            throw new IOException("Fonte de backup indisponivel.");
        }
    }

    public record Objeto(String conta, String bucket, String chave, String versao) {
        public Objeto {
            if (conta == null || !conta.matches("[0-9]{12}") || bucket == null
                    || !bucket.matches("[a-z0-9][a-z0-9.-]{1,61}[a-z0-9]")
                    || chave == null || chave.isBlank() || versao == null || versao.isBlank()
                    || "null".equals(versao)) {
                throw new IllegalArgumentException("Referencia de backup invalida.");
            }
        }
    }
}
