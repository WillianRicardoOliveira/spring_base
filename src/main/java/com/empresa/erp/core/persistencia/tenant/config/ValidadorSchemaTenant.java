package com.empresa.erp.core.persistencia.tenant.config;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Arrays;
import java.util.Map;
import java.util.Set;

import javax.sql.DataSource;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.FlywayException;
import org.flywaydb.core.api.MigrationInfo;
import org.flywaydb.core.api.MigrationInfoService;
import org.flywaydb.core.api.MigrationState;
import org.flywaydb.core.api.MigrationVersion;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.BeansException;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.jpa.EntityManagerFactoryBuilder;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.persistenceunit.PersistenceUnitManager;
import org.springframework.stereotype.Component;

import com.empresa.erp.core.exception.ValidacaoException;
import com.empresa.erp.core.tenant.localizacao.NomeBancoTenant;

import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.PersistenceException;

/**
 * Valida o histórico Flyway e a estrutura JPA de um banco empresarial.
 *
 * <p>A validação utiliza exclusivamente o DataSource recebido, não executa
 * migrations e não altera o banco. O acesso ao pool somente pode ser liberado
 * depois que todas as verificações forem concluídas com sucesso.</p>
 */
@Component
public final class ValidadorSchemaTenant {

    private static final Logger LOGGER =
            LoggerFactory.getLogger(ValidadorSchemaTenant.class);

    private static final String LOCALIZACAO_MIGRACOES =
            "classpath:db/migration-tenant";

    private static final String SQL_BANCO_ATUAL =
            "SELECT DATABASE()";

    private static final String MENSAGEM_SCHEMA_INVALIDO =
            "Schema do tenant indisponivel ou incompativel.";

    private static final String PROPRIEDADE_DATA_SOURCE_HIBERNATE =
            "hibernate.connection.datasource";

    private static final String PROPRIEDADE_HBM2DDL =
            "hibernate.hbm2ddl.auto";

    private static final String PROPRIEDADE_ACAO_SCHEMA =
            "jakarta.persistence.schema-generation.database.action";

    private static final String PROPRIEDADE_ACAO_SCRIPTS =
            "jakarta.persistence.schema-generation.scripts.action";

    private static final Set<String> PROPRIEDADES_DATA_SOURCE_ALTERNATIVO =
            Set.of(
                    "hibernate.connection.provider",
                    "hibernate.connection.provider_class",
                    "hibernate.connection.url",
                    "hibernate.connection.username",
                    "hibernate.connection.password",
                    "hibernate.connection.driver_class",
                    "jakarta.persistence.jdbc.datasource",
                    "jakarta.persistence.jdbc.url",
                    "jakarta.persistence.jdbc.user",
                    "jakarta.persistence.jdbc.password",
                    "jakarta.persistence.jdbc.driver",
                    "jakarta.persistence.jtaDataSource",
                    "jakarta.persistence.nonJtaDataSource",
                    "jakarta.persistence.schema-generation-connection",
                    "javax.persistence.jdbc.datasource",
                    "javax.persistence.jdbc.url",
                    "javax.persistence.jdbc.user",
                    "javax.persistence.jdbc.password",
                    "javax.persistence.jdbc.driver",
                    "javax.persistence.jtaDataSource",
                    "javax.persistence.nonJtaDataSource"
            );

    private final EntityManagerFactoryBuilder entityManagerFactoryBuilder;
    private final ObjectProvider<PersistenceUnitManager> persistenceUnitManagers;

    /**
     * Cria o validador com o builder JPA configurado pelo Spring Boot.
     *
     * @param entityManagerFactoryBuilder - Builder JPA da aplicação.
     * @param persistenceUnitManagers - Provedor de unidades de persistência
     *                                  externas.
     */
    public ValidadorSchemaTenant(
            EntityManagerFactoryBuilder entityManagerFactoryBuilder,
            ObjectProvider<PersistenceUnitManager> persistenceUnitManagers
    ) {
        this.entityManagerFactoryBuilder = entityManagerFactoryBuilder;
        this.persistenceUnitManagers = persistenceUnitManagers;
    }

    /**
     * Valida a identidade do banco, o histórico Flyway e o schema empresarial.
     *
     * @param dataSource - DataSource candidato, já configurado para o tenant.
     * @param nomeBancoEsperado - Nome canônico do banco esperado.
     * @param versaoSchemaEsperada - Versão esperada segundo a semântica Flyway.
     * @throws ValidacaoException Se o banco, o histórico ou o schema forem
     *                             inválidos ou incompatíveis.
     */
    public void validar(
            DataSource dataSource,
            String nomeBancoEsperado,
            String versaoSchemaEsperada
    ) {
        try {
            if (dataSource == null) {
                throw schemaInvalido();
            }

            NomeBancoTenant nomeBanco =
                    new NomeBancoTenant(nomeBancoEsperado);
            if (!nomeBanco.valor().equals(nomeBancoEsperado)) {
                throw schemaInvalido();
            }

            if (versaoSchemaEsperada == null || versaoSchemaEsperada.isBlank()) {
                throw schemaInvalido();
            }

            MigrationVersion versaoEsperada =
                    MigrationVersion.fromVersion(versaoSchemaEsperada);

            validarAusenciaDePersistenceUnitManager();
            validarIdentidadeBanco(dataSource, nomeBanco.valor());

            Flyway flyway = criarFlyway(dataSource, nomeBanco.valor());
            flyway.validate();

            validarVersoes(
                    flyway.info(),
                    versaoEsperada
            );

            validarEstrutura(dataSource);
        } catch (ValidacaoException excecao) {
            throw excecao;
        } catch (SQLException
                | BeansException
                | FlywayException
                | PersistenceException
                | IllegalArgumentException excecao) {
            registrarFalha("historico-ou-identidade", excecao);
            throw schemaInvalido();
        }
    }

    private void validarAusenciaDePersistenceUnitManager() {
        if (persistenceUnitManagers.getIfAvailable() != null) {
            throw schemaInvalido();
        }
    }

    private static void validarIdentidadeBanco(
            DataSource dataSource,
            String nomeBancoEsperado
    ) throws SQLException {
        try (Connection conexao = dataSource.getConnection();
                Statement comando = conexao.createStatement();
                ResultSet resultado = comando.executeQuery(SQL_BANCO_ATUAL)) {
            if (!resultado.next()
                    || !nomeBancoEsperado.equals(resultado.getString(1))) {
                throw schemaInvalido();
            }
        }
    }

    private static Flyway criarFlyway(
            DataSource dataSource,
            String nomeBanco
    ) {
        return Flyway.configure()
                .dataSource(dataSource)
                .locations(LOCALIZACAO_MIGRACOES)
                .defaultSchema(nomeBanco)
                .schemas(nomeBanco)
                .createSchemas(false)
                .failOnMissingLocations(true)
                .validateMigrationNaming(true)
                .ignoreMigrationPatterns(new String[0])
                .baselineOnMigrate(false)
                .outOfOrder(false)
                .cleanDisabled(true)
                .placeholderReplacement(false)
                .load();
    }

    private static void validarVersoes(
            MigrationInfoService informacoes,
            MigrationVersion versaoEsperada
    ) {
        MigrationInfo[] migracoes = informacoes.all();

        boolean historicoNaoConcluido = Arrays.stream(migracoes)
                .anyMatch(migracao ->
                        migracao.getState() != MigrationState.SUCCESS
                );
        if (historicoNaoConcluido) {
            throw schemaInvalido();
        }

        MigrationVersion versaoSuportada = Arrays.stream(migracoes)
                .filter(MigrationInfo::isVersioned)
                .filter(migracao -> migracao.getState().isResolved())
                .map(MigrationInfo::getVersion)
                .max(MigrationVersion::compareTo)
                .orElseThrow(ValidadorSchemaTenant::schemaInvalido);

        MigrationInfo migracaoAtual = informacoes.current();
        if (migracaoAtual == null
                || !migracaoAtual.isVersioned()
                || !mesmaVersao(
                        migracaoAtual.getVersion(),
                        versaoEsperada
                )
                || !mesmaVersao(
                        versaoSuportada,
                        versaoEsperada
                )) {
            throw schemaInvalido();
        }
    }

    private void validarEstrutura(DataSource dataSource) {
        LocalContainerEntityManagerFactoryBean fabrica = null;
        Exception falha = null;

        try {
            fabrica = entityManagerFactoryBuilder
                    .dataSource(dataSource)
                    .managedTypes(TiposPersistenciaTenant.obter())
                    .persistenceUnit("validacao-schema-tenant")
                    .jta(false)
                    .properties(Map.of(
                            PROPRIEDADE_DATA_SOURCE_HIBERNATE,
                            dataSource,
                            PROPRIEDADE_HBM2DDL,
                            "validate",
                            PROPRIEDADE_ACAO_SCHEMA,
                            "validate",
                            PROPRIEDADE_ACAO_SCRIPTS,
                            "none",
                            "hibernate.show_sql",
                            "false"
                    ))
                    .build();

            validarPropriedadesEfetivas(fabrica, dataSource);

            // Impede que um executor herdado do Boot torne a validação assíncrona.
            fabrica.setBootstrapExecutor(null);
            if (fabrica.getBootstrapExecutor() != null) {
                throw schemaInvalido();
            }

            fabrica.afterPropertiesSet();

            if (fabrica.getDataSource() != dataSource) {
                throw schemaInvalido();
            }

            EntityManagerFactory entityManagerFactory = fabrica.getObject();
            if (entityManagerFactory == null
                    || !entityManagerFactory.isOpen()) {
                throw schemaInvalido();
            }
        } catch (Exception excecao) {
            falha = excecao;
        } finally {
            if (fabrica != null) {
                try {
                    fabrica.destroy();
                } catch (Exception falhaEncerramento) {
                    if (falha == null) {
                        falha = falhaEncerramento;
                    } else if (falha != falhaEncerramento) {
                        falha.addSuppressed(falhaEncerramento);
                    }
                }
            }
        }

        if (falha != null) {
            registrarFalha("validacao-estrutural", falha);
            throw schemaInvalido();
        }
    }

    private static void validarPropriedadesEfetivas(
            LocalContainerEntityManagerFactoryBean fabrica,
            DataSource dataSource
    ) {
        Map<String, Object> propriedades = fabrica.getJpaPropertyMap();

        if (propriedades.get(PROPRIEDADE_DATA_SOURCE_HIBERNATE)
                        != dataSource
                || !"validate".equals(
                        propriedades.get(PROPRIEDADE_HBM2DDL)
                )
                || !"validate".equals(
                        propriedades.get(PROPRIEDADE_ACAO_SCHEMA)
                )
                || !"none".equals(
                        propriedades.get(PROPRIEDADE_ACAO_SCRIPTS)
                )
                || PROPRIEDADES_DATA_SOURCE_ALTERNATIVO.stream()
                        .anyMatch(propriedades::containsKey)) {
            throw schemaInvalido();
        }
    }

    private static boolean mesmaVersao(
            MigrationVersion primeira,
            MigrationVersion segunda
    ) {
        return primeira != null
                && segunda != null
                && primeira.compareTo(segunda) == 0;
    }

    private static void registrarFalha(
            String etapa,
            Exception excecao
    ) {
        LOGGER.warn(
                "Validacao do schema do tenant falhou (etapa={}, tipo={}).",
                etapa,
                excecao.getClass().getSimpleName()
        );
    }

    private static ValidacaoException schemaInvalido() {
        return new ValidacaoException(MENSAGEM_SCHEMA_INVALIDO);
    }
}
