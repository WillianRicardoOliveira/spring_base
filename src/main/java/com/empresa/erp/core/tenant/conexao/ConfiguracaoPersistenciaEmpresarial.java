package com.empresa.erp.core.tenant.conexao;

import java.nio.file.Path;
import java.time.Duration;
import java.util.Arrays;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;

import com.empresa.erp.core.persistencia.tenant.config.PersistenciaTenantConfig;

/**
 * Ponto de composição da persistência empresarial. A aplicação que importar
 * esta classe precisa fornecer o adaptador de credenciais do ambiente.
 */
@Import({ConfiguracaoGerenciadorPoolsTenant.class, PersistenciaTenantConfig.class})
public class ConfiguracaoPersistenciaEmpresarial {

    /**
     * Importação opcional e independente, reservada ao desenvolvimento Windows.
     * A composição compartilhada não seleciona um fornecedor de credenciais.
     */
    @Profile("dev")
    public static class CredenciaisDpapiDesenvolvimento {

        private static final String PREFIXO = "app.tenant.credenciais-dpapi.";

        @Bean
        ResolvedorCredencialBancoTenantPort resolvedorCredencialBancoTenantDpapi(Environment ambiente) {
            // Perfis mistos e o perfil default não habilitam o armazenamento local.
            if (!Arrays.equals(ambiente.getActiveProfiles(), new String[]{"dev"})
                    || !System.getProperty("os.name", "").startsWith("Windows")) {
                throw new IllegalStateException("Credenciais DPAPI restritas ao desenvolvimento Windows.");
            }
            try {
                return new ResolvedorCredencialBancoTenantDpapi(
                        Path.of(ambiente.getRequiredProperty(PREFIXO + "diretorio")),
                        Duration.parse(ambiente.getRequiredProperty(PREFIXO + "prazo")),
                        ambiente.getRequiredProperty(PREFIXO + "concorrencia-maxima", Integer.class)
                );
            } catch (RuntimeException falha) {
                throw new IllegalStateException("Configuracao DPAPI de desenvolvimento invalida.");
            }
        }
    }
}
