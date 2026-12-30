package com.empresa.erp.core.tenant.conexao;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.lang.management.ManagementFactory;
import java.net.InetAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.cert.CertPathBuilderException;
import java.security.cert.CertPathValidatorException;
import java.security.cert.CertificateException;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.Arrays;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;

import javax.net.ssl.SSLHandshakeException;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import com.empresa.erp.core.exception.ValidacaoException;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;

/**
 * Verifica o caminho JDBC físico no MySQL isolado com HikariCP,
 * Connector/J, política de destino e TLS reais.
 *
 * <p>Requer ativação explícita e resolução local configurada na
 * inicialização da JVM de teste. Executa apenas consultas de leitura.</p>
 */
@EnabledIfSystemProperty(named = "dpt.mysql.integracao", matches = "true")
@Timeout(60)
@org.junit.jupiter.api.Tag("integracao-externa")
class SocketFactoryBancoTenantJdbcIntegrationTest {

    private static final String HOST = "dpt-mysql.test";
    private static final String HOST_FORA_DO_CERTIFICADO = "dpt-mysql-nome-incorreto.test";
    private static final String IP = "127.0.0.1";
    private static final int PORTA = 63265;
    private static final String BANCO = "erp_dpt_validation";
    private static final String UUID = "a532de74-ef42-11f1-8346-f854f684813e";
    private static final long SERVIDOR = 1L;
    private static final List<String> VERSOES_TLS = List.of("TLSv1.2", "TLSv1.3");

    /**
     * Confirma TLS e o fechamento de cada geração sem interromper o outro pool.
     */
    @org.junit.jupiter.api.BeforeAll
    static void exigirIsolamento() {
        org.junit.jupiter.api.Assumptions.abort("Integração externa desabilitada até a validação do isolamento.");
    }

    @Test
    void negociaTlsEConfirmaFechamentoPorGeracao() throws Exception {
        verificarResolucaoLocal();
        HikariConfig primeira = configurar(HOST, 1L, true);
        HikariConfig segunda = configurar(HOST, 2L, true);
        RecursosFisicosPool recursosA = ConfiguradorPoolTenant.recursosFisicos(primeira);
        RecursosFisicosPool recursosB = ConfiguradorPoolTenant.recursosFisicos(segunda);
        assertThat(recursosA).isNotSameAs(recursosB);

        try {
            try (HikariDataSource poolA = new HikariDataSource(primeira)) {
                try {
                    try (HikariDataSource poolB = new HikariDataSource(segunda)) {
                        try (Connection a = poolA.getConnection();
                                Connection b = poolB.getConnection()) {
                            verificarSessao(a);
                            verificarSessao(b);
                            assertThat(lerColuna(a, "SELECT CONNECTION_ID()", 1))
                                    .isNotEqualTo(lerColuna(b, "SELECT CONNECTION_ID()", 1));
                        } finally {
                            recursosB.selarAdmissao();
                        }
                    }

                    assertThat(recursosB.encerramentoConfirmado()).isTrue();
                    try (Connection a = poolA.getConnection()) {
                        verificarSessao(a);
                    }
                } finally {
                    recursosA.selarAdmissao();
                }
            }
        } catch (SQLException | RuntimeException falha) {
            throw new AssertionError("Falha no caminho JDBC positivo.");
        } finally {
            try {
                fecharTransportes(recursosB);
            } finally {
                fecharTransportes(recursosA);
            }
        }

        assertThat(recursosA.encerramentoConfirmado()).isTrue();
        assertThat(recursosB.encerramentoConfirmado()).isTrue();
    }

    /**
     * Distingue rejeição da cadeia de confiança da divergência de SAN.
     */
    @Test
    void rejeitaCaNaoConfiavelEHostnameForaDoCertificado() throws Exception {
        verificarResolucaoLocal();

        HikariConfig controle = configurar(HOST, 1L, true);
        RecursosFisicosPool recursos = ConfiguradorPoolTenant.recursosFisicos(controle);
        try (Connection conexao = controle.getDataSource().getConnection()) {
            verificarSessao(conexao);
        } catch (SQLException | RuntimeException falha) {
            throw new AssertionError("Falha no controle JDBC positivo.");
        } finally {
            fecharTransportes(recursos);
        }
        assertThat(recursos.encerramentoConfirmado()).isTrue();

        SQLException falhaCa = rejeitarAbertura(configurar(HOST, 1L, false));
        assertThat(contemFalhaDeCadeia(falhaCa))
                .as("A CA alternativa deve falhar na validação da cadeia")
                .isTrue();

        SQLException falhaHostname = rejeitarAbertura(
                configurar(HOST_FORA_DO_CERTIFICADO, 1L, true)
        );
        assertThat(contemFalhaDeIdentidade(falhaHostname))
                .as("O alias autorizado deve falhar na verificação do SAN")
                .isTrue();
    }

    /**
     * Rejeita um snapshot de outro endpoint antes da abertura JDBC.
     */
    @Test
    void rejeitaSnapshotDeOutroEndpointAntesDaAbertura() throws Exception {
        verificarResolucaoLocal();
        Properties snapshot = politica(HOST).paraConexao(SERVIDOR, HOST, PORTA);
        var metadados = metadados(HOST_FORA_DO_CERTIFICADO, 1L);
        var credencial = credencial();
        var parametros = parametros(true);

        assertThrows(ValidacaoException.class, () -> ConfiguradorPoolTenant.configurar(
                metadados, snapshot, credencial, parametros
        ));
    }

    private static SQLException rejeitarAbertura(HikariConfig configuracao) {
        RecursosFisicosPool recursos = ConfiguradorPoolTenant.recursosFisicos(configuracao);
        SQLException falha;
        try {
            try (Connection conexao = configuracao.getDataSource().getConnection()) {
                throw new AssertionError("O endpoint com TLS inválido foi aceito.");
            } catch (SQLException esperada) {
                falha = esperada;
            } catch (RuntimeException inesperada) {
                throw new AssertionError("Falha inesperada na abertura JDBC negativa.");
            }
        } finally {
            fecharTransportes(recursos);
        }
        assertThat(recursos.encerramentoConfirmado()).isTrue();
        return falha;
    }

    private static void fecharTransportes(RecursosFisicosPool recursos) {
        recursos.selarAdmissao();
        try {
            recursos.tentarFecharTransportesRemanescentes();
        } catch (java.io.IOException | RuntimeException falha) {
            throw new AssertionError("Fechamento dos transportes de teste inconclusivo.");
        }
    }

    private static void verificarResolucaoLocal() throws Exception {
        String propriedade = "jdk.net.hosts.file";
        String arquivo = System.getProperty(propriedade);
        List<String> argumentos = ManagementFactory.getRuntimeMXBean().getInputArguments()
                .stream()
                .filter(argumento -> argumento.startsWith("-D" + propriedade + "="))
                .toList();
        if (arquivo == null || arquivo.isBlank() || argumentos.size() != 1
                || !argumentos.get(0).equals("-D" + propriedade + "=" + arquivo)) {
            throw new IllegalStateException("A JVM não recebeu a resolução isolada no startup.");
        }
        Path caminho = Path.of(arquivo);
        if (!caminho.isAbsolute() || !Files.isRegularFile(caminho)) {
            throw new IllegalStateException("Arquivo de resolução isolada inválido.");
        }
        for (String hostname : List.of(HOST, HOST_FORA_DO_CERTIFICADO)) {
            List<String> enderecos = Arrays.stream(InetAddress.getAllByName(hostname))
                    .map(InetAddress::getHostAddress)
                    .distinct()
                    .toList();
            assertThat(enderecos).containsExactly(IP);
        }
    }

    private static HikariConfig configurar(
            String hostname, long tenantId, boolean confiarNaCaDoServidor
    ) {
        return ConfiguradorPoolTenant.configurar(
                metadados(hostname, tenantId),
                politica(hostname).paraConexao(SERVIDOR, hostname, PORTA),
                credencial(),
                parametros(confiarNaCaDoServidor)
        );
    }

    private static PoliticaDestinoTenant politica(String hostname) {
        return new PoliticaDestinoTenantProperties(
                PoliticaDestinoTenant.Ambiente.DESENVOLVIMENTO,
                true,
                Map.of(SERVIDOR, new PoliticaDestinoTenantProperties.DestinoProperties(
                        hostname, PORTA, List.of(IP)
                ))
        ).politica();
    }

    private static MetadadosConexaoTenant metadados(String hostname, long tenantId) {
        return new MetadadosConexaoTenant(
                tenantId, tenantId, SERVIDOR, hostname, PORTA, BANCO,
                "credencial-integracao", "12"
        );
    }

    private static CredencialBancoTenant credencial() {
        return new CredencialBancoTenant(
                "dpt_runtime", ambienteObrigatorio("DPT_IT_MYSQL_SENHA"), "integracao-1"
        );
    }

    private static ConfiguradorPoolTenant.Parametros parametros(boolean caConfiavel) {
        String prefixo = caConfiavel ? "DPT_IT_TRUSTSTORE" : "DPT_IT_OUTRA_CA";
        return new ConfiguradorPoolTenant.Parametros(
                1, 0, 5_000L, 2_000L, 0L, 60_000L, 0L, 3_000L, 2_000, 3_000,
                VERSOES_TLS, ambienteObrigatorio(prefixo + "_URI"), "PKCS12",
                ambienteObrigatorio(prefixo + "_SENHA")
        );
    }

    private static String ambienteObrigatorio(String nome) {
        String valor = System.getenv(nome);
        if (valor == null || valor.isBlank()) {
            throw new IllegalStateException("Parâmetro de integração ausente: " + nome);
        }
        return valor;
    }

    private static void verificarSessao(Connection conexao) throws SQLException {
        assertThat(lerColuna(conexao, "SELECT @@server_uuid", 1)).isEqualTo(UUID);
        assertThat(lerColuna(conexao, "SELECT DATABASE()", 1)).isEqualTo(BANCO);
        assertThat(lerColuna(conexao, "SHOW SESSION STATUS LIKE 'Ssl_version'", 2))
                .isIn(VERSOES_TLS);
        assertThat(lerColuna(conexao, "SHOW SESSION STATUS LIKE 'Ssl_cipher'", 2))
                .isNotBlank();
    }

    private static String lerColuna(Connection conexao, String sql, int coluna)
            throws SQLException {
        try (var comando = conexao.createStatement();
                var resultado = comando.executeQuery(sql)) {
            assertThat(resultado.next()).isTrue();
            return resultado.getString(coluna);
        }
    }

    private static boolean contemFalhaDeCadeia(Throwable falha) {
        Set<Throwable> causas = causas(falha);
        return causas.stream().anyMatch(SSLHandshakeException.class::isInstance)
                && causas.stream().anyMatch(causa ->
                        causa instanceof CertPathBuilderException
                                || causa instanceof CertPathValidatorException);
    }

    private static boolean contemFalhaDeIdentidade(Throwable falha) {
        return causas(falha).stream()
                .filter(CertificateException.class::isInstance)
                .map(Throwable::getMessage)
                .anyMatch(mensagem -> mensagem != null
                        && mensagem.startsWith("Server identity verification failed.")
                        && mensagem.contains("Subject Alternative Name entries"));
    }

    private static Set<Throwable> causas(Throwable falha) {
        Set<Throwable> causas = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Throwable causa = falha; causa != null && causas.add(causa);
                causa = causa.getCause()) {
            // Evita ciclos sem expor a cadeia de exceções no relatório.
        }
        return causas;
    }
}
