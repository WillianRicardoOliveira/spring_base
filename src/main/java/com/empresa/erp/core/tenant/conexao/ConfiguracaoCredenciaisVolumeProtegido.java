package com.empresa.erp.core.tenant.conexao;

import java.nio.file.Path;
import java.time.Duration;
import java.util.Arrays;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

/** Seleção explícita do volume local protegido para desenvolvimento. */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(prefix = "app.tenant.credenciais", name = "fornecedor", havingValue = "volume-protegido")
class ConfiguracaoCredenciaisVolumeProtegido {
    private static final String PREFIXO = "app.tenant.credenciais.volume-protegido.";

    @Bean
    FonteCredenciaisTenantGerenciadasPort fonteCredenciaisVolumeProtegido(Environment ambiente) {
        if (!Arrays.equals(ambiente.getActiveProfiles(), new String[]{"dev"})) {
            throw new IllegalStateException("O volume local de credenciais exige perfil único dev.");
        }
        try {
            var diretorio = Path.of(ambiente.getRequiredProperty(PREFIXO + "diretorio"));
            for (String propriedade : new String[]{"app.tenant.provisionamento.observacao.registro-diretorio",
                    "app.tenant.provisionamento.convite.chave-diretorio"}) {
                var caminho = ambiente.getProperty(propriedade);
                if (caminho != null) {
                    var outro = Path.of(caminho).toAbsolutePath().normalize();
                    if (diretorio.startsWith(outro) || outro.startsWith(diretorio)) {
                        throw new IllegalStateException();
                    }
                }
            }
            int prazo = ambiente.getRequiredProperty(PREFIXO + "prazo-ms", Integer.class);
            return new FonteCredenciaisWorkload(
                    new ClienteCredenciaisVolumeProtegido(diretorio), Duration.ofMillis(prazo));
        } catch (RuntimeException falha) {
            throw new IllegalStateException("Configuração do volume local protegido inválida.");
        }
    }
}
