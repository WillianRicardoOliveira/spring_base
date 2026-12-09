package com.empresa.erp.domain.plataforma.tenant.service;

import java.security.GeneralSecurityException;
import java.security.PublicKey;
import java.security.Signature;
import java.time.Clock;
import java.time.Duration;
import java.util.Objects;
import java.util.function.Function;

import com.empresa.erp.domain.plataforma.tenant.service.ConfiguracaoEvidenciaEncerramentoTenant.Drenagem;
import com.empresa.erp.domain.plataforma.tenant.service.ConfiguracaoEvidenciaEncerramentoTenant.FonteDrenagem;
import com.empresa.erp.domain.plataforma.tenant.service.ConfiguracaoEvidenciaEncerramentoTenant.FonteInventario;
import com.empresa.erp.domain.plataforma.tenant.service.ConfiguracaoEvidenciaEncerramentoTenant.Inventario;
import com.empresa.erp.domain.plataforma.tenant.service.EvidenciaEncerramentoTenantPort.Alvo;

import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

/** Adapta registros assinados de infraestrutura sem confiar no transporte ou em dados da requisição. */
public final class EvidenciasEncerramentoAssinadas implements FonteInventario, FonteDrenagem {

    private static final int LIMITE_REGISTRO = 256 * 1024;
    private static final Duration VALIDADE_MAXIMA = Duration.ofMinutes(5);
    private static final JsonMapper JSON = JsonMapper.builder()
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .disable(StreamReadFeature.INCLUDE_SOURCE_IN_LOCATION)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .disable(tools.jackson.databind.MapperFeature.ALLOW_COERCION_OF_SCALARS)
            .build();

    private final Function<Alvo, Registro> inventarios;
    private final Function<Alvo, Registro> drenagens;
    private final PublicKey chaveInventario;
    private final PublicKey chaveDrenagem;
    private final Clock relogio;

    public EvidenciasEncerramentoAssinadas(Function<Alvo, Registro> inventarios, PublicKey chaveInventario,
            Function<Alvo, Registro> drenagens, PublicKey chaveDrenagem, Clock relogio) {
        this.inventarios = Objects.requireNonNull(inventarios);
        this.drenagens = Objects.requireNonNull(drenagens);
        this.chaveInventario = Objects.requireNonNull(chaveInventario);
        this.chaveDrenagem = Objects.requireNonNull(chaveDrenagem);
        this.relogio = Objects.requireNonNull(relogio);
        if (java.util.Arrays.equals(chaveInventario.getEncoded(), chaveDrenagem.getEncoded())) {
            throw new IllegalArgumentException("As fontes exigem chaves segregadas.");
        }
    }

    @Override
    public Inventario observarInventario(Alvo alvo) {
        var resposta = ler(inventarios, alvo, chaveInventario, RegistroInventario.class);
        return resposta != null && "dpt-encerramento-inventario-v1".equals(resposta.finalidade())
                && resposta.evidencia() != null && alvo.equals(resposta.evidencia().alvo())
                && vigente(resposta.emitidoEm(), resposta.expiraEm()) ? resposta.evidencia() : null;
    }

    @Override
    public Drenagem observarDrenagem(Alvo alvo) {
        var resposta = ler(drenagens, alvo, chaveDrenagem, RegistroDrenagem.class);
        return resposta != null && "dpt-encerramento-drenagem-v1".equals(resposta.finalidade())
                && resposta.evidencia() != null && alvo.equals(resposta.evidencia().alvo())
                && vigente(resposta.emitidoEm(), resposta.expiraEm()) ? resposta.evidencia() : null;
    }

    public static FonteDrenagem drenagemEvolucao(Function<Alvo, Registro> fonte, PublicKey chave, Clock relogio) {
        Objects.requireNonNull(fonte);
        Objects.requireNonNull(chave);
        Objects.requireNonNull(relogio);
        return alvo -> {
            var resposta = ler(fonte, alvo, chave, RegistroDrenagem.class);
            if (resposta == null || !"dpt-evolucao-drenagem-v1".equals(resposta.finalidade())
                    || resposta.evidencia() == null || !alvo.equals(resposta.evidencia().alvo())) {
                return null;
            }
            long agora = relogio.instant().getEpochSecond();
            return resposta.emitidoEm() > 0 && resposta.emitidoEm() <= agora && resposta.expiraEm() > agora
                    && resposta.expiraEm() - resposta.emitidoEm() <= VALIDADE_MAXIMA.getSeconds()
                    ? resposta.evidencia() : null;
        };
    }

    private boolean vigente(long emitidoEm, long expiraEm) {
        long agora = relogio.instant().getEpochSecond();
        return emitidoEm > 0 && emitidoEm <= agora && expiraEm > agora
                && expiraEm - emitidoEm <= VALIDADE_MAXIMA.getSeconds();
    }

    private static <T> T ler(Function<Alvo, Registro> fonte, Alvo alvo, PublicKey chave, Class<T> tipo) {
        try {
            Registro registro = fonte.apply(alvo);
            if (registro == null) {
                return null;
            }
            Signature assinatura = Signature.getInstance("Ed25519");
            assinatura.initVerify(chave);
            assinatura.update(registro.conteudo);
            return assinatura.verify(registro.assinatura) ? JSON.readValue(registro.conteudo, tipo) : null;
        } catch (GeneralSecurityException | RuntimeException falha) {
            return null;
        }
    }

    /** Os leitores externos devem limitar a leitura e encerrar em prazo finito. */
    public static final class Registro {
        private final byte[] conteudo;
        private final byte[] assinatura;

        public Registro(byte[] conteudo, byte[] assinatura) {
            if (conteudo == null || conteudo.length == 0 || conteudo.length > LIMITE_REGISTRO
                    || assinatura == null || assinatura.length != 64) {
                throw new IllegalArgumentException("Registro de evidencia invalido.");
            }
            this.conteudo = conteudo.clone();
            this.assinatura = assinatura.clone();
        }
    }

    public record RegistroInventario(String finalidade, long emitidoEm, long expiraEm, Inventario evidencia) {
    }

    public record RegistroDrenagem(String finalidade, long emitidoEm, long expiraEm, Drenagem evidencia) {
    }
}
