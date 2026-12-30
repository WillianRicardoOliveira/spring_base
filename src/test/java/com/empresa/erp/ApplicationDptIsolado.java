package com.empresa.erp;

import java.io.IOException;
import java.net.InetAddress;
import java.util.Arrays;
import java.util.Map;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.context.annotation.Import;
import org.springframework.core.env.Environment;
import org.springframework.core.env.MapPropertySource;

import com.empresa.erp.core.tenant.conexao.AdaptadorObservacaoProvisionamentoMySql;
import com.empresa.erp.core.tenant.conexao.ConfiguracaoChaveConviteDpapiDesenvolvimento;
import com.empresa.erp.core.tenant.conexao.ConfiguracaoTransporteConviteSmtp;
import com.empresa.erp.core.tenant.conexao.ConfiguracaoRevogacaoSuspensaoIsolada;
import com.empresa.erp.core.tenant.conexao.PoliticaDestinoTenantProperties.DestinoProperties;
import com.empresa.erp.domain.plataforma.tenant.provisionamento.ConfiguracaoAcionamentoProvisionamentoTenant;

/** Composição explícita e passiva para futura validação do provisionamento no MySQL isolado. */
@Import({
        ApplicationDptDesenvolvimento.class,
        com.empresa.erp.core.tenant.conexao.ConfiguracaoObservacaoDesenvolvimento.class,
        ConfiguracaoChaveConviteDpapiDesenvolvimento.class,
        ConfiguracaoTransporteConviteSmtp.class,
        ConfiguracaoRevogacaoSuspensaoIsolada.class,
        com.empresa.erp.core.tenant.conexao.ConfiguracaoRecuperacaoLogoutIsolado.class,
        com.empresa.erp.core.tenant.conexao.ConfiguracaoRecuperacaoVinculoIsolado.class,
        com.empresa.erp.core.tenant.conexao.ConfiguracaoEvidenciasEncerramentoIsolado.class,
        com.empresa.erp.core.tenant.conexao.ConfiguracaoEvolucaoTenantIsolado.class,
        ConfiguracaoAcionamentoProvisionamentoTenant.class
})
public class ApplicationDptIsolado {

    private static final String HOST_ISOLADO = "dpt-mysql.test";
    private static final int PORTA_ISOLADA = 63265;
    private static final String HOST_P03 = "dpt-p02.test";
    private static final int PORTA_P03 = 63267;
    private static final String SCHEMA_P03 = "erp_dpt_p03_c";
    private static final String UUID_P03 = "d6b33b75-f309-11f1-9e36-ecc103c8e41e";

    public static void main(String[] args) {
        org.junit.jupiter.api.Assumptions.abort("Inicialização do ambiente DPT isolado desabilitada.");

        var aplicacao = new SpringApplication(Application.class, ApplicationDptIsolado.class);
        aplicacao.addInitializers(contexto -> {
            var ambiente = contexto.getEnvironment();
            validarIsolamento(ambiente);
            boolean execucaoAutorizada = Boolean.TRUE.equals(ambiente.getProperty(
                    "app.tenant.isolado.execucao-autorizada", Boolean.class));
            if (execucaoAutorizada) {
                validarTransporteIsolado(ambiente);
            } else {
                ambiente.getPropertySources().addFirst(new MapPropertySource("dpt-isolado-passivo", Map.of(
                        "app.tenant.provisionamento.acionamento.habilitado", false,
                        "app.tenant.revogacao.habilitada", false,
                        "app.tenant.provisionamento.acionamento.cron", "-",
                        "app.tenant.provisionamento.fluxo-convite.retencao-cron", "-"
                )));
            }
            ambiente.getPropertySources().addFirst(new MapPropertySource("dpt-isolado-sem-bootstrap", Map.of(
                    "spring.flyway.enabled", false,
                    "app.datasource.plataforma.migracao.habilitada", false,
                    "server.address", "127.0.0.1",
                    "spring.sql.init.mode", "never",
                    "spring.jpa.hibernate.ddl-auto", "validate",
                    "app.bootstrap.enabled", false,
                    "app.tenant.provisionamento.convite.somente-destinatario-sintetico", true,
                    "api.security.refresh-token.cleanup-cron", "-"
            )));
        });
        aplicacao.run(args);
    }

    private static void validarIsolamento(Environment ambiente) {
        boolean p03 = Boolean.TRUE.equals(ambiente.getProperty("app.tenant.isolado.p03-63267", Boolean.class));
        String host = p03 ? HOST_P03 : HOST_ISOLADO;
        int porta = p03 ? PORTA_P03 : PORTA_ISOLADA;
        try {
            if (!System.getProperty("os.name", "").startsWith("Windows")
                    || !Arrays.equals(ambiente.getActiveProfiles(), new String[]{"dev"})
                    || !Boolean.TRUE.equals(ambiente.getProperty("app.tenant.isolado.autorizado", Boolean.class))
                    || System.getProperty("jdk.net.hosts.file", "").isBlank()
                    || !urlAutorizada(ambiente.getRequiredProperty("app.datasource.plataforma.url"), p03)
                    || !"VERIFY_IDENTITY".equals(ambiente.getRequiredProperty(
                            "app.datasource.plataforma.hikari.data-source-properties[sslMode]"))
                    || !Arrays.stream(InetAddress.getAllByName(host)).allMatch(InetAddress::isLoopbackAddress)) {
                throw invalido();
            }
            var destinos = Binder.get(ambiente).bind("app.tenant.destinos.destinos-por-servidor",
                    Bindable.mapOf(Long.class, DestinoProperties.class)).orElseThrow(ApplicationDptIsolado::invalido);
            if (destinos.isEmpty() || destinos.values().stream().anyMatch(destino ->
                    !host.equals(destino.hostname()) || !Integer.valueOf(porta).equals(destino.porta())
                        || destino.enderecosAutorizados() == null || destino.enderecosAutorizados().isEmpty()
                        || destino.enderecosAutorizados().stream().anyMatch(endereco ->
                                !endereco.equals("127.0.0.1") && !endereco.equals("::1")))) {
                throw invalido();
            }
            if (p03) {
                confirmarInstanciaP03(ambiente);
            }
        } catch (IOException | java.sql.SQLException | RuntimeException falha) {
            throw invalido();
        }
    }

    private static boolean urlAutorizada(String url, boolean p03) {
        return p03 ? ("jdbc:mysql://" + HOST_P03 + ":" + PORTA_P03 + "/" + SCHEMA_P03).equals(url)
                : url.matches("jdbc:mysql://dpt-mysql[.]test:63265/erpdpt[a-z0-9_]{1,57}");
    }

    private static void confirmarInstanciaP03(Environment ambiente) throws java.sql.SQLException {
        String ts = "app.datasource.plataforma.hikari.data-source-properties";
        String base = "app.datasource.plataforma.";
        String usuario = ambiente.getRequiredProperty(base + "username");
        if (!"dpt_p03_rt_c".equals(usuario)
                || !"false".equals(ambiente.getRequiredProperty(ts + "[fallbackToSystemTrustStore]"))) {
            throw invalido();
        }
        var props = new java.util.Properties();
        props.setProperty("user", usuario);
        props.setProperty("password", ambiente.getRequiredProperty(base + "password"));
        props.setProperty("sslMode", "VERIFY_IDENTITY");
        props.setProperty("trustCertificateKeyStoreUrl", ambiente.getRequiredProperty(ts + "[trustCertificateKeyStoreUrl]"));
        props.setProperty("trustCertificateKeyStorePassword", ambiente.getRequiredProperty(ts + "[trustCertificateKeyStorePassword]"));
        props.setProperty("trustCertificateKeyStoreType", "PKCS12");
        props.setProperty("fallbackToSystemTrustStore", "false");
        props.setProperty("connectTimeout", "5000");
        props.setProperty("socketTimeout", "5000");
        try (var conexao = java.sql.DriverManager.getConnection(ambiente.getRequiredProperty(base + "url"), props);
                var comando = conexao.createStatement()) {
            conexao.setReadOnly(true);
            comando.setQueryTimeout(5);
            try (var linha = comando.executeQuery("SELECT @@server_uuid, @@port, DATABASE(), CURRENT_USER()")) {
                if (!linha.next() || !UUID_P03.equals(linha.getString(1)) || PORTA_P03 != linha.getInt(2)
                        || !SCHEMA_P03.equals(linha.getString(3)) || !(usuario + "@localhost").equals(linha.getString(4))) {
                    throw invalido();
                }
            }
        }
    }

    private static void validarTransporteIsolado(Environment ambiente) {
        try {
            if (!"dpt-smtp.test".equals(ambiente.getRequiredProperty("spring.mail.host"))
                    || !Arrays.stream(InetAddress.getAllByName("dpt-smtp.test")).allMatch(InetAddress::isLoopbackAddress)) {
                throw invalido();
            }
        } catch (IOException | RuntimeException falha) {
            throw invalido();
        }
    }

    private static IllegalStateException invalido() {
        return new IllegalStateException("Configuracao do ambiente DPT isolado nao confirmada.");
    }
}
