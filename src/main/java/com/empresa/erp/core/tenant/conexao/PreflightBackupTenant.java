package com.empresa.erp.core.tenant.conexao;

import java.io.IOException;
import java.io.InputStream;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.PublicKey;
import java.security.Signature;
import java.util.HexFormat;
import java.util.Objects;
import java.util.UUID;

import com.empresa.erp.core.tenant.localizacao.NomeBancoTenant;

import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.MapperFeature;
import tools.jackson.databind.json.JsonMapper;

/** Verifica o artefato e o plano. O resultado não concede posse nem autoriza restauração. */
public final class PreflightBackupTenant {

    private static final int LIMITE_MANIFESTO = 16 * 1024;
    private static final JsonMapper JSON = JsonMapper.builder()
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .disable(StreamReadFeature.INCLUDE_SOURCE_IN_LOCATION)
            .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .disable(MapperFeature.ALLOW_COERCION_OF_SCALARS)
            .build();

    public boolean verificar(Plano plano, ObservacaoDestino observacao, PublicKey chaveConfiavel,
            byte[] manifesto, byte[] assinatura, InputStream artefato, long limiteBytes, long limiteNanos) {
        Objects.requireNonNull(artefato);
        if (plano == null || observacao == null || chaveConfiavel == null
                || manifesto == null || manifesto.length == 0 || manifesto.length > LIMITE_MANIFESTO
                || assinatura == null || assinatura.length != 64 || limiteBytes <= 0
                || !plano.destino().equals(observacao.destino()) || !observacao.ausenciaConfirmada()
                || !observacao.propriedadeConfirmada() || !vigente(limiteNanos)) {
            return false;
        }
        try {
            byte[] dados = manifesto.clone();
            Signature verificador = Signature.getInstance("Ed25519");
            verificador.initVerify(chaveConfiavel);
            verificador.update(dados);
            if (!verificador.verify(assinatura.clone())) {
                return false;
            }
            var registro = JSON.readValue(dados, Manifesto.class);
            return registro != null && "dpt-backup-tenant-v1".equals(registro.finalidade())
                    && plano.origem().equals(registro.origem()) && plano.versaoFlyway().equals(registro.versaoFlyway())
                    && registro.completo() && registro.tamanho() > 0 && registro.tamanho() <= limiteBytes
                    && registro.sha256() != null && registro.sha256().matches("[0-9a-f]{64}")
                    && (registro.conteudoSha256() == null || registro.conteudoSha256().matches("[0-9a-f]{64}"))
                    && conferirConteudo(artefato, registro, limiteNanos);
        } catch (GeneralSecurityException | IOException | RuntimeException falha) {
            return false;
        }
    }

    /** A fonte deve abrir a versão exata em armazenamento imutável, com I/O limitado pelo prazo. */
    public java.util.Optional<ReferenciaVerificada> verificarVersao(Plano plano, ObservacaoDestino observacao,
            PublicKey chave, byte[] manifesto, byte[] assinatura, String versao, FonteImutavel fonte,
            long limiteBytes, long limiteNanos) {
        if (versao == null || versao.isBlank() || fonte == null || !vigente(limiteNanos)) {
            return java.util.Optional.empty();
        }
        byte[] dados = manifesto == null || manifesto.length > LIMITE_MANIFESTO ? null : manifesto.clone();
        if (dados == null) {
            return java.util.Optional.empty();
        }
        try (InputStream entrada = fonte.abrirVersaoExata(versao, limiteNanos)) {
            if (!verificar(plano, observacao, chave, dados, assinatura, entrada, limiteBytes, limiteNanos)) {
                return java.util.Optional.empty();
            }
            Manifesto validado = JSON.readValue(dados, Manifesto.class);
            if (validado.conteudoSha256() != null && !versao.equals(validado.versaoObjeto())) {
                return java.util.Optional.empty();
            }
            if (ExportarBackupMySqlShellTenant.PERFIL.equals(validado.perfilConteudo())) {
                try (InputStream pacote = fonte.abrirVersaoExata(versao, limiteNanos)) {
                    if (!ExportarBackupMySqlShellTenant.conferirPacote(
                            pacote, validado.conteudoSha256(), limiteBytes, limiteNanos)) {
                        return java.util.Optional.empty();
                    }
                }
            }
            return java.util.Optional.of(new ReferenciaVerificada(plano, versao,
                    validado.sha256(), validado.tamanho(), validado.conteudoSha256(), validado.perfilConteudo(), fonte, limiteNanos));
        } catch (IOException | RuntimeException falha) {
            return java.util.Optional.empty();
        }
    }

    @FunctionalInterface
    public interface FonteImutavel {
        InputStream abrirVersaoExata(String versao, long limiteNanos) throws IOException;
    }

    public static final class ReferenciaVerificada {
        private final Plano plano;
        private final String versao;
        private final String sha256;
        private final long tamanho;
        private final String conteudoSha256;
        private final String perfilConteudo;
        private final FonteImutavel fonte;
        private final long limiteNanos;

        private ReferenciaVerificada(Plano plano, String versao, String sha256, long tamanho,
                String conteudoSha256, String perfilConteudo, FonteImutavel fonte, long limiteNanos) {
            this.plano = plano;
            this.versao = versao;
            this.sha256 = sha256;
            this.tamanho = tamanho;
            this.conteudoSha256 = conteudoSha256;
            this.perfilConteudo = perfilConteudo;
            this.fonte = fonte;
            this.limiteNanos = limiteNanos;
        }

        public Plano plano() { return plano; }
        public String versao() { return versao; }
        public String sha256() { return sha256; }
        public long tamanho() { return tamanho; }
        public String conteudoSha256() { return conteudoSha256; }
        public String perfilConteudo() { return perfilConteudo; }

        public InputStream abrir() throws IOException {
            if (!vigente(limiteNanos)) {
                throw new IOException("Prazo do artefato de recuperacao encerrado.");
            }
            return fonte.abrirVersaoExata(versao, limiteNanos);
        }
    }

    private static boolean conferirConteudo(InputStream artefato, Manifesto manifesto, long limite)
            throws IOException, GeneralSecurityException {
        var digest = MessageDigest.getInstance("SHA-256");
        byte[] buffer = new byte[64 * 1024];
        long faltam = manifesto.tamanho();
        while (faltam > 0 && vigente(limite)) {
            int lidos = artefato.read(buffer, 0, (int) Math.min(faltam, buffer.length));
            if (lidos <= 0) {
                return false;
            }
            digest.update(buffer, 0, lidos);
            faltam -= lidos;
        }
        return faltam == 0 && vigente(limite) && artefato.read() == -1 && vigente(limite)
                && MessageDigest.isEqual(digest.digest(), HexFormat.of().parseHex(manifesto.sha256()));
    }

    private static boolean vigente(long limite) {
        return limite - System.nanoTime() > 0 && !Thread.currentThread().isInterrupted();
    }

    public record Identidade(long tenant, long localizacao, UUID instancia, String banco) {
        public Identidade {
            if (tenant <= 0 || localizacao <= 0 || instancia == null) {
                throw new IllegalArgumentException("Identidade de backup invalida.");
            }
            if (!new NomeBancoTenant(banco).valor().equals(banco)) {
                throw new IllegalArgumentException("Nome de banco de backup deve ser canonico.");
            }
        }
    }

    /** O plano deve vir do catálogo autorizado. O chamador fornece fluxo com leitura limitada em tempo. */
    public record Plano(Identidade origem, Identidade destino, String versaoFlyway) {
        public Plano {
            if (origem == null || destino == null || origem.tenant() != destino.tenant()
                    || origem.localizacao() == destino.localizacao()
                    || (origem.instancia().equals(destino.instancia()) && origem.banco().equals(destino.banco()))
                    || versaoFlyway == null || !versaoFlyway.matches("[0-9]+([._][0-9]+)*")
                    || versaoFlyway.length() > 50) {
                throw new IllegalArgumentException("Plano de recuperacao invalido.");
            }
        }
    }

    /** Produzida pelo observador autorizado, com confirmação positiva de propriedade e visibilidade. */
    public record ObservacaoDestino(Identidade destino, boolean propriedadeConfirmada, boolean ausenciaConfirmada) {
    }

    public record Manifesto(String finalidade, Identidade origem, String versaoFlyway,
            boolean completo, long tamanho, String sha256, String conteudoSha256, String versaoObjeto, String perfilConteudo) {
        public Manifesto {
            if (perfilConteudo != null && (!perfilConteudo.matches("[a-z0-9_]{1,64}") || conteudoSha256 == null)) {
                throw new IllegalArgumentException("Perfil do manifesto invalido.");
            }
        }

        public Manifesto(String finalidade, Identidade origem, String versaoFlyway, boolean completo,
                long tamanho, String sha256, String conteudoSha256, String versaoObjeto) {
            this(finalidade, origem, versaoFlyway, completo, tamanho, sha256, conteudoSha256, versaoObjeto, null);
        }
        public Manifesto(String finalidade, Identidade origem, String versaoFlyway,
                boolean completo, long tamanho, String sha256) {
            this(finalidade, origem, versaoFlyway, completo, tamanho, sha256, null, null, null);
        }
    }
}
