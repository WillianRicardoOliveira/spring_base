package com.empresa.erp.core.tenant.conexao;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.assertj.AssertableApplicationContext;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Configuration;

import com.empresa.erp.core.exception.ValidacaoException;
import com.empresa.erp.core.tenant.conexao.PoliticaDestinoTenant.Ambiente;
import com.empresa.erp.core.tenant.conexao.PoliticaDestinoTenant.DestinoPermitido;
import com.empresa.erp.core.tenant.servidor.HostnameServidorBanco;

/**
 * Valida o binding e a imutabilidade da configuração externa da política de
 * destinos, sem iniciar resolução DNS ou conexões.
 */
@ExtendWith(OutputCaptureExtension.class)
class PoliticaDestinoTenantPropertiesTest {

    private static final String PREFIXO = "app.tenant.destinos.";
    private static final String HOST_INTERNO =
            "banco-interno-sensivel.example";
    private static final String ENDERECO_INTERNO_INVALIDO =
            "endereco-interno-sensivel";

    private final ApplicationContextRunner contextRunner =
            new ApplicationContextRunner()
                    .withUserConfiguration(ConfiguracaoTeste.class);

    /**
     * Verifica o binding do ambiente, da autorização de loopback e dos
     * destinos indexados pelos IDs de servidor.
     */
    @org.junit.jupiter.api.Tag("integracao-interna")
    @Test
    @DisplayName("Vincula o ambiente e os destinos por servidor")
    void vinculaAmbienteEDestinosPorServidor() {
        contextRunner
                .withPropertyValues(entradas(propriedadesValidas()))
                .run(contexto -> {
                    assertThat(contexto)
                            .hasNotFailed()
                            .hasSingleBean(
                                    PoliticaDestinoTenantProperties.class
                            );

                    PoliticaDestinoTenantProperties properties =
                            contexto.getBean(
                                    PoliticaDestinoTenantProperties.class
                            );

                    PoliticaDestinoTenant esperada =
                            new PoliticaDestinoTenant(
                                    Ambiente.PRODUCAO,
                                    false,
                                    Map.of(
                                            11L,
                                            destino(
                                                    "db-a.example",
                                                    3306,
                                                    "10.20.30.40"
                                            ),
                                            22L,
                                            destino(
                                                    "db-b.example",
                                                    3307,
                                                    "10.20.30.41"
                                            )
                                    )
                            );

                    assertThat(properties.politica()).isEqualTo(esperada);
                    assertThat(properties.toString())
                            .doesNotContain(
                                    "db-a.example",
                                    "db-b.example",
                                    "10.20.30.40",
                                    "10.20.30.41"
                            );
                });
    }

    /**
     * Verifica, pelo binder, o endereço IPv6 e o limite superior permitido
     * para a porta.
     */
    @org.junit.jupiter.api.Tag("integracao-interna")
    @Test
    @DisplayName("Vincula IPv6 válido com a porta máxima")
    void vinculaIpv6ValidoComPortaMaxima() {
        Map<String, String> propriedades = propriedadesPara(
                "PRODUCAO",
                "false",
                "33",
                "db-v6.example",
                "65535",
                List.of("fd00::1")
        );

        contextRunner
                .withPropertyValues(entradas(propriedades))
                .run(contexto -> {
                    assertThat(contexto).hasNotFailed();

                    PoliticaDestinoTenantProperties properties =
                            contexto.getBean(
                                    PoliticaDestinoTenantProperties.class
                            );

                    PoliticaDestinoTenant esperada =
                            new PoliticaDestinoTenant(
                                    Ambiente.PRODUCAO,
                                    false,
                                    Map.of(
                                            33L,
                                            destino(
                                                    "db-v6.example",
                                                    65535,
                                                    "fd00::1"
                                            )
                                    )
                            );

                    assertThat(properties.politica()).isEqualTo(esperada);
                });
    }

    /**
     * Confirma que a ausência da configuração não produz valores implícitos.
     */
    @org.junit.jupiter.api.Tag("integracao-interna")
    @Test
    @DisplayName("Rejeita a configuração ausente")
    void rejeitaConfiguracaoAusente() {
        contextRunner.run(contexto ->
                assertThat(contexto).hasFailed()
        );
    }

    /**
     * Verifica individualmente a obrigatoriedade dos parâmetros e campos
     * externos necessários para construir a política.
     *
     * @param propriedade Propriedade ou grupo removido do cenário.
     */
    @org.junit.jupiter.api.Tag("integracao-interna")
    @ParameterizedTest(name = "Rejeita a ausência de {0}")
    @MethodSource("propriedadesObrigatorias")
    void rejeitaAusenciaIndividualDePropriedade(String propriedade) {
        Map<String, String> incompletas =
                removerPropriedade(propriedadesValidas(), propriedade);

        contextRunner
                .withPropertyValues(entradas(incompletas))
                .run(contexto ->
                        assertThat(contexto).hasFailed()
                );
    }

    /**
     * Verifica que IDs, hostnames, portas, endereços e combinações de
     * ambiente inválidos sejam rejeitados pelo binding e pelas validações
     * existentes.
     *
     * @param cenario Descrição do caso inválido.
     * @param propriedades Propriedades externas do cenário.
     */
    @org.junit.jupiter.api.Tag("integracao-interna")
    @ParameterizedTest(name = "Rejeita configuração inválida: {0}")
    @MethodSource("configuracoesInvalidas")
    void rejeitaConfiguracaoInvalida(
            String cenario,
            Map<String, String> propriedades
    ) {
        contextRunner
                .withPropertyValues(entradas(propriedades))
                .run(contexto ->
                        assertThat(contexto)
                                .as(cenario)
                                .hasFailed()
                );
    }

    /**
     * Confirma que loopback pode ser configurado somente quando autorizado
     * explicitamente no ambiente de desenvolvimento.
     */
    @org.junit.jupiter.api.Tag("integracao-interna")
    @Test
    @DisplayName("Aceita loopback em desenvolvimento autorizado")
    void aceitaLoopbackEmDesenvolvimentoAutorizado() {
        Map<String, String> propriedades = propriedadesPara(
                "DESENVOLVIMENTO",
                "true",
                "11",
                "localhost",
                "3306",
                List.of("127.0.0.1")
        );

        contextRunner
                .withPropertyValues(entradas(propriedades))
                .run(contexto ->
                        assertThat(contexto)
                                .hasNotFailed()
                                .hasSingleBean(
                                        PoliticaDestinoTenantProperties.class
                                )
                );
    }

    /**
     * Verifica a cópia defensiva das coleções e a representação redigida dos
     * destinos configurados.
     */
    @Test
    @DisplayName("Mantém cópias defensivas e representações redigidas")
    void mantemCopiasDefensivasERepresentacoesRedigidas() {
        List<String> enderecos = new ArrayList<>(
                List.of("10.20.30.40")
        );

        PoliticaDestinoTenantProperties.DestinoProperties destinoProperties =
                new PoliticaDestinoTenantProperties.DestinoProperties(
                        "db-interno.example",
                        3306,
                        enderecos
                );

        enderecos.add("10.20.30.41");

        assertThat(destinoProperties.enderecosAutorizados())
                .containsExactly("10.20.30.40");

        assertThatThrownBy(() ->
                destinoProperties.enderecosAutorizados()
                        .add("10.20.30.42"))
                .isInstanceOf(UnsupportedOperationException.class);

        assertThat(destinoProperties.toString())
                .doesNotContain(
                        "db-interno.example",
                        "10.20.30.40"
                );

        Map<Long, PoliticaDestinoTenantProperties.DestinoProperties>
                destinos = new HashMap<>();
        destinos.put(11L, destinoProperties);

        PoliticaDestinoTenantProperties properties =
                new PoliticaDestinoTenantProperties(
                        Ambiente.PRODUCAO,
                        false,
                        destinos
                );

        PoliticaDestinoTenant esperada = new PoliticaDestinoTenant(
                Ambiente.PRODUCAO,
                false,
                Map.of(
                        11L,
                        destino(
                                "db-interno.example",
                                3306,
                                "10.20.30.40"
                        )
                )
        );

        destinos.clear();

        assertThat(properties.politica()).isEqualTo(esperada);
        assertThat(properties.toString())
                .doesNotContain(
                        "db-interno.example",
                        "10.20.30.40"
                );
    }

    /**
     * Confirma que hostname e endereço inválido não sejam reproduzidos nas
     * exceções ou nos logs gerados durante o binding.
     *
     * @param output Saída capturada durante a inicialização do contexto.
     */
    @org.junit.jupiter.api.Tag("integracao-interna")
    @Test
    @DisplayName("Não expõe destinos em falhas de binding")
    void naoExpoeDestinosEmFalhasDeBinding(CapturedOutput output) {
        Map<String, String> propriedades = propriedadesPara(
                "PRODUCAO",
                "false",
                "11",
                HOST_INTERNO,
                "3306",
                List.of(ENDERECO_INTERNO_INVALIDO)
        );

        contextRunner
                .withPropertyValues(entradas(propriedades))
                .run(contexto -> {
                    assertThat(contexto).hasFailed();

                    String mensagens =
                            mensagensDaFalha(contexto.getStartupFailure());

                    assertThat(mensagens)
                            .doesNotContain(
                                    HOST_INTERNO,
                                    ENDERECO_INTERNO_INVALIDO
                            );
                    assertThat(output.getAll())
                            .doesNotContain(
                                    HOST_INTERNO,
                                    ENDERECO_INTERNO_INVALIDO
                            );
                });
    }

    /**
     * Verifica que a lista de endereços não aceite elementos nulos.
     */
    @Test
    @DisplayName("Rejeita endereço nulo na configuração do destino")
    void rejeitaEnderecoNulo() {
        assertThatThrownBy(() ->
                new PoliticaDestinoTenantProperties.DestinoProperties(
                        "db.example",
                        3306,
                        Arrays.asList("10.20.30.40", null)
                ))
                .isInstanceOf(ValidacaoException.class)
                .hasMessage("Politica de destino invalida.");
    }

    private static Stream<String> propriedadesObrigatorias() {
        return Stream.of(
                PREFIXO + "ambiente",
                PREFIXO + "loopback-autorizado",
                PREFIXO + "destinos-por-servidor",
                PREFIXO + "destinos-por-servidor.11.hostname",
                PREFIXO + "destinos-por-servidor.11.porta",
                PREFIXO
                        + "destinos-por-servidor.11.enderecos-autorizados[0]"
        );
    }

    private static Stream<Arguments> configuracoesInvalidas() {
        return Stream.of(
                Arguments.of(
                        "ambiente desconhecido",
                        propriedadesPara(
                                "AMBIENTE_INVALIDO",
                                "false",
                                "11",
                                "db-a.example",
                                "3306",
                                List.of("10.20.30.40")
                        )
                ),
                Arguments.of(
                        "booleano inválido",
                        propriedadesPara(
                                "PRODUCAO",
                                "talvez",
                                "11",
                                "db-a.example",
                                "3306",
                                List.of("10.20.30.40")
                        )
                ),
                Arguments.of(
                        "ID não numérico",
                        propriedadesPara(
                                "PRODUCAO",
                                "false",
                                "id-invalido",
                                "db-a.example",
                                "3306",
                                List.of("10.20.30.40")
                        )
                ),
                Arguments.of(
                        "ID zero",
                        propriedadesPara(
                                "PRODUCAO",
                                "false",
                                "0",
                                "db-a.example",
                                "3306",
                                List.of("10.20.30.40")
                        )
                ),
                Arguments.of(
                        "ID negativo",
                        propriedadesPara(
                                "PRODUCAO",
                                "false",
                                "-1",
                                "db-a.example",
                                "3306",
                                List.of("10.20.30.40")
                        )
                ),
                Arguments.of(
                        "hostname inválido",
                        propriedadesPara(
                                "PRODUCAO",
                                "false",
                                "11",
                                "db..example",
                                "3306",
                                List.of("10.20.30.40")
                        )
                ),
                Arguments.of(
                        "porta abaixo do intervalo",
                        propriedadesPara(
                                "PRODUCAO",
                                "false",
                                "11",
                                "db-a.example",
                                "0",
                                List.of("10.20.30.40")
                        )
                ),
                Arguments.of(
                        "porta acima do intervalo",
                        propriedadesPara(
                                "PRODUCAO",
                                "false",
                                "11",
                                "db-a.example",
                                "65536",
                                List.of("10.20.30.40")
                        )
                ),
                Arguments.of(
                        "porta não numérica",
                        propriedadesPara(
                                "PRODUCAO",
                                "false",
                                "11",
                                "db-a.example",
                                "porta",
                                List.of("10.20.30.40")
                        )
                ),
                Arguments.of(
                        "endereço que não é literal IP",
                        propriedadesPara(
                                "PRODUCAO",
                                "false",
                                "11",
                                "db-a.example",
                                "3306",
                                List.of("db-interno.example")
                        )
                ),
                Arguments.of(
                        "literal IPv4 inválido",
                        propriedadesPara(
                                "PRODUCAO",
                                "false",
                                "11",
                                "db-a.example",
                                "3306",
                                List.of("256.0.0.1")
                        )
                ),
                Arguments.of(
                        "lista de endereços vazia",
                        propriedadesPara(
                                "PRODUCAO",
                                "false",
                                "11",
                                "db-a.example",
                                "3306",
                                List.of()
                        )
                ),
                Arguments.of(
                        "loopback não autorizado em desenvolvimento",
                        propriedadesPara(
                                "DESENVOLVIMENTO",
                                "false",
                                "11",
                                "localhost",
                                "3306",
                                List.of("127.0.0.1")
                        )
                ),
                Arguments.of(
                        "loopback em produção",
                        propriedadesPara(
                                "PRODUCAO",
                                "false",
                                "11",
                                "localhost",
                                "3306",
                                List.of("127.0.0.1")
                        )
                ),
                Arguments.of(
                        "loopback habilitado fora de desenvolvimento",
                        propriedadesPara(
                                "HOMOLOGACAO",
                                "true",
                                "11",
                                "db-a.example",
                                "3306",
                                List.of("10.20.30.40")
                        )
                )
        );
    }

    private static Map<String, String> propriedadesValidas() {
        Map<String, String> propriedades = propriedadesPara(
                "PRODUCAO",
                "false",
                "11",
                "DB-A.EXAMPLE",
                "3306",
                List.of("10.20.30.40")
        );

        propriedades.putAll(propriedadesPara(
                "PRODUCAO",
                "false",
                "22",
                "db-b.example",
                "3307",
                List.of("10.20.30.41")
        ));

        return propriedades;
    }

    private static Map<String, String> propriedadesPara(
            String ambiente,
            String loopbackAutorizado,
            String servidorId,
            String hostname,
            String porta,
            List<String> enderecos
    ) {
        Map<String, String> propriedades = new LinkedHashMap<>();
        propriedades.put(PREFIXO + "ambiente", ambiente);
        propriedades.put(
                PREFIXO + "loopback-autorizado",
                loopbackAutorizado
        );

        String chaveServidor = servidorId.startsWith("-")
                ? "[" + servidorId + "]"
                : servidorId;
        String prefixoDestino = PREFIXO
                + "destinos-por-servidor."
                + chaveServidor
                + ".";

        propriedades.put(prefixoDestino + "hostname", hostname);
        propriedades.put(prefixoDestino + "porta", porta);

        for (int indice = 0; indice < enderecos.size(); indice++) {
            propriedades.put(
                    prefixoDestino
                            + "enderecos-autorizados["
                            + indice
                            + "]",
                    enderecos.get(indice)
            );
        }

        return propriedades;
    }

    private static Map<String, String> removerPropriedade(
            Map<String, String> propriedades,
            String nome
    ) {
        Map<String, String> incompletas = new LinkedHashMap<>(propriedades);
        boolean grupo = nome.equals(
                PREFIXO + "destinos-por-servidor"
        );

        incompletas.keySet().removeIf(chave ->
                chave.equals(nome)
                        || grupo && chave.startsWith(nome + ".")
        );

        return incompletas;
    }

    private static String[] entradas(Map<String, String> propriedades) {
        return propriedades.entrySet()
                .stream()
                .map(entrada -> entrada.getKey() + "=" + entrada.getValue())
                .toArray(String[]::new);
    }

    private static DestinoPermitido destino(
            String hostname,
            int porta,
            String... enderecos
    ) {
        return new DestinoPermitido(
                new HostnameServidorBanco(hostname),
                porta,
                List.of(enderecos)
        );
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
            PoliticaDestinoTenantProperties.class
    )
    static class ConfiguracaoTeste {
    }
}


