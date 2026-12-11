package com.empresa.erp.core.tenant.conexao;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.jupiter.api.Test;

import com.empresa.erp.core.tenant.conexao.FonteCredenciaisTenantGerenciadasPort.Escopo;
import com.empresa.erp.core.tenant.conexao.FonteCredenciaisWorkload.Cliente;

import software.amazon.awssdk.services.secretsmanager.SecretsManagerClient;
import software.amazon.awssdk.services.secretsmanager.model.GetSecretValueRequest;
import software.amazon.awssdk.services.secretsmanager.model.GetSecretValueResponse;
import software.amazon.awssdk.services.secretsmanager.model.SecretsManagerException;

class ClienteSegredosAwsTenantRotacaoFixtureTest {

    private static final String ARN =
            "arn:aws:secretsmanager:us-east-1:123456789012:secret:fixture-runtime-Ab12Cd";
    private static final String REFERENCIA = "fixture-runtime";
    private static final String V1 = "a".repeat(32);
    private static final String V2 = "b".repeat(32);

    @Test
    void trocaDeVersaoExigeNovaConfiguracaoERejeitaAVersaoAnterior() {
        var sdk = mock(SecretsManagerClient.class);
        var rotacionada = new AtomicBoolean();

        when(sdk.getSecretValue(any(GetSecretValueRequest.class))).thenAnswer(chamada -> {
            GetSecretValueRequest pedido = chamada.getArgument(0);

            if (V1.equals(pedido.versionId())) {
                if (rotacionada.get()) {
                    throw SecretsManagerException.builder()
                            .statusCode(400)
                            .message("VersionId e VersionStage não correspondem")
                            .build();
                }
                return resposta(V1, "senha-sintetica-v1");
            }

            if (V2.equals(pedido.versionId())) {
                return resposta(V2, "senha-sintetica-v2");
            }

            throw SecretsManagerException.builder().statusCode(404).build();
        });

        var fonteRevisaoAntiga = fonte(sdk, V1);
        var credencialV1 = fonteRevisaoAntiga.resolver(REFERENCIA).orElseThrow();

        assertEquals(V1, credencialV1.identificadorVersao());

        // Representa a rotação no Secrets Manager: AWSCURRENT passa para v2.
        rotacionada.set(true);

        assertThrows(
                IllegalStateException.class,
                () -> fonteRevisaoAntiga.resolver(REFERENCIA)
        );
        assertThrows(
                IllegalStateException.class,
                () -> fonteRevisaoAntiga.confirmarAutorizacao(REFERENCIA, V1)
        );

        // Representa a nova revisão ECS configurada com o VersionId v2.
        var fonteNovaRevisao = fonte(sdk, V2);
        var credencialV2 = fonteNovaRevisao.resolver(REFERENCIA).orElseThrow();

        assertEquals(V2, credencialV2.identificadorVersao());
        assertTrue(fonteNovaRevisao.confirmarAutorizacao(REFERENCIA, V2));
    }

    private static ResolvedorCredencialBancoTenantPort fonte(
            SecretsManagerClient sdk, String versao
    ) {
        Cliente cliente = new ClienteSegredosAwsTenant(
                sdk,
                "us-east-1",
                List.of(new ClienteSegredosAwsTenant.Vinculo(
                        Escopo.RUNTIME, REFERENCIA, ARN, versao
                ))
        );

        return new FonteCredenciaisWorkload(cliente, Duration.ofSeconds(2))
                .obter(Escopo.RUNTIME);
    }

    private static GetSecretValueResponse resposta(String versao, String senha) {
        return GetSecretValueResponse.builder()
                .arn(ARN)
                .versionId(versao)
                .versionStages("AWSCURRENT")
                .secretString("{\"username\":\"usuario-sintetico\",\"password\":\""
                        + senha + "\"}")
                .build();
    }
}
