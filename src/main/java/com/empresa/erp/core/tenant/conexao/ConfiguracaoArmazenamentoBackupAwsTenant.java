package com.empresa.erp.core.tenant.conexao;

import java.time.Duration;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;

import software.amazon.awssdk.auth.credentials.ContainerCredentialsProvider;
import software.amazon.awssdk.core.retry.RetryPolicy;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;

/** Composição opt-in do publicador S3 em tarefa AWS dedicada a backups. */
@Configuration(proxyBeanMethods = false)
@Profile("backup")
@ConditionalOnProperty(prefix = "app.tenant.backup", name = "fornecedor", havingValue = "aws")
@ConditionalOnProperty(prefix = "app.tenant.backup.aws", name = "habilitada", havingValue = "true")
class ConfiguracaoArmazenamentoBackupAwsTenant {
    private static final String PREFIXO = "app.tenant.backup.aws.";
    private static final String IDENTIDADE = "identidadeEcsArmazenamentoBackupTenant";

    @Bean(destroyMethod = "close")
    ContainerCredentialsProvider identidadeEcsArmazenamentoBackupTenant(Environment ambiente) {
        String[] perfis = ambiente.getActiveProfiles();
        String caminho = System.getenv("AWS_CONTAINER_CREDENTIALS_RELATIVE_URI");
        if (perfis.length != 1 || !"backup".equals(perfis[0])
                || caminho == null || !caminho.matches("/v2/credentials/[A-Za-z0-9-]{1,128}")) {
            throw new IllegalStateException("Identidade ECS dedicada ao backup indisponivel.");
        }
        return ContainerCredentialsProvider.builder().build();
    }

    @Bean(destroyMethod = "close")
    S3Client s3ArmazenamentoBackupTenant(Environment ambiente,
            @Qualifier(IDENTIDADE) ContainerCredentialsProvider identidade) {
        try {
            return S3Client.builder().credentialsProvider(identidade)
                    .region(Region.of(regiao(ambiente)))
                    .overrideConfiguration(config -> config.apiCallTimeout(Duration.ofSeconds(30))
                            .retryPolicy(RetryPolicy.none()))
                    .build();
        } catch (RuntimeException falha) {
            throw new IllegalStateException("Cliente S3 de backup indisponivel.");
        }
    }

    @Bean
    ExportarBackupMySqlShellTenant.Armazenamento armazenamentoBackupS3Tenant(Environment ambiente,
            @Qualifier("s3ArmazenamentoBackupTenant") S3Client s3) {
        try {
            String prefixo = PREFIXO;
            long retencaoDias = ambiente.getRequiredProperty(prefixo + "retencao-dias", Long.class);
            if (retencaoDias <= 0) {
                throw new IllegalArgumentException();
            }
            var objeto = new ArmazenamentoBackupS3Tenant.Objeto(
                    ambiente.getRequiredProperty(prefixo + "conta"),
                    ambiente.getRequiredProperty(prefixo + "bucket"),
                    ambiente.getRequiredProperty(prefixo + "prefixo"),
                    Duration.ofDays(retencaoDias),
                    ambiente.getRequiredProperty(prefixo + "kms-key-arn"));
            return new ArmazenamentoBackupS3Tenant(s3, objeto);
        } catch (RuntimeException falha) {
            throw new IllegalStateException("Configuracao do armazenamento S3 de backup invalida.");
        }
    }

    private static String regiao(Environment ambiente) {
        String valor = ambiente.getProperty(PREFIXO + "regiao");
        if (valor == null || !valor.matches("[a-z]{2}(?:-[a-z0-9]+)+-[0-9]+")) {
            throw new IllegalStateException("Regiao do armazenamento S3 de backup invalida.");
        }
        return valor;
    }
}
