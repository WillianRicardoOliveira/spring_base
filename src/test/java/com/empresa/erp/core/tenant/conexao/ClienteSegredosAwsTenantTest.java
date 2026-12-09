package com.empresa.erp.core.tenant.conexao;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import java.util.List;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.empresa.erp.core.tenant.conexao.FonteCredenciaisTenantGerenciadasPort.Escopo;
import software.amazon.awssdk.services.secretsmanager.SecretsManagerClient;
import software.amazon.awssdk.services.secretsmanager.model.GetSecretValueRequest;
import software.amazon.awssdk.services.secretsmanager.model.GetSecretValueResponse;
import software.amazon.awssdk.services.secretsmanager.model.ResourceNotFoundException;
import software.amazon.awssdk.services.secretsmanager.model.SecretsManagerException;

class ClienteSegredosAwsTenantTest {
    private static final String ARN = "arn:aws:secretsmanager:us-east-1:123456789012:secret:teste-runtime-Ab12Cd";
    private static final String VERSAO = "a".repeat(32);
    private static final String REF = "ref-sintetica";
    private final SecretsManagerClient sdk = mock(SecretsManagerClient.class);
    private final ClienteSegredosAwsTenant cliente = new ClienteSegredosAwsTenant(sdk, "us-east-1",
            List.of(new ClienteSegredosAwsTenant.Vinculo(Escopo.RUNTIME, REF, ARN, VERSAO)));

    @Test
    void consultaArnVersaoEtapaEPrazoExatos() {
        when(sdk.getSecretValue(any(GetSecretValueRequest.class)))
                .thenReturn(resposta("AWSCURRENT"));
        var credencial = cliente.lerVigenteAutorizada(Escopo.RUNTIME, REF, prazo()).orElseThrow().credencial();
        assertEquals(VERSAO, credencial.identificadorVersao());
        var captor = ArgumentCaptor.forClass(GetSecretValueRequest.class);
        verify(sdk).getSecretValue(captor.capture());
        var pedido = captor.getValue();
        assertEquals(ARN, pedido.secretId());
        assertEquals(VERSAO, pedido.versionId());
        assertEquals("AWSCURRENT", pedido.versionStage());
        assertTrue(pedido.overrideConfiguration().orElseThrow().apiCallTimeout().isPresent());
        assertFalse(credencial.toString().contains("segredo-sintetico"));
    }

    @Test
    void negaEscopoOuVersaoNaoConfiguradosSemConsultarSdk() {
        assertTrue(cliente.lerVigenteAutorizada(Escopo.OBSERVACAO, REF, prazo()).isEmpty());
        assertFalse(cliente.confirmar(Escopo.RUNTIME, REF, "b".repeat(32), prazo()).permitida());
        verifyNoInteractions(sdk);
    }

    @Test
    void releituraSemCacheNegaVersaoRetirada() {
        when(sdk.getSecretValue(any(GetSecretValueRequest.class)))
                .thenReturn(resposta("AWSCURRENT"), resposta("AWSPREVIOUS"))
                .thenThrow(ResourceNotFoundException.builder().build());
        assertTrue(cliente.confirmar(Escopo.RUNTIME, REF, VERSAO, prazo()).permitida());
        assertFalse(cliente.confirmar(Escopo.RUNTIME, REF, VERSAO, prazo()).permitida());
        assertFalse(cliente.confirmar(Escopo.RUNTIME, REF, VERSAO, prazo()).permitida());
        verify(sdk, times(3)).getSecretValue(any(GetSecretValueRequest.class));
    }

    @Test
    void sanitizaFalhaERecusaPrazoExpiradoSemConsultar() {
        assertThrows(IllegalStateException.class,
                () -> cliente.confirmar(Escopo.RUNTIME, REF, VERSAO, System.nanoTime() - 1));
        verifyNoInteractions(sdk);
        when(sdk.getSecretValue(any(GetSecretValueRequest.class))).thenThrow(
                SecretsManagerException.builder().statusCode(500).message("segredo-sintetico").build());
        var erro = assertThrows(IllegalStateException.class,
                () -> cliente.lerVigenteAutorizada(Escopo.RUNTIME, REF, prazo()));
        assertFalse(erro.getMessage().contains("segredo-sintetico"));
        assertNull(erro.getCause());
    }

    @Test
    void compoeFonteNeutraApartirDosVinculosSemUsarAwsReal() {
        String prefixo = "app.tenant.credenciais.aws.";
        var propriedades = new org.springframework.mock.env.MockEnvironment()
                .withProperty(prefixo + "regiao", "us-east-1")
                .withProperty(prefixo + "prazo-ms", "1000")
                .withProperty(prefixo + "vinculos[0].escopo", "RUNTIME")
                .withProperty(prefixo + "vinculos[0].referencia", REF)
                .withProperty(prefixo + "vinculos[0].arn", ARN)
                .withProperty(prefixo + "vinculos[0].versao", VERSAO);
        var fonte = new ConfiguracaoCredenciaisAwsTenant().fonteCredenciaisAwsTenant(propriedades, sdk);
        assertTrue(fonte.obter(Escopo.OBSERVACAO).resolver(REF).isEmpty());
        verifyNoInteractions(sdk);
    }

    private static GetSecretValueResponse resposta(String etapa) {
        return GetSecretValueResponse.builder().arn(ARN).versionId(VERSAO).versionStages(etapa)
                .secretString("{\"username\":\"fixture\",\"password\":\"segredo-sintetico\"}").build();
    }

    private static long prazo() {
        return System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
    }
}
