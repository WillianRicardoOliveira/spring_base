package com.empresa.erp.core.tenant.conexao;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Properties;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.empresa.erp.core.exception.ValidacaoException;
import com.mysql.cj.jdbc.MysqlDataSource;
import com.zaxxer.hikari.HikariConfig;

/**
 * Valida a configuracao do pool e do DataSource de um tenant sem abrir
 * conexoes com bancos de dados.
 */
class ConfiguradorPoolTenantTest {

    private static final String SENHA_BANCO_TESTE_A = "senha-banco-sintetica-a";
    private static final String SENHA_BANCO_TESTE_B = "senha-banco-sintetica-b";
    private static final String SENHA_TRUSTSTORE_TESTE_A = "senha-truststore-sintetica-a";
    private static final String SENHA_TRUSTSTORE_TESTE_B = "senha-truststore-sintetica-b";

    @TempDir
    Path diretorioTemporario;

    /**
     * Rejeita snapshots ausentes, incompletos, adicionais, malformados ou
     * divergentes dos metadados do servidor, sem criar conexoes.
     *
     * @throws IOException Se a criacao do arquivo temporario falhar.
     */
    @Test
    @DisplayName("Rejeita snapshots ausentes, invalidos ou divergentes")
    void rejeitaSnapshotsInvalidos() throws IOException {
        Path truststore = criarArquivoTruststoreTemporario();
        ConfiguradorPoolTenant.Parametros parametros =
                parametrosValidos(truststore.toUri().toASCIIString());
        MetadadosConexaoTenant metadados =
                metadados(41L, "db-a.example", 3306, "tenant_a");
        CredencialBancoTenant credencial = credencialTesteA();

        assertThatThrownBy(() ->
                ConfiguradorPoolTenant.configurar(
                        metadados, null, credencial, parametros))
                .isInstanceOf(ValidacaoException.class)
                .hasMessage("Destino de banco nao autorizado.");

        Properties snapshotValido = snapshot(41L, "db-a.example", 3306, "10.0.0.10");
        List<String> obrigatorias = List.of(
                PoliticaDestinoTenant.PROPRIEDADE_SERVIDOR_ID,
                PoliticaDestinoTenant.PROPRIEDADE_AMBIENTE,
                PoliticaDestinoTenant.PROPRIEDADE_LOOPBACK,
                PoliticaDestinoTenant.PROPRIEDADE_HOSTNAME,
                PoliticaDestinoTenant.PROPRIEDADE_PORTA,
                PoliticaDestinoTenant.PROPRIEDADE_ENDERECOS);

        for (String ausente : obrigatorias) {
            Properties incompleto = copiar(snapshotValido);
            incompleto.remove(ausente);

            assertThatThrownBy(() ->
                    ConfiguradorPoolTenant.configurar(
                            metadados, incompleto, credencial, parametros))
                    .as("Propriedade ausente: %s", ausente)
                    .isInstanceOf(ValidacaoException.class)
                    .hasMessage("Destino de banco nao autorizado.");
        }

        Properties adicional = copiar(snapshotValido);
        adicional.setProperty("propriedadeNaoAutorizada", "valor");
        assertThatThrownBy(() ->
                ConfiguradorPoolTenant.configurar(
                        metadados, adicional, credencial, parametros))
                .isInstanceOf(ValidacaoException.class)
                .hasMessage("Destino de banco nao autorizado.");

        Properties idInvalido = copiar(snapshotValido);
        idInvalido.setProperty(
                PoliticaDestinoTenant.PROPRIEDADE_SERVIDOR_ID,
                "id-invalido");
        assertThatThrownBy(() ->
                ConfiguradorPoolTenant.configurar(
                        metadados, idInvalido, credencial, parametros))
                .isInstanceOf(ValidacaoException.class)
                .hasMessage("Destino de banco nao autorizado.");

        Properties idDivergente = copiar(snapshotValido);
        idDivergente.setProperty(
                PoliticaDestinoTenant.PROPRIEDADE_SERVIDOR_ID,
                "42");
        assertThatThrownBy(() ->
                ConfiguradorPoolTenant.configurar(
                        metadados, idDivergente, credencial, parametros))
                .isInstanceOf(ValidacaoException.class)
                .hasMessage("Destino de banco nao autorizado.");

        Properties enderecoInvalido = copiar(snapshotValido);
        enderecoInvalido.setProperty(
                PoliticaDestinoTenant.PROPRIEDADE_ENDERECOS,
                "!");
        assertThatThrownBy(() ->
                ConfiguradorPoolTenant.configurar(
                        metadados, enderecoInvalido, credencial, parametros))
                .isInstanceOf(ValidacaoException.class)
                .hasMessage("Destino de banco nao autorizado.");

        assertThatThrownBy(() ->
                ConfiguradorPoolTenant.configurar(
                        metadados,
                        snapshot(41L, "db-b.example", 3306, "10.0.0.10"),
                        credencial,
                        parametros))
                .isInstanceOf(ValidacaoException.class)
                .hasMessage("Destino de banco nao autorizado.");

        assertThatThrownBy(() ->
                ConfiguradorPoolTenant.configurar(
                        metadados,
                        snapshot(41L, "db-a.example", 3307, "10.0.0.10"),
                        credencial,
                        parametros))
                .isInstanceOf(ValidacaoException.class)
                .hasMessage("Destino de banco nao autorizado.");
    }

    /**
     * Verifica configuracoes do pool, propriedades de seguranca e separacao
     * dos DataSources, sem iniciar pools ou estabelecer conexoes.
     *
     * @throws IOException Se a criacao do arquivo temporario falhar.
     * @throws SQLException Se um getter do Connector/J falhar.
     */
    @Test
    @DisplayName("Mantem configuracoes seguras e isoladas entre DataSources")
    void mantemConfiguracoesSegurasEIsoladas() throws IOException, SQLException {
        Path truststore = criarArquivoTruststoreTemporario();
        String uri = truststore.toUri().toASCIIString();

        ConfiguradorPoolTenant.Parametros parametrosA = parametros(
                uri, List.of("TLSv1.2"),
                8, 2, 30_000L, 5_000L, 60_000L, 600_000L, 0L, 1L,
                3_000, 5_000, "PKCS12", SENHA_TRUSTSTORE_TESTE_A);
        ConfiguradorPoolTenant.Parametros parametrosB = parametros(
                uri, List.of("TLSv1.3"),
                4, 1, 45_000L, 6_000L, 90_000L, 900_000L, 60_000L, 2L,
                4_000, 7_000, "JKS", SENHA_TRUSTSTORE_TESTE_B);

        CredencialBancoTenant credencialA = credencialTesteA();
        CredencialBancoTenant credencialB = credencialTesteB();

        HikariConfig hikariA = ConfiguradorPoolTenant.configurar(
                metadados(41L, "db-a.example", 3306, "tenant_a"),
                snapshot(41L, "db-a.example", 3306, "10.0.0.10"),
                credencialA,
                parametrosA);
        HikariConfig hikariB = ConfiguradorPoolTenant.configurar(
                metadados(42L, "db-b.example", 3307, "tenant_b"),
                snapshot(42L, "db-b.example", 3307, "10.0.0.20"),
                credencialB,
                parametrosB);

        assertThat(hikariA.getDataSource())
                .isInstanceOf(MysqlDataSource.class)
                .isNotSameAs(hikariB.getDataSource());
        assertThat(hikariB.getDataSource()).isInstanceOf(MysqlDataSource.class);

        MysqlDataSource dataSourceA = (MysqlDataSource) hikariA.getDataSource();
        MysqlDataSource dataSourceB = (MysqlDataSource) hikariB.getDataSource();

        assertThat(dataSourceA.getServerName()).isEqualTo("db-a.example");
        assertThat(dataSourceA.getPort()).isEqualTo(3306);
        assertThat(dataSourceA.getDatabaseName()).isEqualTo("tenant_a");
        assertThat(dataSourceA.getUser()).isEqualTo("runtime-a");
        assertThat(dataSourceB.getServerName()).isEqualTo("db-b.example");
        assertThat(dataSourceB.getPort()).isEqualTo(3307);
        assertThat(dataSourceB.getDatabaseName()).isEqualTo("tenant_b");
        assertThat(dataSourceB.getUser()).isEqualTo("runtime-b");

        assertThat(hikariA.getMaximumPoolSize()).isEqualTo(8);
        assertThat(hikariA.getMinimumIdle()).isEqualTo(2);
        assertThat(hikariA.getConnectionTimeout()).isEqualTo(30_000L);
        assertThat(hikariA.getValidationTimeout()).isEqualTo(5_000L);
        assertThat(hikariA.getIdleTimeout()).isEqualTo(60_000L);
        assertThat(hikariA.getMaxLifetime()).isEqualTo(600_000L);
        assertThat(hikariA.getKeepaliveTime()).isZero();
        assertThat(hikariA.getInitializationFailTimeout()).isEqualTo(1L);

        assertThat(hikariB.getMaximumPoolSize()).isEqualTo(4);
        assertThat(hikariB.getMinimumIdle()).isEqualTo(1);
        assertThat(hikariB.getConnectionTimeout()).isEqualTo(45_000L);
        assertThat(hikariB.getValidationTimeout()).isEqualTo(6_000L);
        assertThat(hikariB.getIdleTimeout()).isEqualTo(90_000L);
        assertThat(hikariB.getMaxLifetime()).isEqualTo(900_000L);
        assertThat(hikariB.getKeepaliveTime()).isEqualTo(60_000L);
        assertThat(hikariB.getInitializationFailTimeout()).isEqualTo(2L);

        for (HikariConfig hikari : List.of(hikariA, hikariB)) {
            assertThat(hikari.isAutoCommit()).isTrue();
            assertThat(hikari.isReadOnly()).isFalse();
            assertThat(hikari.isRegisterMbeans()).isFalse();
        }

        for (MysqlDataSource dataSource : List.of(dataSourceA, dataSourceB)) {
            assertThat(dataSource.getSslMode()).isEqualTo("VERIFY_IDENTITY");
            assertThat(dataSource.getFallbackToSystemTrustStore()).isFalse();
            assertThat(dataSource.getDnsSrv()).isFalse();
            assertThat(dataSource.getCreateDatabaseIfNotExist()).isFalse();
            assertThat(dataSource.getAutoReconnect()).isFalse();
            assertThat(dataSource.getTcpKeepAlive()).isTrue();
            assertThat(dataSource.getTraceProtocol()).isFalse();
            assertThat(dataSource.getEnablePacketDebug()).isFalse();
            assertThat(dataSource.getAutoSlowLog()).isFalse();
            assertThat(dataSource.getProfileSQL()).isFalse();
            assertThat(dataSource.getLogSlowQueries()).isFalse();
            assertThat(dataSource.getParanoid()).isTrue();
            assertThat(dataSource.getAllowPublicKeyRetrieval()).isFalse();
            assertThat(dataSource.getLogger())
                    .isEqualTo("com.mysql.cj.log.Slf4JLogger");
        }

        assertThat(dataSourceA.getTrustCertificateKeyStoreUrl()).isEqualTo(uri);
        assertThat(dataSourceB.getTrustCertificateKeyStoreUrl()).isEqualTo(uri);
        assertThat(dataSourceA.getTrustCertificateKeyStoreType()).isEqualTo("PKCS12");
        assertThat(dataSourceB.getTrustCertificateKeyStoreType()).isEqualTo("JKS");
        assertThat(dataSourceA.getConnectTimeout()).isEqualTo(3_000);
        assertThat(dataSourceA.getSocketTimeout()).isEqualTo(5_000);
        assertThat(dataSourceB.getConnectTimeout()).isEqualTo(4_000);
        assertThat(dataSourceB.getSocketTimeout()).isEqualTo(7_000);

        assertThat(parametrosA.versoesTls()).containsExactly("TLSv1.2");
        assertThat(parametrosB.versoesTls()).containsExactly("TLSv1.3");

        assertThat(dataSourceA.toString())
                .doesNotContain(SENHA_BANCO_TESTE_A, SENHA_TRUSTSTORE_TESTE_A, "runtime-a");
        assertThat(dataSourceB.toString())
                .doesNotContain(SENHA_BANCO_TESTE_B, SENHA_TRUSTSTORE_TESTE_B, "runtime-b");
        assertThat(parametrosA.toString()).doesNotContain(SENHA_TRUSTSTORE_TESTE_A);
        assertThat(parametrosB.toString()).doesNotContain(SENHA_TRUSTSTORE_TESTE_B);
        assertThat(credencialA.toString())
                .doesNotContain(SENHA_BANCO_TESTE_A, "runtime-a");
        assertThat(credencialB.toString())
                .doesNotContain(SENHA_BANCO_TESTE_B, "runtime-b");
    }

    /**
     * Verifica valores invalidos e relacoes incompativeis nos limites criticos
     * do HikariCP e dos timeouts JDBC.
     *
     * @throws IOException Se a criacao do arquivo temporario falhar.
     */
    @Test
    @DisplayName("Rejeita limites e relacoes incompativeis de timeout")
    void rejeitaLimitesERelacoesIncompativeisDeTimeout() throws IOException {
        String uri = criarArquivoTruststoreTemporario().toUri().toASCIIString();
        List<String> tls = List.of("TLSv1.2", "TLSv1.3");

        assertParametrosInvalidos("connectionTimeout abaixo do piso",
                uri, tls, 8, 2, 249L, 5_000L, 60_000L, 600_000L, 0L, 1L,
                3_000, 5_000, "PKCS12", SENHA_TRUSTSTORE_TESTE_A);
        assertParametrosInvalidos("validationTimeout abaixo do piso",
                uri, tls, 8, 2, 30_000L, 249L, 60_000L, 600_000L, 0L, 1L,
                3_000, 5_000, "PKCS12", SENHA_TRUSTSTORE_TESTE_A);
        assertParametrosInvalidos("validationTimeout igual ao connectionTimeout",
                uri, tls, 8, 2, 5_000L, 5_000L, 60_000L, 600_000L, 0L, 1L,
                3_000, 5_000, "PKCS12", SENHA_TRUSTSTORE_TESTE_A);
        assertParametrosInvalidos("connectionTimeout menor que validationTimeout",
                uri, tls, 8, 2, 4_000L, 5_000L, 60_000L, 600_000L, 0L, 1L,
                3_000, 5_000, "PKCS12", SENHA_TRUSTSTORE_TESTE_A);
        assertParametrosInvalidos("idleTimeout negativo",
                uri, tls, 8, 2, 30_000L, 5_000L, -1L, 600_000L, 0L, 1L,
                3_000, 5_000, "PKCS12", SENHA_TRUSTSTORE_TESTE_A);
        assertParametrosInvalidos("idleTimeout abaixo do minimo variavel",
                uri, tls, 8, 2, 30_000L, 5_000L, 9_999L, 600_000L, 0L, 1L,
                3_000, 5_000, "PKCS12", SENHA_TRUSTSTORE_TESTE_A);
        assertParametrosInvalidos("idleTimeout incompatível com maxLifetime",
                uri, tls, 8, 2, 30_000L, 5_000L, 599_001L, 600_000L, 0L, 1L,
                3_000, 5_000, "PKCS12", SENHA_TRUSTSTORE_TESTE_A);
        assertParametrosInvalidos("idleTimeout ativo em pool fixo",
                uri, tls, 8, 8, 30_000L, 5_000L, 60_000L, 600_000L, 0L, 1L,
                3_000, 5_000, "PKCS12", SENHA_TRUSTSTORE_TESTE_A);
        assertParametrosInvalidos("minimumIdle maior que o pool",
                uri, tls, 4, 5, 30_000L, 5_000L, 60_000L, 600_000L, 0L, 1L,
                3_000, 5_000, "PKCS12", SENHA_TRUSTSTORE_TESTE_A);
        assertParametrosInvalidos("maxLifetime abaixo do minimo",
                uri, tls, 8, 2, 30_000L, 5_000L, 60_000L, 29_999L, 0L, 1L,
                3_000, 5_000, "PKCS12", SENHA_TRUSTSTORE_TESTE_A);
        assertParametrosInvalidos("keepaliveTime abaixo do minimo",
                uri, tls, 8, 2, 30_000L, 5_000L, 60_000L, 600_000L, 29_999L, 1L,
                3_000, 5_000, "PKCS12", SENHA_TRUSTSTORE_TESTE_A);
        assertParametrosInvalidos("keepaliveTime igual ao maxLifetime",
                uri, tls, 8, 2, 30_000L, 5_000L, 60_000L, 600_000L, 600_000L, 1L,
                3_000, 5_000, "PKCS12", SENHA_TRUSTSTORE_TESTE_A);
        assertParametrosInvalidos("initializationFailTimeout nao positivo",
                uri, tls, 8, 2, 30_000L, 5_000L, 60_000L, 600_000L, 0L, 0L,
                3_000, 5_000, "PKCS12", SENHA_TRUSTSTORE_TESTE_A);
        assertParametrosInvalidos("timeout JDBC de conexao nao positivo",
                uri, tls, 8, 2, 30_000L, 5_000L, 60_000L, 600_000L, 0L, 1L,
                0, 5_000, "PKCS12", SENHA_TRUSTSTORE_TESTE_A);
        assertParametrosInvalidos("timeout JDBC de socket nao positivo",
                uri, tls, 8, 2, 30_000L, 5_000L, 60_000L, 600_000L, 0L, 1L,
                3_000, 0, "PKCS12", SENHA_TRUSTSTORE_TESTE_A);
    }

    /**
     * Valida as versoes TLS permitidas e a imutabilidade da lista recebida.
     *
     * @throws IOException Se a criacao do arquivo temporario falhar.
     */
    @Test
    @DisplayName("Aceita somente TLS 1.2 e 1.3 sem compartilhar a lista")
    void validaVersoesTlsEImutabilidade() throws IOException {
        String uri = criarArquivoTruststoreTemporario().toUri().toASCIIString();
        List<List<String>> listasInvalidas = List.of(
                List.of("TLSv1.1"),
                List.of(),
                List.of("TLSv1.2", "TLSv1.2"),
                Arrays.asList("TLSv1.2", null));

        for (List<String> lista : listasInvalidas) {
            assertParametrosInvalidos("Lista TLS invalida",
                    uri, lista, 8, 2, 30_000L, 5_000L, 60_000L, 600_000L, 0L, 1L,
                    3_000, 5_000, "PKCS12", SENHA_TRUSTSTORE_TESTE_A);
        }

        assertParametrosInvalidos("Lista TLS ausente",
                uri, null, 8, 2, 30_000L, 5_000L, 60_000L, 600_000L, 0L, 1L,
                3_000, 5_000, "PKCS12", SENHA_TRUSTSTORE_TESTE_A);

        List<String> tlsMutavel = new ArrayList<>(List.of("TLSv1.2", "TLSv1.3"));
        ConfiguradorPoolTenant.Parametros parametros = parametros(
                uri, tlsMutavel, 8, 2, 30_000L, 5_000L, 60_000L, 600_000L, 0L, 1L,
                3_000, 5_000, "PKCS12", SENHA_TRUSTSTORE_TESTE_A);

        tlsMutavel.set(0, "TLSv1.1");
        assertThat(parametros.versoesTls()).containsExactly("TLSv1.2", "TLSv1.3");
        assertThatThrownBy(() -> parametros.versoesTls().add("TLSv1.1"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    /**
     * Valida tipo, senha e URI file local. Arquivo vazio verifica apenas o
     * caminho e nao comprova o conteudo ou a negociacao TLS.
     *
     * @throws IOException Se a criacao do arquivo temporario falhar.
     */
    @Test
    @DisplayName("Valida tipo, senha e caminho local do truststore")
    void validaParametrosECaminhoDoTruststore() throws IOException {
        Path truststore = criarArquivoTruststoreTemporario();
        String uri = truststore.toUri().toASCIIString();
        List<String> tls = List.of("TLSv1.2", "TLSv1.3");

        assertThat(parametrosValidos(uri).truststoreUri()).isEqualTo(uri);

        assertParametrosInvalidos("Tipo de truststore invalido",
                uri, tls, 8, 2, 30_000L, 5_000L, 60_000L, 600_000L, 0L, 1L,
                3_000, 5_000, "tipo-invalido", SENHA_TRUSTSTORE_TESTE_A);
        assertParametrosInvalidos("Senha de truststore ausente",
                uri, tls, 8, 2, 30_000L, 5_000L, 60_000L, 600_000L, 0L, 1L,
                3_000, 5_000, "PKCS12", null);
        assertParametrosInvalidos("Senha de truststore em branco",
                uri, tls, 8, 2, 30_000L, 5_000L, 60_000L, 600_000L, 0L, 1L,
                3_000, 5_000, "PKCS12", " ");

        List<String> urisInvalidas = List.of(
                "",
                "file:relativo/truststore.p12",
                "https://host/truststore.p12",
                "file://servidor/compartilhamento/truststore.p12",
                "file:////servidor/compartilhamento/truststore.p12",
                diretorioTemporario.resolve("inexistente.p12")
                        .toUri()
                        .toASCIIString());

        for (String uriInvalida : urisInvalidas) {
            assertParametrosInvalidos("URI de truststore invalida",
                    uriInvalida, tls, 8, 2, 30_000L, 5_000L, 60_000L,
                    600_000L, 0L, 1L, 3_000, 5_000, "PKCS12",
                    SENHA_TRUSTSTORE_TESTE_A);
        }
    }

    private Path criarArquivoTruststoreTemporario() throws IOException {
        Path arquivo = Files.createFile(
                diretorioTemporario.resolve(
                        "truststore-" + System.nanoTime() + ".p12"));
        return arquivo.toRealPath();
    }

    private void assertParametrosInvalidos(
            String cenario,
            String uri,
            List<String> tls,
            int maxPool,
            int minimumIdle,
            long connectionTimeout,
            long validationTimeout,
            long idleTimeout,
            long maxLifetime,
            long keepaliveTime,
            long initializationFailTimeout,
            int timeoutConexaoJdbc,
            int timeoutSocketJdbc,
            String truststoreTipo,
            String truststoreSenha) {
        assertThatThrownBy(() -> parametros(
                uri, tls, maxPool, minimumIdle, connectionTimeout,
                validationTimeout, idleTimeout, maxLifetime, keepaliveTime,
                initializationFailTimeout, timeoutConexaoJdbc,
                timeoutSocketJdbc, truststoreTipo, truststoreSenha))
                .as("Cenario: %s", cenario)
                .isInstanceOf(ValidacaoException.class);
    }

    private static ConfiguradorPoolTenant.Parametros parametrosValidos(String uri) {
        return parametros(uri, List.of("TLSv1.2", "TLSv1.3"),
                8, 2, 30_000L, 5_000L, 60_000L, 600_000L, 0L, 1L,
                3_000, 5_000, "PKCS12", SENHA_TRUSTSTORE_TESTE_A);
    }

    private static ConfiguradorPoolTenant.Parametros parametros(
            String uri,
            List<String> tls,
            int maxPool,
            int minimumIdle,
            long connectionTimeout,
            long validationTimeout,
            long idleTimeout,
            long maxLifetime,
            long keepaliveTime,
            long initializationFailTimeout,
            int timeoutConexaoJdbc,
            int timeoutSocketJdbc,
            String truststoreTipo,
            String truststoreSenha) {
        return new ConfiguradorPoolTenant.Parametros(
                maxPool, minimumIdle, connectionTimeout, validationTimeout,
                idleTimeout, maxLifetime, keepaliveTime, initializationFailTimeout,
                timeoutConexaoJdbc, timeoutSocketJdbc, tls, uri, truststoreTipo,
                truststoreSenha);
    }

    private static MetadadosConexaoTenant metadados(
            long servidorId, String hostname, int porta, String nomeBanco) {
        return new MetadadosConexaoTenant(
                1L, 2L, servidorId, hostname, porta, nomeBanco,
                "referencia-sintetica", "1");
    }

    private static CredencialBancoTenant credencialTesteA() {
        return new CredencialBancoTenant("runtime-a", SENHA_BANCO_TESTE_A, "versao-sintetica-teste-a");
    }

    private static CredencialBancoTenant credencialTesteB() {
        return new CredencialBancoTenant("runtime-b", SENHA_BANCO_TESTE_B, "versao-sintetica-teste-b");
    }

    private static Properties snapshot(
            long servidorId, String hostname, int porta, String ipv4) {
        Properties propriedades = new Properties();
        propriedades.setProperty(
                PoliticaDestinoTenant.PROPRIEDADE_SERVIDOR_ID,
                Long.toString(servidorId));
        propriedades.setProperty(
                PoliticaDestinoTenant.PROPRIEDADE_AMBIENTE, "PRODUCAO");
        propriedades.setProperty(
                PoliticaDestinoTenant.PROPRIEDADE_LOOPBACK, "false");
        propriedades.setProperty(
                PoliticaDestinoTenant.PROPRIEDADE_HOSTNAME, hostname);
        propriedades.setProperty(
                PoliticaDestinoTenant.PROPRIEDADE_PORTA,
                Integer.toString(porta));
        propriedades.setProperty(
                PoliticaDestinoTenant.PROPRIEDADE_ENDERECOS,
                codificarEndereco(ipv4));
        return propriedades;
    }

    private static Properties copiar(Properties origem) {
        Properties copia = new Properties();
        copia.putAll(origem);
        return copia;
    }

    private static String codificarEndereco(String ipv4) {
        String[] octetos = ipv4.split("\\.", -1);
        byte[] bytes = new byte[octetos.length];
        for (int indice = 0; indice < octetos.length; indice++) {
            bytes[indice] = (byte) Integer.parseInt(octetos[indice]);
        }
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
}
