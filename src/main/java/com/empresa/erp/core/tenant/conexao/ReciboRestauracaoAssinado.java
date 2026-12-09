package com.empresa.erp.core.tenant.conexao;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.PublicKey;
import java.security.Signature;
import java.util.Arrays;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Objects;
import java.util.UUID;

import com.empresa.erp.domain.plataforma.tenant.service.PosseManutencaoTenantRepository.IntencaoObservada;
import com.empresa.erp.domain.plataforma.tenant.service.PosseManutencaoTenantRepository.VerificadorRecibo;

/** Confirma apenas o efeito observado pelo signatário de restauração. */
public final class ReciboRestauracaoAssinado implements VerificadorRecibo {
    private static final int MAX_RECIBO = 4096;
    private final PublicKey chave;
    private final Fonte fonte;

    public ReciboRestauracaoAssinado(PublicKey chave, Fonte fonte) {
        this.chave = Objects.requireNonNull(chave);
        this.fonte = Objects.requireNonNull(fonte);
    }

    @Override
    public String etapa() {
        return "RESTAURACAO";
    }

    @Override
    public String confirmar(IntencaoObservada intencao) {
        if (intencao == null || intencao.chave() == null || intencao.despacho() == null
                || !etapa().equals(intencao.etapa()) || intencao.chave().tenant() <= 0
                || intencao.chave().operacao() <= 0 || intencao.geracao() <= 0 || intencao.revisaoDespacho() <= 0
                || !digestValido(intencao.atestadoDestino()) || !digestValido(intencao.digestRequisicao())) {
            return null;
        }
        try {
            var recibo = fonte.ler(intencao.despacho());
            if (recibo == null || recibo.dados() == null || recibo.assinatura() == null
                    || recibo.dados().length > MAX_RECIBO || recibo.assinatura().length != 64) {
                return null;
            }
            byte[] dados = recibo.dados().clone();
            byte[] prefixo = prefixo(intencao);
            if (dados.length <= prefixo.length
                    || !Arrays.equals(prefixo, 0, prefixo.length, dados, 0, prefixo.length)
                    || !intencao.digestRequisicao().equals(sha256(Arrays.copyOfRange(dados, prefixo.length, dados.length)))) {
                return null;
            }
            var verificador = Signature.getInstance("Ed25519");
            verificador.initVerify(chave);
            verificador.update(dados);
            return verificador.verify(recibo.assinatura().clone()) ? sha256(dados) : null;
        } catch (IOException | GeneralSecurityException | RuntimeException falha) {
            return null;
        }
    }

    /** Conteúdo canônico comum à intenção durável e ao observador independente. */
    public static byte[] requisicao(PreparacaoRecuperacaoTenant.Artefato artefato) {
        var destino = artefato.plano().destino();
        String versao = artefato.versionado() == null ? "" : artefato.versionado().versao();
        String codificada = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(versao.getBytes(StandardCharsets.UTF_8));
        if (codificada.length() > 2048) {
            throw new IllegalArgumentException("Versao de restauracao invalida.");
        }
        return String.join("\n", "dpt-restauracao-requisicao-v1",
                artefato.versionado() == null ? "LOCAL" : "VERSIONADO", codificada, artefato.sha256(),
                Long.toString(destino.tenant()), Long.toString(destino.localizacao()),
                destino.instancia().toString(), destino.banco()).getBytes(StandardCharsets.UTF_8);
    }

    public static byte[] conteudo(IntencaoObservada intencao, byte[] requisicao) {
        byte[] prefixo = prefixo(intencao);
        byte[] dados = Arrays.copyOf(prefixo, prefixo.length + requisicao.length);
        System.arraycopy(requisicao, 0, dados, prefixo.length, requisicao.length);
        return dados;
    }

    private static byte[] prefixo(IntencaoObservada intencao) {
        return String.join("\n", "dpt-restauracao-recibo-v1", "RESTAURACAO_OBSERVADA",
                Long.toString(intencao.chave().tenant()), Long.toString(intencao.chave().operacao()),
                intencao.despacho().toString(), Long.toString(intencao.revisaoDespacho()),
                Long.toString(intencao.geracao()), intencao.etapa(), intencao.atestadoDestino(), "")
                .getBytes(StandardCharsets.US_ASCII);
    }

    public static String sha256(byte[] dados) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(dados));
        } catch (GeneralSecurityException falha) {
            throw new IllegalStateException("SHA-256 indisponivel.");
        }
    }

    private static boolean digestValido(String valor) {
        return valor != null && valor.matches("[0-9a-f]{64}");
    }

    @FunctionalInterface
    public interface Fonte {
        Recibo ler(UUID despacho) throws IOException;
    }

    public record Recibo(byte[] dados, byte[] assinatura) {
    }
}
