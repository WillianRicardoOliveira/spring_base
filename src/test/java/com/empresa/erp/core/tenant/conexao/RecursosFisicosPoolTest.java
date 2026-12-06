package com.empresa.erp.core.tenant.conexao;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.net.Socket;
import java.net.SocketException;
import java.sql.SQLException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/**
 * Verifica a admissão e o fechamento lógico por geração com sockets
 * desconectados, sem DNS ou I/O de rede.
 *
 * <p>Uma tentativa em curso ou um socket aberto mantém o encerramento
 * inconclusivo. Uma falha nativa no primeiro fechamento não é injetada
 * nesta suíte. Transportes conectados e TLS pertencem à validação integrada.</p>
 */
@Timeout(15)
class RecursosFisicosPoolTest {

    private static final long PRAZO_SEGUNDOS = 5;

    private final ExecutorService trabalhadores = Executors.newFixedThreadPool(2);

    @AfterEach
    void encerrarTrabalhadores() throws InterruptedException {
        trabalhadores.shutdownNow();
        assertThat(trabalhadores.awaitTermination(PRAZO_SEGUNDOS, TimeUnit.SECONDS))
                .isTrue();
    }

    /**
     * Rejeita chamadas sem vínculo e tentativas aninhadas, preservando
     * a associação externa até a conclusão do próprio escopo.
     */
    @Test
    void rejeitaVinculoAusenteOuAninhadoSemRemoverOVinculoExterno() {
        RecursosFisicosPool externa = new RecursosFisicosPool(1);
        RecursosFisicosPool interna = new RecursosFisicosPool(1);

        assertThatThrownBy(RecursosFisicosPool::criarSocketDireto)
                .isInstanceOf(SocketException.class);

        verificarFalhaDaOperacao(externa, falha -> {
            assertThatThrownBy(() -> externa.abrir(() -> {
                throw new AssertionError("A tentativa aninhada não deve executar.");
            })).isInstanceOf(SQLException.class);
            assertThatThrownBy(() -> interna.abrir(() -> {
                throw new AssertionError("A outra geração não deve substituir o vínculo.");
            })).isInstanceOf(SQLException.class);

            interna.selarAdmissao();
            assertThat(interna.encerramentoConfirmado()).isTrue();

            Socket socket = criarSocket();
            assertThat(socket.isConnected()).isFalse();
            assertThatThrownBy(RecursosFisicosPool::criarSocketDireto)
                    .isInstanceOf(SocketException.class);
            fecharSocket(socket);
            throw falha;
        });

        assertThatThrownBy(RecursosFisicosPool::criarSocketDireto)
                .isInstanceOf(SocketException.class);
        externa.selarAdmissao();
        assertThat(externa.encerramentoConfirmado()).isTrue();
    }

    /**
     * O vínculo não é propagado a outra thread. Cada geração mantém
     * capacidade e estado de encerramento independentes.
     */
    @Test
    void isolaGeracoesEThreadsEnquantoHaUmaTentativaAtiva() throws Exception {
        RecursosFisicosPool primeira = new RecursosFisicosPool(1);
        RecursosFisicosPool segunda = new RecursosFisicosPool(1);
        CountDownLatch socketRegistrado = new CountDownLatch(1);
        CountDownLatch liberarPrimeira = new CountDownLatch(1);

        Future<?> tarefa = trabalhadores.submit(() ->
                verificarFalhaDaOperacao(primeira, falha -> {
                    Socket socket = criarSocket();
                    Future<?> outraThread = trabalhadores.submit(() ->
                            assertThatThrownBy(RecursosFisicosPool::criarSocketDireto)
                                    .isInstanceOf(SocketException.class));
                    aguardarTarefa(outraThread);
                    socketRegistrado.countDown();
                    aguardar(liberarPrimeira);
                    assertThat(socket.isClosed()).isFalse();
                    throw falha;
                }));

        try {
            aguardar(socketRegistrado);
            assertThatThrownBy(RecursosFisicosPool::criarSocketDireto)
                    .isInstanceOf(SocketException.class);

            verificarFalhaDaOperacao(segunda, falha -> {
                assertThat(criarSocket().isConnected()).isFalse();
                throw falha;
            });
            segunda.selarAdmissao();
            assertThat(segunda.encerramentoConfirmado()).isTrue();

            primeira.selarAdmissao();
            assertThat(primeira.encerramentoConfirmado()).isFalse();
        } finally {
            liberarPrimeira.countDown();
        }

        tarefa.get(PRAZO_SEGUNDOS, TimeUnit.SECONDS);
        assertThat(primeira.encerramentoConfirmado()).isTrue();
    }

    /**
     * Uma thread reutilizada pode atender outra geração após uma exceção.
     */
    @Test
    void limpaVinculoESocketsAntesDeReutilizarAMesmaThread() throws Exception {
        RecursosFisicosPool primeira = new RecursosFisicosPool(1);
        RecursosFisicosPool segunda = new RecursosFisicosPool(1);

        Future<?> tarefa = trabalhadores.submit(() -> {
            AtomicReference<Socket> socketAnterior = new AtomicReference<>();
            verificarFalhaDaOperacao(primeira, falha -> {
                socketAnterior.set(criarSocket());
                throw falha;
            });
            assertThat(socketAnterior.get().isClosed()).isTrue();
            assertThatThrownBy(RecursosFisicosPool::criarSocketDireto)
                    .isInstanceOf(SocketException.class);

            primeira.selarAdmissao();
            verificarFalhaDaOperacao(segunda, falha -> {
                assertThat(criarSocket()).isNotSameAs(socketAnterior.get());
                assertThat(primeira.encerramentoConfirmado()).isTrue();
                throw falha;
            });

            segunda.selarAdmissao();
            assertThat(segunda.encerramentoConfirmado()).isTrue();
            assertThatThrownBy(RecursosFisicosPool::criarSocketDireto)
                    .isInstanceOf(SocketException.class);
        });

        tarefa.get(PRAZO_SEGUNDOS, TimeUnit.SECONDS);
    }

    /**
     * As duas vagas permanecem ocupadas até as tentativas responsáveis
     * concluírem. Cada limite é observado pela sua própria entrada.
     */
    @Test
    void protegeOsLimitesConcorrentesDeTentativasESockets() throws Exception {
        RecursosFisicosPool recursos = new RecursosFisicosPool(2);
        CountDownLatch socketsRegistrados = new CountDownLatch(2);
        CountDownLatch verificarLimite = new CountDownLatch(1);
        CountDownLatch limitesVerificados = new CountDownLatch(2);
        CountDownLatch liberar = new CountDownLatch(1);

        Runnable ocuparVaga = () -> verificarFalhaDaOperacao(recursos, falha -> {
            criarSocket();
            socketsRegistrados.countDown();
            aguardar(verificarLimite);
            assertThatThrownBy(RecursosFisicosPool::criarSocketDireto)
                    .isInstanceOf(SocketException.class);
            limitesVerificados.countDown();
            aguardar(liberar);
            throw falha;
        });

        Future<?> primeira = trabalhadores.submit(ocuparVaga);
        Future<?> segunda = trabalhadores.submit(ocuparVaga);
        try {
            aguardar(socketsRegistrados);
            assertThatThrownBy(() -> recursos.abrir(() -> {
                throw new AssertionError("Uma terceira tentativa não deve executar.");
            })).isInstanceOf(SQLException.class);

            verificarLimite.countDown();
            aguardar(limitesVerificados);
        } finally {
            verificarLimite.countDown();
            liberar.countDown();
        }

        primeira.get(PRAZO_SEGUNDOS, TimeUnit.SECONDS);
        segunda.get(PRAZO_SEGUNDOS, TimeUnit.SECONDS);
        verificarFalhaDaOperacao(recursos, falha -> {
            criarSocket();
            criarSocket();
            throw falha;
        });
        recursos.selarAdmissao();
        assertThat(recursos.encerramentoConfirmado()).isTrue();
    }

    /**
     * O selo bloqueia novas admissões e preserva o socket da tentativa
     * em andamento até que ela o feche e conclua.
     */
    @Test
    void seloBloqueiaNovosRecursosEAguardaAFinalizacaoDaTentativa() throws Exception {
        RecursosFisicosPool recursos = new RecursosFisicosPool(2);
        AtomicReference<Socket> socketEmUso = new AtomicReference<>();
        CountDownLatch socketRegistrado = new CountDownLatch(1);
        CountDownLatch seloAplicado = new CountDownLatch(1);
        CountDownLatch socketFechado = new CountDownLatch(1);
        CountDownLatch concluirTentativa = new CountDownLatch(1);

        Future<?> tarefa = trabalhadores.submit(() ->
                verificarFalhaDaOperacao(recursos, falha -> {
                    Socket socket = criarSocket();
                    socketEmUso.set(socket);
                    socketRegistrado.countDown();
                    aguardar(seloAplicado);

                    assertThatThrownBy(RecursosFisicosPool::criarSocketDireto)
                            .isInstanceOf(SocketException.class);
                    fecharSocket(socket);
                    socketFechado.countDown();
                    aguardar(concluirTentativa);
                    throw falha;
                }));

        try {
            aguardar(socketRegistrado);
            recursos.selarAdmissao();
            recursos.selarAdmissao();
            assertThat(recursos.encerramentoConfirmado()).isFalse();

            recursos.tentarFecharTransportesRemanescentes();
            assertThat(socketEmUso.get().isClosed()).isFalse();

            seloAplicado.countDown();
            aguardar(socketFechado);
            assertThat(socketEmUso.get().isClosed()).isTrue();
            assertThat(recursos.encerramentoConfirmado()).isFalse();
            verificarAdmissaoSelada(recursos);
        } finally {
            seloAplicado.countDown();
            concluirTentativa.countDown();
        }

        tarefa.get(PRAZO_SEGUNDOS, TimeUnit.SECONDS);
        assertThat(recursos.encerramentoConfirmado()).isTrue();
        recursos.tentarFecharTransportesRemanescentes();
        assertThat(recursos.encerramentoConfirmado()).isTrue();
        verificarAdmissaoSelada(recursos);
    }

    /**
     * Repetir o fechamento não libera a vaga ocupada por outro socket.
     */
    @Test
    void fechamentoRepetidoNaoLiberaVagaDeOutroSocket() {
        RecursosFisicosPool recursos = new RecursosFisicosPool(1);

        verificarFalhaDaOperacao(recursos, falha -> {
            Socket primeiro = criarSocket();
            fecharSocket(primeiro);
            Socket segundo = criarSocket();

            fecharSocket(primeiro);
            assertThat(segundo.isClosed()).isFalse();
            assertThatThrownBy(RecursosFisicosPool::criarSocketDireto)
                    .isInstanceOf(SocketException.class);

            fecharSocket(segundo);
            fecharSocket(segundo);
            assertThat(criarSocket()).isNotSameAs(segundo);
            throw falha;
        });

        assertThat(recursos.encerramentoConfirmado()).isFalse();
        recursos.selarAdmissao();
        assertThat(recursos.encerramentoConfirmado()).isTrue();
    }

    /**
     * Um resultado sem transporte conectado é rejeitado e o socket
     * registrado é fechado antes de a thread poder ser reutilizada.
     */
    @Test
    void rejeitaResultadoSemTransporteConectadoEFechaSocketRegistrado() {
        RecursosFisicosPool recursos = new RecursosFisicosPool(1);
        AtomicReference<Socket> socket = new AtomicReference<>();

        assertThatThrownBy(() -> recursos.abrir(() -> {
            socket.set(criarSocket());
            return new Object();
        })).isInstanceOf(SQLException.class);

        assertThat(socket.get()).isNotNull();
        assertThat(socket.get().isClosed()).isTrue();
        assertThatThrownBy(RecursosFisicosPool::criarSocketDireto)
                .isInstanceOf(SocketException.class);
        recursos.selarAdmissao();
        assertThat(recursos.encerramentoConfirmado()).isTrue();
    }

    private static void verificarAdmissaoSelada(RecursosFisicosPool recursos) {
        assertThatThrownBy(() -> recursos.abrir(() -> {
            throw new AssertionError("A admissão selada não deve reabrir.");
        })).isInstanceOf(SQLException.class);
    }

    private static void verificarFalhaDaOperacao(
            RecursosFisicosPool recursos, OperacaoComFalha operacao
    ) {
        SQLException esperada = new SQLException("Falha sintética da abertura.");
        SQLException recebida = assertThrows(SQLException.class,
                () -> recursos.abrir(() -> {
                    operacao.executar(esperada);
                    throw new AssertionError("A operação deveria lançar a falha sintética.");
                }));
        assertSame(esperada, recebida);
    }

    private static Socket criarSocket() {
        try {
            return RecursosFisicosPool.criarSocketDireto();
        } catch (SocketException falha) {
            throw new AssertionError("A vaga deveria estar disponível.", falha);
        }
    }

    private static void fecharSocket(Socket socket) {
        try {
            socket.close();
        } catch (IOException falha) {
            throw new AssertionError("O fechamento lógico deveria ser confirmado.", falha);
        }
    }

    private static void aguardar(CountDownLatch sinal) {
        try {
            assertThat(sinal.await(PRAZO_SEGUNDOS, TimeUnit.SECONDS)).isTrue();
        } catch (InterruptedException interrupcao) {
            Thread.currentThread().interrupt();
            throw new AssertionError("Espera de teste interrompida.", interrupcao);
        }
    }

    private static void aguardarTarefa(Future<?> tarefa) {
        try {
            tarefa.get(PRAZO_SEGUNDOS, TimeUnit.SECONDS);
        } catch (InterruptedException interrupcao) {
            Thread.currentThread().interrupt();
            throw new AssertionError("Espera pela outra thread interrompida.", interrupcao);
        } catch (java.util.concurrent.ExecutionException
                | java.util.concurrent.TimeoutException falha) {
            throw new AssertionError("A outra thread não confirmou o isolamento.", falha);
        }
    }

    @FunctionalInterface
    private interface OperacaoComFalha {

        void executar(SQLException falha) throws SQLException;
    }
}
