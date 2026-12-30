package com.empresa.erp.core.tenant.conexao;

import static com.empresa.erp.core.tenant.conexao.DestinoJdbcIsolado.*;
import static org.junit.jupiter.api.Assertions.*;

import java.net.InetAddress;
import java.net.URI;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.List;
import java.util.Properties;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;

import javax.sql.DataSource;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationState;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.datasource.AbstractDataSource;
import org.springframework.beans.factory.config.YamlPropertiesFactoryBean;
import org.springframework.core.io.ClassPathResource;

@EnabledIfEnvironmentVariable(named = "DPT_IT_PILOTO_INSTALACAO_LIMPA", matches = "true")
@org.junit.jupiter.api.Tag("integracao-externa")
class InstalacaoLimpaPilotoMySqlIntegrationTest {
    private static final String PREFIXO = "DPT_IT_PILOTO_INSTALACAO_";
    private static final String ISOLADO = "DPT_IT_PILOTO_ISOLADO_";
    private static final Set<String> PRIVILEGIOS = CredenciaisProvisionamentoMySql.GRANTS_MIGRATION;

    @Test
    @EnabledIfEnvironmentVariable(named = "DPT_IT_PILOTO_APLICAR_MIGRATIONS", matches = "true")
    void instalaTrilhasEmTresSchemasDescartaveisVazios() throws Exception {
        validarAutorizacoes(System.getenv("DPT_IT_PILOTO_INSTALACAO_LIMPA"),
                System.getenv("DPT_IT_PILOTO_APLICAR_MIGRATIONS"));
        try {
            instalarTrilhas();
        } catch (Exception falha) {
            propagarErroFatal(falha);
            throw new FalhaProtegida("Falha na instalação P01.", falha);
        } catch (Error falha) {
            throw erroProtegido(falha);
        }
    }

    private static void instalarTrilhas() throws Exception {
        var instancia = instanciaAutorizada();
        var yaml = new YamlPropertiesFactoryBean();
        yaml.setResources(new ClassPathResource("application-p01-local.yml"));
        var schemas = java.util.Objects.requireNonNull(yaml.getObject());
        var destinos = List.of(destino(schemas, "CENTRAL"), destino(schemas, "A"), destino(schemas, "B"));
        validarUnicidade(destinos);
        var fontes = destinos.stream().map(destino -> new FonteInstalacao(instancia, destino)).toList();

        // A preparação externa deve garantir isolamento, exclusividade e ausência de objetos não visíveis.
        conferirSchemasVazios(fontes);
        for (var fonte : fontes) {
            var destino = fonte.destino;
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
            conferirEstrutura(fonte);
        }
    }

    private static final class FonteInstalacao extends AbstractDataSource {
        private final Instancia instancia;
        private final Destino destino;

        private FonteInstalacao(Instancia instancia, Destino destino) {
            this.instancia = instancia;
            this.destino = destino;
        }

        @Override
        public Connection getConnection() throws SQLException {
            try {
                return conectar(instancia, destino);
            } catch (Exception falha) {
                propagarErroFatal(falha);
                throw new SQLException("Fixture de instalação indisponível.",
                        new FalhaProtegida("Falha na conexão P01.", falha));
            } catch (Error falha) {
                throw erroProtegido(falha);
            }
        }

        @Override
        public Connection getConnection(String usuario, String senha) throws SQLException {
            throw new SQLException("Credenciais alternativas não são aceitas.");
        }
    }

    private static void propagarErroFatal(Throwable falha) {
        if (falha instanceof VirtualMachineError || falha instanceof ThreadDeath) {
            throw (Error) falha;
        }
        // O try-with-resources pode suprimir um erro fatal lançado no fechamento.
        for (var suprimida : falha.getSuppressed()) {
            if (suprimida instanceof VirtualMachineError || suprimida instanceof ThreadDeath) {
                throw (Error) suprimida;
            }
        }
    }

    private static Error erroProtegido(Error falha) {
        propagarErroFatal(falha);
        var causa = new FalhaProtegida("Erro na execução do P01.", falha);
        return falha instanceof AssertionError
                ? new AssertionError("Verificação do P01 rejeitada.", causa)
                : new Error("Execução do P01 interrompida.", causa);
    }

    // Retém a falha completa em memória, fora da cadeia impressa ou serializada pelo Flyway e pelo JUnit.
    private static final class FalhaProtegida extends Exception {
        private static final long serialVersionUID = 1L;
        private final transient Throwable original;

        private FalhaProtegida(String mensagem, Throwable original) {
            super(mensagem, null, false, true);
            this.original = original;
        }

        @Override
        public String getMessage() {
            return original != null && original.getSuppressed().length > 0
                    ? super.getMessage() + " Houve falha adicional." : super.getMessage();
        }
    }

    static void conferirSchemasVazios(List<? extends DataSource> fontes) throws SQLException {
        assertEquals(3, fontes.size(), "São necessárias as três trilhas de instalação.");
        for (var fonte : fontes) {
            try (var conexao = fonte.getConnection();
                    var consulta = conexao.prepareStatement("""
                            SELECT (SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = DATABASE())
                                 + (SELECT COUNT(*) FROM information_schema.routines WHERE routine_schema = DATABASE())
                                 + (SELECT COUNT(*) FROM information_schema.events WHERE event_schema = DATABASE())
                            """)) {
                limitarTempoDeRede(conexao);
                try (var linha = consulta.executeQuery()) {
                    assertTrue(linha.next(), "Contagem de objetos indisponível.");
                    long quantidade = linha.getLong(1);
                    assertFalse(linha.wasNull(), "Contagem de objetos indeterminada.");
                    assertEquals(0L, quantidade, "Schema de instalação contém objetos visíveis.");
                }
            }
        }
    }

    private static void conferirEstrutura(FonteInstalacao fonte) throws SQLException {
        var destino = fonte.destino;
        try (var conexao = fonte.getConnection(); var comando = conexao.createStatement()) {
            limitarTempoDeRede(conexao);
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

    private static Instancia instanciaAutorizada() throws Exception {
        String host = OnboardingMySqlIsoladoFixture.ambiente(ISOLADO + "HOST");
        String porta = OnboardingMySqlIsoladoFixture.ambiente(ISOLADO + "PORTA");
        String uuid = OnboardingMySqlIsoladoFixture.ambiente(ISOLADO + "UUID");
        String versao = OnboardingMySqlIsoladoFixture.ambiente(ISOLADO + "VERSAO");
        validarHost(host);
        int portaValidada = validarPorta(porta);
        String destinos = destinosTcpAutorizados(InetAddress.getAllByName(host), portaValidada);
        UUID identidade = validarUuid(uuid);
        URI truststore = validarTruststore(OnboardingMySqlIsoladoFixture.ambiente("DPT_IT_TRUSTSTORE_URI"));
        OnboardingMySqlIsoladoFixture.ambiente("DPT_IT_TRUSTSTORE_SENHA");
        return new Instancia(host, portaValidada, identidade, versao, truststore, destinos);
    }

    static void validarAutorizacoes(String instalacaoLimpa, String aplicarMigrations) {
        assertTrue("true".equals(instalacaoLimpa) && "true".equals(aplicarMigrations),
                "Execução do P01 não autorizada.");
    }

    private static Destino destino(Properties schemas, String nome) {
        String prefixo = PREFIXO + nome;
        String schema = OnboardingMySqlIsoladoFixture.ambiente(prefixo + "_SCHEMA");
        String conta = validarVinculo(schemas, nome, schema,
                campo -> OnboardingMySqlIsoladoFixture.ambiente(prefixo + campo));
        OnboardingMySqlIsoladoFixture.ambiente(prefixo + "_SENHA");
        return new Destino(prefixo, schema, conta, "CENTRAL".equals(nome) ? "platform" : "tenant");
    }

    static String validarVinculo(Properties schemas, String nome, String schema, Function<String, String> lerCampo) {
        assertTrue(schema.matches("[a-z][a-z0-9_]{0,63}") && schema.equals(schemas.getProperty("p01.schemas." + nome)),
                "Schema fora da trilha autorizada.");
        String usuario = "dpt_val_mig_" + switch (nome) {
            case "CENTRAL" -> "c";
            case "A" -> "a";
            case "B" -> "b";
            default -> throw new IllegalArgumentException("Trilha de teste desconhecida.");
        };
        assertEquals(usuario, lerCampo.apply("_USUARIO"));
        String conta = lerCampo.apply("_CONTA");
        assertEquals(usuario + "@localhost", conta);
        return conta;
    }

    static void validarUnicidade(List<Destino> destinos) {
        assertEquals(3, destinos.stream().map(Destino::schema).distinct().count());
        assertEquals(3, destinos.stream().map(Destino::conta).distinct().count());
    }

    private static Connection conectar(Instancia instancia, Destino destino) throws SQLException {
        var propriedades = new Properties();
        propriedades.setProperty("user", OnboardingMySqlIsoladoFixture.ambiente(destino.prefixo() + "_USUARIO"));
        propriedades.setProperty("password", OnboardingMySqlIsoladoFixture.ambiente(destino.prefixo() + "_SENHA"));
        propriedades.setProperty("socketFactory", SocketFactoryIsolada.class.getName());
        propriedades.setProperty(SocketFactoryIsolada.DESTINOS, instancia.destinosTcp());
        propriedades.setProperty("sslMode", "VERIFY_IDENTITY");
        propriedades.setProperty("trustCertificateKeyStoreUrl", instancia.truststore().toASCIIString());
        propriedades.setProperty("trustCertificateKeyStorePassword",
                OnboardingMySqlIsoladoFixture.ambiente("DPT_IT_TRUSTSTORE_SENHA"));
        propriedades.setProperty("fallbackToSystemTrustStore", "false");
        propriedades.setProperty("autoReconnect", "false");
        // O cancelamento por temporizador do Connector/J abriria outra sessão para KILL QUERY.
        propriedades.setProperty("enableQueryTimeouts", "false");
        propriedades.setProperty("connectTimeout", "5000");
        propriedades.setProperty("socketTimeout", "10000");
        String url = "jdbc:mysql://" + instancia.host() + ":" + instancia.porta() + "/" + destino.schema();
        return validarOuFecharConexao(DriverManager.getConnection(url, propriedades), instancia, destino);
    }

    static Connection validarOuFecharConexao(Connection conexao, Instancia instancia, Destino destino)
            throws SQLException {
        try {
            int original = limitarTempoDeRede(conexao);
            validarConexao(conexao, instancia, destino);
            conexao.setNetworkTimeout(Runnable::run, original);
            return conexao;
        } catch (SQLException | RuntimeException | Error falha) {
            try {
                conexao.close();
            } catch (SQLException | RuntimeException | Error secundaria) {
                propagarErroFatal(falha);
                propagarErroFatal(secundaria);
                if (secundaria != falha) {
                    falha.addSuppressed(secundaria);
                }
            }
            throw falha;
        }
    }

    private static int limitarTempoDeRede(Connection conexao) throws SQLException {
        int original = conexao.getNetworkTimeout();
        assertTrue(original >= 0, "Tempo de espera de rede inválido.");
        int limite = original == 0 ? 5000 : Math.min(original, 5000);
        conexao.setNetworkTimeout(Runnable::run, limite);
        return original;
    }

    private static void validarConexao(Connection conexao, Instancia instancia, Destino destino) throws SQLException {
        try (var comando = conexao.createStatement()) {
            try (var linha = comando.executeQuery("SELECT @@server_uuid, VERSION(), DATABASE(), @@port, @@global.log_bin")) {
                assertTrue(linha.next() && instancia.uuid().toString().equalsIgnoreCase(linha.getString(1))
                        && instancia.versao().equals(linha.getString(2)) && destino.schema().equals(linha.getString(3))
                        && instancia.porta() == linha.getInt(4), "Instância ou schema de teste divergente.");
                assertTrue(!linha.getBoolean(5) && !linha.wasNull(), "O binlog deve estar desabilitado na instância P01.");
            }
            boolean partialRevokes;
            try (var linha = comando.executeQuery("SELECT CURRENT_USER(), CURRENT_ROLE(), @@GLOBAL.mandatory_roles, @@GLOBAL.partial_revokes")) {
                assertTrue(linha.next() && destino.conta().equals(linha.getString(1))
                        && "NONE".equals(linha.getString(2)) && "".equals(linha.getString(3)));
                partialRevokes = linha.getBoolean(4);
                assertFalse(linha.wasNull(), "Política de privilégios indisponível.");
            }
            try (var linhas = comando.executeQuery("SHOW GRANTS")) {
                var encontrados = new java.util.HashSet<String>();
                String schemaGrant = partialRevokes ? destino.schema() : destino.schema().replace("_", "\\_");
                String sufixo = " ON `" + schemaGrant + "`.* TO ";
                while (linhas.next()) {
                    String grant = linhas.getString(1);
                    assertNotNull(grant, "Informação de privilégio indisponível.");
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
        }
    }

    record Instancia(String host, int porta, UUID uuid, String versao, URI truststore, String destinosTcp) {}

    record Destino(String prefixo, String schema, String conta, String trilha) {}
}
