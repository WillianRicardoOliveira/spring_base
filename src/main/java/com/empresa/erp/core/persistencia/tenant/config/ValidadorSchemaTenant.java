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
        validar(dataSource, nomeBancoEsperado, versaoSchemaEsperada, false);
    }

    /** Recebe exclusivamente a fonte de leitura segregada escolhida pelo catálogo. */
    public String observarHistoricoValidado(DataSource dataSource, String nomeBancoEsperado, String versaoSchemaEsperada) {
        return validar(dataSource, nomeBancoEsperado, versaoSchemaEsperada, true);
    }

    private String validar(DataSource dataSource, String nomeBancoEsperado, String versaoSchemaEsperada,
            boolean observar) {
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

            var historico = flyway.info();
            validarVersoes(historico, versaoEsperada);
            String digestAntes = observar ? digestHistorico(historico.all(), versaoEsperada) : null;
            validarEstrutura(dataSource);
            if (observar) {
                flyway.validate();
                var historicoFinal = flyway.info();
                validarVersoes(historicoFinal, versaoEsperada);
                if (!java.util.Objects.equals(digestAntes, digestHistorico(historicoFinal.all(), versaoEsperada))) {
                    throw schemaInvalido();
                }
            }
            return digestAntes;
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
        return configurarFlyway(dataSource, nomeBanco).load();
    }

    private static org.flywaydb.core.api.configuration.FluentConfiguration configurarFlyway(
            DataSource dataSource, String nomeBanco) {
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
                .placeholderReplacement(false);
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

    /**
     * Confere o histórico efetivo antes da evolução. Somente pendências versionadas
     * no intervalo aprovado podem ser ignoradas pela validação de checksums.
     */
    public void validarHistoricoEvolucao(DataSource fonte, String banco, String origem, String destino) {
        try {
            if (fonte == null || banco == null || !new NomeBancoTenant(banco).valor().equals(banco)
                    || origem == null || destino == null
                    || !origem.matches("[0-9]+([._][0-9]+)*") || !destino.matches("[0-9]+([._][0-9]+)*")
                    || origem.length() > 50 || destino.length() > 50) {
                throw schemaInvalido();
            }
            MigrationVersion versaoOrigem = MigrationVersion.fromVersion(origem);
            MigrationVersion versaoDestino = MigrationVersion.fromVersion(destino);
            validarIdentidadeBanco(fonte, banco);
            Flyway flyway = configurarFlyway(fonte, banco).ignoreMigrationPatterns("versioned:pending").load();
            if (!historicoEvoluivel(flyway.info(), versaoOrigem, versaoDestino)) {
                throw schemaInvalido();
            }
            flyway.validate();
            if (!historicoEvoluivel(flyway.info(), versaoOrigem, versaoDestino)) {
                throw schemaInvalido();
            }
        } catch (SQLException | FlywayException | IllegalArgumentException falha) {
            throw schemaInvalido();
        }
    }

    static boolean historicoEvoluivel(MigrationInfoService informacoes, MigrationVersion origem, MigrationVersion destino) {
        var atual = informacoes.current();
        if (origem.compareTo(destino) >= 0 || atual == null || !atual.isVersioned()
                || atual.getState() != MigrationState.SUCCESS || !mesmaVersao(origem, atual.getVersion())) {
            return false;
        }
        boolean destinoPendente = false;
        for (MigrationInfo migracao : informacoes.all()) {
            if (!migracao.isVersioned() || migracao.getVersion() == null) {
                return false;
            }
            var versao = migracao.getVersion();
            if (migracao.getState() == MigrationState.SUCCESS && versao.compareTo(origem) <= 0) {
                continue;
            }
            if (migracao.getState() != MigrationState.PENDING || versao.compareTo(origem) <= 0
                    || versao.compareTo(destino) > 0) {
                return false;
            }
            destinoPendente |= mesmaVersao(versao, destino);
        }
        return destinoPendente;
    }

    static String digestHistorico(MigrationInfo[] historico, MigrationVersion destino) {
        if (historico.length == 0 || historico.length > 4096) {
            throw schemaInvalido();
        }
        MigrationInfo[] ordenado = historico.clone();
        for (var migracao : ordenado) {
            if (migracao.getInstalledRank() == null || migracao.getInstalledRank() <= 0
                    || !migracao.isVersioned() || migracao.getVersion() == null
                    || migracao.getState() != MigrationState.SUCCESS || migracao.getChecksum() == null
                    || migracao.getScript() == null || !migracao.getScript().matches("[A-Za-z0-9_.-]{1,255}")) {
                throw schemaInvalido();
            }
        }
        Arrays.sort(ordenado, java.util.Comparator.comparingInt(MigrationInfo::getInstalledRank));
        var canonico = new StringBuilder("dpt-flyway-historico-v1\n");
        int posicao = 0;
        MigrationVersion anterior = null;
        for (var migracao : ordenado) {
            var versao = migracao.getVersion();
            if (migracao.getInstalledRank() != ++posicao || (anterior != null && versao.compareTo(anterior) <= 0)) {
                throw schemaInvalido();
            }
            canonico.append(posicao).append('|').append(versao.getVersion()).append('|')
                    .append(migracao.getScript()).append('|').append(migracao.getChecksum()).append("|SUCCESS\n");
            anterior = versao;
        }
        if (!mesmaVersao(anterior, destino)) {
            throw schemaInvalido();
        }
        try {
            return java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256")
                    .digest(canonico.toString().getBytes(java.nio.charset.StandardCharsets.US_ASCII)));
        } catch (java.security.NoSuchAlgorithmException falha) {
            throw new IllegalStateException("SHA-256 indisponivel.", falha);
        }
    }

    private void validarEstrutura(DataSource dataSource) {
        usarFabricaRestrita(dataSource, fabrica -> null);
    }

    /** Usa o mesmo conjunto empresarial de tipos, com DataSource explícito e transação local. */
    public <T> T transacaoProvisionamento(DataSource fonte, java.util.function.BooleanSupplier vigente,
            java.util.function.Function<jakarta.persistence.EntityManager, T> trabalho) {
        validarAusenciaDePersistenceUnitManager();
        return usarFabricaRestrita(fonte, fabrica -> {
            try (var em = fabrica.createEntityManager()) {
                var transacao = em.getTransaction();
                if (!vigente.getAsBoolean()) {
                    throw schemaInvalido();
                }
                transacao.begin();
                try {
                    T resultado = trabalho.apply(em);
                    em.flush();
                    if (!vigente.getAsBoolean()) {
                        throw schemaInvalido();
                    }
                    transacao.commit();
                    return resultado;
                } catch (RuntimeException | Error falha) {
                    try {
                        if (transacao.isActive()) {
                            transacao.rollback();
                        }
                    } catch (RuntimeException secundaria) {
                        falha.addSuppressed(secundaria);
                    }
                    throw falha;
                }
            }
        });
    }

    private <T> T usarFabricaRestrita(DataSource dataSource, java.util.function.Function<EntityManagerFactory, T> acao) {
        LocalContainerEntityManagerFactoryBean fabrica = null;
        T resultado = null;
        Exception falha = null;

        try {
            fabrica = entityManagerFactoryBuilder
                    .dataSource(dataSource)
                    .managedTypes(TiposPersistenciaTenant.obter())
                    .mappingResources(TiposPersistenciaTenant.MAPEAMENTO_REVISOES_ACESSO)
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
            resultado = acao.apply(entityManagerFactory);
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
        return resultado;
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
