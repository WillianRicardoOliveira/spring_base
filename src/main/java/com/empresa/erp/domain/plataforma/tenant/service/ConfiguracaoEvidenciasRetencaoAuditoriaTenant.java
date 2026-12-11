package com.empresa.erp.domain.plataforma.tenant.service;

import java.security.KeyFactory;
import java.security.PublicKey;
import java.security.spec.X509EncodedKeySpec;
import java.time.Clock;
import java.util.Base64;
import java.util.function.Function;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

import com.empresa.erp.domain.plataforma.tenant.service.EvidenciaInventarioRetencaoAuditoriaTenantPort.Alvo;

/** Composição opcional da verificação de inventários assinados de retenção. */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(prefix = ConfiguracaoEvidenciasRetencaoAuditoriaTenant.PREFIXO,
        name = "habilitada", havingValue = "true")
public class ConfiguracaoEvidenciasRetencaoAuditoriaTenant {

    static final String PREFIXO = "app.tenant.auditoria.retencao.evidencias";
    static final String CHAVE_PUBLICA = PREFIXO + ".chave-publica-ed25519-base64";

    @Bean
    EvidenciaInventarioRetencaoAuditoriaTenantPort evidenciaInventarioRetencaoAuditoriaTenantPort(
            ObjectProvider<Function<Alvo, EvidenciasRetencaoAuditoriaTenantAssinadas.Registro>> fontes,
            ObjectProvider<Clock> relogios, Environment ambiente) {
        Function<Alvo, EvidenciasRetencaoAuditoriaTenantAssinadas.Registro> fonte = fontes.getIfUnique();
        String chaveConfigurada = ambiente.getProperty(CHAVE_PUBLICA);
        if (fonte == null || chaveConfigurada == null || chaveConfigurada.isBlank()) {
            return null;
        }
        PublicKey chave = decodificarChave(chaveConfigurada);
        Clock relogio = relogios.getIfUnique();
        return new EvidenciasRetencaoAuditoriaTenantAssinadas(fonte, chave,
                relogio == null ? Clock.systemUTC() : relogio);
    }

    private static PublicKey decodificarChave(String valor) {
        try {
            byte[] codificada = Base64.getDecoder().decode(valor);
            if (!Base64.getEncoder().encodeToString(codificada).equals(valor)) {
                throw new IllegalArgumentException("Chave publica Ed25519 de retencao invalida.");
            }
            PublicKey chave = KeyFactory.getInstance("Ed25519").generatePublic(new X509EncodedKeySpec(codificada));
            if (!"EdDSA".equalsIgnoreCase(chave.getAlgorithm())
                    && !"Ed25519".equalsIgnoreCase(chave.getAlgorithm())) {
                throw new IllegalArgumentException("Algoritmo da chave publica de retencao invalido.");
            }
            return chave;
        } catch (IllegalArgumentException falha) {
            throw falha;
        } catch (Exception falha) {
            throw new IllegalStateException("Nao foi possivel carregar a chave publica Ed25519 de retencao.", falha);
        }
    }
}
