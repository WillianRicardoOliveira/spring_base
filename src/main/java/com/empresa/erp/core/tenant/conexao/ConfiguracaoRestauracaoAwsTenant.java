package com.empresa.erp.core.tenant.conexao;

import java.time.Duration;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;

import com.empresa.erp.core.tenant.conexao.PreflightBackupTenant.Identidade;
import com.empresa.erp.domain.plataforma.tenant.service.AcionadorManutencaoTenant.PlanoRecuperacao;
import com.empresa.erp.domain.plataforma.tenant.service.AcionadorManutencaoTenant.Restauracao;

import software.amazon.awssdk.auth.credentials.ContainerCredentialsProvider;
import software.amazon.awssdk.core.retry.RetryPolicy;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.ecs.EcsClient;
import software.amazon.awssdk.services.ecs.model.RunTaskRequest;
import software.amazon.awssdk.services.s3.S3Client;

@Configuration(proxyBeanMethods = false)
@Profile({"homologacao", "prod"})
@ConditionalOnProperty(prefix = "app.tenant.restauracao", name = "fornecedor", havingValue = "aws")
@ConditionalOnProperty(prefix = "app.tenant.restauracao.aws", name = "habilitada", havingValue = "true")
public class ConfiguracaoRestauracaoAwsTenant {
    private static final String IDENTIDADE = "identidadeEcsRestauracaoTenant";

    @Bean(destroyMethod = "close")
    ContainerCredentialsProvider identidadeEcsRestauracaoTenant() {
        String caminho = System.getenv("AWS_CONTAINER_CREDENTIALS_RELATIVE_URI");
        if (caminho == null || !caminho.matches("/v2/credentials/[A-Za-z0-9-]{1,128}")) {
            throw new IllegalStateException("Identidade ECS de restauracao indisponivel.");
        }
        return ContainerCredentialsProvider.builder().build();
    }

    @Bean(destroyMethod = "close")
    S3Client s3RestauracaoTenant(Environment ambiente, @Qualifier(IDENTIDADE) ContainerCredentialsProvider identidade) {
        return S3Client.builder().credentialsProvider(identidade).region(regiao(ambiente)).build();
    }

    @Bean(destroyMethod = "close")
    EcsClient ecsRestauracaoTenant(Environment ambiente, @Qualifier(IDENTIDADE) ContainerCredentialsProvider identidade) {
        return EcsClient.builder().credentialsProvider(identidade).region(regiao(ambiente))
                .overrideConfiguration(c -> c.apiCallTimeout(Duration.ofSeconds(10)).retryPolicy(RetryPolicy.none()))
                .build();
    }

    @Bean
    Restauracao restauracaoAwsTenant(Environment ambiente,
            @Qualifier("ecsRestauracaoTenant") EcsClient ecs,
            @Qualifier("modeloTarefaRestauracaoTenant") RunTaskRequest modelo, AutorizacaoDespacho autorizacao) {
        var executor = new ExecutorRestauracaoEcsTenant(ecs, modelo,
                ambiente.getRequiredProperty("app.tenant.restauracao.aws.container"));
        return (plano, despacho, vigente) -> {
            var preparado = plano.preparado();
            var artefato = preparado.artefato();
            java.util.function.BooleanSupplier posseEContencao =
                    () -> vigente.getAsBoolean() && preparado.vigenteParaRestaurar();
            if (artefato.versionado() == null || !posseEContencao.getAsBoolean()
                    || !artefato.plano().destino().equals(autorizacao.resolver(plano, despacho))) {
                return null;
            }
            executor.despachar(despacho, posseEContencao);
            return null;
        };
    }

    private static Region regiao(Environment ambiente) {
        return Region.of(ambiente.getRequiredProperty("app.tenant.restauracao.aws.regiao"));
    }

    @FunctionalInterface
    public interface AutorizacaoDespacho {
        Identidade resolver(PlanoRecuperacao plano, UUID despacho);
    }
}
