package com.empresa.erp;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest(properties = {
        "app.datasource.plataforma.url=jdbc:mysql://dpt-mysql.test:63265/${DPT_IT_JPA_CENTRAL_SCHEMA}",
        "app.datasource.plataforma.driver-class-name=com.mysql.cj.jdbc.Driver",
        "app.datasource.plataforma.username=${DPT_IT_JPA_CENTRAL_USUARIO}",
        "app.datasource.plataforma.password=${DPT_IT_JPA_CENTRAL_SENHA}",
        "app.datasource.plataforma.hikari.data-source-properties[sslMode]=VERIFY_IDENTITY",
        "app.datasource.plataforma.hikari.data-source-properties[tlsVersions]=TLSv1.2,TLSv1.3",
        "app.datasource.plataforma.hikari.data-source-properties[trustCertificateKeyStoreUrl]=${DPT_IT_TRUSTSTORE_URI}",
        "app.datasource.plataforma.hikari.data-source-properties[trustCertificateKeyStoreType]=PKCS12",
        "app.datasource.plataforma.hikari.data-source-properties[trustCertificateKeyStorePassword]=${DPT_IT_TRUSTSTORE_SENHA}",
        "app.datasource.plataforma.hikari.data-source-properties[fallbackToSystemTrustStore]=false",
        "app.tenant.provisionamento.acionamento.habilitado=false"
})
@EnabledIfSystemProperty(named = "dpt.mysql.application-context", matches = "true")
@ActiveProfiles("test")
class ApplicationContextTest {

    @Test
    @DisplayName("Deve carregar contexto da aplicacao com profile de teste")
    void deveCarregarContextoDaAplicacaoComProfileDeTeste() {
    }
}