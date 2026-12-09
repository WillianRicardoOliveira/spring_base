package com.empresa.erp.core.tenant.conexao;

import java.time.Duration;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;

import software.amazon.awssdk.auth.credentials.ContainerCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.secretsmanager.SecretsManagerClient;

@Configuration(proxyBeanMethods = false)
@Profile({"homologacao", "prod"})
@ConditionalOnProperty(prefix = "app.tenant.credenciais", name = "fornecedor", havingValue = "aws")
class ConfiguracaoCredenciaisAwsTenant {
    private static final String PREFIXO = "app.tenant.credenciais.aws.";

    @Bean(destroyMethod = "close")
    ContainerCredentialsProvider identidadeEcsCredenciaisTenant(Environment ambiente) {
        String[] perfis = ambiente.getActiveProfiles();
        String caminho = System.getenv("AWS_CONTAINER_CREDENTIALS_RELATIVE_URI");
        if (perfis.length != 1 || !java.util.Set.of("homologacao", "prod").contains(perfis[0])
                || caminho == null || !caminho.matches("/v2/credentials/[A-Za-z0-9-]{1,128}")) {
            throw new IllegalStateException("Identidade de tarefa ECS indisponível.");
        }
        return ContainerCredentialsProvider.builder().build();
    }

    @Bean(destroyMethod = "close")
    SecretsManagerClient secretsManagerCredenciaisTenant(Environment ambiente,
            @org.springframework.beans.factory.annotation.Qualifier("identidadeEcsCredenciaisTenant")
                    ContainerCredentialsProvider identidade) {
        return SecretsManagerClient.builder().region(Region.of(regiao(ambiente))).credentialsProvider(identidade).build();
    }

    @Bean
    FonteCredenciaisTenantGerenciadasPort fonteCredenciaisAwsTenant(Environment ambiente,
            @org.springframework.beans.factory.annotation.Qualifier("secretsManagerCredenciaisTenant")
                    SecretsManagerClient sdk) {
        try {
            var vinculos = Binder.get(ambiente)
                    .bind(PREFIXO + "vinculos", Bindable.listOf(ClienteSegredosAwsTenant.Vinculo.class))
                    .orElseThrow(IllegalStateException::new);
            int prazo = ambiente.getRequiredProperty(PREFIXO + "prazo-ms", Integer.class);
            return new FonteCredenciaisWorkload(new ClienteSegredosAwsTenant(sdk, regiao(ambiente), vinculos),
                    Duration.ofMillis(prazo));
        } catch (RuntimeException falha) {
            throw new IllegalStateException("Configuração do cliente de segredos inválida.");
        }
    }

    private static String regiao(Environment ambiente) {
        String valor = ambiente.getProperty(PREFIXO + "regiao");
        if (valor == null || !valor.matches("[a-z]{2}(?:-[a-z0-9]+)+-[0-9]+")) {
            throw new IllegalStateException("Região do cliente de segredos inválida.");
        }
        return valor;
    }
}
