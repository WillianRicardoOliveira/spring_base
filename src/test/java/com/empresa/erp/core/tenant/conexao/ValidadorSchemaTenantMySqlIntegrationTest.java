package com.empresa.erp.core.tenant.conexao;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.net.InetAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import javax.sql.DataSource;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationState;
import org.flywaydb.core.api.MigrationVersion;
import org.hibernate.boot.model.naming.ImplicitNamingStrategyJpaCompliantImpl;
import org.hibernate.boot.model.naming.PhysicalNamingStrategySnakeCaseImpl;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.boot.jpa.EntityManagerFactoryBuilder;
import org.springframework.orm.jpa.persistenceunit.PersistenceUnitManager;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;

import com.empresa.erp.core.exception.ValidacaoException;
import com.empresa.erp.core.persistencia.tenant.config.ValidadorSchemaTenant;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;

/**
 * Valida schemas empresariais descartáveis no MySQL isolado, com duas
 * contas de leitura e a mesma identidade TLS usada no ensaio de transporte.
 *
 * <p>O modo valido exige duas baselines aplicadas e os marcadores de
 * organização previstos nesta classe. No modo historico, B ainda está
 * vazio. No modo estrutura, B conserva seu histórico válido, mas não tem
 * a coluna produto.descricao. A preparação é externa e autorizada.
 * Nenhum modo executa DDL, migrations ou mudanças de privilégios.</p>
 */
@EnabledIfSystemProperty(named = "dpt.mysql.schema.integracao", matches = "true")
@Timeout(60)
@org.junit.jupiter.api.Tag("integracao-externa")
class ValidadorSchemaTenantMySqlIntegrationTest {

    private static final String HOST = "dpt-mysql.test";
    private static final String IP = "127.0.0.1";
    private static final int PORTA = 63265;
    private static final String UUID = "a532de74-ef42-11f1-8346-f854f684813e";
    private static final String VERSAO = "16";
    private static final String LOCALIZACAO = "classpath:db/migration-tenant";
    private static final List<String> TLS = List.of("TLSv1.2", "TLSv1.3");
    private static final long MARCADOR_ID = 900001L;

    // Nomes alfanuméricos garantem que os GRANTs por schema não usem curingas.
    private static final Fixture A = new Fixture(
            1L, "erpdpttenanta", "dpt_schema_a", "DPT_IT_SCHEMA_A_SENHA", "Marcador A"
    );
    private static final Fixture B = new Fixture(
            2L, "erpdpttenantb", "dpt_schema_b", "DPT_IT_SCHEMA_B_SENHA", "Marcador B"
    );

    /**
     * Executa o cenário explicitamente selecionado para o estado da fixture.
     */
    @Test
    void validaSchemaEmpresarialNoCenarioSelecionado() throws Exception {
        org.junit.jupiter.api.Assumptions.abort("Integração externa desabilitada até a validação do isolamento.");

        String cenario = System.getProperty("dpt.mysql.schema.cenario", "");
        if (!Set.of("valido", "historico", "estrutura").contains(cenario)) {
            throw new IllegalStateException("Cenário de schema opt-in obrigatório.");
        }
        verificarResolucaoLocal();

        AtomicInteger validacoesEstruturais = new AtomicInteger();
        ValidadorSchemaTenant validador = criarValidador(validacoesEstruturais);
        try (PoolFixture a = abrir(A); PoolFixture b = abrir(B)) {
            verificarSessaoEPrivilegios(a, A);
            verificarSessaoEPrivilegios(b, B);
            validador.validar(a.dataSource(), A.banco(), VERSAO);
            assertThat(validacoesEstruturais.get()).isEqualTo(1);

            switch (cenario) {
                case "valido" -> validarIsolamento(a, b, validador, validacoesEstruturais);
                case "historico" -> rejeitarHistoricoPendente(b, validador, validacoesEstruturais);
                case "estrutura" -> rejeitarEstruturaIncompativel(b, validador, validacoesEstruturais);
                default -> throw new AssertionError("Cenário de integração inválido.");
            }
        } catch (SQLException falha) {
            throw new AssertionError("Falha JDBC durante o ensaio de schema isolado.");
        } catch (RuntimeException falha) {
            throw new AssertionError("Falha na preparação ou validação da fixture empresarial.");
        }
    }

    private static void validarIsolamento(
            PoolFixture a,
            PoolFixture b,
            ValidadorSchemaTenant validador,
            AtomicInteger validacoesEstruturais
    ) throws SQLException {
        validador.validar(b.dataSource(), B.banco(), VERSAO);
        assertThat(validacoesEstruturais.get()).isEqualTo(2);

        try (Connection conexaoA = a.dataSource().getConnection();
                Connection conexaoB = b.dataSource().getConnection()) {
            String buscarMarcador = "SELECT nome FROM organizacao WHERE id = " + MARCADOR_ID;
            assertThat(lerValor(conexaoA, buscarMarcador)).isEqualTo(A.marcador());
            assertThat(lerValor(conexaoB, buscarMarcador)).isEqualTo(B.marcador());
            verificarAcessoCruzadoNegado(conexaoA, B);
            verificarAcessoCruzadoNegado(conexaoB, A);
        }

        // O pool A acabou de passar com A e a trilha atual. Só o banco esperado muda.
        assertThrows(ValidacaoException.class,
                () -> validador.validar(a.dataSource(), B.banco(), VERSAO));
        assertThat(validacoesEstruturais.get()).isEqualTo(2);

        // O banco e o histórico permanecem válidos. Só a versão esperada muda.
        assertThrows(ValidacaoException.class,
                () -> validador.validar(a.dataSource(), A.banco(), "2"));
        assertThat(validacoesEstruturais.get()).isEqualTo(2);
    }

    private static void rejeitarHistoricoPendente(
            PoolFixture b,
            ValidadorSchemaTenant validador,
            AtomicInteger validacoesEstruturais
    ) throws SQLException {
        try (Connection conexao = b.dataSource().getConnection()) {
            assertThat(lerValor(conexao,
                    "SELECT COUNT(*) FROM information_schema.tables"
                            + " WHERE table_schema = DATABASE()")).isEqualTo("0");
        }

        var migrations = flyway(b.dataSource(), B.banco()).info();
        assertThat(migrations.current()).isNull();
        assertThat(Arrays.stream(migrations.pending()).anyMatch(migracao ->
                migracao.getState() == MigrationState.PENDING
                        && MigrationVersion.fromVersion("1").equals(migracao.getVersion())))
                .as("A baseline empresarial deve estar pendente em B")
                .isTrue();
        assertThrows(ValidacaoException.class,
                () -> validador.validar(b.dataSource(), B.banco(), VERSAO));
        assertThat(validacoesEstruturais.get()).isEqualTo(1);
    }

    private static void rejeitarEstruturaIncompativel(
            PoolFixture b,
            ValidadorSchemaTenant validador,
            AtomicInteger validacoesEstruturais
    ) throws SQLException {
        Flyway flyway = flyway(b.dataSource(), B.banco());
        flyway.validate();
        var atual = flyway.info().current();
        assertThat(atual != null && mesmaVersao(atual.getVersion())).isTrue();
        try (Connection conexao = b.dataSource().getConnection()) {
            assertThat(lerValor(conexao,
                    "SELECT COUNT(*) FROM information_schema.tables"
                            + " WHERE table_schema = DATABASE() AND table_name = 'produto'"))
                    .isEqualTo("1");
            assertThat(lerValor(conexao,
                    "SELECT COUNT(*) FROM information_schema.columns"
                            + " WHERE table_schema = DATABASE() AND table_name = 'produto'"
                            + " AND column_name = 'descricao'")).isEqualTo("0");
        }

        assertThrows(ValidacaoException.class,
                () -> validador.validar(b.dataSource(), B.banco(), VERSAO));
        assertThat(validacoesEstruturais.get()).isEqualTo(2);
    }

    private static boolean mesmaVersao(MigrationVersion versao) {
        return versao != null && versao.compareTo(MigrationVersion.fromVersion(VERSAO)) == 0;
    }

    private static ValidadorSchemaTenant criarValidador(AtomicInteger validacoesEstruturais) {
        HibernateJpaVendorAdapter adapter = new HibernateJpaVendorAdapter();
        EntityManagerFactoryBuilder builder = new EntityManagerFactoryBuilder(
                adapter,
                fonte -> {
                    validacoesEstruturais.incrementAndGet();
                    return Map.of(
                            "hibernate.physical_naming_strategy",
                            PhysicalNamingStrategySnakeCaseImpl.class.getName(),
                            "hibernate.implicit_naming_strategy",
                            ImplicitNamingStrategyJpaCompliantImpl.class.getName()
                    );
                },
                null
        );
        return new ValidadorSchemaTenant(builder,
                new DefaultListableBeanFactory().getBeanProvider(PersistenceUnitManager.class));
    }

    private static Flyway flyway(DataSource fonte, String banco) {
        return Flyway.configure()
                .dataSource(fonte)
                .locations(LOCALIZACAO)
                .defaultSchema(banco)
                .schemas(banco)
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

    private static PoolFixture abrir(Fixture fixture) {
        var politica = new PoliticaDestinoTenantProperties(
                PoliticaDestinoTenant.Ambiente.DESENVOLVIMENTO,
                true,
                Map.of(1L, new PoliticaDestinoTenantProperties.DestinoProperties(
                        HOST, PORTA, List.of(IP)
                ))
        ).politica();
        var metadados = new MetadadosConexaoTenant(
                fixture.tenantId(), fixture.tenantId(), 1L, HOST, PORTA,
                fixture.banco(), "credencial-integracao-schema", VERSAO
        );
        var credencial = new CredencialBancoTenant(
                fixture.usuario(), ambienteObrigatorio(fixture.variavelSenha()), "integracao-1"
        );
        var parametros = new ConfiguradorPoolTenant.Parametros(
                1, 0, 5_000L, 2_000L, 0L, 60_000L, 0L, 3_000L, 2_000, 3_000,
                TLS, ambienteObrigatorio("DPT_IT_TRUSTSTORE_URI"), "PKCS12",
                ambienteObrigatorio("DPT_IT_TRUSTSTORE_SENHA")
        );
        HikariConfig config = ConfiguradorPoolTenant.configurar(
                metadados, politica.paraConexao(1L, HOST, PORTA), credencial, parametros
        );
        RecursosFisicosPool recursos = ConfiguradorPoolTenant.recursosFisicos(config);
        try {
            return new PoolFixture(new HikariDataSource(config), recursos);
        } catch (RuntimeException falha) {
            fecharTransportes(recursos);
            throw new AssertionError("Falha ao iniciar o pool empresarial de teste.");
        }
    }

    private static void verificarSessaoEPrivilegios(PoolFixture pool, Fixture fixture)
            throws SQLException {
        try (Connection conexao = pool.dataSource().getConnection()) {
            assertThat(lerValor(conexao, "SELECT @@server_uuid")).isEqualTo(UUID);
            assertThat(lerValor(conexao, "SELECT DATABASE()")).isEqualTo(fixture.banco());
            assertThat(lerValor(conexao, "SELECT SUBSTRING_INDEX(CURRENT_USER(), '@', 1)"))
                    .isEqualTo(fixture.usuario());
            assertThat(lerColuna(conexao, "SHOW SESSION STATUS LIKE 'Ssl_version'", 2))
                    .isIn(TLS);
            assertThat(lerColuna(conexao, "SHOW SESSION STATUS LIKE 'Ssl_cipher'", 2))
                    .isNotBlank();

            List<String> privilegios = new ArrayList<>();
            try (var comando = conexao.createStatement();
                    var linhas = comando.executeQuery("SHOW GRANTS FOR CURRENT_USER")) {
                while (linhas.next()) {
                    String linha = linhas.getString(1);
                    int fim = linha.indexOf(" TO ");
                    if (fim < 0 || linha.contains(" WITH ")) {
                        throw new AssertionError("Concessão de runtime inesperada.");
                    }
                    privilegios.add(linha.substring(0, fim));
                }
            }
            assertThat(privilegios.size() == 2
                    && privilegios.contains("GRANT USAGE ON *.*")
                    && privilegios.contains("GRANT SELECT ON `" + fixture.banco() + "`.*"))
                    .as("A conta deve ter somente SELECT no próprio schema, inclusive no histórico")
                    .isTrue();
        }
    }

    private static void verificarAcessoCruzadoNegado(Connection conexao, Fixture outro) {
        SQLException rejeicao = assertThrows(SQLException.class, () -> {
            try (var comando = conexao.createStatement();
                    var resultado = comando.executeQuery(
                            "SELECT nome FROM `" + outro.banco() + "`.organizacao"
                                    + " WHERE id = " + MARCADOR_ID
                    )) {
                throw new AssertionError("Foi possível consultar o schema de outro tenant.");
            }
        });
        assertThat("42000".equals(rejeicao.getSQLState())
                && (rejeicao.getErrorCode() == 1142 || rejeicao.getErrorCode() == 1044))
                .as("O MySQL deve negar a consulta por privilégio")
                .isTrue();
    }

    private static void verificarResolucaoLocal() throws IOException {
        String propriedade = "jdk.net.hosts.file";
        String arquivo = System.getProperty(propriedade);
        List<String> argumentos = ManagementFactory.getRuntimeMXBean().getInputArguments()
                .stream().filter(arg -> arg.startsWith("-D" + propriedade + "=")).toList();
        if (arquivo == null || argumentos.size() != 1
                || !argumentos.get(0).equals("-D" + propriedade + "=" + arquivo)
                || !Path.of(arquivo).isAbsolute() || !Files.isRegularFile(Path.of(arquivo))) {
            throw new IllegalStateException("Resolução local obrigatória na JVM de teste.");
        }
        assertThat(Arrays.stream(InetAddress.getAllByName(HOST))
                .map(InetAddress::getHostAddress).distinct().toList()).containsExactly(IP);
    }

    private static String ambienteObrigatorio(String nome) {
        String valor = System.getenv(nome);
        if (valor == null || valor.isBlank()) {
            throw new IllegalStateException("Parâmetro de integração ausente: " + nome);
        }
        return valor;
    }

    private static String lerValor(Connection conexao, String sql) throws SQLException {
        return lerColuna(conexao, sql, 1);
    }

    private static String lerColuna(Connection conexao, String sql, int coluna)
            throws SQLException {
        try (var comando = conexao.createStatement();
                var resultado = comando.executeQuery(sql)) {
            assertThat(resultado.next()).isTrue();
            String valor = resultado.getString(coluna);
            assertThat(resultado.next()).isFalse();
            return valor;
        }
    }

    private static void fecharTransportes(RecursosFisicosPool recursos) {
        recursos.selarAdmissao();
        try {
            recursos.tentarFecharTransportesRemanescentes();
        } catch (IOException | RuntimeException falha) {
            throw new AssertionError("Fechamento dos transportes inconclusivo.");
        }
    }

    private record Fixture(
            long tenantId, String banco, String usuario, String variavelSenha, String marcador
    ) {
    }

    private record PoolFixture(HikariDataSource dataSource, RecursosFisicosPool recursos)
            implements AutoCloseable {

        @Override
        public void close() {
            recursos.selarAdmissao();
            try {
                dataSource.close();
            } finally {
                fecharTransportes(recursos);
            }
            assertThat(recursos.encerramentoConfirmado()).isTrue();
        }
    }
}
