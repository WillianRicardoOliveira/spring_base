package com.empresa.erp.core.tenant.conexao;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.Base64;

import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/** Envelope interno, com dados autenticados que vinculam a mensagem a um único convite. */
final class CriptografiaConviteProvisionamento {

    static final int FORMATO = 1;
    private static final int TAMANHO_NONCE = 12;
    private static final int TAG_BITS = 128;
    private static final int TAMANHO_TOKEN = 43;
    private final SecureRandom aleatorio = new SecureRandom();
    private final ChaveConviteProvisionamentoPort chaves;

    CriptografiaConviteProvisionamento(ChaveConviteProvisionamentoPort chaves) {
        this.chaves = chaves;
    }

    ChaveConviteProvisionamentoPort.Chave chaveVigente() {
        try {
            return java.util.Objects.requireNonNull(chaves.vigente());
        } catch (RuntimeException falha) {
            throw indisponivel();
        }
    }

    Envelope cifrar(String token, Vinculo vinculo, ChaveConviteProvisionamentoPort.Chave chave) {
        byte[] claro = token.getBytes(StandardCharsets.US_ASCII);
        try {
            if (claro.length != TAMANHO_TOKEN) {
                throw indisponivel();
            }
            byte[] nonce = new byte[TAMANHO_NONCE];
            aleatorio.nextBytes(nonce);
            var cifra = cifra(Cipher.ENCRYPT_MODE, chave.material(), chave.versao(), nonce, vinculo);
            return new Envelope(chave.versao(), nonce, cifra.doFinal(claro));
        } catch (GeneralSecurityException | RuntimeException falha) {
            throw indisponivel();
        } finally {
            Arrays.fill(claro, (byte) 0);
        }
    }

    boolean confirmaHash(Envelope envelope, Vinculo vinculo, String hash) {
        byte[] claro = null;
        try {
            var chave = chaves.autorizada(envelope.chaveVersao()).orElseThrow();
            claro = cifra(Cipher.DECRYPT_MODE, chave, envelope.chaveVersao(), envelope.nonce(), vinculo)
                    .doFinal(envelope.conteudo());
            byte[] esperado = Base64.getUrlDecoder().decode(hash);
            return claro.length == TAMANHO_TOKEN
                    && MessageDigest.isEqual(esperado, MessageDigest.getInstance("SHA-256").digest(claro));
        } catch (GeneralSecurityException | RuntimeException falha) {
            return false;
        } finally {
            if (claro != null) {
                Arrays.fill(claro, (byte) 0);
            }
        }
    }

    String abrirParaEnvio(Envelope envelope, Vinculo vinculo, String hash) {
        byte[] claro = null;
        try {
            var chave = chaves.autorizada(envelope.chaveVersao()).orElseThrow();
            claro = cifra(Cipher.DECRYPT_MODE, chave, envelope.chaveVersao(), envelope.nonce(), vinculo)
                    .doFinal(envelope.conteudo());
            if (claro.length != TAMANHO_TOKEN || !MessageDigest.isEqual(Base64.getUrlDecoder().decode(hash),
                    MessageDigest.getInstance("SHA-256").digest(claro))) {
                throw indisponivel();
            }
            return new String(claro, StandardCharsets.US_ASCII);
        } catch (GeneralSecurityException | RuntimeException falha) {
            throw indisponivel();
        } finally {
            if (claro != null) {
                Arrays.fill(claro, (byte) 0);
            }
        }
    }

    private static Cipher cifra(int modo, SecretKey chave, String versao, byte[] nonce, Vinculo vinculo)
            throws GeneralSecurityException {
        var cifra = Cipher.getInstance("AES/GCM/NoPadding");
        cifra.init(modo, chave, new GCMParameterSpec(TAG_BITS, nonce));
        byte[] rotulo = ("erp:dpt:envio-convite:" + versao).getBytes(StandardCharsets.US_ASCII);
        byte[] dadosAutenticados = ByteBuffer.allocate(4 + rotulo.length + Long.BYTES * 4)
                .putInt(FORMATO).put(rotulo).putLong(vinculo.tenant()).putLong(vinculo.operacao())
                .putLong(vinculo.convite()).putLong(vinculo.expiraUtc().toEpochSecond(ZoneOffset.UTC)).array();
        cifra.updateAAD(dadosAutenticados);
        return cifra;
    }

    private static IllegalStateException indisponivel() {
        return new IllegalStateException("Protecao do convite de provisionamento indisponivel.");
    }

    record Vinculo(long tenant, long operacao, long convite, LocalDateTime expiraUtc) {
        Vinculo {
            if (tenant <= 0 || operacao <= 0 || convite <= 0 || expiraUtc == null || expiraUtc.getNano() != 0) {
                throw new IllegalArgumentException("Vinculo do envelope invalido.");
            }
        }
    }

    record Envelope(String chaveVersao, byte[] nonce, byte[] conteudo) {
        Envelope {
            if (chaveVersao == null || !chaveVersao.matches("[A-Za-z0-9._-]{1,100}")
                    || nonce == null || nonce.length != TAMANHO_NONCE || conteudo == null
                    || conteudo.length != TAMANHO_TOKEN + TAG_BITS / Byte.SIZE) {
                throw indisponivel();
            }
            nonce = nonce.clone();
            conteudo = conteudo.clone();
        }

        @Override
        public byte[] nonce() {
            return nonce.clone();
        }

        @Override
        public byte[] conteudo() {
            return conteudo.clone();
        }

        @Override
        public String toString() {
            return "EnvelopeConvite[conteudo=REDACTED]";
        }
    }
}
