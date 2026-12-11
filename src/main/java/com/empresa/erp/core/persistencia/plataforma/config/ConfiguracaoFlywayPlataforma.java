package com.empresa.erp.core.persistencia.plataforma.config;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.regex.Pattern;

import javax.sql.DataSource;

import com.zaxxer.hikari.HikariDataSource;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationState;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

/**
 * Valida o histórico canônico da plataforma antes da validação estrutural JPA.
 * A aplicação de migrations na inicialização depende de configuração explícita.
 */
@Configuration(proxyBeanMethods = false)
public class ConfiguracaoFlywayPlataforma {

    private static final String FABRICA_CENTRAL = "plataformaEntityManagerFactory";
    private static final String FLYWAY_CENTRAL = "flywayPlataforma";
    private static final String PREFIXO_MIGRACAO = "app.datasource.plataforma.migracao.";
    private static final String MIGRATIONS_CENTRAIS = "db/migration-platform";
    private static final Pattern CRIACAO_GATILHO = Pattern.compile("(?im)^\\s*CREATE\\s+TRIGGER\\b");

    /**
     * O bean explícito substitui a configuração padrão do Flyway do Spring Boot.
     * A migração usa uma conta dedicada quando habilitada por configuração.
     */
    @Bean(name = FLYWAY_CENTRAL)
    Flyway flywayPlataforma(
            @Qualifier("plataformaDataSource") HikariDataSource dataSource,
            Environment ambiente
    ) {
        boolean migrarNaInicializacao = ambiente.getProperty(PREFIXO_MIGRACAO + "habilitada", Boolean.class, false);
        DataSource fonteFlyway = migrarNaInicializacao ? fonteMigracao(dataSource, ambiente) : dataSource;
        Flyway flyway = Flyway.configure()
                .dataSource(fonteFlyway)
                .locations("classpath:" + MIGRATIONS_CENTRAIS)
                .failOnMissingLocations(true)
                .validateMigrationNaming(true)
                .validateOnMigrate(true)
                .ignoreMigrationPatterns(new String[0])
                .baselineOnMigrate(false)
                .outOfOrder(false)
                .createSchemas(false)
                .cleanDisabled(true)
                .placeholderReplacement(false)
                .load();

        if (migrarNaInicializacao) {
            verificarCriacaoDeGatilhos(flyway, fonteFlyway);
            flyway.migrate();
        }
        flyway.validate();
        var historico = flyway.info();
        if (historico.current() == null || Arrays.stream(historico.all())
                .anyMatch(migracao -> migracao.getState() != MigrationState.SUCCESS)) {
            throw new IllegalStateException("Historico Flyway da plataforma ausente ou incompativel.");
        }
        return flyway;
    }

    private static void verificarCriacaoDeGatilhos(Flyway flyway, DataSource fonte) {
        boolean possuiGatilhosPendentes = Arrays.stream(flyway.info().pending())
                .anyMatch(migracao -> criaGatilho(migracao.getScript()));
        if (!possuiGatilhosPendentes) {
            return;
        }

        try (var conexao = fonte.getConnection();
                var consulta = conexao.createStatement()) {
            consulta.setQueryTimeout(5);
            boolean exigePrivilegioParaGatilhos;
            try (var resultado = consulta.executeQuery(
                    "SELECT @@GLOBAL.log_bin, @@GLOBAL.log_bin_trust_function_creators")) {
                if (!resultado.next()) {
                    throw new IllegalStateException("Nao foi possivel verificar a politica de gatilhos do MySQL.");
                }
                exigePrivilegioParaGatilhos = resultado.getBoolean(1) && !resultado.getBoolean(2);
            }
            if (exigePrivilegioParaGatilhos && !possuiSetUserId(conexao)) {
                throw new IllegalStateException("Migracao da plataforma interrompida antes de aplicar scripts: "
                        + "ha gatilhos pendentes e a politica do binlog exige SET_USER_ID direto na conta de migracao.");
            }
        } catch (SQLException falha) {
            throw new IllegalStateException("Nao foi possivel verificar a politica de gatilhos do MySQL.", falha);
        }
    }

    private static boolean possuiSetUserId(Connection conexao) throws SQLException {
        try (var consulta = conexao.createStatement()) {
            consulta.setQueryTimeout(5);
            try (var grants = consulta.executeQuery("SHOW GRANTS FOR CURRENT_USER")) {
                while (grants.next()) {
                    String linha = grants.getString(1);
                    int escopo = linha.indexOf(" ON *.* TO ");
                    if (linha.startsWith("GRANT ") && escopo > "GRANT ".length()
                            && Arrays.stream(linha.substring("GRANT ".length(), escopo).split(","))
                                    .map(String::trim).anyMatch("SET_USER_ID"::equals)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private static boolean criaGatilho(String script) {
        var recurso = new ClassPathResource(MIGRATIONS_CENTRAIS + "/" + script);
        try (var entrada = recurso.getInputStream()) {
            String sql = new String(entrada.readAllBytes(), StandardCharsets.UTF_8);
            return CRIACAO_GATILHO.matcher(sql).find();
        } catch (IOException falha) {
            throw new IllegalStateException("Nao foi possivel inspecionar a migration pendente " + script + ".", falha);
        }
    }

    private static DriverManagerDataSource fonteMigracao(HikariDataSource runtime, Environment ambiente) {
        String url = runtime.getJdbcUrl();
        var tls = runtime.getDataSourceProperties();
        if (url == null || !url.matches("jdbc:mysql://[^/?#,@\\s]+/[^/?#\\s]+")
                || !"VERIFY_IDENTITY".equals(tls.getProperty("sslMode"))) {
            throw new IllegalStateException("A migracao da plataforma exige URL MySQL direta, sem parametros, e VERIFY_IDENTITY.");
        }

        String usuario = ambiente.getRequiredProperty(PREFIXO_MIGRACAO + "usuario");
        String senha = ambiente.getRequiredProperty(PREFIXO_MIGRACAO + "senha");
        if (usuario.isBlank() || senha.isBlank() || usuario.equals(runtime.getUsername())) {
            throw new IllegalStateException("Configure uma conta de migracao distinta da conta de runtime.");
        }

        var fonte = new DriverManagerDataSource(url, usuario, senha);
        fonte.setConnectionProperties(tls);
        return fonte;
    }

    @Bean
    static BeanFactoryPostProcessor ordenarValidacaoDoHistoricoCentral() {
        return beans -> {
            if (beans.containsBeanDefinition(FABRICA_CENTRAL)) {
                var fabrica = beans.getBeanDefinition(FABRICA_CENTRAL);
                var dependencias = new LinkedHashSet<String>();
                if (fabrica.getDependsOn() != null) {
                    dependencias.addAll(Arrays.asList(fabrica.getDependsOn()));
                }
                dependencias.add(FLYWAY_CENTRAL);
                fabrica.setDependsOn(dependencias.toArray(String[]::new));
            }
        };
    }
}
