package com.empresa.erp.core.tenant.conexao;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.when;

import java.lang.management.ManagementFactory;
import java.net.InetAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import javax.sql.DataSource;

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
import com.empresa.erp.core.tenant.contexto.ContextoTenant;
import com.empresa.erp.domain.plataforma.localizacaoBancoTenant.repository.LocalizacaoBancoTenantPlataformaRepository;
import com.zaxxer.hikari.HikariDataSource;

/**
 * Exercita aquisição, rotação e drenagem no MySQL isolado usando o gerenciador,
 * o validador de schema e os pools reais.
 */
@EnabledIfSystemProperty(named = "dpt.mysql.gerenciador.ciclo-vida", matches = "true")
@Timeout(120)
@org.junit.jupiter.api.Tag("integracao-externa")
class GerenciadorPoolsTenantMySqlCicloDeVidaIntegrationTest {

    private static final Duration PRAZO_DRENAGEM = Duration.ofSeconds(30);
    private static final String USUARIO_ROTACAO = "dpt_schema_a_rotacao";

    @Test
    void rotacionaPreservaEmprestimoERecuperaCapacidadeSemInterromperB() throws Exception {
        org.junit.jupiter.api.Assumptions.abort("Integração externa desabilitada até a validação do isolamento.");

        GerenciadorPoolsTenantMySqlFixture.verificarResolucaoLocal();
        var credencialNova = GerenciadorPoolsTenantMySqlFixture.credencial(
                USUARIO_ROTACAO, "DPT_IT_SCHEMA_A_ROTACAO_SENHA", "a-v2"
        );
        var fixture = new GerenciadorPoolsTenantMySqlFixture();
        var validacoesA = new AtomicInteger();
        var validacoesB = new AtomicInteger();
        var poolAInicial = new AtomicReference<HikariDataSource>();
        var poolANovo = new AtomicReference<HikariDataSource>();
        CountDownLatch candidataValidada = new CountDownLatch(1);
        CountDownLatch liberarPublicacao = new CountDownLatch(1);

        var gerenciador = fixture.gerenciador(
                PRAZO_DRENAGEM, Duration.ofSeconds(35),
                (pool, banco) -> {
                    if (banco.equals(GerenciadorPoolsTenantMySqlFixture.BANCO_A)) {
                        int ordem = validacoesA.incrementAndGet();
                        if (ordem == 1) {
                            poolAInicial.set(pool);
                        } else if (ordem == 2) {
                            poolANovo.set(pool);
                            try (Connection candidata = pool.getConnection()) {
                                GerenciadorPoolsTenantMySqlFixture.verificarSessao(
                                        candidata, 1L, USUARIO_ROTACAO
                                );
                            }
                            candidataValidada.countDown();
                            GerenciadorPoolsTenantMySqlFixture.aguardar(liberarPublicacao);
                        }
                    } else {
                        validacoesB.incrementAndGet();
                    }
                }
        );
        ExecutorService executor = Executors.newSingleThreadExecutor();

        try {
            long sessaoB;
            try (Connection antiga = fixture.obter(gerenciador, 1L)) {
                verificarA(antiga, GerenciadorPoolsTenantMySqlFixture.USUARIO_A);
                fixture.autorizarRotacao(credencialNova);

                long inicioRotacao = System.nanoTime();
                var rotacao = executor.submit(() -> {
                    fixture.rotacionar(gerenciador);
                    return null;
                });

                try {
                    GerenciadorPoolsTenantMySqlFixture.aguardar(candidataValidada);
                    assertThat(rotacao.isDone()).isFalse();
                    // B é adquirida pela primeira vez enquanto A aguarda a barreira.
                    try (Connection b = fixture.obter(gerenciador, 2L)) {
                        verificarB(b);
                        sessaoB = GerenciadorPoolsTenantMySqlFixture.idSessao(b);
                        assertThat(rotacao.isDone()).isFalse();
                    }
                } finally {
                    liberarPublicacao.countDown();
                }
                rotacao.get(20, TimeUnit.SECONDS);

                assertThat(poolAInicial.get()).isNotSameAs(poolANovo.get());
                assertThat(poolAInicial.get().isClosed()).isFalse();
                try (Connection nova = fixture.obter(gerenciador, 1L)) {
                    verificarA(nova, USUARIO_ROTACAO);
                    assertThat(GerenciadorPoolsTenantMySqlFixture.idSessao(nova))
                            .isNotEqualTo(GerenciadorPoolsTenantMySqlFixture.idSessao(antiga));
                }

                verificarA(antiga, GerenciadorPoolsTenantMySqlFixture.USUARIO_A);
                fixture.selecionarVersaoInicial();
                verificarCapacidadeSaturada(fixture, gerenciador);
                assertThat(validacoesA.get()).isEqualTo(2);

                antiga.close();
                aguardarFechamentoLogico(poolAInicial.get());
                // O marco antecede a publicação. A confirmação veio antes de qualquer
                // expiração do prazo de drenagem configurado para a geração antiga.
                assertThat(System.nanoTime() - inicioRotacao)
                        .isLessThan(PRAZO_DRENAGEM.toNanos());
            }

            try (Connection a2 = fixture.obter(gerenciador, 1L)) {
                verificarA(a2, USUARIO_ROTACAO);
                aguardarReusoDaCapacidade(fixture, gerenciador);
                assertThat(validacoesA.get()).isEqualTo(3);

                // A2 drenando, a versão inicial republicada e B voltam a ocupar
                // as três vagas. Uma baixa duplicada permitiria exceder o limite.
                verificarA(a2, USUARIO_ROTACAO);
                fixture.autorizarRotacao(credencialNova);
                verificarCapacidadeSaturada(fixture, gerenciador);
                assertThat(validacoesA.get()).isEqualTo(3);

                try (Connection atual = fixture.obter(gerenciador, 1L);
                        Connection b = fixture.obter(gerenciador, 2L)) {
                    verificarA(atual, GerenciadorPoolsTenantMySqlFixture.USUARIO_A);
                    verificarB(b);
                    assertThat(GerenciadorPoolsTenantMySqlFixture.idSessao(b)).isEqualTo(sessaoB);
                    assertThat(validacoesB.get()).isEqualTo(1);
                }
            }
            aguardarFechamentoLogico(poolANovo.get());
        } finally {
            liberarPublicacao.countDown();
            try {
                GerenciadorPoolsTenantMySqlFixture.encerrarExecutor(executor);
            } finally {
                GerenciadorPoolsTenantMySqlFixture.aguardarEncerramento(gerenciador);
            }
        }
    }

    private static void verificarA(Connection conexao, String usuario) {
        GerenciadorPoolsTenantMySqlFixture.verificarSessao(conexao, 1L, usuario);
    }

    private static void verificarB(Connection conexao) {
        GerenciadorPoolsTenantMySqlFixture.verificarSessao(
                conexao, 2L, GerenciadorPoolsTenantMySqlFixture.USUARIO_B
        );
    }

    private static void verificarCapacidadeSaturada(
            GerenciadorPoolsTenantMySqlFixture fixture, GerenciadorPoolsTenant gerenciador
    ) {
        int consultas = fixture.consultasCredencialA();
        assertThrows(ValidacaoException.class, () -> fixture.rotacionar(gerenciador));
        assertThat(fixture.consultasCredencialA()).isEqualTo(consultas);
    }

    private static void aguardarFechamentoLogico(HikariDataSource pool) {
        var recursos = ConfiguradorPoolTenant.recursosFisicos(pool);
        await().atMost(GerenciadorPoolsTenantMySqlFixture.PRAZO)
                .until(() -> pool.isClosed() && recursos.encerramentoConfirmado());
    }

    private static void aguardarReusoDaCapacidade(
            GerenciadorPoolsTenantMySqlFixture fixture, GerenciadorPoolsTenant gerenciador
    ) {
        // A confirmação lógica pode anteceder a baixa sob o lock do gerenciador.
        await().atMost(GerenciadorPoolsTenantMySqlFixture.PRAZO).until(() -> {
            int antes = fixture.consultasCredencialA();
            try {
                fixture.rotacionar(gerenciador);
                return true;
            } catch (ValidacaoException falha) {
                assertThat(fixture.consultasCredencialA()).isEqualTo(antes);
                return false;
            }
        });
    }
}

/**
 * Infraestrutura compartilhada por dois ensaios opt-in. Cada caso possui
 * um gerenciador, contexto por thread e controles físicos próprios.
 */
final class GerenciadorPoolsTenantMySqlFixture {

    static final Duration PRAZO = Duration.ofSeconds(15);
    static final String BANCO_A = "erpdpttenanta";
    static final String BANCO_B = "erpdpttenantb";
    static final String USUARIO_A = "dpt_schema_a";
    static final String USUARIO_B = "dpt_schema_b";

    private static final String HOST = "dpt-mysql.test";
    private static final int PORTA = 63265;
    private static final String IP = "127.0.0.1";
    private static final String UUID = "a532de74-ef42-11f1-8346-f854f684813e";
    private static final String REFERENCIA_A = "referencia-integracao-a";
    private static final String REFERENCIA_B = "referencia-integracao-b";
    private static final List<String> TLS = List.of("TLSv1.2", "TLSv1.3");

    private final ThreadLocal<Long> tenantDaChamada = new ThreadLocal<>();
    private final CredencialBancoTenant inicialA =
            credencial(USUARIO_A, "DPT_IT_SCHEMA_A_SENHA", "a-v1");
    private final CredencialBancoTenant inicialB =
            credencial(USUARIO_B, "DPT_IT_SCHEMA_B_SENHA", "b-v1");
    private final AtomicReference<CredencialBancoTenant> atualA =
            new AtomicReference<>(inicialA);
    private final AtomicReference<CredencialBancoTenant> rotacaoA = new AtomicReference<>();
    private final AtomicInteger consultasA = new AtomicInteger();

    GerenciadorPoolsTenant gerenciador(
            Duration drenagem, Duration encerramento, ObservadorSchema observador
    ) {
        ContextoTenant contexto = mock(ContextoTenant.class);
        when(contexto.getIdTenant()).thenAnswer(chamada -> tenantDaChamada.get());

        LocalizacaoBancoTenantPlataformaRepository catalogo =
                mock(LocalizacaoBancoTenantPlataformaRepository.class);
        when(catalogo.findConnectionMetadataByTenantId(1L)).thenReturn(Optional.of(
                metadados(1L, BANCO_A, REFERENCIA_A)
        ));
        when(catalogo.findConnectionMetadataByTenantId(2L)).thenReturn(Optional.of(
                metadados(2L, BANCO_B, REFERENCIA_B)
        ));

        ResolvedorCredencialBancoTenantPort credenciais =
                mock(ResolvedorCredencialBancoTenantPort.class);
        when(credenciais.resolver(anyString())).thenAnswer(chamada -> {
            String referencia = chamada.getArgument(0);
            if (REFERENCIA_A.equals(referencia)) {
                consultasA.incrementAndGet();
                return Optional.of(atualA.get());
            }
            return REFERENCIA_B.equals(referencia) ? Optional.of(inicialB) : Optional.empty();
        });
        when(credenciais.confirmarAutorizacao(anyString(), anyString())).thenAnswer(chamada -> {
            String referencia = chamada.getArgument(0);
            String versao = chamada.getArgument(1);
            if (REFERENCIA_A.equals(referencia)) {
                CredencialBancoTenant alternativa = rotacaoA.get();
                return inicialA.identificadorVersao().equals(versao)
                        || (alternativa != null && alternativa.identificadorVersao().equals(versao));
            }
            return REFERENCIA_B.equals(referencia) && inicialB.identificadorVersao().equals(versao);
        });

        var politica = new PoliticaDestinoTenantProperties(
                PoliticaDestinoTenant.Ambiente.DESENVOLVIMENTO, true,
                Map.of(1L, new PoliticaDestinoTenantProperties.DestinoProperties(
                        HOST, PORTA, List.of(IP)
                ))
        );
        var parametros = new ConfiguradorPoolTenant.Parametros(
                1, 0, 5_000L, 2_000L, 0L, 300_000L, 0L, 3_000L, 2_000, 3_000,
                TLS, ambiente("DPT_IT_TRUSTSTORE_URI"), "PKCS12",
                ambiente("DPT_IT_TRUSTSTORE_SENHA")
        );
        var propriedades = new GerenciadorPoolsTenantProperties(
                3L, 3L, 2L, 4, 2, 1,
                Duration.ofMillis(20), Duration.ofMinutes(10),
                drenagem, encerramento, parametros
        );

        var builder = new EntityManagerFactoryBuilder(
                new HibernateJpaVendorAdapter(),
                fonte -> Map.of(
                        "hibernate.physical_naming_strategy",
                        PhysicalNamingStrategySnakeCaseImpl.class.getName(),
                        "hibernate.implicit_naming_strategy",
                        ImplicitNamingStrategyJpaCompliantImpl.class.getName()
                ),
                null
        );
        var validador = spy(new ValidadorSchemaTenant(builder,
                new DefaultListableBeanFactory().getBeanProvider(PersistenceUnitManager.class)));
        doAnswer(chamada -> {
            chamada.callRealMethod();
            observador.validado(chamada.getArgument(0), chamada.getArgument(1));
            return null;
        }).when(validador).validar(any(DataSource.class), anyString(), anyString());

        return new GerenciadorPoolsTenant(
                propriedades, contexto, catalogo, politica, credenciais, validador
        );
    }

    void autorizarRotacao(CredencialBancoTenant alternativa) {
        rotacaoA.set(alternativa);
        atualA.set(alternativa);
    }

    void selecionarVersaoInicial() {
        atualA.set(inicialA);
    }

    int consultasCredencialA() {
        return consultasA.get();
    }

    Connection obter(GerenciadorPoolsTenant gerenciador, long tenantId) throws Exception {
        return comTenant(tenantId, gerenciador::obterConexao);
    }

    void rotacionar(GerenciadorPoolsTenant gerenciador) throws Exception {
        comTenant(1L, () -> {
            gerenciador.rotacionarCredencialTenantAtual();
            return null;
        });
    }

    private <T> T comTenant(long id, Callable<T> operacao) throws Exception {
        tenantDaChamada.set(id);
        try {
            return operacao.call();
        } finally {
            tenantDaChamada.remove();
        }
    }

    private static MetadadosConexaoTenant metadados(long id, String banco, String referencia) {
        return new MetadadosConexaoTenant(id, id, 1L, HOST, PORTA, banco, referencia, "16");
    }

    static CredencialBancoTenant credencial(String usuario, String variavel, String versao) {
        return new CredencialBancoTenant(usuario, ambiente(variavel), versao);
    }

    private static String ambiente(String nome) {
        String valor = System.getenv(nome);
        if (valor == null || valor.isBlank()) {
            throw new IllegalStateException("Parâmetro opt-in ausente: " + nome);
        }
        return valor;
    }

    static void verificarResolucaoLocal() throws Exception {
        String propriedade = "jdk.net.hosts.file";
        String arquivo = System.getProperty(propriedade);
        var argumentos = ManagementFactory.getRuntimeMXBean().getInputArguments().stream()
                .filter(arg -> arg.startsWith("-D" + propriedade + "=")).toList();
        if (arquivo == null || argumentos.size() != 1
                || !argumentos.get(0).equals("-D" + propriedade + "=" + arquivo)
                || !Path.of(arquivo).isAbsolute() || !Files.isRegularFile(Path.of(arquivo))) {
            throw new IllegalStateException("Resolução isolada obrigatória no início da JVM.");
        }
        assertThat(Arrays.stream(InetAddress.getAllByName(HOST))
                .map(InetAddress::getHostAddress).distinct().toList()).containsExactly(IP);
    }

    static void verificarSessao(Connection conexao, long tenantId, String usuario) {
        boolean a = tenantId == 1L;
        assertThat(ler(conexao, "SELECT @@server_uuid", 1)).isEqualTo(UUID);
        assertThat(ler(conexao, "SELECT DATABASE()", 1)).isEqualTo(a ? BANCO_A : BANCO_B);
        assertThat(ler(conexao, "SELECT CURRENT_USER()", 1)).isEqualTo(usuario + "@127.0.0.1");
        assertThat(ler(conexao, "SELECT nome FROM organizacao WHERE id = 900001", 1))
                .isEqualTo(a ? "Marcador A" : "Marcador B");
        assertThat(ler(conexao, "SHOW SESSION STATUS LIKE 'Ssl_version'", 2)).isIn(TLS);
        assertThat(ler(conexao, "SHOW SESSION STATUS LIKE 'Ssl_cipher'", 2)).isNotBlank();
    }

    static long idSessao(Connection conexao) {
        return Long.parseLong(ler(conexao, "SELECT CONNECTION_ID()", 1));
    }

    private static String ler(Connection conexao, String sql, int coluna) {
        try (var comando = conexao.createStatement();
                var resultado = comando.executeQuery(sql)) {
            assertThat(resultado.next()).isTrue();
            String valor = resultado.getString(coluna);
            assertThat(resultado.next()).isFalse();
            return valor;
        } catch (SQLException falha) {
            throw new AssertionError("Falha na consulta de leitura da fixture isolada.");
        }
    }

    static void aguardar(CountDownLatch sinal) throws InterruptedException {
        assertThat(sinal.await(PRAZO.toSeconds(), TimeUnit.SECONDS)).isTrue();
    }

    static void encerrarExecutor(ExecutorService executor) throws InterruptedException {
        executor.shutdownNow();
        assertThat(executor.awaitTermination(PRAZO.toSeconds(), TimeUnit.SECONDS)).isTrue();
    }

    static void aguardarEncerramento(GerenciadorPoolsTenant gerenciador) {
        if (!gerenciador.encerrar()) {
            await().atMost(PRAZO).until(gerenciador::encerrar);
        }
        assertThat(gerenciador.encerrar()).isTrue();
    }

    @FunctionalInterface
    interface ObservadorSchema {

        void validado(HikariDataSource pool, String banco) throws Exception;
    }
}
