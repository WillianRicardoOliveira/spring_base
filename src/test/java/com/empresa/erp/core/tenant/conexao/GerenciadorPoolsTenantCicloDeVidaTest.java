package com.empresa.erp.core.tenant.conexao;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockConstruction;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.sql.Connection;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.Properties;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import com.empresa.erp.core.exception.ValidacaoException;
import com.empresa.erp.core.persistencia.tenant.config.ValidadorSchemaTenant;
import com.empresa.erp.core.tenant.contexto.ContextoTenant;
import com.empresa.erp.domain.plataforma.localizacaoBancoTenant.repository.LocalizacaoBancoTenantPlataformaRepository;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import com.zaxxer.hikari.HikariPoolMXBean;

/**
 * Verifica o ciclo de vida das gerações com pools simulados e executores
 * reais do gerenciador, sem abrir conexões com o banco.
 *
 * <p>Os escopos do Mockito interceptam configuração e construção na thread
 * que solicita a operação. A manutenção usa os objetos já construídos.</p>
 */
@Timeout(25)
class GerenciadorPoolsTenantCicloDeVidaTest {

    private static final long TENANT_A = 1L;
    private static final long TENANT_B = 2L;
    private static final long SERVIDOR = 10L;
    private static final String REFERENCIA_A = "referencia-a";
    private static final String REFERENCIA_B = "referencia-b";
    private static final String VERSAO_INICIAL = "credencial-1";
    private static final String VERSAO_NOVA = "credencial-2";
    private static final String SCHEMA = "1";
    private static final Duration PRAZO_VERIFICACAO = Duration.ofSeconds(5);
    private static final Duration PRAZO_DRENAGEM = Duration.ofSeconds(8);

    private final ThreadLocal<Long> tenantDaChamada = new ThreadLocal<>();
    private final ExecutorService trabalhador = Executors.newSingleThreadExecutor();
    private final List<ConexaoEmprestada> emprestimos = new CopyOnWriteArrayList<>();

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
        disponibilizarCredencial(REFERENCIA_A, VERSAO_INICIAL);
        disponibilizarCredencial(REFERENCIA_B, VERSAO_INICIAL);

        gerenciador = criarGerenciador();
    }

    private GerenciadorPoolsTenant criarGerenciador() {
        ConfiguradorPoolTenant.Parametros parametros =
                mock(ConfiguradorPoolTenant.Parametros.class);
        when(parametros.tamanhoMaximoPool()).thenReturn(1);

        GerenciadorPoolsTenantProperties propriedades =
                new GerenciadorPoolsTenantProperties(
                        2L, 2L, 2L, 2, 2, 1,
                        Duration.ofMillis(10), Duration.ofMinutes(1),
                        PRAZO_DRENAGEM, PRAZO_DRENAGEM, parametros
                );
        return new GerenciadorPoolsTenant(
                propriedades, contexto, catalogo, politicaProperties,
                credenciais, validadorSchema
        );
    }

    @AfterEach
    void liberarRecursos() throws InterruptedException {
        trabalhador.shutdownNow();
        try {
            assertThat(trabalhador.awaitTermination(
                    PRAZO_VERIFICACAO.toSeconds(), TimeUnit.SECONDS
            )).isTrue();
        } finally {
            emprestimos.forEach(ConexaoEmprestada::devolver);
            tenantDaChamada.remove();
            if (gerenciador != null) {
                assertThat(gerenciador.encerrar()).isTrue();
                assertThat(gerenciador.encerrar()).isTrue();
            }
        }
    }

    /**
     * Verifica a ordem de validação e o reuso em uma rotação sem mudança
     * da versão da credencial.
     */
    @Test
    void validaAntesDeEntregarEReutilizaAMesmaVersao() throws Exception {
        PoolSimulado plano = novoPool();

        try (Connection conexao = publicarInicial(TENANT_A, plano)) {
            assertThat(plano.ativas.get()).isEqualTo(1);
            var ordem = inOrder(validadorSchema, credenciais, plano.pool);
            ordem.verify(validadorSchema).validar(plano.pool, "tenant_1", SCHEMA);
            ordem.verify(credenciais).confirmarAutorizacao(REFERENCIA_A, VERSAO_INICIAL);
            ordem.verify(plano.pool).getConnection();
        }
        assertThat(plano.ativas.get()).isZero();

        semNovaAlocacao(TENANT_A, () -> {
            gerenciador.rotacionarCredencialTenantAtual();
            return null;
        });

        try (Connection conexao = semNovaAlocacao(TENANT_A, gerenciador::obterConexao)) {
            assertThat(conexao).isSameAs(plano.ultimoEmprestimo.get());
        }

        verify(validadorSchema, times(1)).validar(plano.pool, "tenant_1", SCHEMA);
        verify(plano.pool, never()).close();
        assertThat(gerenciador.encerrar()).isTrue();
        verify(plano.pool, times(1)).close();
        assertThat(plano.recursos.encerramentoConfirmado()).isTrue();
    }

    /**
     * Verifica que um checkout em andamento perde validade após a rotação,
     * e que o descarte devolve a conexão à geração de origem.
     */
    @Test
    void rotacionaSemEntregarCheckoutDaGeracaoAnterior() throws Exception {
        PoolSimulado anterior = novoPool();
        try (Connection inicial = publicarInicial(TENANT_A, anterior)) {
            assertThat(inicial).isSameAs(anterior.ultimoEmprestimo.get());
        }

        CountDownLatch checkoutIniciado = new CountDownLatch(1);
        CountDownLatch liberarCheckout = new CountDownLatch(1);
        doAnswer(invocacao -> {
            checkoutIniciado.countDown();
            aguardar(liberarCheckout);
            return emprestar(anterior);
        }).when(anterior.pool).getConnection();

        Future<ValidacaoException> checkoutAntigo = trabalhador.submit(() ->
                assertThrows(ValidacaoException.class,
                        () -> semNovaAlocacao(TENANT_A, gerenciador::obterConexao)));

        PoolSimulado nova = novoPool();
        try {
            aguardar(checkoutIniciado);
            rotacionar(nova);
            verify(credenciais).confirmarAutorizacao(REFERENCIA_A, VERSAO_NOVA);
            verify(validadorSchema).validar(nova.pool, "tenant_1", SCHEMA);
            verify(anterior.pool, never()).close();

            try (Connection atual = semNovaAlocacao(TENANT_A, gerenciador::obterConexao)) {
                assertThat(atual).isSameAs(nova.ultimoEmprestimo.get());
            }
        } finally {
            liberarCheckout.countDown();
        }

        checkoutAntigo.get(PRAZO_VERIFICACAO.toSeconds(), TimeUnit.SECONDS);
        verify(anterior.ultimoEmprestimo.get(), times(1)).close();
        assertThat(anterior.ativas.get()).isZero();
        aguardar(anterior.fechamentoHikariIniciado);
        verify(nova.pool, never()).close();

        assertThat(gerenciador.encerrar()).isTrue();
        verify(anterior.pool, times(1)).close();
        verify(nova.pool, times(1)).close();
    }

    /**
     * Verifica que a drenagem observa a conexão ainda emprestada e fecha o
     * pool somente após sua devolução, antes do prazo de fechamento forçado.
     */
    @Test
    void aguardaConexaoEmprestadaAntesDeEncerrarPoolDrenado() throws Exception {
        PoolSimulado anterior = novoPool();
        PoolSimulado nova = novoPool();
        CountDownLatch leituraComEmprestimo = new CountDownLatch(1);
        AtomicBoolean observarDrenagem = new AtomicBoolean();
        AtomicLong devolucaoNanos = new AtomicLong();

        long inicioRotacao;
        try (Connection conexao = publicarInicial(TENANT_A, anterior)) {
            assertThat(conexao).isSameAs(anterior.ultimoEmprestimo.get());
            when(anterior.indicadores.getActiveConnections()).thenAnswer(invocacao -> {
                int ativas = anterior.ativas.get();
                if (observarDrenagem.get() && ativas > 0) {
                    leituraComEmprestimo.countDown();
                }
                return ativas;
            });

            inicioRotacao = System.nanoTime();
            rotacionar(nova);
            observarDrenagem.set(true);
            aguardar(leituraComEmprestimo);
            verify(anterior.pool, never()).close();
            devolucaoNanos.set(System.nanoTime());
        }

        aguardar(anterior.fechamentoHikariIniciado);
        long inicioFechamento = anterior.inicioFechamentoNanos.get();
        assertThat(inicioFechamento - devolucaoNanos.get()).isNotNegative();
        assertThat(inicioFechamento - inicioRotacao).isLessThan(PRAZO_DRENAGEM.toNanos());
        assertThat(anterior.ativas.get()).isZero();
        verify(nova.pool, never()).close();

        assertThat(gerenciador.encerrar()).isTrue();
        verify(anterior.pool, times(1)).close();
        verify(nova.pool, times(1)).close();
    }

    /**
     * Verifica que a falha do Hikari não impede a limpeza dos transportes.
     * Uma nova geração só pode ser publicada após a baixa da reserva retida.
     */
    @Test
    void conservaReservaDaCandidataRejeitadaERecuperaAposConfirmacao()
            throws Exception {
        PoolSimulado ativo = novoPool();
        try (Connection inicial = publicarInicial(TENANT_A, ativo)) {
            assertThat(inicial).isSameAs(ativo.ultimoEmprestimo.get());
        }

        AtomicBoolean transporteConfirmado = new AtomicBoolean();
        AtomicInteger limpezas = new AtomicInteger();
        CountDownLatch reconciliacao = new CountDownLatch(1);
        CountDownLatch confirmacaoObservada = new CountDownLatch(1);
        RecursosFisicosPool recursos = mock(RecursosFisicosPool.class);
        when(recursos.encerramentoConfirmado())
                .thenAnswer(invocacao -> {
                    boolean confirmado = transporteConfirmado.get();
                    if (confirmado) {
                        confirmacaoObservada.countDown();
                    }
                    return confirmado;
                });
        doAnswer(invocacao -> {
            if (limpezas.incrementAndGet() > 1) {
                reconciliacao.countDown();
            }
            return null;
        }).when(recursos).tentarFecharTransportesRemanescentes();

        PoolSimulado rejeitada = new PoolSimulado(recursos);
        rejeitada.falharFechamento = true;
        doThrow(new ValidacaoException("Schema de teste rejeitado."))
                .doNothing()
                .when(validadorSchema).validar(
                        any(HikariDataSource.class), eq("tenant_2"), eq(SCHEMA)
                );

        try {
            comFabricaSimulada(TENANT_B, rejeitada, () ->
                    assertThrows(ValidacaoException.class, gerenciador::obterConexao));
            assertThat(rejeitada.pool).isNotNull();
            aguardar(rejeitada.fechamentoHikariIniciado);
            aguardar(reconciliacao);
            verify(rejeitada.pool, never()).getConnection();
            verify(rejeitada.pool, times(1)).close();

            assertThrows(ValidacaoException.class,
                    () -> semNovaAlocacao(TENANT_B, gerenciador::obterConexao));
            verify(credenciais, times(1)).resolver(REFERENCIA_B);
            verify(ativo.pool, never()).close();
        } finally {
            transporteConfirmado.set(true);
        }

        PoolSimulado recuperada = novoPool();
        // A confirmação é consultada sob o mesmo lock que protege a baixa.
        aguardar(confirmacaoObservada);
        try (Connection conexao = publicarInicial(TENANT_B, recuperada)) {
            assertThat(conexao).isSameAs(recuperada.ultimoEmprestimo.get());
        }

        verify(validadorSchema).validar(recuperada.pool, "tenant_2", SCHEMA);
        verify(recuperada.pool).getConnection();
        verify(credenciais, times(2)).resolver(REFERENCIA_B);

        assertThat(gerenciador.encerrar()).isTrue();
        assertThat(gerenciador.encerrar()).isTrue();
        verify(rejeitada.pool, times(1)).close();
        verify(ativo.pool, times(1)).close();
        verify(recuperada.pool, times(1)).close();
    }

    @Test
    void eventoObsoletoPreservaGeracaoAtualEEventoDuplicadoDrenaUmaVez() throws Exception {
        PoolSimulado ativo = novoPool();
        when(catalogo.revisaoDaSuspensao(TENANT_A)).thenReturn(12L);
        try (Connection conexao = publicarInicial(TENANT_A, ativo)) {
            gerenciador.suspenderTenantLocal(TENANT_A, 11L);
            try (Connection segunda = semNovaAlocacao(TENANT_A, gerenciador::obterConexao)) {
                assertThat(segunda).isNotNull();
            }
            gerenciador.suspenderTenantLocal(TENANT_A, 12L);
            gerenciador.suspenderTenantLocal(TENANT_A, 12L);
            verify(ativo.pool, never()).close();
        }
        aguardar(ativo.fechamentoHikariIniciado);
        assertThat(gerenciador.encerrar()).isTrue();
        verify(ativo.pool, times(1)).close();
        assertThat(ativo.recursos.encerramentoConfirmado()).isTrue();
    }


    @Test
    void outraInstanciaDrenaAoConsultarCatalogoSemReceberEvento() throws Exception {
        PoolSimulado local = novoPool();
        PoolSimulado remoto = novoPool();
        GerenciadorPoolsTenant outraInstancia = criarGerenciador();
        try {
            try (Connection emprestimoLocal = publicarInicial(TENANT_A, local);
                    Connection emprestimoRemoto = comFabricaSimulada(TENANT_A, remoto, outraInstancia::obterConexao)) {
                when(catalogo.revisaoDaSuspensao(TENANT_A)).thenReturn(12L);
                when(catalogo.tenantSuspenso(TENANT_A)).thenReturn(true);
                when(catalogo.findConnectionMetadataByTenantId(TENANT_A)).thenReturn(Optional.empty());
                gerenciador.suspenderTenantLocal(TENANT_A, 12L);

                verify(local.pool, never()).close();
                verify(remoto.pool, never()).close();
            }
            aguardar(local.fechamentoHikariIniciado);
            aguardar(remoto.fechamentoHikariIniciado);
            assertThrows(ValidacaoException.class,
                    () -> semNovaAlocacao(TENANT_A, outraInstancia::obterConexao));
            assertThat(gerenciador.encerrar()).isTrue();
            assertThat(outraInstancia.encerrar()).isTrue();
            assertThat(local.recursos.encerramentoConfirmado()).isTrue();
            assertThat(remoto.recursos.encerramentoConfirmado()).isTrue();
        } finally {
            assertThat(outraInstancia.encerrar()).isTrue();
        }
    }


    private PoolSimulado novoPool() {
        return new PoolSimulado(new RecursosFisicosPool(1));
    }

    @Test
    void negarARevisaoAtualNaoReabrePoolDaVersaoAnterior() throws Exception {
        var anterior = novoPool();
        try (var conexao = publicarInicial(TENANT_A, anterior)) {
            assertThat(conexao).isNotNull();
        }
        var atual = novoPool();
        rotacionar(atual);
        when(credenciais.confirmarAutorizacao(REFERENCIA_A, VERSAO_NOVA)).thenReturn(false);

        assertThrows(ValidacaoException.class, () -> semNovaAlocacao(TENANT_A, gerenciador::obterConexao));
        verify(anterior.pool, times(1)).getConnection();
    }

    private Connection publicarInicial(long tenantId, PoolSimulado plano) throws Exception {
        Connection conexao = comFabricaSimulada(tenantId, plano, gerenciador::obterConexao);
        assertThat(plano.pool).isNotNull();
        assertThat(conexao).isSameAs(plano.ultimoEmprestimo.get());
        return conexao;
    }

    private void rotacionar(PoolSimulado nova) throws Exception {
        disponibilizarCredencial(REFERENCIA_A, VERSAO_NOVA);
        comFabricaSimulada(TENANT_A, nova, () -> {
            gerenciador.rotacionarCredencialTenantAtual();
            return null;
        });
        assertThat(nova.pool).isNotNull();
    }

    private <T> T semNovaAlocacao(long tenantId, Callable<T> operacao) throws Exception {
        try (var configurador = mockStatic(ConfiguradorPoolTenant.class);
                var construcao = mockConstruction(HikariDataSource.class)) {
            try {
                return comTenant(tenantId, operacao);
            } finally {
                configurador.verifyNoInteractions();
                assertThat(construcao.constructed()).isEmpty();
            }
        }
    }

    private <T> T comFabricaSimulada(
            long tenantId, PoolSimulado plano, Callable<T> operacao
    ) throws Exception {
        HikariConfig configuracao = new HikariConfig();
        try (var configurador = mockStatic(ConfiguradorPoolTenant.class);
                var construcao = mockConstruction(
                        HikariDataSource.class,
                        (pool, contextoConstrucao) -> {
                            assertThat(contextoConstrucao.arguments()).hasSize(1);
                            assertThat(contextoConstrucao.arguments().get(0))
                                    .isSameAs(configuracao);
                            assertThat(plano.pool).isNull();
                            prepararPoolSimulado(pool, plano);
                            plano.pool = pool;
                        }
                )) {
            configurador.when(() -> ConfiguradorPoolTenant.configurar(
                    any(MetadadosConexaoTenant.class), any(Properties.class),
                    any(CredencialBancoTenant.class), any(ConfiguradorPoolTenant.Parametros.class)
            )).thenReturn(configuracao);
            configurador.when(() -> ConfiguradorPoolTenant.recursosFisicos(configuracao))
                    .thenReturn(plano.recursos);

            T resultado = comTenant(tenantId, operacao);
            assertThat(construcao.constructed()).hasSizeLessThanOrEqualTo(1);
            return resultado;
        }
    }

    private void prepararPoolSimulado(HikariDataSource pool, PoolSimulado plano)
            throws Exception {
        when(pool.getConnection()).thenAnswer(invocacao -> emprestar(plano));
        when(pool.getHikariPoolMXBean()).thenReturn(plano.indicadores);
        when(plano.indicadores.getActiveConnections())
                .thenAnswer(invocacao -> plano.ativas.get());
        doAnswer(invocacao -> {
            plano.inicioFechamentoNanos.set(System.nanoTime());
            plano.fechamentoHikariIniciado.countDown();
            if (plano.falharFechamento) {
                throw new IllegalStateException("Falha simulada no fechamento.");
            }
            return null;
        }).when(pool).close();
    }

    private Connection emprestar(PoolSimulado plano) throws Exception {
        Connection conexao = mock(Connection.class);
        ConexaoEmprestada emprestimo = new ConexaoEmprestada(plano.ativas);
        doAnswer(invocacao -> {
            emprestimo.devolver();
            return null;
        }).when(conexao).close();

        plano.ativas.incrementAndGet();
        emprestimos.add(emprestimo);
        plano.ultimoEmprestimo.set(conexao);
        return conexao;
    }

    private void registrarTenant(long tenantId, String referencia) {
        when(catalogo.findConnectionMetadataByTenantId(tenantId))
                .thenReturn(Optional.of(new MetadadosConexaoTenant(
                        tenantId, tenantId, SERVIDOR, "mysql.example.test", 3306,
                        "tenant_" + tenantId, referencia, SCHEMA
                )));
    }

    private void disponibilizarCredencial(String referencia, String versao) {
        when(credenciais.resolver(referencia))
                .thenReturn(Optional.of(new CredencialBancoTenant(
                        "usuario-teste", "senha-sintetica", versao
                )));
        when(credenciais.confirmarAutorizacao(referencia, versao)).thenReturn(true);
    }

    private <T> T comTenant(long tenantId, Callable<T> operacao) throws Exception {
        tenantDaChamada.set(tenantId);
        try {
            return operacao.call();
        } finally {
            tenantDaChamada.remove();
        }
    }

    private static void aguardar(CountDownLatch sinal) throws InterruptedException {
        assertThat(sinal.await(PRAZO_VERIFICACAO.toSeconds(), TimeUnit.SECONDS)).isTrue();
    }

    private static final class ConexaoEmprestada {

        private final AtomicInteger ativas;
        private final AtomicBoolean devolvida = new AtomicBoolean();

        private ConexaoEmprestada(AtomicInteger ativas) {
            this.ativas = ativas;
        }

        private void devolver() {
            if (devolvida.compareAndSet(false, true)) {
                ativas.decrementAndGet();
            }
        }
    }

    private static final class PoolSimulado {

        private final RecursosFisicosPool recursos;
        private final HikariPoolMXBean indicadores = mock(HikariPoolMXBean.class);
        private final AtomicInteger ativas = new AtomicInteger();
        private final AtomicReference<Connection> ultimoEmprestimo = new AtomicReference<>();
        private final AtomicLong inicioFechamentoNanos = new AtomicLong();
        private final CountDownLatch fechamentoHikariIniciado = new CountDownLatch(1);

        private HikariDataSource pool;
        private boolean falharFechamento;

        private PoolSimulado(RecursosFisicosPool recursos) {
            this.recursos = recursos;
        }
    }
}
