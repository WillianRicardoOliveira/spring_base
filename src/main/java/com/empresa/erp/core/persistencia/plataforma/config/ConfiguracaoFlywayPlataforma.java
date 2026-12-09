package com.empresa.erp.core.persistencia.plataforma.config;

import java.util.Arrays;
import java.util.LinkedHashSet;

import javax.sql.DataSource;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationState;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Valida o histórico canônico da plataforma antes da validação estrutural JPA.
 * As migrations são aplicadas em operação separada do bootstrap do ERP.
 */
@Configuration(proxyBeanMethods = false)
public class ConfiguracaoFlywayPlataforma {

    private static final String FABRICA_CENTRAL = "plataformaEntityManagerFactory";
    private static final String FLYWAY_CENTRAL = "flywayPlataforma";

    /**
     * O bean explícito substitui a configuração padrão do Flyway do Spring Boot.
     * Sua inicialização faz somente a validação do histórico e das versões.
     */
    @Bean(name = FLYWAY_CENTRAL)
    Flyway flywayPlataforma(@Qualifier("plataformaDataSource") DataSource dataSource) {
        Flyway flyway = Flyway.configure()
                .dataSource(dataSource)
                .locations("classpath:db/migration-platform")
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

        flyway.validate();
        var historico = flyway.info();
        if (historico.current() == null || Arrays.stream(historico.all())
                .anyMatch(migracao -> migracao.getState() != MigrationState.SUCCESS)) {
            throw new IllegalStateException("Historico Flyway da plataforma ausente ou incompativel.");
        }
        return flyway;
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
