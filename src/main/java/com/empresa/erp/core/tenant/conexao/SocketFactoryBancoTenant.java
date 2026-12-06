package com.empresa.erp.core.tenant.conexao;

import java.io.Closeable;
import java.io.IOException;
import java.net.InetAddress;
import java.net.Socket;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.util.Properties;
import java.util.concurrent.TimeUnit;

import com.empresa.erp.core.exception.ValidacaoException;
import com.mysql.cj.conf.PropertyKey;
import com.mysql.cj.conf.PropertySet;
import com.mysql.cj.conf.RuntimeProperty;
import com.mysql.cj.log.Log;
import com.mysql.cj.protocol.ServerSession;
import com.mysql.cj.protocol.SocketConnection;
import com.mysql.cj.protocol.SocketFactory;
import com.mysql.cj.protocol.StandardSocketFactory;

/**
 * Abre conexões TCP empresariais somente para endereços previamente
 * autorizados, preservando o ciclo de conexão do Connector/J.
 *
 * <p>Cada abertura física valida o hostname, a porta e todos os endereços da
 * mesma resolução DNS. A conexão TCP utiliza somente um dos endereços dessa
 * resposta já validada. O hostname original permanece no
 * {@link SocketConnection} entregue pelo Connector/J para a validação TLS.</p>
 *
 * <p>O timeout de login começa antes da resolução DNS. A resolução do JDK não
 * oferece timeout por chamada nem pode ser interrompida por esta fábrica; uma
 * demora excessiva é detectada assim que a resolução retorna.</p>
 */
public final class SocketFactoryBancoTenant implements SocketFactory {

    private static final long NANOS_POR_MILISSEGUNDO = 1_000_000L;

    private SocketFactoryTentativa fabricaAtiva;

    /**
     * Cria a fábrica exigida pelo mecanismo de instanciação do Connector/J.
     */
    public SocketFactoryBancoTenant() {
    }

    /**
     * Valida o destino e tenta conectar aos endereços IP autorizados da mesma
     * resolução DNS.
     *
     * @param hostname - Hostname original fornecido pelo Connector/J.
     * @param porta - Porta fornecida pelo Connector/J.
     * @param propriedades - Propriedades da conexão do Connector/J.
     * @param timeoutLogin - Tempo restante para estabelecer o login, em ms.
     * @param <T> - Tipo de conexão retornado pelo driver.
     * @return Socket TCP conectado a um endereço autorizado.
     * @throws IOException Se o destino não puder ser conectado ou um timeout
     *                     for excedido.
     */
    @Override
    public <T extends Closeable> T connect(
            String hostname,
            int porta,
            PropertySet propriedades,
            int timeoutLogin) throws IOException {

        long inicioLoginNanos = System.nanoTime();

        if (propriedades == null) {
            throw new SocketException("Destino de banco não autorizado.");
        }

        Integer timeoutConexao = propriedades
                .getIntegerProperty(PropertyKey.connectTimeout)
                .getValue();

        if (timeoutConexao == null || timeoutConexao <= 0) {
            throw new SocketException("Timeout de conexão inválido.");
        }

        String enderecoLocal = propriedades
                .getStringProperty(PropertyKey.localSocketAddress)
                .getValue();

        if (enderecoLocal != null && !enderecoLocal.isEmpty()) {
            throw new SocketException("Endereço local de conexão não autorizado.");
        }

        String hostProxySocks = propriedades
                .getStringProperty(PropertyKey.socksProxyHost)
                .getValue();

        if (hostProxySocks != null && !hostProxySocks.isEmpty()) {
            throw new SocketException("Proxy de conexão não autorizado.");
        }

        PoliticaDestinoTenant.AutorizacaoSocket autorizacao;

        try {
            autorizacao = PoliticaDestinoTenant.autorizacaoSocket(
                    extrairPropriedadesPolitica(propriedades),
                    hostname,
                    porta);
        } catch (ValidacaoException falha) {
            throw new SocketException("Destino de banco não autorizado.");
        }

        InetAddress[] enderecosResolvidos;

        try {
            enderecosResolvidos =
                    InetAddress.getAllByName(autorizacao.hostname().valor());
        } catch (UnknownHostException falha) {
            throw new SocketException("Destino de banco indisponível.");
        }

        if (timeoutLogin > 0) {
            calcularTempoRestante(
                    timeoutLogin,
                    inicioLoginNanos,
                    "Tempo limite de login excedido.");
        }

        try {
            autorizacao.validarEnderecosResolvidos(enderecosResolvidos);
        } catch (ValidacaoException falha) {
            throw new SocketException("Destino de banco não autorizado.");
        }

        long inicioTentativasTcpNanos = System.nanoTime();

        for (InetAddress endereco : enderecosResolvidos) {
            if (timeoutLogin > 0) {
                calcularTempoRestante(
                        timeoutLogin,
                        inicioLoginNanos,
                        "Tempo limite de login excedido.");
            }

            calcularTempoRestante(
                    timeoutConexao,
                    inicioTentativasTcpNanos,
                    "Tempo total de conexão TCP excedido.");

            SocketFactoryTentativa tentativa =
                    new SocketFactoryTentativa(
                            timeoutConexao,
                            inicioTentativasTcpNanos);

            boolean conectada = false;
            Throwable causaFalha = null;

            try {
                int timeoutLoginRestante = timeoutLogin > 0
                        ? calcularTempoRestante(
                                timeoutLogin,
                                inicioLoginNanos,
                                "Tempo limite de login excedido.")
                        : timeoutLogin;

                T socket = tentativa.connect(
                        endereco.getHostAddress(),
                        porta,
                        propriedades,
                        timeoutLoginRestante);

                calcularTempoRestante(
                        timeoutConexao,
                        inicioTentativasTcpNanos,
                        "Tempo total de conexão TCP excedido.");

                if (timeoutLogin > 0) {
                    calcularTempoRestante(
                            timeoutLogin,
                            inicioLoginNanos,
                            "Tempo limite de login excedido.");
                }

                this.fabricaAtiva = tentativa;
                conectada = true;
                return socket;
            } catch (IOException falha) {
                causaFalha = falha;

                if (timeoutLogin > 0) {
                    calcularTempoRestante(
                            timeoutLogin,
                            inicioLoginNanos,
                            "Tempo limite de login excedido.");
                }

                calcularTempoRestante(
                        timeoutConexao,
                        inicioTentativasTcpNanos,
                        "Tempo total de conexão TCP excedido.");
            } catch (RuntimeException | Error falha) {
                causaFalha = falha;
                throw falha;
            } finally {
                if (!conectada) {
                    fecharSocket(tentativa.socketCriado(), causaFalha);
                }
            }
        }

        throw new SocketException(
                "Não foi possível conectar ao banco autorizado.");
    }

    /**
     * Extrai exclusivamente as propriedades necessárias à validação do destino.
     *
     * @param propriedades - Propriedades recebidas do Connector/J.
     * @return Snapshot contendo somente os cinco campos da política do socket.
     * @throws ValidacaoException Se alguma propriedade necessária estiver ausente.
     */
    private static Properties extrairPropriedadesPolitica(
            PropertySet propriedades) {
        Properties snapshot = new Properties();

        copiarPropriedadePolitica(
                propriedades,
                snapshot,
                PoliticaDestinoTenant.PROPRIEDADE_AMBIENTE);
        copiarPropriedadePolitica(
                propriedades,
                snapshot,
                PoliticaDestinoTenant.PROPRIEDADE_LOOPBACK);
        copiarPropriedadePolitica(
                propriedades,
                snapshot,
                PoliticaDestinoTenant.PROPRIEDADE_HOSTNAME);
        copiarPropriedadePolitica(
                propriedades,
                snapshot,
                PoliticaDestinoTenant.PROPRIEDADE_PORTA);
        copiarPropriedadePolitica(
                propriedades,
                snapshot,
                PoliticaDestinoTenant.PROPRIEDADE_ENDERECOS);

        return snapshot;
    }

    /**
     * Copia uma propriedade de política, rejeitando sua ausência.
     *
     * @param origem - Propriedades do Connector/J.
     * @param destino - Snapshot restrito da política.
     * @param nome - Nome da propriedade obrigatória.
     * @throws ValidacaoException Se a propriedade ou seu valor estiver ausente.
     */
    private static void copiarPropriedadePolitica(
            PropertySet origem,
            Properties destino,
            String nome) {
        RuntimeProperty<String> propriedade = origem.getStringProperty(nome);
        String valor = propriedade == null ? null : propriedade.getValue();

        if (valor == null) {
            throw new ValidacaoException("Destino de banco nao autorizado.");
        }

        destino.setProperty(nome, valor);
    }

    /**
     * Prepara o socket para o handshake, preservando o comportamento do driver.
     *
     * @throws IOException Se não houver conexão ativa ou o handshake falhar.
     */
    @Override
    public void beforeHandshake() throws IOException {
        SocketFactoryTentativa fabrica = exigirFabricaAtiva();

        try {
            fabrica.beforeHandshake();
        } catch (IOException | RuntimeException | Error falha) {
            fecharSocket(fabrica.socketCriado(), falha);
            throw falha;
        }
    }

    /**
     * Executa o handshake TLS nativo do Connector/J.
     *
     * @param conexao - Conexão original do protocolo Connector/J.
     * @param sessaoServidor - Sessão do servidor.
     * @param <T> - Tipo retornado pelo driver.
     * @return Socket TLS negociado pelo Connector/J.
     * @throws IOException Se não houver conexão ativa ou o handshake falhar.
     */
    @Override
    public <T extends Closeable> T performTlsHandshake(
            SocketConnection conexao,
            ServerSession sessaoServidor) throws IOException {

        SocketFactoryTentativa fabrica = exigirFabricaAtiva();

        try {
            return fabrica.performTlsHandshake(conexao, sessaoServidor);
        } catch (IOException | RuntimeException | Error falha) {
            fecharSocket(fabrica.socketCriado(), falha);
            throw falha;
        }
    }

    /**
     * Executa o handshake TLS nativo do Connector/J com seu logger.
     *
     * @param conexao - Conexão original do protocolo Connector/J.
     * @param sessaoServidor - Sessão do servidor.
     * @param log - Logger do Connector/J.
     * @param <T> - Tipo retornado pelo driver.
     * @return Socket TLS negociado pelo Connector/J.
     * @throws IOException Se não houver conexão ativa ou o handshake falhar.
     */
    @Override
    public <T extends Closeable> T performTlsHandshake(
            SocketConnection conexao,
            ServerSession sessaoServidor,
            Log log) throws IOException {

        SocketFactoryTentativa fabrica = exigirFabricaAtiva();

        try {
            return fabrica.performTlsHandshake(conexao, sessaoServidor, log);
        } catch (IOException | RuntimeException | Error falha) {
            fecharSocket(fabrica.socketCriado(), falha);
            throw falha;
        }
    }

    /**
     * Finaliza o handshake usando o comportamento nativo do Connector/J.
     *
     * @throws IOException Se não houver conexão ativa ou a finalização falhar.
     */
    @Override
    public void afterHandshake() throws IOException {
        SocketFactoryTentativa fabrica = exigirFabricaAtiva();

        try {
            fabrica.afterHandshake();
        } catch (IOException | RuntimeException | Error falha) {
            fecharSocket(fabrica.socketCriado(), falha);
            throw falha;
        }
    }

    private SocketFactoryTentativa exigirFabricaAtiva() throws SocketException {
        if (this.fabricaAtiva == null) {
            throw new SocketException("Não há conexão de banco ativa.");
        }

        return this.fabricaAtiva;
    }

    private static int calcularTempoRestante(
            int limiteMillis,
            long inicioNanos,
            String mensagem) throws SocketTimeoutException {

        long restanteNanos = TimeUnit.MILLISECONDS.toNanos(limiteMillis)
                - (System.nanoTime() - inicioNanos);

        if (restanteNanos <= 0) {
            throw new SocketTimeoutException(mensagem);
        }

        long restanteMillis =
                (restanteNanos + NANOS_POR_MILISSEGUNDO - 1)
                        / NANOS_POR_MILISSEGUNDO;

        return (int) Math.max(
                1L,
                Math.min(restanteMillis, Integer.MAX_VALUE));
    }

    private static void fecharSocket(Socket socket, Throwable causa) {
        if (socket == null) {
            return;
        }

        try {
            socket.close();
        } catch (IOException | RuntimeException | Error falhaFechamento) {
            if (causa != null) {
                try {
                    causa.addSuppressed(new IOException("Fechamento do transporte inconclusivo."));
                } catch (RuntimeException | Error falhaDiagnostico) {
                    // Preserva a falha que motivou o fechamento.
                }
            } else if (falhaFechamento instanceof Error erro) {
                throw erro;
            }
        }
    }

    /**
     * Usa a configuração nativa do Connector/J e aplica o orçamento TCP apenas
     * durante a chamada que estabelece a conexão física.
     */
    private static final class SocketFactoryTentativa
            extends StandardSocketFactory {

        private final int timeoutTotalTcpMillis;
        private final long inicioTentativasTcpNanos;
        private Socket socketCriado;
        private boolean socketEntregueAoDriver;
        private boolean estabelecimentoTcpEmAndamento;

        private SocketFactoryTentativa(
                int timeoutTotalTcpMillis,
                long inicioTentativasTcpNanos) {
            this.timeoutTotalTcpMillis = timeoutTotalTcpMillis;
            this.inicioTentativasTcpNanos = inicioTentativasTcpNanos;
        }

        @Override
        public <T extends Closeable> T connect(
                String hostname,
                int porta,
                PropertySet propriedades,
                int timeoutLogin) throws IOException {

            this.socketCriado = RecursosFisicosPool.criarSocketDireto();
            this.estabelecimentoTcpEmAndamento = true;

            try {
                return super.connect(
                        hostname,
                        porta,
                        propriedades,
                        timeoutLogin);
            } finally {
                this.estabelecimentoTcpEmAndamento = false;
            }
        }

        @Override
        protected Socket createSocket(PropertySet propriedades) {
            if (this.socketCriado == null || this.socketEntregueAoDriver) {
                throw new IllegalStateException("Transporte da tentativa física inconsistente.");
            }
            this.socketEntregueAoDriver = true;
            return this.socketCriado;
        }

        @Override
        protected int getRealTimeout(int timeoutEsperado) {
            int timeoutDriver = super.getRealTimeout(timeoutEsperado);

            if (!this.estabelecimentoTcpEmAndamento) {
                return timeoutDriver;
            }

            long restanteNanos =
                    TimeUnit.MILLISECONDS.toNanos(this.timeoutTotalTcpMillis)
                            - (System.nanoTime()
                                    - this.inicioTentativasTcpNanos);

            if (restanteNanos <= 0) {
                return 1;
            }

            long restanteMillis =
                    (restanteNanos + NANOS_POR_MILISSEGUNDO - 1)
                            / NANOS_POR_MILISSEGUNDO;

            return (int) Math.min(timeoutDriver, restanteMillis);
        }

        private Socket socketCriado() {
            return this.socketCriado;
        }
    }
}

