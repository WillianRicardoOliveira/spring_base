package com.empresa.erp.core.tenant.conexao;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import com.empresa.erp.core.exception.ValidacaoException;
import com.zaxxer.hikari.HikariDataSource;

/**
 * Verifica a limpeza de uma candidata que já usou MySQL real e só conclui
 * a criação depois de esgotado o prazo de desligamento do chamador.
 */
@EnabledIfSystemProperty(named = "dpt.mysql.gerenciador.candidata-tardia", matches = "true")
@Timeout(90)
@org.junit.jupiter.api.Tag("integracao-externa")
class GerenciadorPoolsTenantMySqlCandidataTardiaIntegrationTest {

    private static final Duration PRAZO_ENCERRAMENTO = Duration.ofMillis(500);

    @Test
    void rejeitaPublicacaoTardiaEConciliaEncerramentoAposConfirmacao() throws Exception {
        org.junit.jupiter.api.Assumptions.abort("Integração externa desabilitada até a validação do isolamento.");

        GerenciadorPoolsTenantMySqlFixture.verificarResolucaoLocal();
        var fixture = new GerenciadorPoolsTenantMySqlFixture();
        var candidata = new AtomicReference<HikariDataSource>();
        CountDownLatch candidataValidada = new CountDownLatch(1);
        CountDownLatch liberarCandidata = new CountDownLatch(1);
        CountDownLatch tentativaRegistrada = new CountDownLatch(1);
        CountDownLatch liberarTentativa = new CountDownLatch(1);

        var gerenciador = fixture.gerenciador(
                Duration.ofMillis(300), PRAZO_ENCERRAMENTO,
                (pool, banco) -> {
                    assertThat(banco).isEqualTo(GerenciadorPoolsTenantMySqlFixture.BANCO_A);
                    try (Connection conexao = pool.getConnection()) {
                        GerenciadorPoolsTenantMySqlFixture.verificarSessao(
                                conexao, 1L, GerenciadorPoolsTenantMySqlFixture.USUARIO_A
                        );
                    }

                    // A conexão real já foi devolvida, e a publicação segue bloqueada.
                    assertThat(pool.getHikariPoolMXBean().getActiveConnections()).isZero();
                    candidata.set(pool);
                    candidataValidada.countDown();
                    GerenciadorPoolsTenantMySqlFixture.aguardar(liberarCandidata);
                }
        );
        ExecutorService executor = Executors.newFixedThreadPool(2);

        try {
            var criacao = executor.submit(() -> assertThrows(
                    ValidacaoException.class, () -> fixture.rotacionar(gerenciador)
            ));
            GerenciadorPoolsTenantMySqlFixture.aguardar(candidataValidada);
            HikariDataSource pool = candidata.get();
            assertThat(pool.isClosed()).isFalse();
            assertThat(pool.getMaximumPoolSize()).isEqualTo(1);
            var recursos = ConfiguradorPoolTenant.recursosFisicos(pool);

            // A sentinela ocupa somente a cota de tentativas do controle físico.
            // Não registra socket e é admitida antes de encerrar ou selar a candidata.
            SQLException sentinela = new SQLException("Fim da tentativa de teste.");
            var tentativa = executor.submit(() -> assertThrows(SQLException.class,
                    () -> recursos.abrir(() -> {
                        tentativaRegistrada.countDown();
                        try {
                            GerenciadorPoolsTenantMySqlFixture.aguardar(liberarTentativa);
                        } catch (InterruptedException interrupcao) {
                            Thread.currentThread().interrupt();
                            throw new SQLException("Tentativa de teste interrompida.");
                        }
                        throw sentinela;
                    })
            ));
            GerenciadorPoolsTenantMySqlFixture.aguardar(tentativaRegistrada);

            long inicio = System.nanoTime();
            assertThat(gerenciador.encerrar()).isFalse();
            assertThat(System.nanoTime() - inicio)
                    .isGreaterThanOrEqualTo(PRAZO_ENCERRAMENTO.toNanos());
            assertThat(criacao.isDone()).isFalse();
            assertThat(pool.isClosed()).isFalse();
            assertThrows(IllegalStateException.class, () -> fixture.obter(gerenciador, 2L));

            liberarCandidata.countDown();
            criacao.get(15, TimeUnit.SECONDS);
            await().atMost(GerenciadorPoolsTenantMySqlFixture.PRAZO).until(pool::isClosed);

            // O sinal de início do Hikari não comprova a baixa da reserva.
            assertThat(recursos.encerramentoConfirmado()).isFalse();
            assertThat(tentativa.isDone()).isFalse();
            assertThat(gerenciador.encerrar()).isFalse();

            liberarTentativa.countDown();
            assertSame(sentinela, tentativa.get(15, TimeUnit.SECONDS));

            await().atMost(GerenciadorPoolsTenantMySqlFixture.PRAZO)
                    .until(gerenciador::encerrar);
            assertThat(recursos.encerramentoConfirmado()).isTrue();
            assertThat(gerenciador.encerrar()).isTrue();
        } finally {
            liberarCandidata.countDown();
            liberarTentativa.countDown();
            try {
                GerenciadorPoolsTenantMySqlFixture.encerrarExecutor(executor);
            } finally {
                GerenciadorPoolsTenantMySqlFixture.aguardarEncerramento(gerenciador);
            }
        }
    }
}
