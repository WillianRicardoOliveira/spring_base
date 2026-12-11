package com.empresa.erp.core.tenant.conexao;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockConstruction;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.sql.Connection;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.Properties;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import com.empresa.erp.core.exception.ValidacaoException;
import com.empresa.erp.core.persistencia.tenant.config.ValidadorSchemaTenant;
import com.empresa.erp.core.tenant.conexao.FonteCredenciaisTenantGerenciadasPort.Escopo;
import com.empresa.erp.core.tenant.contexto.ContextoTenant;
import com.empresa.erp.domain.plataforma.localizacaoBancoTenant.repository.LocalizacaoBancoTenantPlataformaRepository;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import com.zaxxer.hikari.HikariPoolMXBean;

import software.amazon.awssdk.services.secretsmanager.SecretsManagerClient;
import software.amazon.awssdk.services.secretsmanager.model.GetSecretValueRequest;
import software.amazon.awssdk.services.secretsmanager.model.GetSecretValueResponse;
import software.amazon.awssdk.services.secretsmanager.model.SecretsManagerException;

/**
 * Compõe o cliente AWS de credenciais com o ciclo de vida dos pools para
 * simular uma troca de versão entre duas revisões de workload.
 */
@Timeout(25)
class ClienteSegredosAwsTenantGerenciadorPoolsRotacaoFixtureTest {

    private static final long TENANT = 41L;
    private static final long SERVIDOR = 10L;
    private static final String REFERENCIA = "fixture-runtime";
    private static final String ARN =
            "arn:aws:secretsmanager:us-east-1:123456789012:secret:fixture-runtime-Ab12Cd";
    private static final String V1 = "a".repeat(32);
    private static final String V2 = "b".repeat(32);
    private static final String SCHEMA = "1";
    private static final Duration PRAZO = Duration.ofSeconds(5);

    private final ThreadLocal<Long> tenantDaChamada = new ThreadLocal<>();
    private final ContextoTenant contexto = mock(ContextoTenant.class);
    private final LocalizacaoBancoTenantPlataformaRepository catalogo =
            mock(LocalizacaoBancoTenantPlataformaRepository.class);
    private final ValidadorSchemaTenant validadorSchema =
            mock(ValidadorSchemaTenant.class);
    private final PoliticaDestinoTenant politica = mock(PoliticaDestinoTenant.class);
    private final PoliticaDestinoTenantProperties politicaProperties =
            mock(PoliticaDestinoTenantProperties.class);

    @Test
    void novaRevisaoValidaPoolNovoEPoolAntigoEEscoadoQuandoVersaoERevogada()
            throws Exception {
        var sdk = mock(SecretsManagerClient.class);
        var versaoAtual = new AtomicReference<>(V1);
        when(sdk.getSecretValue(any(GetSecretValueRequest.class)))
                .thenAnswer(chamada -> {
                    GetSecretValueRequest pedido = chamada.getArgument(0);
                    if (!versaoAtual.get().equals(pedido.versionId())
                            || !"AWSCURRENT".equals(pedido.versionStage())) {
                        throw SecretsManagerException.builder()
                                .statusCode(400)
                                .message("A versão solicitada não está ativa.")
                                .build();
                    }
                    return resposta(pedido.versionId());
                });

        prepararComposicao();
        var gerenciadorAntigo = novoGerenciador(fonte(sdk, V1));
        var gerenciadorNovo = novoGerenciador(fonte(sdk, V2));
        var poolAntigo = new PoolSimulado();
        var poolNovo = new PoolSimulado();

        try {
            try (Connection conexao = comPoolSimulado(
                    poolAntigo, TENANT, gerenciadorAntigo::obterConexao)) {
                assertThat(conexao).isNotNull();
            }

            versaoAtual.set(V2);

            try (Connection conexao = comPoolSimulado(
                    poolNovo, TENANT, gerenciadorNovo::obterConexao)) {
                assertThat(conexao).isNotNull();
            }
            assertThat(poolNovo.pool).isNotNull();
            verify(validadorSchema).validar(poolNovo.pool, "tenant_41", SCHEMA);

            assertThrows(
                    ValidacaoException.class,
                    () -> semNovaAlocacao(TENANT, gerenciadorAntigo::obterConexao)
            );
            assertThat(poolAntigo.fechado.await(
                    PRAZO.toSeconds(), TimeUnit.SECONDS
            )).isTrue();
            assertThat(poolNovo.fechado.getCount()).isEqualTo(1L);

            try (Connection conexao = semNovaAlocacao(
                    TENANT, gerenciadorNovo::obterConexao)) {
                assertThat(conexao).isNotNull();
            }
            verify(poolNovo.pool, never()).close();
        } finally {
            assertThat(gerenciadorAntigo.encerrar()).isTrue();
            assertThat(gerenciadorNovo.encerrar()).isTrue();
        }
    }

    private void prepararComposicao() {
        when(contexto.getIdTenant()).thenAnswer(ignorada -> tenantDaChamada.get());
        when(politicaProperties.politica()).thenReturn(politica);
        when(politica.paraConexao(anyLong(), anyString(), anyInt()))
                .thenAnswer(ignorada -> new Properties());
        when(catalogo.findConnectionMetadataByTenantId(TENANT))
                .thenReturn(Optional.of(new MetadadosConexaoTenant(
                        TENANT, TENANT, SERVIDOR, "mysql.example.test", 3306,
                        "tenant_41", REFERENCIA, SCHEMA
                )));
    }

    private GerenciadorPoolsTenant novoGerenciador(
            ResolvedorCredencialBancoTenantPort credenciais
    ) {
        var parametros = mock(ConfiguradorPoolTenant.Parametros.class);
        when(parametros.tamanhoMaximoPool()).thenReturn(1);
        var propriedades = new GerenciadorPoolsTenantProperties(
                2L, 2L, 2L, 2, 2, 1,
                Duration.ofMillis(10), Duration.ofMinutes(1),
                PRAZO, PRAZO, parametros
        );
        return new GerenciadorPoolsTenant(
                propriedades, contexto, catalogo, politicaProperties,
                credenciais, validadorSchema
        );
    }

    private static ResolvedorCredencialBancoTenantPort fonte(
            SecretsManagerClient sdk, String versao
    ) {
        var cliente = new ClienteSegredosAwsTenant(
                sdk,
                "us-east-1",
                List.of(new ClienteSegredosAwsTenant.Vinculo(
                        Escopo.RUNTIME, REFERENCIA, ARN, versao
                ))
        );
        return new FonteCredenciaisWorkload(cliente, Duration.ofSeconds(2))
                .obter(Escopo.RUNTIME);
    }

    private static GetSecretValueResponse resposta(String versao) {
        return GetSecretValueResponse.builder()
                .arn(ARN)
                .versionId(versao)
                .versionStages("AWSCURRENT")
                .secretString("{\"username\":\"usuario-sintetico\","
                        + "\"password\":\"senha-sintetica-" + versao + "\"}")
                .build();
    }

    private <T> T comPoolSimulado(
            PoolSimulado plano, long tenantId, Callable<T> operacao
    ) throws Exception {
        HikariConfig configuracao = new HikariConfig();
        var recursos = new RecursosFisicosPool(1);
        try (var configurador = mockStatic(ConfiguradorPoolTenant.class);
                var construcao = mockConstruction(
                        HikariDataSource.class,
                        (pool, contextoConstrucao) -> {
                            plano.pool = pool;
                            prepararPool(pool, plano);
                        }
                )) {
            configurador.when(() -> ConfiguradorPoolTenant.configurar(
                    any(MetadadosConexaoTenant.class), any(Properties.class),
                    any(CredencialBancoTenant.class),
                    any(ConfiguradorPoolTenant.Parametros.class)
            )).thenReturn(configuracao);
            configurador.when(() -> ConfiguradorPoolTenant.recursosFisicos(configuracao))
                    .thenReturn(recursos);
            tenantDaChamada.set(tenantId);
            try {
                return operacao.call();
            } finally {
                tenantDaChamada.remove();
            }
        }
    }

    private <T> T semNovaAlocacao(long tenantId, Callable<T> operacao)
            throws Exception {
        try (var configurador = mockStatic(ConfiguradorPoolTenant.class);
                var construcao = mockConstruction(HikariDataSource.class)) {
            tenantDaChamada.set(tenantId);
            try {
                return operacao.call();
            } finally {
                tenantDaChamada.remove();
                configurador.verifyNoInteractions();
                assertThat(construcao.constructed()).isEmpty();
            }
        }
    }

    private static void prepararPool(
            HikariDataSource pool, PoolSimulado plano
    ) throws Exception {
        when(pool.getConnection()).thenReturn(mock(Connection.class));
        var indicadores = mock(HikariPoolMXBean.class);
        when(pool.getHikariPoolMXBean()).thenReturn(indicadores);
        when(indicadores.getActiveConnections()).thenReturn(0);
        doAnswer(ignorada -> {
            plano.fechado.countDown();
            return null;
        }).when(pool).close();
    }

    private static final class PoolSimulado {

        private final CountDownLatch fechado = new CountDownLatch(1);
        private HikariDataSource pool;
    }
}
