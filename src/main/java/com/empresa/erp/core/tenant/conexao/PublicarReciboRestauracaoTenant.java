package com.empresa.erp.core.tenant.conexao;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.Signature;
import java.util.Objects;

import com.empresa.erp.core.tenant.conexao.ObservadorRestauracaoTenant.Evidencia;

/** Executado pelo emissor segregado, com acesso apenas à evidência positiva e à chave de publicação. */
public final class PublicarReciboRestauracaoTenant {
    private final Path diretorio;
    private final PrivateKey chave;
    private final java.security.PublicKey observador;

    public PublicarReciboRestauracaoTenant(Path diretorio, PrivateKey chave, java.security.PublicKey observador) {
        this.diretorio = Objects.requireNonNull(diretorio);
        this.chave = Objects.requireNonNull(chave);
        this.observador = Objects.requireNonNull(observador);
        if (!diretorio.isAbsolute() || !diretorio.equals(diretorio.normalize())) {
            throw new IllegalArgumentException("Diretorio de publicacao invalido.");
        }
    }

    public boolean publicar(Evidencia evidencia, byte[] prova) throws IOException {
        if (evidencia == null || prova == null || prova.length != 64 || !evidencia.vigente()) {
            return false;
        }
        try {
            var autenticacao = Signature.getInstance("Ed25519");
            autenticacao.initVerify(observador);
            autenticacao.update(evidencia.conteudoAutenticado());
            if (!autenticacao.verify(prova.clone())) {
                return false;
            }
            if (!Files.isDirectory(diretorio, LinkOption.NOFOLLOW_LINKS) || !diretorio.equals(diretorio.toRealPath())) {
                throw new IOException("Diretorio de publicacao invalido.");
            }
            String nome = evidencia.despacho().toString();
            byte[] dados = evidencia.dados();
            var assinador = Signature.getInstance("Ed25519");
            assinador.initSign(chave);
            assinador.update(dados);
            byte[] assinatura = assinador.sign();
            Path sig = diretorio.resolve(nome + ".sig");
            Path recibo = diretorio.resolve(nome + ".receipt");
            conferirExistente(recibo, dados);
            if (!evidencia.vigente()) {
                return false;
            }
            publicarSemSobrescrever(sig, assinatura);
            if (!evidencia.vigente()) {
                return false;
            }
            publicarSemSobrescrever(recibo, dados);
            return true;
        } catch (GeneralSecurityException | IllegalStateException | UnsupportedOperationException falha) {
            throw new IOException("Publicacao do recibo indisponivel.");
        }
    }

    private void publicarSemSobrescrever(Path alvo, byte[] dados) throws IOException {
        Path temporario = Files.createTempFile(diretorio, ".restauracao-", ".tmp");
        try {
            try (var canal = FileChannel.open(temporario, StandardOpenOption.WRITE)) {
                var buffer = ByteBuffer.wrap(dados);
                while (buffer.hasRemaining()) {
                    canal.write(buffer);
                }
                canal.force(true);
            }
            try {
                Files.createLink(alvo, temporario);
            } catch (FileAlreadyExistsException conflito) {
                conferirExistente(alvo, dados);
            }
        } finally {
            Files.deleteIfExists(temporario);
        }
    }

    private static void conferirExistente(Path alvo, byte[] esperados) throws IOException {
        if (Files.notExists(alvo, LinkOption.NOFOLLOW_LINKS)) {
            return;
        }
        if (!Files.isRegularFile(alvo, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Publicacao conflitante.");
        }
        try (var entrada = Files.newInputStream(alvo, LinkOption.NOFOLLOW_LINKS)) {
            if (!MessageDigest.isEqual(esperados, entrada.readNBytes(esperados.length + 1))) {
                throw new IOException("Publicacao conflitante.");
            }
        }
    }
}
