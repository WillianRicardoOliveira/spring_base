package com.empresa.erp.core.tenant.conexao;

import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.file.FileSystemNotFoundException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import java.util.Properties;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.empresa.erp.core.exception.ValidacaoException;
import com.mysql.cj.jdbc.MysqlDataSource;
import com.zaxxer.hikari.HikariConfig;

/**
 * Configura as propriedades JDBC e os limites de um pool HikariCP para tenant.
 *
 * <p>Não recupera credenciais, não cria conexões e não gerencia o ciclo de vida
 * dos pools. Recebe um snapshot de destino previamente produzido pela política
 * confiável e o associa exclusivamente ao DataSource deste pool.</p>
 */
final class ConfiguradorPoolTenant {

    private static final long PISO_TIMEOUT_HIKARI_MS = 250L;
    private static final long TEMPO_MINIMO_IDLE_MS = 10_000L;
    private static final long TEMPO_MINIMO_MAX_LIFETIME_MS = 30_000L;

    private static final String SSL_MODE = "VERIFY_IDENTITY";
    private static final String LOGGER_CONNECTOR_J =
            "com.mysql.cj.log.Slf4JLogger";

    private static final String TIPO_TRUSTSTORE_JKS = "JKS";
    private static final String TIPO_TRUSTSTORE_PKCS12 = "PKCS12";

    private static final String PROPRIEDADE_SOCKET_FACTORY =
            "socketFactory";
    private static final String PROPRIEDADE_VERSOES_TLS =
            "tlsVersions";

    private static final Set<String> PROPRIEDADES_POLITICA_DESTINO =
            Set.of(
                    PoliticaDestinoTenant.PROPRIEDADE_SERVIDOR_ID,
                    PoliticaDestinoTenant.PROPRIEDADE_AMBIENTE,
                    PoliticaDestinoTenant.PROPRIEDADE_LOOPBACK,
                    PoliticaDestinoTenant.PROPRIEDADE_HOSTNAME,
                    PoliticaDestinoTenant.PROPRIEDADE_PORTA,
                    PoliticaDestinoTenant.PROPRIEDADE_ENDERECOS
            );

    private static final Set<String> PROPRIEDADES_SOCKET_FACTORY =
            Set.of(
                    PoliticaDestinoTenant.PROPRIEDADE_AMBIENTE,
                    PoliticaDestinoTenant.PROPRIEDADE_LOOPBACK,
                    PoliticaDestinoTenant.PROPRIEDADE_HOSTNAME,
                    PoliticaDestinoTenant.PROPRIEDADE_PORTA,
                    PoliticaDestinoTenant.PROPRIEDADE_ENDERECOS
            );

    private static final Set<String> VERSOES_TLS_PERMITIDAS =
            Set.of("TLSv1.2", "TLSv1.3");

    private ConfiguradorPoolTenant() {
    }

    /**
     * Configura o Connector/J e o HikariCP sem criar uma conexão ou pool.
     *
     * @param metadados - Metadados centrais previamente validados.
     * @param politicaDestino - Snapshot confiável vinculado ao servidor autorizado.
     * @param credencial - Credencial operacional obtida após a pré-validação do destino.
     * @param parametros - Parâmetros externalizados do pool e do truststore.
     * @return Configuração HikariCP pronta para o gerenciador de pools.
     * @throws ValidacaoException Se os parâmetros, o destino ou a política de logging forem inválidos.
     */
    static HikariConfig configurar(
            MetadadosConexaoTenant metadados,
            Properties politicaDestino,
            CredencialBancoTenant credencial,
            Parametros parametros
    ) {
        if (metadados == null || credencial == null || parametros == null) {
            throw new ValidacaoException(
                    "Configuracao da conexao do tenant invalida."
            );
        }

        Properties snapshotValidado =
                validarECopiarPoliticaDestino(
                        politicaDestino,
                        metadados
                );

        validarPoliticaLogging();
        validarPropriedadesGlobaisHikari();

        MysqlDataSource dataSource =
                criarDataSource(
                        metadados,
                        snapshotValidado,
                        credencial,
                        parametros
                );

        HikariConfig configuracao = new HikariConfig();
        configuracao.setDataSource(dataSource);
        configuracao.setMaximumPoolSize(parametros.tamanhoMaximoPool());
        configuracao.setMinimumIdle(parametros.minimumIdle());
        configuracao.setConnectionTimeout(
                parametros.connectionTimeoutMs()
        );
        configuracao.setValidationTimeout(
                parametros.validationTimeoutMs()
        );
        configuracao.setIdleTimeout(parametros.idleTimeoutMs());
        configuracao.setMaxLifetime(parametros.maxLifetimeMs());
        configuracao.setKeepaliveTime(parametros.keepaliveTimeMs());
        configuracao.setInitializationFailTimeout(
                parametros.initializationFailTimeoutMs()
        );
        configuracao.setAutoCommit(true);
        configuracao.setReadOnly(false);
        configuracao.setRegisterMbeans(false);

        return configuracao;
    }

    private static Properties validarECopiarPoliticaDestino(
            Properties recebidas,
            MetadadosConexaoTenant metadados
    ) {
        if (recebidas == null
                || recebidas.size() != PROPRIEDADES_POLITICA_DESTINO.size()
                || !recebidas.keySet().equals(PROPRIEDADES_POLITICA_DESTINO)) {
            throw new ValidacaoException(
                    "Destino de banco nao autorizado."
            );
        }

        long servidorBancoId;
        try {
            String valorId = recebidas.getProperty(
                    PoliticaDestinoTenant.PROPRIEDADE_SERVIDOR_ID
            );
            if (valorId == null || valorId.isBlank()) {
                throw new NumberFormatException();
            }
            servidorBancoId = Long.parseLong(valorId);
        } catch (NumberFormatException excecao) {
            throw new ValidacaoException(
                    "Destino de banco nao autorizado."
            );
        }

        if (servidorBancoId <= 0
                || !Long.valueOf(servidorBancoId)
                        .equals(metadados.servidorBancoId())) {
            throw new ValidacaoException(
                    "Destino de banco nao autorizado."
            );
        }

        Properties snapshot = new Properties();
        for (String nome : PROPRIEDADES_SOCKET_FACTORY) {
            String valor = recebidas.getProperty(nome);
            if (valor == null) {
                throw new ValidacaoException(
                        "Destino de banco nao autorizado."
                );
            }
            snapshot.setProperty(nome, valor);
        }

        PoliticaDestinoTenant.autorizacaoSocket(
                snapshot,
                metadados.hostname().valor(),
                metadados.porta()
        );

        return snapshot;
    }

    /**
     * Recupera o controle físico antes da construção do pool.
     *
     * @param configuracao - Configuração produzida por este configurador.
     * @return Controle físico exclusivo do DataSource configurado.
     */
    static RecursosFisicosPool recursosFisicos(HikariConfig configuracao) {
        if (configuracao == null
                || !(configuracao.getDataSource() instanceof DataSourceComPolitica fonte)) {
            throw new IllegalArgumentException("Configuração de pool incompatível.");
        }
        return fonte.recursosFisicos;
    }

    private static MysqlDataSource criarDataSource(
            MetadadosConexaoTenant metadados,
            Properties politicaDestino,
            CredencialBancoTenant credencial,
            Parametros parametros
    ) {
        DataSourceComPolitica dataSource =
                new DataSourceComPolitica(
                        politicaDestino,
                        String.join(",", parametros.versoesTls()),
                        parametros.tamanhoMaximoPool()
                );
        dataSource.setServerName(metadados.hostname().valor());
        dataSource.setPort(metadados.porta());
        dataSource.setDatabaseName(metadados.nomeBanco().valor());
        dataSource.setUser(credencial.usuario());
        dataSource.setPassword(credencial.senha());

        try {
            dataSource.setConnectTimeout(
                    parametros.timeoutConexaoJdbcMs()
            );
            dataSource.setSocketTimeout(
                    parametros.timeoutSocketJdbcMs()
            );

            dataSource.setDnsSrv(false);
            dataSource.setCreateDatabaseIfNotExist(false);
            dataSource.setAutoReconnect(false);
            dataSource.setTcpKeepAlive(true);

            dataSource.setSslMode(SSL_MODE);
            dataSource.setTrustCertificateKeyStoreUrl(
                    parametros.truststoreUri()
            );
            dataSource.setTrustCertificateKeyStoreType(
                    parametros.truststoreTipo()
            );
            dataSource.setTrustCertificateKeyStorePassword(
                    parametros.truststoreSenha()
            );
            dataSource.setFallbackToSystemTrustStore(false);

            dataSource.setAllowPublicKeyRetrieval(false);
            dataSource.setTraceProtocol(false);
            dataSource.setEnablePacketDebug(false);
            dataSource.setAutoSlowLog(false);
            dataSource.setProfileSQL(false);
            dataSource.setLogSlowQueries(false);
            dataSource.setParanoid(true);
            dataSource.setLogger(LOGGER_CONNECTOR_J);
        } catch (SQLException excecao) {
            throw new IllegalStateException(
                    "Connector/J rejeitou a configuracao do tenant "
                            + "(SQLState=" + excecao.getSQLState()
                            + ", codigo=" + excecao.getErrorCode() + ")."
            );
        }

        return dataSource;
    }

    /**
     * Revalida os níveis de log imediatamente antes da criação do pool.
     *
     * @throws ValidacaoException Se DEBUG ou TRACE estiver habilitado.
     */
    static void validarPoliticaLogging() {
        Logger hikariConfig = LoggerFactory.getLogger(HikariConfig.class);
        Logger mysql = LoggerFactory.getLogger("MySQL");

        if (hikariConfig.isDebugEnabled()
                || hikariConfig.isTraceEnabled()
                || mysql.isDebugEnabled()
                || mysql.isTraceEnabled()) {
            throw new ValidacaoException(
                    "Politica de logging incompativel com pools de tenant."
            );
        }
    }

    private static void validarPropriedadesGlobaisHikari() {
        if (System.getProperty("hikaricp.configurationFile") != null
                || System.getProperty(
                        "com.zaxxer.hikari.timeoutMs.floor"
                ) != null) {
            throw new ValidacaoException(
                    "Propriedade global HikariCP nao autorizada."
            );
        }
    }

    private static String validarTruststoreUri(String valor) {
        if (valor == null || valor.isBlank()) {
            throw new ValidacaoException("URI do truststore invalida.");
        }

        final URI uri;
        try {
            uri = new URI(valor);
        } catch (URISyntaxException excecao) {
            throw new ValidacaoException("URI do truststore invalida.");
        }

        String caminhoUri = uri.getPath();
        if (!uri.isAbsolute()
                || uri.isOpaque()
                || !"file".equalsIgnoreCase(uri.getScheme())
                || uri.getRawAuthority() != null
                || uri.getUserInfo() != null
                || uri.getQuery() != null
                || uri.getFragment() != null
                || caminhoUri == null
                || caminhoUri.isBlank()
                || caminhoUri.startsWith("//")
                || caminhoUri.indexOf('\\') >= 0) {
            throw new ValidacaoException(
                    "URI do truststore deve indicar arquivo local."
            );
        }

        try {
            Path caminhoReal = Path.of(uri).toRealPath();
            String caminhoResolvido = caminhoReal.toString();

            if (!caminhoReal.isAbsolute()
                    || caminhoReal.getFileName() == null
                    || caminhoResolvido.startsWith("\\\\")
                    || caminhoResolvido.startsWith("//")
                    || !Files.isRegularFile(caminhoReal)
                    || !Files.isReadable(caminhoReal)) {
                throw new ValidacaoException(
                        "Caminho local do truststore invalido."
                );
            }

            URI uriReal = caminhoReal.toUri();
            if (!uriReal.isAbsolute()
                    || uriReal.isOpaque()
                    || !"file".equalsIgnoreCase(uriReal.getScheme())
                    || uriReal.getRawAuthority() != null) {
                throw new ValidacaoException(
                        "Caminho local do truststore invalido."
                );
            }

            return uriReal.toASCIIString();
        } catch (IOException
                | InvalidPathException
                | FileSystemNotFoundException excecao) {
            throw new ValidacaoException(
                    "Caminho local do truststore invalido."
            );
        }
    }

    private static void validarParametros(
            int tamanhoMaximoPool,
            Integer minimumIdle,
            long connectionTimeoutMs,
            long validationTimeoutMs,
            Long idleTimeoutMs,
            long maxLifetimeMs,
            Long keepaliveTimeMs,
            long initializationFailTimeoutMs,
            int timeoutConexaoJdbcMs,
            int timeoutSocketJdbcMs,
            List<String> versoesTls,
            String truststoreTipo,
            String truststoreSenha
    ) {
        boolean versoesTlsInvalidas =
                versoesTls == null
                || versoesTls.isEmpty()
                || versoesTls.stream().anyMatch(
                        versao -> versao == null
                                || !VERSOES_TLS_PERMITIDAS.contains(versao)
                )
                || versoesTls.stream().distinct().count()
                        != versoesTls.size();

        boolean truststoreInvalido =
                !(TIPO_TRUSTSTORE_JKS.equals(truststoreTipo)
                        || TIPO_TRUSTSTORE_PKCS12.equals(truststoreTipo))
                || truststoreSenha == null
                || truststoreSenha.isBlank();

        boolean poolInvalido =
                tamanhoMaximoPool < 1
                || minimumIdle < 0
                || minimumIdle > tamanhoMaximoPool
                || connectionTimeoutMs < PISO_TIMEOUT_HIKARI_MS
                || validationTimeoutMs < PISO_TIMEOUT_HIKARI_MS
                || validationTimeoutMs >= connectionTimeoutMs
                || idleTimeoutMs < 0
                || maxLifetimeMs < TEMPO_MINIMO_MAX_LIFETIME_MS
                || keepaliveTimeMs < 0
                || (keepaliveTimeMs > 0
                        && keepaliveTimeMs
                                < TEMPO_MINIMO_MAX_LIFETIME_MS)
                || (keepaliveTimeMs > 0
                        && keepaliveTimeMs >= maxLifetimeMs)
                || initializationFailTimeoutMs <= 0
                || timeoutConexaoJdbcMs <= 0
                || timeoutSocketJdbcMs <= 0;

        boolean idleIncompativelComPoolFixo =
                minimumIdle == tamanhoMaximoPool
                && idleTimeoutMs != 0;

        boolean idleInvalidoParaPoolVariavel =
                minimumIdle < tamanhoMaximoPool
                && idleTimeoutMs != 0
                && (idleTimeoutMs < TEMPO_MINIMO_IDLE_MS
                        || idleTimeoutMs > maxLifetimeMs - 1_000L);

        if (versoesTlsInvalidas
                || truststoreInvalido
                || poolInvalido
                || idleIncompativelComPoolFixo
                || idleInvalidoParaPoolVariavel) {
            throw new ValidacaoException(
                    "Parametros do pool, TLS ou truststore invalidos."
            );
        }
    }

    /**
     * Mantém os parâmetros externalizados do pool e do truststore.
     *
     * @param tamanhoMaximoPool - Limite máximo de conexões.
     * @param minimumIdle - Quantidade mínima de conexões ociosas.
     * @param connectionTimeoutMs - Espera máxima por uma conexão do pool.
     * @param validationTimeoutMs - Tempo máximo de validação de conexão.
     * @param idleTimeoutMs - Tempo de ociosidade; zero desabilita a remoção.
     * @param maxLifetimeMs - Vida máxima finita de cada conexão.
     * @param keepaliveTimeMs - Intervalo de keepalive; zero desabilita a função.
     * @param initializationFailTimeoutMs - Limite para a conexão inicial.
     * @param timeoutConexaoJdbcMs - Timeout JDBC de conexão, em milissegundos.
     * @param timeoutSocketJdbcMs - Timeout JDBC de socket, em milissegundos.
     * @param versoesTls - Versões TLS permitidas pelo ambiente.
     * @param truststoreUri - URI `file:` absoluta do truststore local.
     * @param truststoreTipo - Tipo JKS ou PKCS12.
     * @param truststoreSenha - Senha externalizada para verificar a integridade.
     */
    record Parametros(
            int tamanhoMaximoPool,
            Integer minimumIdle,
            long connectionTimeoutMs,
            long validationTimeoutMs,
            Long idleTimeoutMs,
            long maxLifetimeMs,
            Long keepaliveTimeMs,
            long initializationFailTimeoutMs,
            int timeoutConexaoJdbcMs,
            int timeoutSocketJdbcMs,
            List<String> versoesTls,
            String truststoreUri,
            String truststoreTipo,
            String truststoreSenha
    ) {
        /**
         * Valida os valores recebidos antes da atribuição aos atributos.
         *
         * @throws ValidacaoException Se algum parâmetro for inválido.
         */
        Parametros {
            if (minimumIdle == null || idleTimeoutMs == null
                    || keepaliveTimeMs == null) {
                throw new ValidacaoException(
                        "Parametros do pool, TLS ou truststore invalidos."
                );
            }

            validarParametros(
                    tamanhoMaximoPool,
                    minimumIdle,
                    connectionTimeoutMs,
                    validationTimeoutMs,
                    idleTimeoutMs,
                    maxLifetimeMs,
                    keepaliveTimeMs,
                    initializationFailTimeoutMs,
                    timeoutConexaoJdbcMs,
                    timeoutSocketJdbcMs,
                    versoesTls,
                    truststoreTipo,
                    truststoreSenha
            );

            truststoreUri = validarTruststoreUri(truststoreUri);
            versoesTls = List.copyOf(versoesTls);
        }

        /**
         * Retorna uma representação redigida dos parâmetros.
         *
         * @return Representação sem caminhos ou valores operacionais.
         */
        @Override
        public String toString() {
            return "Parametros[conteudo=REDACTED]";
        }
    }

    /**
     * Encaminha o snapshot deste pool ao driver em cada abertura física.
     */
    private static final class DataSourceComPolitica extends MysqlDataSource {

        private final Properties politicaDestino;
        private final String versoesTls;
        private final RecursosFisicosPool recursosFisicos;

        private DataSourceComPolitica(
                Properties politicaDestino,
                String versoesTls,
                int tamanhoMaximoPool
        ) {
            this.politicaDestino = new Properties();
            for (String nome : PROPRIEDADES_SOCKET_FACTORY) {
                this.politicaDestino.setProperty(
                        nome,
                        politicaDestino.getProperty(nome)
                );
            }
            this.versoesTls = versoesTls;
            this.recursosFisicos = new RecursosFisicosPool(tamanhoMaximoPool);
        }

        @Override
        protected Connection getConnection(
                Properties recebidas
        ) throws SQLException {
            if (this.explicitUrl || this.url != null || recebidas == null) {
                throw new SQLException(
                        "Configuracao JDBC nao autorizada."
                );
            }

            Properties propriedades = (Properties) recebidas.clone();

            for (String nome : PROPRIEDADES_SOCKET_FACTORY) {
                propriedades.setProperty(
                        nome,
                        this.politicaDestino.getProperty(nome)
                );
            }

            propriedades.setProperty(
                    PROPRIEDADE_VERSOES_TLS,
                    this.versoesTls
            );

            propriedades.setProperty(
                    PROPRIEDADE_SOCKET_FACTORY,
                    SocketFactoryBancoTenant.class.getName()
            );

            return recursosFisicos.abrir(() -> super.getConnection(propriedades));
        }

        @Override
        public String toString() {
            return "DataSourceComPolitica[configuracao=REDACTED]";
        }
    }
}
