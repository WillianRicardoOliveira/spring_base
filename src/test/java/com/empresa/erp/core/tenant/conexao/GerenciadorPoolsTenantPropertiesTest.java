package com.empresa.erp.core.tenant.conexao;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Arrays;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.assertj.AssertableApplicationContext;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.validation.autoconfigure.ValidationAutoConfiguration;
import org.springframework.context.annotation.Configuration;

/**
 * Valida o binding e as regras das propriedades do gerenciamento dos pools
 * empresariais, sem inicializar pools ou conectar a bancos de dados.
 */
@ExtendWith(OutputCaptureExtension.class)
@org.junit.jupiter.api.Tag("integracao-interna")
class GerenciadorPoolsTenantPropertiesTest {

    private static final String SENHA_TRUSTSTORE_TESTE =
            "segredo-sintetico-nao-expor";

    private static final String PREFIXO_PARAMETROS_POOL =
            "app.tenant.pools.parametros-pool.";

    private final ApplicationContextRunner contextRunner =
            new ApplicationContextRunner()
                    .withConfiguration(
                            AutoConfigurations.of(
                                    ValidationAutoConfiguration.class
                            )
                    )
                    .withUserConfiguration(ConfiguracaoTeste.class);

    @TempDir
    Path diretorioTemporario;

    /**
     * Verifica o binding das propriedades e do record aninhado, incluindo
     * durações em formatos distintos e os zeros explicitamente permitidos.
     *
     * @throws IOException Se a criação do truststore sintético falhar.
     */
    @Test
    @DisplayName("Vincula propriedades, durações e zeros explícitos")
    void vinculaPropriedadesDuracoesEZerosExplicitos() throws IOException {
        String uriTruststore = criarUriTruststore();

        contextRunner
                .withPropertyValues(propriedadesValidas(uriTruststore))
                .run(contexto -> {
                    assertThat(contexto)
                            .hasNotFailed()
                            .hasSingleBean(
                                    GerenciadorPoolsTenantProperties.class
                            );

                    GerenciadorPoolsTenantProperties properties =
                            contexto.getBean(
                                    GerenciadorPoolsTenantProperties.class
                            );

                    assertThat(properties.limiteConexoesInstancia())
                            .isEqualTo(100L);
                    assertThat(properties.limiteConexoesServidor())
                            .isEqualTo(80L);
                    assertThat(properties.limiteConexoesPorTenant())
                            .isEqualTo(16L);
                    assertThat(properties.limiteQuantidadePools())
                            .isEqualTo(4);
                    assertThat(properties.limiteCriacoesSimultaneas())
                            .isEqualTo(2);
                    assertThat(properties.limiteEncerramentosSimultaneos())
                            .isEqualTo(1);
                    assertThat(properties.intervaloVerificacaoPoolsOciosos())
                            .isEqualTo(Duration.ofMillis(5_000));
                    assertThat(properties.retencaoPoolOcioso())
                            .isZero();
                    assertThat(properties.prazoDrenagem())
                            .isEqualTo(Duration.ofSeconds(30));
                    assertThat(properties.prazoEncerramento())
                            .isEqualTo(Duration.ofSeconds(40));

                    ConfiguradorPoolTenant.Parametros parametros =
                            properties.parametrosPool();

                    assertThat(parametros.tamanhoMaximoPool())
                            .isEqualTo(8);
                    assertThat(parametros.minimumIdle())
                            .isZero();
                    assertThat(parametros.connectionTimeoutMs())
                            .isEqualTo(30_000L);
                    assertThat(parametros.validationTimeoutMs())
                            .isEqualTo(5_000L);
                    assertThat(parametros.idleTimeoutMs())
                            .isZero();
                    assertThat(parametros.maxLifetimeMs())
                            .isEqualTo(600_000L);
                    assertThat(parametros.keepaliveTimeMs())
                            .isZero();
                    assertThat(parametros.initializationFailTimeoutMs())
                            .isEqualTo(1L);
                    assertThat(parametros.timeoutConexaoJdbcMs())
                            .isEqualTo(3_000);
                    assertThat(parametros.timeoutSocketJdbcMs())
                            .isEqualTo(5_000);
                    assertThat(parametros.versoesTls())
                            .containsExactly("TLSv1.2", "TLSv1.3");
                    assertThat(parametros.truststoreUri())
                            .isEqualTo(uriTruststore);
                    assertThat(parametros.truststoreTipo())
                            .isEqualTo("PKCS12");

                    assertThat(properties.toString())
                            .doesNotContain(
                                    SENHA_TRUSTSTORE_TESTE,
                                    uriTruststore
                            );
                    assertThat(parametros.toString())
                            .doesNotContain(
                                    SENHA_TRUSTSTORE_TESTE,
                                    uriTruststore
                            );
                });
    }

    /**
     * Confirma que a ausência de configurações não produz valores
     * operacionais implícitos.
     */
    @Test
    @DisplayName("Rejeita a configuração inteiramente ausente")
    void rejeitaConfiguracaoInteiramenteAusente() {
        contextRunner.run(contexto ->
                assertThat(contexto).hasFailed()
        );
    }

    /**
     * Verifica individualmente a obrigatoriedade de cada propriedade externa
     * pelo binding e pela validação do Spring Boot.
     *
     * @param propriedade Propriedade omitida no cenário.
     * @param grupo Indica que a propriedade representa o record aninhado.
     * @param output Saída produzida durante o binding.
     * @throws IOException Se a criação do truststore sintético falhar.
     */
    @ParameterizedTest(name = "Rejeita a ausência de {0}")
    @MethodSource("propriedadesExternasObrigatorias")
    void rejeitaAusenciaIndividualDePropriedadeExterna(
            String propriedade,
            boolean grupo,
            CapturedOutput output
    ) throws IOException {
        String uriTruststore = criarUriTruststore();
        String[] incompletos = removerPropriedade(
                propriedadesValidas(uriTruststore),
                propriedade,
                grupo
        );

        contextRunner
                .withPropertyValues(incompletos)
                .run(contexto -> afirmarFalhaSemDadosSensiveis(
                        contexto,
                        output,
                        uriTruststore
                ));
    }

    /**
     * Verifica individualmente a ausência dos componentes obrigatórios do
     * record de parâmetros, incluindo os três campos wrapper.
     *
     * @param propriedade Componente do record omitido no cenário.
     * @param output Saída produzida durante o binding.
     * @throws IOException Se a criação do truststore sintético falhar.
     */
    @ParameterizedTest(name = "Rejeita a ausência de parametros-pool.{0}")
    @MethodSource("componentesParametrosPoolObrigatorios")
    void rejeitaAusenciaIndividualDeComponenteDoPool(
            String propriedade,
            CapturedOutput output
    ) throws IOException {
        String uriTruststore = criarUriTruststore();
        String[] incompletos = removerPropriedade(
                propriedadesValidas(uriTruststore),
                PREFIXO_PARAMETROS_POOL + propriedade,
                false
        );

        contextRunner
                .withPropertyValues(incompletos)
                .run(contexto -> afirmarFalhaSemDadosSensiveis(
                        contexto,
                        output,
                        uriTruststore
                ));
    }

    /**
     * Verifica as restrições positivas dos limites por meio do binding do
     * Spring Boot.
     *
     * @param propriedade Limite que receberá o valor inválido.
     * @param valor Valor não positivo utilizado no cenário.
     * @param output Saída produzida durante o binding.
     * @throws IOException Se a criação do truststore sintético falhar.
     */
    @ParameterizedTest(name = "Rejeita limite não positivo {0}={1}")
    @MethodSource("limitesPositivosObrigatorios")
    void rejeitaLimiteNaoPositivo(
            String propriedade,
            String valor,
            CapturedOutput output
    ) throws IOException {
        String uriTruststore = criarUriTruststore();
        String[] valores = substituirPropriedade(
                propriedadesValidas(uriTruststore),
                propriedade,
                valor
        );

        contextRunner
                .withPropertyValues(valores)
                .run(contexto -> afirmarFalhaSemDadosSensiveis(
                        contexto,
                        output,
                        uriTruststore
                ));
    }

    /**
     * Verifica limites agregados, capacidade para rotação, concorrência e a
     * relação entre os prazos de drenagem e encerramento.
     *
     * @param propriedade Propriedade modificada no cenário.
     * @param valor Valor incompatível com os demais limites.
     * @param output Saída produzida durante o binding.
     * @throws IOException Se a criação do truststore sintético falhar.
     */
    @ParameterizedTest(name = "Rejeita relação incompatível: {0}")
    @MethodSource("relacoesDeLimitesInvalidas")
    void rejeitaRelacoesDeLimitesInvalidas(
            String propriedade,
            String valor,
            CapturedOutput output
    ) throws IOException {
        String uriTruststore = criarUriTruststore();
        String[] valores = substituirPropriedade(
                propriedadesValidas(uriTruststore),
                propriedade,
                valor
        );

        contextRunner
                .withPropertyValues(valores)
                .run(contexto -> afirmarFalhaSemDadosSensiveis(
                        contexto,
                        output,
                        uriTruststore
                ));
    }

    /**
     * Verifica durações inválidas e valores que excedem a precisão suportada.
     *
     * @param propriedade Propriedade de duração alterada.
     * @param valor Valor inválido para a duração.
     * @param output Saída produzida durante o binding.
     * @throws IOException Se a criação do truststore sintético falhar.
     */
    @ParameterizedTest(name = "Rejeita duração inválida: {0}")
    @MethodSource("duracoesInvalidas")
    void rejeitaDuracoesInvalidas(
            String propriedade,
            String valor,
            CapturedOutput output
    ) throws IOException {
        String uriTruststore = criarUriTruststore();
        String[] valores = substituirPropriedade(
                propriedadesValidas(uriTruststore),
                propriedade,
                valor
        );

        contextRunner
                .withPropertyValues(valores)
                .run(contexto -> afirmarFalhaSemDadosSensiveis(
                        contexto,
                        output,
                        uriTruststore
                ));
    }

    /**
     * Verifica que o máximo de pools é aceito como limite de encerramento,
     * independentemente do limite de criação simultânea.
     *
     * @throws IOException Se a criação do truststore sintético falhar.
     */
    @Test
    @DisplayName("Aceita limite de encerramento igual ao máximo de pools")
    void aceitaLimiteDeEncerramentoIgualAoMaximoDePools() throws IOException {
        String uriTruststore = criarUriTruststore();
        String[] valores = substituirPropriedade(
                propriedadesValidas(uriTruststore),
                "app.tenant.pools.limite-encerramentos-simultaneos",
                "4"
        );

        contextRunner.withPropertyValues(valores).run(contexto -> {
            assertThat(contexto).hasNotFailed()
                    .hasSingleBean(GerenciadorPoolsTenantProperties.class);
            GerenciadorPoolsTenantProperties properties =
                    contexto.getBean(GerenciadorPoolsTenantProperties.class);
            assertThat(properties.limiteEncerramentosSimultaneos()).isEqualTo(4);
            assertThat(properties.limiteEncerramentosSimultaneos())
                    .isEqualTo(properties.limiteQuantidadePools());
            assertThat(properties.limiteCriacoesSimultaneas()).isEqualTo(2);
        });
    }

    private static Stream<Arguments> propriedadesExternasObrigatorias() {
        return Stream.of(
                Arguments.of(
                        "app.tenant.pools.limite-conexoes-instancia",
                        false
                ),
                Arguments.of(
                        "app.tenant.pools.limite-conexoes-servidor",
                        false
                ),
                Arguments.of(
                        "app.tenant.pools.limite-conexoes-por-tenant",
                        false
                ),
                Arguments.of(
                        "app.tenant.pools.limite-quantidade-pools",
                        false
                ),
                Arguments.of(
                        "app.tenant.pools.limite-criacoes-simultaneas",
                        false
                ),
                Arguments.of(
                        "app.tenant.pools.limite-encerramentos-simultaneos",
                        false
                ),
                Arguments.of(
                        "app.tenant.pools.intervalo-verificacao-pools-ociosos",
                        false
                ),
                Arguments.of(
                        "app.tenant.pools.retencao-pool-ocioso",
                        false
                ),
                Arguments.of(
                        "app.tenant.pools.prazo-drenagem",
                        false
                ),
                Arguments.of(
                        "app.tenant.pools.prazo-encerramento",
                        false
                ),
                Arguments.of(
                        "app.tenant.pools.parametros-pool",
                        true
                )
        );
    }

    private static Stream<Arguments> componentesParametrosPoolObrigatorios() {
        return Stream.of(
                "tamanho-maximo-pool",
                "minimum-idle",
                "connection-timeout-ms",
                "validation-timeout-ms",
                "idle-timeout-ms",
                "max-lifetime-ms",
                "keepalive-time-ms",
                "initialization-fail-timeout-ms",
                "timeout-conexao-jdbc-ms",
                "timeout-socket-jdbc-ms",
                "versoes-tls",
                "truststore-uri",
                "truststore-tipo",
                "truststore-senha"
        ).map(Arguments::of);
    }

    private static Stream<Arguments> limitesPositivosObrigatorios() {
        return Stream.of(
                Arguments.of("app.tenant.pools.limite-conexoes-instancia", "0"),
                Arguments.of("app.tenant.pools.limite-conexoes-servidor", "0"),
                Arguments.of("app.tenant.pools.limite-conexoes-por-tenant", "0"),
                Arguments.of("app.tenant.pools.limite-quantidade-pools", "0"),
                Arguments.of("app.tenant.pools.limite-criacoes-simultaneas", "0"),
                Arguments.of("app.tenant.pools.limite-encerramentos-simultaneos", "0"),
                Arguments.of("app.tenant.pools.limite-encerramentos-simultaneos", "-1")
        );
    }

    private static Stream<Arguments> relacoesDeLimitesInvalidas() {
        return Stream.of(
                Arguments.of(
                        "app.tenant.pools.limite-conexoes-instancia",
                        "79"
                ),
                Arguments.of(
                        "app.tenant.pools.limite-conexoes-por-tenant",
                        "81"
                ),
                Arguments.of(
                        "app.tenant.pools.limite-quantidade-pools",
                        "1"
                ),
                Arguments.of(
                        "app.tenant.pools.limite-criacoes-simultaneas",
                        "5"
                ),
                Arguments.of(
                        "app.tenant.pools.limite-encerramentos-simultaneos",
                        "5"
                ),
                Arguments.of(
                        "app.tenant.pools.limite-conexoes-por-tenant",
                        "15"
                ),
                Arguments.of(
                        "app.tenant.pools.prazo-encerramento",
                        "PT29S"
                )
        );
    }

    private static Stream<Arguments> duracoesInvalidas() {
        return Stream.of(
                Arguments.of(
                        "app.tenant.pools.intervalo-verificacao-pools-ociosos",
                        "0"
                ),
                Arguments.of(
                        "app.tenant.pools.retencao-pool-ocioso",
                        "-1"
                ),
                Arguments.of(
                        "app.tenant.pools.prazo-drenagem",
                        "PT0S"
                ),
                Arguments.of(
                        "app.tenant.pools.prazo-encerramento",
                        "PT0S"
                ),
                Arguments.of(
                        "app.tenant.pools.intervalo-verificacao-pools-ociosos",
                        "9223372036854775807s"
                )
        );
    }

    private String criarUriTruststore() throws IOException {
        Path truststore = Files.createFile(
                diretorioTemporario.resolve("truststore.p12")
        );
        return truststore.toUri().toASCIIString();
    }

    private static String[] propriedadesValidas(String uriTruststore) {
        return new String[] {
                "app.tenant.pools.limite-conexoes-instancia=100",
                "app.tenant.pools.limite-conexoes-servidor=80",
                "app.tenant.pools.limite-conexoes-por-tenant=16",
                "app.tenant.pools.limite-quantidade-pools=4",
                "app.tenant.pools.limite-criacoes-simultaneas=2",
                "app.tenant.pools.limite-encerramentos-simultaneos=1",
                "app.tenant.pools.intervalo-verificacao-pools-ociosos=5000",
                "app.tenant.pools.retencao-pool-ocioso=0",
                "app.tenant.pools.prazo-drenagem=30s",
                "app.tenant.pools.prazo-encerramento=PT40S",
                PREFIXO_PARAMETROS_POOL + "tamanho-maximo-pool=8",
                PREFIXO_PARAMETROS_POOL + "minimum-idle=0",
                PREFIXO_PARAMETROS_POOL + "connection-timeout-ms=30000",
                PREFIXO_PARAMETROS_POOL + "validation-timeout-ms=5000",
                PREFIXO_PARAMETROS_POOL + "idle-timeout-ms=0",
                PREFIXO_PARAMETROS_POOL + "max-lifetime-ms=600000",
                PREFIXO_PARAMETROS_POOL + "keepalive-time-ms=0",
                PREFIXO_PARAMETROS_POOL
                        + "initialization-fail-timeout-ms=1",
                PREFIXO_PARAMETROS_POOL + "timeout-conexao-jdbc-ms=3000",
                PREFIXO_PARAMETROS_POOL + "timeout-socket-jdbc-ms=5000",
                PREFIXO_PARAMETROS_POOL + "versoes-tls=TLSv1.2,TLSv1.3",
                PREFIXO_PARAMETROS_POOL + "truststore-uri=" + uriTruststore,
                PREFIXO_PARAMETROS_POOL + "truststore-tipo=PKCS12",
                PREFIXO_PARAMETROS_POOL
                        + "truststore-senha=" + SENHA_TRUSTSTORE_TESTE
        };
    }

    private static String[] removerPropriedade(
            String[] propriedades,
            String nome,
            boolean grupo
    ) {
        String prefixo = grupo ? nome + "." : nome + "=";
        return Arrays.stream(propriedades)
                .filter(propriedade -> !propriedade.startsWith(prefixo))
                .toArray(String[]::new);
    }

    private static String[] substituirPropriedade(
            String[] propriedades,
            String nome,
            String valor
    ) {
        String prefixo = nome + "=";
        return Arrays.stream(propriedades)
                .map(propriedade -> propriedade.startsWith(prefixo)
                        ? prefixo + valor
                        : propriedade)
                .toArray(String[]::new);
    }

    private static void afirmarFalhaSemDadosSensiveis(
            AssertableApplicationContext contexto,
            CapturedOutput output,
            String uriTruststore
    ) {
        assertThat(contexto).hasFailed();

        String mensagens = mensagensDaFalha(contexto.getStartupFailure());
        assertThat(mensagens)
                .doesNotContain(SENHA_TRUSTSTORE_TESTE, uriTruststore);
        assertThat(output.getAll())
                .doesNotContain(SENHA_TRUSTSTORE_TESTE, uriTruststore);
    }

    private static String mensagensDaFalha(Throwable falha) {
        StringBuilder mensagens = new StringBuilder();

        for (Throwable atual = falha;
                atual != null;
                atual = atual.getCause()) {
            if (atual.getMessage() != null) {
                mensagens.append(atual.getMessage()).append('\n');
            }
        }

        return mensagens.toString();
    }

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(
            GerenciadorPoolsTenantProperties.class
    )
    static class ConfiguracaoTeste {
    }
}
