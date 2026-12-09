package com.empresa.erp.core.tenant.conexao;

import java.io.IOException;
import java.nio.channels.Channels;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.PublicKey;
import java.util.Objects;
import java.util.Set;

import com.empresa.erp.core.tenant.conexao.PreflightBackupTenant.ObservacaoDestino;
import com.empresa.erp.core.tenant.conexao.PreflightBackupTenant.Plano;

/** Leitor explícito do armazenamento externo Windows. Nunca entrega o backup a um restaurador. */
public final class LeitorBackupTenantIsolado {

    private static final int LIMITE_CAPTURA_ISOLADA = 16 * 1024 * 1024;

    private final Path diretorio;
    private final PublicKey chave;
    private final PreflightBackupTenant preflight = new PreflightBackupTenant();

    public LeitorBackupTenantIsolado(Path diretorio, PublicKey chave) {
        if (!System.getProperty("os.name", "").startsWith("Windows")
                || diretorio == null || !diretorio.isAbsolute() || !diretorio.equals(diretorio.normalize())
                || !Path.of("C:/").equals(diretorio.getRoot()) || diretorio.startsWith(Path.of("").toAbsolutePath())) {
            throw new IllegalArgumentException("Repositorio externo de backup invalido.");
        }
        this.diretorio = diretorio;
        this.chave = Objects.requireNonNull(chave);
    }

    /** Use a referência numérica do catálogo e a observação vigente da infraestrutura autorizada. */
    public boolean verificar(long referencia, Plano plano, ObservacaoDestino destino, long limiteBytes, long limiteNanos) {
        return ler(referencia, limiteBytes, limiteNanos, false,
                (manifesto, assinatura, entrada) ->
                        preflight.verificar(plano, destino, chave, manifesto, assinatura, entrada, limiteBytes, limiteNanos));
    }

    /**
     * Captura a cópia em memória antes de verificar. Um consumidor futuro precisa usar
     * exclusivamente o conteúdo do resultado, mantendo suas próprias verificações de posse.
     */
    public java.util.Optional<ArtefatoVerificado> capturar(long referencia, Plano plano, ObservacaoDestino destino,
            int limiteBytes, long limiteNanos) {
        if (limiteBytes > LIMITE_CAPTURA_ISOLADA) {
            return java.util.Optional.empty();
        }
        return ler(referencia, limiteBytes, limiteNanos, java.util.Optional.<ArtefatoVerificado>empty(),
                (manifesto, assinatura, entrada) -> {
                    var copia = new java.io.ByteArrayOutputStream(Math.min(limiteBytes, 64 * 1024));
                    byte[] buffer = new byte[64 * 1024];
                    long restante = (long) limiteBytes + 1;
                    while (restante > 0 && limiteNanos - System.nanoTime() > 0
                            && !Thread.currentThread().isInterrupted()) {
                        int lidos = entrada.read(buffer, 0, (int) Math.min(restante, buffer.length));
                        if (lidos < 0) {
                            byte[] conteudo = copia.toByteArray();
                            return preflight.verificar(plano, destino, chave, manifesto, assinatura,
                                    new java.io.ByteArrayInputStream(conteudo), limiteBytes, limiteNanos)
                                    ? java.util.Optional.of(new ArtefatoVerificado(plano, conteudo))
                                    : java.util.Optional.empty();
                        }
                        if (lidos == 0) {
                            break;
                        }
                        copia.write(buffer, 0, lidos);
                        restante -= lidos;
                    }
                    return java.util.Optional.empty();
                });
    }

    private <T> T ler(long referencia, long limiteBytes, long limiteNanos, T rejeitado, Leitura<T> leitura) {
        if (referencia <= 0 || limiteBytes <= 0 || limiteNanos - System.nanoTime() <= 0) {
            return rejeitado;
        }
        try {
            RegistroObservacaoProvisionamento.ArquivoProtegido.verificarDiretorioLeitura(diretorio);
            String nome = Long.toString(referencia);
            byte[] manifesto = RegistroObservacaoProvisionamento.ArquivoProtegido
                    .lerProtegido(diretorio.resolve(nome + ".json"), 16 * 1024);
            byte[] assinatura = RegistroObservacaoProvisionamento.ArquivoProtegido
                    .lerProtegido(diretorio.resolve(nome + ".sig"), 64);
            Path artefato = diretorio.resolve(nome + ".backup");
            RegistroObservacaoProvisionamento.ArquivoProtegido.verificarCaminho(artefato, false);
            if (Files.isWritable(artefato)) {
                return rejeitado;
            }
            try (var canal = Files.newByteChannel(artefato, Set.of(StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS));
                    var entrada = Channels.newInputStream(canal)) {
                return leitura.aplicar(manifesto, assinatura, entrada);
            }
        } catch (IOException | RuntimeException falha) {
            return rejeitado;
        }
    }

    private interface Leitura<T> {
        T aplicar(byte[] manifesto, byte[] assinatura, java.io.InputStream entrada) throws IOException;
    }

    public static final class ArtefatoVerificado {
        private final Plano plano;
        private final byte[] conteudo;
        private final String sha256;

        private ArtefatoVerificado(Plano plano, byte[] conteudo) {
            this.plano = plano;
            this.conteudo = conteudo;
            try {
                this.sha256 = java.util.HexFormat.of().formatHex(
                        java.security.MessageDigest.getInstance("SHA-256").digest(conteudo));
            } catch (java.security.NoSuchAlgorithmException falha) {
                throw new IllegalStateException("Digest do artefato indisponivel.");
            }
        }

        public String sha256() {
            return sha256;
        }

        public Plano plano() {
            return plano;
        }

        public java.io.InputStream abrir() {
            return new java.io.ByteArrayInputStream(conteudo);
        }
    }
}
