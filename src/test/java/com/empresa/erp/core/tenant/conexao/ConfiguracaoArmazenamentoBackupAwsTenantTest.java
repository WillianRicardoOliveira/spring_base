package com.empresa.erp.core.tenant.conexao;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.mock.env.MockEnvironment;

import software.amazon.awssdk.services.s3.S3Client;

class ConfiguracaoArmazenamentoBackupAwsTenantTest {
    private static final String PREFIXO = "app.tenant.backup.aws.";
    private static final String KMS = "arn:aws:kms:us-east-1:123456789012:key/12345678-1234-1234-1234-123456789012";
    private final ConfiguracaoArmazenamentoBackupAwsTenant configuracao =
            new ConfiguracaoArmazenamentoBackupAwsTenant();
    private final S3Client s3 = mock(S3Client.class);

    @Test
    void ativaSomenteNoPerfilBackupComFornecedorEOptInAws() {
        var perfil = ConfiguracaoArmazenamentoBackupAwsTenant.class.getAnnotation(Profile.class);
        assertNotNull(perfil);
        assertArrayEquals(new String[] {"backup"}, perfil.value());

        var condicoes = java.util.Arrays.stream(
                ConfiguracaoArmazenamentoBackupAwsTenant.class.getAnnotationsByType(ConditionalOnProperty.class))
                .toList();
        assertTrue(condicoes.stream().anyMatch(c -> c.prefix().equals("app.tenant.backup")
                && java.util.Arrays.equals(c.name(), new String[] {"fornecedor"})
                && "aws".equals(c.havingValue())));
        assertTrue(condicoes.stream().anyMatch(c -> c.prefix().equals("app.tenant.backup.aws")
                && java.util.Arrays.equals(c.name(), new String[] {"habilitada"})
                && "true".equals(c.havingValue())));
    }

    @Test
    void compoeArmazenamentoComConfiguracaoExternaSemChamarAws() {
        var armazenamento = configuracao.armazenamentoBackupS3Tenant(ambienteValido(), s3);

        assertInstanceOf(ArmazenamentoBackupS3Tenant.class, armazenamento);
        verifyNoInteractions(s3);
    }

    @Test
    void recusaPropriedadeObrigatoriaAusenteComErroSanitizado() {
        var ambiente = ambienteValido().withProperty(PREFIXO + "kms-key-arn", "");

        var falha = assertThrows(IllegalStateException.class,
                () -> configuracao.armazenamentoBackupS3Tenant(ambiente, s3));

        assertEquals("Configuracao do armazenamento S3 de backup invalida.", falha.getMessage());
        assertNull(falha.getCause());
        verifyNoInteractions(s3);
    }

    @Test
    void recusaRetencaoInvalidaSemCriarArmazenamento() {
        var ambiente = ambienteValido().withProperty(PREFIXO + "retencao-dias", "0");

        assertThrows(IllegalStateException.class,
                () -> configuracao.armazenamentoBackupS3Tenant(ambiente, s3));

        verifyNoInteractions(s3);
    }

    private static MockEnvironment ambienteValido() {
        return new MockEnvironment()
                .withProperty(PREFIXO + "conta", "123456789012")
                .withProperty(PREFIXO + "bucket", "erp-backups-fixture")
                .withProperty(PREFIXO + "prefixo", "backups/tenant")
                .withProperty(PREFIXO + "retencao-dias", "30")
                .withProperty(PREFIXO + "kms-key-arn", KMS);
    }
}
