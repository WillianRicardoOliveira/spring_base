package com.empresa.erp.core.tenant.conexao;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.util.Optional;
import java.util.Properties;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import com.empresa.erp.core.exception.ValidacaoException;
import com.empresa.erp.core.persistencia.tenant.config.ValidadorSchemaTenant;
import com.empresa.erp.core.tenant.contexto.ContextoTenant;
import com.empresa.erp.domain.plataforma.localizacaoBancoTenant.repository.LocalizacaoBancoTenantPlataformaRepository;

/**
 * Verifica a coordenação concorrente antes da alocação do pool.
 * As fronteiras externas são simuladas e as operações são coordenadas por
 * sinais explícitos. Gerações publicadas serão verificadas separadamente.
 */
@Timeout(15)
class GerenciadorPoolsTenantConcorrenciaTest {

    private static final long TENANT_A = 1L;
    private static final long TENANT_B = 2L;
    private static final long TENANT_C = 3L;
    private static final long SERVIDOR = 10L;

    private static final String REFERENCIA_A = "referencia-a";
    private static final String REFERENCIA_B = "referencia-b";
    private static final String REFERENCIA_C = "referencia-c";
    private static final long PRAZO_SINAL_SEGUNDOS = 5;

    private final ThreadLocal<Long> tenantDaChamada = new ThreadLocal<>();
    private final ExecutorService trabalhadores = Executors.newFixedThreadPool(2);
    private final ContextoTenant contexto = mock(ContextoTenant.class);
    private final LocalizacaoBancoTenantPlataformaRepository catalogo =
            mock(LocalizacaoBancoTenantPlataformaRepository.class);
    private final ResolvedorCredencialBancoTenantPort credenciais =
            mock(ResolvedorCredencialBancoTenantPort.class);
    private final ValidadorSchemaTenant validadorSchema =
            mock(ValidadorSchemaTenant.class);
    private final PoliticaDestinoTenant politica = mock(PoliticaDestinoTenant.class);
    private final PoliticaDestinoTenantProperties politicaProperties =
            mock(PoliticaDestinoTenantProperties.class);

    private GerenciadorPoolsTenant gerenciador;

    @BeforeEach
    void preparar() {
        when(contexto.getIdTenant()).thenAnswer(invocacao -> tenantDaChamada.get());
        when(politicaProperties.politica()).thenReturn(politica);
        when(politica.paraConexao(anyLong(), anyString(), anyInt()))
                .thenAnswer(invocacao -> new Properties());

        registrarTenant(TENANT_A, REFERENCIA_A);
        registrarTenant(TENANT_B, REFERENCIA_B);
        registrarTenant(TENANT_C, REFERENCIA_C);
    }

    @AfterEach
    void liberarRecursos() throws InterruptedException {
        trabalhadores.shutdownNow();
        try {
            assertThat(trabalhadores.awaitTermination(
                    PRAZO_SINAL_SEGUNDOS, TimeUnit.SECONDS
            )).isTrue();
        } finally {
            tenantDaChamada.remove();
            if (gerenciador != null) {
                await().atMost(Duration.ofSeconds(PRAZO_SINAL_SEGUNDOS))
                        .until(gerenciador::encerrar);
            }
        }
    }

    /**
     * Uma segunda solicitação do mesmo tenant não inicia outra criação.
     * Outro tenant pode usar a cota ainda disponível.
     */
    @Test
    void impedeCriacaoDuplicadaSemBloquearOutroTenant() throws Exception {
        criarGerenciador(3L, 3, 3);
        CountDownLatch entrou = new CountDownLatch(1);
        CountDownLatch liberar = new CountDownLatch(1);
        bloquearResolucao(REFERENCIA_A, entrou, liberar);
        when(credenciais.resolver(REFERENCIA_B)).thenReturn(Optional.empty());

        Future<ValidacaoException> primeira = iniciarCriacao(TENANT_A);
        try {
            aguardarSinal(entrou);
            executarAquisicaoRecusada(TENANT_A);
            executarAquisicaoRecusada(TENANT_B);

            verify(credenciais, times(1)).resolver(REFERENCIA_A);
            verify(credenciais, times(1)).resolver(REFERENCIA_B);
        } finally {
            liberar.countDown();
        }

        primeira.get(PRAZO_SINAL_SEGUNDOS, TimeUnit.SECONDS);
        verifyNoInteractions(validadorSchema);
    }

    /**
     * Recupera capacidade quando uma criação falha antes da alocação.
     * A terceira criação tem cota e vaga de pool, mas não tem capacidade.
     */
    @Test
    void recuperaCapacidadeDepoisDeFalhaAntesDaAlocacao() throws Exception {
        criarGerenciador(2L, 3, 3);
        CountDownLatch entrouA = new CountDownLatch(1);
        CountDownLatch entrouB = new CountDownLatch(1);
        CountDownLatch liberarA = new CountDownLatch(1);
        CountDownLatch liberarB = new CountDownLatch(1);

        bloquearResolucao(REFERENCIA_A, entrouA, liberarA);
        bloquearResolucao(REFERENCIA_B, entrouB, liberarB);
        when(credenciais.resolver(REFERENCIA_C)).thenReturn(Optional.empty());

        Future<ValidacaoException> primeira = iniciarCriacao(TENANT_A);
        Future<ValidacaoException> segunda = iniciarCriacao(TENANT_B);
        try {
            aguardarSinal(entrouA);
            aguardarSinal(entrouB);

            executarAquisicaoRecusada(TENANT_C);
            verify(credenciais, never()).resolver(REFERENCIA_C);

            liberarA.countDown();
            primeira.get(PRAZO_SINAL_SEGUNDOS, TimeUnit.SECONDS);

            executarAquisicaoRecusada(TENANT_C);
            verify(credenciais).resolver(REFERENCIA_C);
        } finally {
            liberarA.countDown();
            liberarB.countDown();
        }

        segunda.get(PRAZO_SINAL_SEGUNDOS, TimeUnit.SECONDS);
        verifyNoInteractions(validadorSchema);
    }

    /**
     * A cota de criações concorrentes pode saturar mesmo com capacidade
     * e quantidade de pools disponíveis.
     */
    @Test
    void recuperaCotaDeCriacoesIndependentementeDaCapacidade() throws Exception {
        criarGerenciador(3L, 3, 1);
        CountDownLatch entrou = new CountDownLatch(1);
        CountDownLatch liberar = new CountDownLatch(1);

        bloquearResolucao(REFERENCIA_A, entrou, liberar);
        when(credenciais.resolver(REFERENCIA_B)).thenReturn(Optional.empty());

        Future<ValidacaoException> primeira = iniciarCriacao(TENANT_A);
        try {
            aguardarSinal(entrou);
            executarAquisicaoRecusada(TENANT_B);
            verify(credenciais, never()).resolver(REFERENCIA_B);
        } finally {
            liberar.countDown();
        }

        primeira.get(PRAZO_SINAL_SEGUNDOS, TimeUnit.SECONDS);
        executarAquisicaoRecusada(TENANT_B);
        verify(credenciais).resolver(REFERENCIA_B);
        verifyNoInteractions(validadorSchema);
    }

    /**
     * O desligamento invalida uma criação bloqueada mesmo que ela receba
     * uma credencial válida depois de o prazo de espera expirar.
     */
    @Test
    void invalidaCriacaoAntesDeConfigurarPoolAoEncerrar() throws Exception {
        criarGerenciador(3L, 3, 3);
        CountDownLatch entrou = new CountDownLatch(1);
        CountDownLatch liberar = new CountDownLatch(1);

        when(credenciais.resolver(REFERENCIA_A)).thenAnswer(invocacao -> {
            entrou.countDown();
            aguardarSinal(liberar);
            return Optional.of(new CredencialBancoTenant(
                    "usuario-teste", "senha-sintetica", "versao-teste"
            ));
        });

        Future<ValidacaoException> criacao = iniciarCriacao(TENANT_A);
        try {
            aguardarSinal(entrou);

            assertThat(gerenciador.encerrar()).isFalse();
            assertThat(criacao.isDone()).isFalse();
            assertThatThrownBy(() -> comTenant(TENANT_B, gerenciador::obterConexao))
                    .isInstanceOf(IllegalStateException.class);

            verify(catalogo, never()).findConnectionMetadataByTenantId(TENANT_B);
        } finally {
            liberar.countDown();
        }

        criacao.get(PRAZO_SINAL_SEGUNDOS, TimeUnit.SECONDS);
        verify(credenciais).resolver(REFERENCIA_A);
        verifyNoInteractions(validadorSchema);
    }

    private void criarGerenciador(long capacidade, int limitePools, int limiteCriacoes) {
        ConfiguradorPoolTenant.Parametros parametros =
                mock(ConfiguradorPoolTenant.Parametros.class);
        when(parametros.tamanhoMaximoPool()).thenReturn(1);

        GerenciadorPoolsTenantProperties propriedades =
                new GerenciadorPoolsTenantProperties(
                        capacidade, capacidade, 2L, limitePools, limiteCriacoes, 1,
                        Duration.ofMillis(10),
                        Duration.ofMinutes(1),
                        Duration.ofMillis(50),
                        Duration.ofMillis(250),
                        parametros
                );

        gerenciador = new GerenciadorPoolsTenant(
                propriedades, contexto, catalogo, politicaProperties,
                credenciais, validadorSchema
        );
    }

    private void registrarTenant(long tenantId, String referencia) {
        when(catalogo.findConnectionMetadataByTenantId(tenantId))
                .thenReturn(Optional.of(new MetadadosConexaoTenant(
                        tenantId, tenantId, SERVIDOR, "mysql.example.test", 3306,
                        "tenant_" + tenantId, referencia, "1"
                )));
    }

    private void bloquearResolucao(
            String referencia, CountDownLatch entrou, CountDownLatch liberar
    ) {
        when(credenciais.resolver(referencia)).thenAnswer(invocacao -> {
            entrou.countDown();
            aguardarSinal(liberar);
            return Optional.empty();
        });
    }

    private Future<ValidacaoException> iniciarCriacao(long tenantId) {
        return trabalhadores.submit(() -> executarAquisicaoRecusada(tenantId));
    }

    private ValidacaoException executarAquisicaoRecusada(long tenantId) {
        // O mock estático precisa estar na própria thread da aquisição.
        try (var configurador = mockStatic(ConfiguradorPoolTenant.class)) {
            ValidacaoException falha = assertThrows(
                    ValidacaoException.class,
                    () -> comTenant(tenantId, gerenciador::obterConexao)
            );
            configurador.verifyNoInteractions();
            return falha;
        }
    }

    private <T> T comTenant(long tenantId, Callable<T> acao) throws Exception {
        tenantDaChamada.set(tenantId);
        try {
            return acao.call();
        } finally {
            tenantDaChamada.remove();
        }
    }

    private static void aguardarSinal(CountDownLatch sinal)
            throws InterruptedException {
        assertThat(sinal.await(PRAZO_SINAL_SEGUNDOS, TimeUnit.SECONDS)).isTrue();
    }
}
