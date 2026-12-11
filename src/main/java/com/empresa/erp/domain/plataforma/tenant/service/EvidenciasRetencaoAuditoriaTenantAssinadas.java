package com.empresa.erp.domain.plataforma.tenant.service;

import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.PublicKey;
import java.security.Signature;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Objects;
import java.util.function.Function;

import com.empresa.erp.domain.plataforma.tenant.service.AutorizacaoConsultaAuditoriaTenant.Trilha;
import com.empresa.erp.domain.plataforma.tenant.service.EvidenciaInventarioRetencaoAuditoriaTenantPort.Alvo;
import com.empresa.erp.domain.plataforma.tenant.service.EvidenciaInventarioRetencaoAuditoriaTenantPort.Evidencia;
import com.empresa.erp.domain.plataforma.tenant.service.EvidenciaInventarioRetencaoAuditoriaTenantPort;
import com.empresa.erp.domain.plataforma.tenant.service.PoliticaRetencaoAuditoriaTenant.CategoriaRegistro;
import com.empresa.erp.domain.plataforma.tenant.service.PoliticaRetencaoAuditoriaTenant.Classe;
import com.empresa.erp.domain.plataforma.tenant.service.PoliticaRetencaoAuditoriaTenant.Meio;
import com.empresa.erp.domain.plataforma.tenant.service.PoliticaRetencaoAuditoriaTenant.Preservacao;

import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.MapperFeature;
import tools.jackson.databind.json.JsonMapper;

/** Verifica inventários assinados, recentes e vinculados ao escopo de retenção solicitado. */
public final class EvidenciasRetencaoAuditoriaTenantAssinadas
        implements EvidenciaInventarioRetencaoAuditoriaTenantPort {

    private static final String FINALIDADE = "dpt-retencao-auditoria-inventario-v1";
    private static final int LIMITE_REGISTRO = 256 * 1024;
    private static final Duration VALIDADE_MAXIMA = Duration.ofMinutes(5);
    private static final JsonMapper JSON = JsonMapper.builder()
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .disable(StreamReadFeature.INCLUDE_SOURCE_IN_LOCATION)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .disable(MapperFeature.ALLOW_COERCION_OF_SCALARS)
            .build();

    private final Function<Alvo, Registro> fonte;
    private final PublicKey chave;
    private final Clock relogio;

    public EvidenciasRetencaoAuditoriaTenantAssinadas(Function<Alvo, Registro> fonte,
            PublicKey chave, Clock relogio) {
        this.fonte = Objects.requireNonNull(fonte);
        this.chave = Objects.requireNonNull(chave);
        this.relogio = Objects.requireNonNull(relogio);
    }

    @Override
    public Evidencia verificar(Alvo alvo) {
        if (alvo == null) {
            return null;
        }
        try {
            Registro registro = fonte.apply(alvo);
            if (registro == null) {
                return null;
            }
            Signature assinatura = Signature.getInstance("Ed25519");
            assinatura.initVerify(chave);
            assinatura.update(registro.conteudo);
            if (!assinatura.verify(registro.assinatura)) {
                return null;
            }

            RegistroInventario inventario = JSON.readValue(registro.conteudo, RegistroInventario.class);
            if (inventario == null || !FINALIDADE.equals(inventario.finalidade())
                    || inventario.trilha() == null || inventario.meio() == null || inventario.categoria() == null
                    || inventario.preservacao() == null) {
                return null;
            }
            var classe = new Classe(inventario.trilha(), inventario.meio(), inventario.categoria());
            if (inventario.tenant() != alvo.tenant() || !classe.equals(alvo.classe())
                    || !vigente(inventario.emitidoEmEpochSecond(), inventario.expiraEmEpochSecond())
                    || (!inventario.inventarioCompleto()
                            && inventario.preservacao() == Preservacao.AUSENCIA_COMPROVADA)) {
                return null;
            }
            return new Evidencia(alvo, inventario.inventarioCompleto(), inventario.preservacao(),
                    Instant.ofEpochSecond(inventario.emitidoEmEpochSecond()),
                    Instant.ofEpochSecond(inventario.expiraEmEpochSecond()), sha256(registro.conteudo));
        } catch (GeneralSecurityException | RuntimeException falha) {
            return null;
        }
    }

    private boolean vigente(long emitidoEm, long expiraEm) {
        long agora = relogio.instant().getEpochSecond();
        return emitidoEm > 0 && emitidoEm <= agora && expiraEm > agora && expiraEm > emitidoEm
                && expiraEm - emitidoEm <= VALIDADE_MAXIMA.getSeconds();
    }

    private static String sha256(byte[] conteudo) throws GeneralSecurityException {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(conteudo));
    }

    /** Conteúdo e assinatura são copiados para impedir mutação após a construção. */
    public static final class Registro {
        private final byte[] conteudo;
        private final byte[] assinatura;

        public Registro(byte[] conteudo, byte[] assinatura) {
            if (conteudo == null || conteudo.length == 0 || conteudo.length > LIMITE_REGISTRO
                    || assinatura == null || assinatura.length != 64) {
                throw new IllegalArgumentException("Registro de evidencia de retencao invalido.");
            }
            this.conteudo = conteudo.clone();
            this.assinatura = assinatura.clone();
        }
    }

    public record RegistroInventario(String finalidade, long tenant, Trilha trilha, Meio meio,
            CategoriaRegistro categoria, boolean inventarioCompleto, Preservacao preservacao,
            long emitidoEmEpochSecond, long expiraEmEpochSecond) {
    }
}
