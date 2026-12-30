package com.empresa.erp;

import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.Arrays;
import java.util.Properties;

import org.springframework.beans.factory.support.AbstractBeanDefinition;
import org.springframework.boot.SpringApplication;
import org.springframework.context.annotation.Import;
import org.springframework.core.env.Environment;

import com.empresa.erp.core.tenant.conexao.ConfiguracaoPersistenciaEmpresarial;
import com.empresa.erp.core.tenant.conexao.PoliticaDestinoTenantProperties;
import com.empresa.erp.domain.plataforma.tenant.service.ConfiguracaoAdocaoBancoTenantDev;

/**
 * Ponto de entrada explícito do Database per Tenant no desenvolvimento Windows.
 */
@Import({
        ConfiguracaoPersistenciaEmpresarial.class,
        com.empresa.erp.core.tenant.conexao.CredenciaisDpapiDesenvolvimento.class,
        com.empresa.erp.core.tenant.conexao.FonteAssinadaAdocaoDev.class
})
public class ApplicationDptDesenvolvimento {
    private static final String URL_CENTRAL = "jdbc:mysql://127.0.0.1:63268/erp_dpt_dev_central";
    private static final String USUARIO_CENTRAL = "dpt_dev_rt_c";
    private static final String MYSQL_TLS = "app.datasource.plataforma.hikari.data-source-properties";

    public static void main(String[] args) {
        org.junit.jupiter.api.Assumptions.abort("Inicialização do ambiente DPT de desenvolvimento desabilitada.");

        var aplicacao = new SpringApplication(Application.class, ApplicationDptDesenvolvimento.class,
                ConfiguracaoAdocaoBancoTenantDev.class);
        aplicacao.addInitializers(contexto -> {
            if (!System.getProperty("os.name", "").startsWith("Windows")
                    || !Arrays.equals(contexto.getEnvironment().getActiveProfiles(), new String[]{"dev"})) {
                throw new IllegalStateException("O Database per Tenant de desenvolvimento exige Windows e somente o perfil dev.");
            }
            var ambiente = contexto.getEnvironment();
            if (!ambiente.getProperty("app.tenant.dev.somente-plataforma", Boolean.class, false)) {
                return;
            }
            if (!"127.0.0.1".equals(ambiente.getProperty("server.address"))
                    || !URL_CENTRAL.equals(
                            ambiente.getProperty("app.datasource.plataforma.url"))
                    || !USUARIO_CENTRAL.equals(ambiente.getProperty("app.datasource.plataforma.username"))
                    || !"VERIFY_IDENTITY".equals(ambiente.getProperty(
                            "app.datasource.plataforma.hikari.data-source-properties[sslMode]"))
                    || ambiente.getProperty("spring.flyway.enabled", Boolean.class, true)
                    || ambiente.getProperty("app.bootstrap.enabled", Boolean.class, false)) {
                throw new IllegalStateException("Modo plataforma exige o catálogo local autorizado e TLS.");
            }
            conferirCatalogo(ambiente);
            contexto.addBeanFactoryPostProcessor(fabrica -> {
                String nome = "app.tenant.destinos-" + PoliticaDestinoTenantProperties.class.getName();
                if (!(fabrica.getBeanDefinition(nome) instanceof AbstractBeanDefinition definicao)) {
                    throw new IllegalStateException("Política empresarial de desenvolvimento indisponível.");
                }
                // Só este ponto de entrada substitui o binding normal com a política sem destinos.
                definicao.setInstanceSupplier(PoliticaDestinoTenantProperties::somentePlataformaDesenvolvimento);
            });
        });
        aplicacao.run(args);
    }

    private static void conferirCatalogo(Environment ambiente) {
        if (!"false".equals(ambiente.getProperty(MYSQL_TLS + "[fallbackToSystemTrustStore]"))
                || !"PKCS12".equals(ambiente.getProperty(MYSQL_TLS + "[trustCertificateKeyStoreType]"))) {
            throw new IllegalStateException("Modo plataforma exige truststore dedicado.");
        }
        var conexao = new Properties();
        conexao.setProperty("user", USUARIO_CENTRAL);
        conexao.setProperty("password", ambiente.getRequiredProperty("app.datasource.plataforma.password"));
        for (String propriedade : new String[]{"sslMode", "trustCertificateKeyStoreUrl",
                "trustCertificateKeyStorePassword", "trustCertificateKeyStoreType", "fallbackToSystemTrustStore"}) {
            conexao.setProperty(propriedade, ambiente.getRequiredProperty(MYSQL_TLS + "[" + propriedade + "]"));
        }
        conexao.setProperty("connectTimeout", "5000");
        conexao.setProperty("socketTimeout", "5000");
        try (var banco = DriverManager.getConnection(URL_CENTRAL, conexao); var consulta = banco.createStatement()) {
            try (var identidade = consulta.executeQuery("SELECT @@server_uuid, DATABASE(), CURRENT_USER()")) {
                if (!identidade.next()
                        || !"9ad6808a-f33d-11f1-bc95-f854f684813e".equals(identidade.getString(1))
                        || !"erp_dpt_dev_central".equals(identidade.getString(2))
                        || !(USUARIO_CENTRAL + "@localhost").equals(identidade.getString(3))) {
                    throw new IllegalStateException("Identidade efetiva do catálogo de desenvolvimento divergente.");
                }
            }
            try (var tls = consulta.executeQuery("SHOW SESSION STATUS LIKE 'Ssl_cipher'")) {
                if (!tls.next() || tls.getString(2).isBlank()) {
                    throw new IllegalStateException("Sessão do catálogo de desenvolvimento sem TLS.");
                }
            }
        } catch (SQLException falha) {
            throw new IllegalStateException("Não foi possível comprovar o catálogo de desenvolvimento por TLS.");
        }
    }
}
