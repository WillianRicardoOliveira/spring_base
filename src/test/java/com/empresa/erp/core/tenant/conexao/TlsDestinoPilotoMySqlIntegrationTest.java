package com.empresa.erp.core.tenant.conexao;

import static org.junit.jupiter.api.Assertions.*;

import java.net.InetAddress;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.Arrays;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import javax.net.ssl.SSLHandshakeException;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

@EnabledIfEnvironmentVariable(named = "DPT_IT_PILOTO_TLS_NEGATIVO", matches = "true")
@org.junit.jupiter.api.Tag("integracao-externa")
class TlsDestinoPilotoMySqlIntegrationTest {
    private static final String PREFIXO = "DPT_IT_PILOTO_TLS";
    private static final String PADRAO = "erpdptpilotofixture[a-z0-9_]{1,30}";

    @org.junit.jupiter.api.BeforeAll
    static void exigirIsolamento() {
        org.junit.jupiter.api.Assumptions.abort("Integração externa desabilitada até a validação do isolamento.");
    }

    @Test
    @org.junit.jupiter.api.condition.DisabledIfEnvironmentVariable(named = "DPT_IT_PILOTO_TLS_CERTIFICADO_EXPIRADO", matches = "true")
    void rejeitaCaIncorretaEIdentidadeDnsDivergenteAntesDeConsultar() throws Exception {
        try (var controle = OnboardingMySqlIsoladoFixture.conectar(PREFIXO, PADRAO, true)) {
            assertFalse(controle.isClosed());
        }
        negarHandshake("dpt-mysql.test", "DPT_IT_PILOTO_TLS_CA_INCORRETA_URI", "DPT_IT_PILOTO_TLS_CA_INCORRETA_SENHA");
        negarHandshake("dpt-mysql-nome-invalido.test", "DPT_IT_TRUSTSTORE_URI", "DPT_IT_TRUSTSTORE_SENHA");
    }

    @Test
    @org.junit.jupiter.api.condition.DisabledIfEnvironmentVariable(named = "DPT_IT_PILOTO_TLS_CERTIFICADO_EXPIRADO", matches = "true")
    void rejeitaInstanciaOuContaDiferenteDaProva() throws Exception {
        try (var conexao = OnboardingMySqlIsoladoFixture.conectar(PREFIXO, PADRAO, true)) {
            var servidor = UUID.fromString(entrada("DPT_IT_ONBOARDING_SERVER_UUID"));
            String conta = entrada(PREFIXO + "_CONTA");
            String schema = entrada(PREFIXO + "_SCHEMA");
            long prazo = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            assertTrue(SondaObservacaoProvisionamentoMySql.confirmarContaInstancia(conexao, servidor, conta, schema, prazo));
            assertFalse(SondaObservacaoProvisionamentoMySql.confirmarContaInstancia(
                    conexao, UUID.randomUUID(), conta, schema, prazo));
            assertFalse(SondaObservacaoProvisionamentoMySql.confirmarContaInstancia(
                    conexao, servidor, "identidade-incompativel@localhost", schema, prazo));
        }
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "DPT_IT_PILOTO_TLS_CERTIFICADO_EXPIRADO", matches = "true")
    void rejeitaCertificadoExpiradoNaInstanciaDescartavel() throws Exception {
        var falha = negarHandshake("dpt-mysql.test", "DPT_IT_TRUSTSTORE_URI", "DPT_IT_TRUSTSTORE_SENHA");
        assertTrue(java.util.stream.Stream.iterate((Throwable) falha, java.util.Objects::nonNull, Throwable::getCause)
                .anyMatch(causa -> causa instanceof java.security.cert.CertificateExpiredException
                        || causa instanceof java.security.cert.CertPathValidatorException certificado
                        && certificado.getReason() == java.security.cert.CertPathValidatorException.BasicReason.EXPIRED),
                "A negativa deve comprovar a expiração do certificado.");
    }

    private static SQLException negarHandshake(String host, String truststore, String senhaTruststore) throws Exception {
        assertFalse(System.getProperty("jdk.net.hosts.file", "").isBlank());
        assertTrue(Arrays.stream(InetAddress.getAllByName(host)).allMatch(InetAddress::isLoopbackAddress));
        String schema = entrada(PREFIXO + "_SCHEMA");
        assertTrue(schema.matches(PADRAO));
        var props = new Properties();
        props.setProperty("user", entrada(PREFIXO + "_USUARIO"));
        props.setProperty("password", entrada(PREFIXO + "_SENHA"));
        props.setProperty("sslMode", "VERIFY_IDENTITY");
        props.setProperty("trustCertificateKeyStoreUrl", entrada(truststore));
        props.setProperty("trustCertificateKeyStorePassword", entrada(senhaTruststore));
        props.setProperty("fallbackToSystemTrustStore", "false");
        props.setProperty("connectTimeout", "5000");
        props.setProperty("socketTimeout", "5000");
        var falha = assertThrows(SQLException.class, () -> {
            try (var conexao = DriverManager.getConnection("jdbc:mysql://" + host + ":63265/" + schema, props)) {
                assertFalse(conexao.isClosed());
            }
        });
        assertTrue(java.util.stream.Stream.iterate((Throwable) falha, java.util.Objects::nonNull, Throwable::getCause)
                .anyMatch(causa -> causa instanceof SSLHandshakeException), "A recusa deve ocorrer no handshake TLS.");
        return falha;
    }

    private static String entrada(String chave) {
        return OnboardingMySqlIsoladoFixture.ambiente(chave);
    }
}
