package com.empresa.erp.core.tenant.conexao;

import java.io.IOException;
import java.net.Proxy;
import java.net.Socket;
import java.net.SocketException;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Controla tentativas e sockets TCP admitidos por uma geração de pool.
 *
 * <p>O fechamento confirmado é lógico, conforme o contrato de Socket.close().
 * A liberação do descritor nativo pode ser diferida. A sessão MySQL e um
 * eventual rollback podem continuar no servidor após o fechamento local.
 * Os limites do servidor e a margem de capacidade cobrem essa sobreposição.
 * A baixa da reserva exige também a conclusão da tarefa de encerramento do
 * HikariCP, quando houver pool.</p>
 */
final class RecursosFisicosPool {

    private static final ThreadLocal<Tentativa> VINCULO_ATUAL = new ThreadLocal<>();

    private final Object lock = new Object();
    private final int capacidadeMaxima;
    private final Set<SocketRastreado> socketsPendentes = new HashSet<>();

    private boolean admissaoSelada;
    private int tentativasEmAndamento;

    /**
     * Cria o controle de uma geração.
     *
     * @param capacidadeMaxima - Limite de sockets admitidos simultaneamente.
     */
    RecursosFisicosPool(int capacidadeMaxima) {
        if (capacidadeMaxima <= 0) {
            throw new IllegalArgumentException("Capacidade física inválida.");
        }
        this.capacidadeMaxima = capacidadeMaxima;
    }

    /**
     * Vincula a tentativa durante a abertura síncrona pelo driver.
     * O DataSource deve fixar a fábrica que registra todos os transportes.
     *
     * @param abertura - Chamada síncrona ao driver.
     * @param <T> - Tipo do resultado da abertura.
     * @return Resultado do driver após verificar o transporte registrado.
     * @throws SQLException Se a admissão ou a abertura falhar.
     */
    <T> T abrir(Abertura<T> abertura) throws SQLException {
        Objects.requireNonNull(abertura, "A operação de abertura é obrigatória.");
        if (VINCULO_ATUAL.get() != null) {
            throw new SQLException("Vínculo de conexão física já ativo.");
        }

        Tentativa tentativa = new Tentativa(this);
        Throwable falhaPrincipal = null;
        boolean tentativaRegistrada = false;
        try {
            synchronized (lock) {
                if (admissaoSelada || tentativasEmAndamento >= capacidadeMaxima) {
                    throw new SQLException("Admissão de conexão física indisponível.");
                }
                tentativasEmAndamento++;
                tentativaRegistrada = true;
            }

            VINCULO_ATUAL.set(tentativa);
            T resultado = abertura.executar();
            if (resultado == null || !possuiUmTransporteConectado(tentativa)) {
                throw new SQLException("Transporte da conexão física inconsistente.");
            }
            return resultado;
        } catch (SQLException | RuntimeException | Error falha) {
            falhaPrincipal = falha;
            throw falha;
        } finally {
            VINCULO_ATUAL.remove();
            if (tentativaRegistrada) {
                finalizarTentativa(tentativa, falhaPrincipal);
            }
        }
    }

    /**
     * Registra um socket direto antes de sua configuração ou conexão.
     *
     * @return Socket TCP desconectado e vinculado à tentativa atual.
     * @throws SocketException Se não houver vínculo, admissão ou vaga.
     */
    static Socket criarSocketDireto() throws SocketException {
        Tentativa tentativa = VINCULO_ATUAL.get();
        if (tentativa == null) {
            VINCULO_ATUAL.remove();
            throw new SocketException("Vínculo de conexão física ausente.");
        }
        return tentativa.recursos.registrarSocket(tentativa);
    }

    /**
     * Impede novas tentativas e a admissão de sockets por tentativas em curso.
     */
    void selarAdmissao() {
        synchronized (lock) {
            admissaoSelada = true;
        }
    }

    /**
     * Confirma o encerramento lógico dos transportes da geração.
     *
     * @return {@code true} se a admissão estiver selada, todas as tentativas
     *         tiverem terminado e todos os sockets tiverem fechamento
     *         confirmado. Falhas ou fechamentos em curso mantêm a reserva.
     */
    boolean encerramentoConfirmado() {
        synchronized (lock) {
            return admissaoSelada
                    && tentativasEmAndamento == 0
                    && socketsPendentes.isEmpty();
        }
    }

    /**
     * Solicita o fechamento dos sockets remanescentes de uma geração selada.
     * O chamador executa esta operação no executor de encerramento, depois
     * da chamada ao fechamento do pool, quando houver.
     *
     * @throws IOException Se algum fechamento ficar inconclusivo.
     */
    void tentarFecharTransportesRemanescentes() throws IOException {
        List<SocketRastreado> pendentes;
        synchronized (lock) {
            if (!admissaoSelada || tentativasEmAndamento != 0) {
                return;
            }
            pendentes = new ArrayList<>(socketsPendentes);
        }

        boolean falhou = false;
        for (SocketRastreado socket : pendentes) {
            try {
                socket.close();
            } catch (IOException | RuntimeException falha) {
                falhou = true;
            }
        }
        if (falhou) {
            throw new IOException("Fechamento de transporte inconclusivo.");
        }
    }

    private Socket registrarSocket(Tentativa tentativa) throws SocketException {
        synchronized (lock) {
            if (admissaoSelada || socketsPendentes.size() >= capacidadeMaxima) {
                throw new SocketException("Vaga de conexão física indisponível.");
            }
            SocketRastreado socket = new SocketRastreado(tentativa);
            socketsPendentes.add(socket);
            return socket;
        }
    }

    private boolean possuiUmTransporteConectado(Tentativa tentativa) {
        List<SocketRastreado> pendentes = listarSocketsDaTentativa(tentativa);
        return pendentes.size() == 1 && pendentes.get(0).estaConectadoEAberto();
    }

    private List<SocketRastreado> listarSocketsDaTentativa(Tentativa tentativa) {
        synchronized (lock) {
            List<SocketRastreado> pendentes = new ArrayList<>();
            for (SocketRastreado socket : socketsPendentes) {
                if (socket.tentativa == tentativa) {
                    pendentes.add(socket);
                }
            }
            return pendentes;
        }
    }

    private void finalizarTentativa(Tentativa tentativa, Throwable principal) {
        try {
            if (principal != null) {
                for (SocketRastreado socket : listarSocketsDaTentativa(tentativa)) {
                    try {
                        socket.close();
                    } catch (IOException | RuntimeException | Error falha) {
                        registrarFalhaSecundaria(
                                principal, "Falha ao fechar transporte da tentativa."
                        );
                    }
                }
            }
        } catch (RuntimeException | Error falhaLimpeza) {
            if (principal == null) {
                throw falhaLimpeza;
            }
            registrarFalhaSecundaria(principal, "Falha na limpeza da tentativa.");
        } finally {
            try {
                concluirTentativa(tentativa);
            } catch (RuntimeException | Error falhaConclusao) {
                if (principal == null) {
                    throw falhaConclusao;
                }
                registrarFalhaSecundaria(principal, "Falha ao concluir tentativa.");
            }
        }
    }

    private void concluirTentativa(Tentativa tentativa) {
        synchronized (lock) {
            for (SocketRastreado socket : socketsPendentes) {
                if (socket.tentativa == tentativa) {
                    socket.tentativa = null;
                }
            }
            tentativasEmAndamento--;
        }
    }

    private static void registrarFalhaSecundaria(Throwable principal, String mensagem) {
        try {
            principal.addSuppressed(new IllegalStateException(mensagem));
        } catch (RuntimeException | Error falhaDiagnostico) {
            // O diagnóstico não pode substituir a falha principal.
        }
    }

    @FunctionalInterface
    interface Abertura<T> {

        T executar() throws SQLException;
    }

    private record Tentativa(RecursosFisicosPool recursos) {
    }

    private enum EstadoFechamento {
        ABERTO,
        FECHANDO,
        FECHADO_LOGICAMENTE,
        INCONCLUSIVO
    }

    private final class SocketRastreado extends Socket {

        private final AtomicReference<EstadoFechamento> estadoFechamento =
                new AtomicReference<>(EstadoFechamento.ABERTO);

        // Protegido pelo lock da geração.
        private Tentativa tentativa;

        private SocketRastreado(Tentativa tentativa) {
            super(Proxy.NO_PROXY);
            this.tentativa = tentativa;
        }

        private boolean estaConectadoEAberto() {
            return isConnected() && estadoFechamento.get() == EstadoFechamento.ABERTO;
        }

        @Override
        public void close() throws IOException {
            if (!estadoFechamento.compareAndSet(
                    EstadoFechamento.ABERTO, EstadoFechamento.FECHANDO)) {
                if (estadoFechamento.get() == EstadoFechamento.FECHADO_LOGICAMENTE) {
                    return;
                }
                throw new IOException("Fechamento do transporte ainda não confirmado.");
            }

            try {
                super.close();
                synchronized (lock) {
                    tentativa = null;
                    socketsPendentes.remove(this);
                    estadoFechamento.set(EstadoFechamento.FECHADO_LOGICAMENTE);
                }
            } catch (IOException | RuntimeException | Error falha) {
                estadoFechamento.set(EstadoFechamento.INCONCLUSIVO);
                throw falha;
            }
        }
    }
}
