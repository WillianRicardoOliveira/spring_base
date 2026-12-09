package com.empresa.erp.core.tenant.conexao;

import static org.junit.jupiter.api.Assertions.*;

import java.sql.Connection;
import java.sql.DriverManager;
import java.util.Properties;
import java.util.UUID;
import java.sql.SQLException;
import java.util.List;
import java.util.Set;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationState;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.datasource.AbstractDataSource;
import org.springframework.beans.factory.config.YamlPropertiesFactoryBean;
import org.springframework.core.io.ClassPathResource;

@EnabledIfEnvironmentVariable(named = "DPT_IT_PILOTO_INSTALACAO_LIMPA", matches = "true")
class InstalacaoLimpaPilotoMySqlIntegrationTest {
    private static final String PREFIXO = "DPT_IT_PILOTO_INSTALACAO_";
    private static final String PADRAO = "erpdptpilotofixture[a-z0-9_]{1,30}";
    private static final boolean NOVA_ISOLADA = "true".equals(System.getenv("DPT_IT_PILOTO_ISOLADO_63266"));
    private static final boolean LOCAL = "true".equals(System.getenv("DPT_IT_PILOTO_LOCAL"));
    private static final Set<String> PRIVILEGIOS = CredenciaisProvisionamentoMySql.GRANTS_MIGRATION;

    @Test
    @EnabledIfEnvironmentVariable(named = "DPT_IT_PILOTO_APLICAR_MIGRATIONS", matches = "true")
    void instalaTrilhasEmTresSchemasDescartaveisVazios() throws Exception {
        assertFalse(LOCAL && NOVA_ISOLADA, "Selecione somente um destino P01.");
        var destinos = List.of(destino("CENTRAL", "platform"), destino("A", "tenant"), destino("B", "tenant"));
        assertEquals(3, destinos.stream().map(Destino::schema).distinct().count());
        assertEquals(3, destinos.stream().map(Destino::conta).distinct().count());
        for (var destino : destinos) {
            try (var conexao = conectar(destino);
                    var consulta = conexao.prepareStatement("""
                            SELECT (SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = DATABASE())
                                 + (SELECT COUNT(*) FROM information_schema.routines WHERE routine_schema = DATABASE())
                                 + (SELECT COUNT(*) FROM information_schema.events WHERE event_schema = DATABASE())
                            """)) {
                consulta.setQueryTimeout(5);
                try (var linha = consulta.executeQuery()) {
                    assertTrue(linha.next());
                    assertEquals(0, linha.getLong(1), "Schema de instalação deve estar vazio.");
                }
            }
        }
        for (var destino : destinos) {
            var fonte = new AbstractDataSource() {
                @Override
                public Connection getConnection() throws SQLException {
                    try {
                        return conectar(destino);
                    } catch (Exception falha) {
                        throw new SQLException("Fixture de instalação indisponível.");
                    }
                }

                @Override
                public Connection getConnection(String usuario, String senha) throws SQLException {
                    throw new SQLException("Credenciais alternativas não são aceitas.");
                }
            };
            var flyway = Flyway.configure().dataSource(fonte).locations("classpath:db/migration-" + destino.trilha())
                    .defaultSchema(destino.schema()).schemas(destino.schema()).createSchemas(false)
                    .validateOnMigrate(true).ignoreMigrationPatterns(new String[0]).baselineOnMigrate(false)
                    .outOfOrder(false).cleanDisabled(true).placeholderReplacement(false).load();
            flyway.migrate();
            flyway.validate();
            assertNotNull(flyway.info().current());
            for (var migration : flyway.info().all()) {
                assertEquals(MigrationState.SUCCESS, migration.getState());
                assertNotNull(migration.getChecksum());
            }
            conferirEstrutura(destino);
        }
    }

    private static void conferirEstrutura(Destino destino) throws Exception {
        try (var conexao = conectar(destino); var comando = conexao.createStatement()) {
            comando.setQueryTimeout(5);
            try (var linha = comando.executeQuery("""
                    SELECT COUNT(CASE WHEN constraint_type = 'FOREIGN KEY' THEN 1 END),
                           COUNT(CASE WHEN constraint_type = 'CHECK' THEN 1 END)
                    FROM information_schema.table_constraints WHERE constraint_schema = DATABASE()
                    """)) {
                assertTrue(linha.next() && linha.getLong(1) > 0 && linha.getLong(2) > 0);
            }
            try (var linha = comando.executeQuery("""
                    SELECT trigger_name FROM information_schema.triggers WHERE trigger_schema = DATABASE()
                    """)) {
                var gatilhos = new java.util.HashSet<String>();
                while (linha.next()) {
                    gatilhos.add(linha.getString(1));
                }
                assertTrue(gatilhos.contains(destino.trilha().equals("platform")
                        ? "trg_tenant_revisao_catalogo" : "trg_tss_preservar_geracao"));
            }
        }
    }

    private static Destino destino(String nome, String trilha) {
        String prefixo = PREFIXO + nome;
        String schema = OnboardingMySqlIsoladoFixture.ambiente(prefixo + "_SCHEMA");
        if (LOCAL || NOVA_ISOLADA) {
            assertEquals(perfilLocal().getProperty("p01.schemas." + nome), schema);
            String usuario = "dpt_val_mig_" + switch (nome) {
                case "CENTRAL" -> "c";
                case "A" -> "a";
                case "B" -> "b";
                default -> throw new IllegalArgumentException("Trilha local desconhecida.");
            };
            assertEquals(usuario, OnboardingMySqlIsoladoFixture.ambiente(prefixo + "_USUARIO"));
            assertEquals(usuario + "@localhost", OnboardingMySqlIsoladoFixture.ambiente(prefixo + "_CONTA"));
        }
        return new Destino(prefixo, schema,
                OnboardingMySqlIsoladoFixture.ambiente(prefixo + "_CONTA"), trilha);
    }

    private static Connection conectar(Destino destino) throws Exception {
        Connection conexao = LOCAL || NOVA_ISOLADA ? conectarLocal(destino)
                : OnboardingMySqlIsoladoFixture.conectar(destino.prefixo(), PADRAO, false);
        boolean aprovada = false;
        try (var comando = conexao.createStatement()) {
            comando.setQueryTimeout(5);
            boolean partialRevokes;
            try (var linha = comando.executeQuery("SELECT CURRENT_USER(), CURRENT_ROLE(), @@GLOBAL.mandatory_roles, @@GLOBAL.partial_revokes")) {
                assertTrue(linha.next() && destino.conta().equals(linha.getString(1))
                        && "NONE".equals(linha.getString(2)) && "".equals(linha.getString(3)));
                partialRevokes = linha.getBoolean(4);
            }
            try (var linhas = comando.executeQuery("SHOW GRANTS")) {
                var encontrados = new java.util.HashSet<String>();
                String schemaGrant = partialRevokes ? destino.schema() : destino.schema().replace("_", "\\_");
                String sufixo = " ON `" + schemaGrant + "`.* TO ";
                while (linhas.next()) {
                    String grant = linhas.getString(1);
                    assertFalse(grant.contains(" WITH "));
                    if (grant.startsWith("GRANT USAGE ON *.* TO ")) {
                        continue;
                    }
                    int fim = grant.indexOf(sufixo);
                    assertTrue(grant.startsWith("GRANT ") && fim > 6, "Grant de migration fora do schema aprovado.");
                    encontrados.addAll(List.of(grant.substring(6, fim).split(", ")));
                }
                assertEquals(PRIVILEGIOS, encontrados, "Matriz da identidade de migration divergente.");
            }
            aprovada = true;
            return conexao;
        } finally {
            if (!aprovada) {
                conexao.close();
            }
        }
    }

    private static Properties perfilLocal() {
        var yaml = new YamlPropertiesFactoryBean();
        yaml.setResources(new ClassPathResource("application-p01-local.yml"));
        return java.util.Objects.requireNonNull(yaml.getObject());
    }

    private static Connection conectarLocal(Destino destino) throws SQLException {
        var perfil = perfilLocal();
        String contexto = NOVA_ISOLADA ? "DPT_IT_PILOTO_ISOLADO_" : "DPT_IT_PILOTO_LOCAL_";
        UUID uuid = UUID.fromString(OnboardingMySqlIsoladoFixture.ambiente(contexto + "UUID"));
        String versao = OnboardingMySqlIsoladoFixture.ambiente(contexto + "VERSAO");
        var propriedades = new Properties();
        propriedades.setProperty("user", OnboardingMySqlIsoladoFixture.ambiente(destino.prefixo() + "_USUARIO"));
        propriedades.setProperty("password", OnboardingMySqlIsoladoFixture.ambiente(destino.prefixo() + "_SENHA"));
        propriedades.setProperty("sslMode", "VERIFY_IDENTITY");
        propriedades.setProperty("trustCertificateKeyStoreUrl",
                OnboardingMySqlIsoladoFixture.ambiente("DPT_IT_TRUSTSTORE_URI"));
        propriedades.setProperty("trustCertificateKeyStorePassword",
                OnboardingMySqlIsoladoFixture.ambiente("DPT_IT_TRUSTSTORE_SENHA"));
        propriedades.setProperty("fallbackToSystemTrustStore", "false");
        propriedades.setProperty("connectTimeout", "5000");
        propriedades.setProperty("socketTimeout", "10000");
        assertEquals(propriedades.getProperty("user") + "@localhost", destino.conta());
        int porta = NOVA_ISOLADA ? 63266 : 3306;
        String jdbcBase = perfil.getProperty(NOVA_ISOLADA ? "p01.jdbc-isolado" : "p01.jdbc-base");
        assertEquals("jdbc:mysql://127.0.0.1:" + porta + "/", jdbcBase);
        Connection conexao = DriverManager.getConnection(jdbcBase + destino.schema(),
                propriedades);
        boolean aprovada = false;
        try (var comando = conexao.createStatement()) {
            comando.setQueryTimeout(5);
            try (var linha = comando.executeQuery("SELECT @@server_uuid, VERSION(), DATABASE(), @@port, @@global.log_bin, @@global.log_bin_trust_function_creators")) {
                assertTrue(linha.next());
                assertEquals(uuid, UUID.fromString(linha.getString(1)));
                assertEquals(versao, linha.getString(2));
                assertEquals(destino.schema(), linha.getString(3));
                assertEquals(porta, linha.getInt(4));
                if (NOVA_ISOLADA) {
                    assertFalse(linha.getBoolean(5), "O binlog deve estar desabilitado na instância P01.");
                }
                assertFalse(linha.getBoolean(5) && !linha.getBoolean(6),
                        "Configuração de binary log incompatível com a criação restrita de gatilhos.");
            }
            aprovada = true;
            return conexao;
        } finally {
            if (!aprovada) {
                conexao.close();
            }
        }
    }

    private record Destino(String prefixo, String schema, String conta, String trilha) {}
}
