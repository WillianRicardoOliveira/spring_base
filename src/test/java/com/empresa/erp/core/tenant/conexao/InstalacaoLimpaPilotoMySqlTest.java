package com.empresa.erp.core.tenant.conexao;

import static com.empresa.erp.core.tenant.conexao.DestinoJdbcIsolado.*;
import static com.empresa.erp.core.tenant.conexao.InstalacaoLimpaPilotoMySqlIntegrationTest.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.SQLTimeoutException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Stream;

import javax.sql.DataSource;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

class InstalacaoLimpaPilotoMySqlTest {
    private static final UUID UUID_TESTE = UUID.fromString("aaaaaaaa-1111-4222-8333-444444444444");
    private static final Instancia INSTANCIA = new Instancia("piloto.test", 15432, UUID_TESTE, "8.4.0",
            URI.create("file:///simulado/piloto.p12"), "127.0.0.1/15432");
    private static final Destino CENTRAL = new Destino("CENTRAL", "sinteticoc", "central@localhost", "platform");
    private static final Destino A = new Destino("A", "sinteticoa", "tenant_a@localhost", "tenant");
    private static final Destino B = new Destino("B", "sinteticob", "tenant_b@localhost", "tenant");

    @Test
    void exigeAsDuasAutorizacoes() {
        assertThrows(AssertionError.class, () -> validarAutorizacoes(null, null));
        assertThrows(AssertionError.class, () -> validarAutorizacoes("false", "false"));
        validarAutorizacoes("true", "true");
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"false", "TRUE", "1", " ", "true "})
    void rejeitaCadaAutorizacaoAusenteOuInvalida(String valor) {
        assertThrows(AssertionError.class, () -> validarAutorizacoes(valor, "true"));
        assertThrows(AssertionError.class, () -> validarAutorizacoes("true", valor));
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"piloto.test?sslMode=DISABLED", "a.test,b.test", "a..test", "a.test.", "host:1234", "a/b"})
    void rejeitaHostInvalidoOuComDestinoAlternativo(String host) {
        assertThrows(AssertionError.class, () -> validarHost(host));
    }

    @Test
    void exigeQueTodosOsEnderecosSejamLoopback() throws Exception {
        validarHost(INSTANCIA.host());
        var local = InetAddress.getByAddress(new byte[]{127, 0, 0, 1});
        var externo = InetAddress.getByAddress(new byte[]{(byte) 192, 0, 2, 1});
        validarEnderecos(new InetAddress[]{local});
        assertThrows(AssertionError.class, () -> validarEnderecos(null));
        assertThrows(AssertionError.class, () -> validarEnderecos(new InetAddress[0]));
        assertThrows(AssertionError.class, () -> validarEnderecos(new InetAddress[]{externo}));
        assertThrows(AssertionError.class, () -> validarEnderecos(new InetAddress[]{local, externo}));
    }

    @Test
    void preservaDestinoResolvidoParaHostnameOuIpv4Literal() throws IOException {
        var ipv4 = InetAddress.getByAddress(INSTANCIA.host(), new byte[]{127, 0, 0, 1});
        validarHost(ipv4.getHostAddress());
        byte[] bytes = new byte[16];
        bytes[15] = 1;
        var ipv6 = InetAddress.getByAddress(INSTANCIA.host(), bytes);
        int porta = INSTANCIA.porta();
        String autorizados = destinosTcpAutorizados(new InetAddress[]{ipv4, ipv6}, porta);

        for (var endereco : List.of(ipv4, ipv6, InetAddress.getByAddress(ipv4.getAddress()))) {
            var destino = new InetSocketAddress(endereco, porta);
            assertSame(destino, validarDestinoTcp(destino, autorizados));
        }
    }

    @Test
    void rejeitaNovaResolucaoNaoAutorizadaMesmoEmLoopback() throws IOException {
        int porta = INSTANCIA.porta();
        var local = InetAddress.getByAddress(INSTANCIA.host(), new byte[]{127, 0, 0, 1});
        var outro = InetAddress.getByAddress(INSTANCIA.host(), new byte[]{127, 0, 0, 2});
        var externo = InetAddress.getByAddress(INSTANCIA.host(), new byte[]{(byte) 192, 0, 2, 1});
        String autorizados = destinosTcpAutorizados(new InetAddress[]{local}, porta);

        assertThrows(IOException.class, () -> validarDestinoTcp(new InetSocketAddress(outro, porta), autorizados));
        assertThrows(IOException.class, () -> validarDestinoTcp(new InetSocketAddress(externo, porta), autorizados));
        assertThrows(IOException.class, () -> validarDestinoTcp(new InetSocketAddress(local, porta + 1), autorizados));
        assertThrows(IOException.class, () -> validarDestinoTcp(
                InetSocketAddress.createUnresolved(INSTANCIA.host(), porta), autorizados));
        assertThrows(AssertionError.class, () -> destinosTcpAutorizados(new InetAddress[]{local, externo}, porta));
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"invalido", "127.0.0.1/154320"})
    void rejeitaAutorizacaoTcpAusenteOuIncompativel(String autorizados) throws IOException {
        var local = InetAddress.getByAddress(new byte[]{127, 0, 0, 1});
        var destino = new InetSocketAddress(local, INSTANCIA.porta());
        assertThrows(IOException.class, () -> validarDestinoTcp(destino, autorizados));
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"0", "-1", "01", "65536", "100000", "abc", " 1"})
    void rejeitaPortaInvalida(String porta) {
        assertThrows(AssertionError.class, () -> validarPorta(porta));
    }

    @Test
    void aceitaLimitesDePorta() {
        assertEquals(1, validarPorta("1"));
        assertEquals(65535, validarPorta("65535"));
    }

    @Test
    void exigeUuidCanonicoDiferenteDeZero() {
        assertEquals(UUID_TESTE, validarUuid("AAAAAAAA-1111-4222-8333-444444444444"));
        assertThrows(IllegalArgumentException.class, () -> validarUuid("uuid-invalido"));
        assertThrows(AssertionError.class, () -> validarUuid("1-1-1-1-1"));
        assertThrows(AssertionError.class, () -> validarUuid("00000000-0000-0000-0000-000000000000"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"https://piloto.test/ca", "file://piloto.test/ca", "file:////piloto.test/ca",
            "file:///C:/simulado/../ca.p12"})
    void rejeitaTruststoreRemotoOuNaoNormalizado(String uri) {
        assertThrows(AssertionError.class, () -> validarTruststore(uri));
    }

    @Test
    void interrompeQuandoArquivoDoTruststoreNaoPodeSerValidado() throws Exception {
        try (var arquivos = mockStatic(RegistroObservacaoProvisionamento.ArquivoProtegido.class)) {
            var falha = new IOException("Arquivo sintético indisponível.");
            arquivos.when(() -> RegistroObservacaoProvisionamento.ArquivoProtegido
                    .verificarCaminho(any(Path.class), eq(false))).thenThrow(falha);
            assertSame(falha, assertThrows(IOException.class,
                    () -> validarTruststore("file:///C:/simulado/piloto.p12")));
        }
    }

    @ParameterizedTest
    @CsvSource({"CENTRAL, sinteticoc, dpt_val_mig_c", "A, sinteticoa, dpt_val_mig_a", "B, sinteticob, dpt_val_mig_b"})
    void exigeUsuarioEContaDaTrilha(String nome, String schema, String usuario) {
        var schemas = new Properties();
        schemas.setProperty("p01.schemas." + nome, schema);
        String conta = usuario + "@localhost";
        var campos = Map.of("_USUARIO", usuario, "_CONTA", conta);
        assertEquals(conta, validarVinculo(schemas, nome, schema, campos::get));

        var outroUsuario = Map.of("_USUARIO", "intruso", "_CONTA", conta);
        var outraConta = Map.of("_USUARIO", usuario, "_CONTA", usuario + "@outro.test");
        assertThrows(AssertionError.class, () -> validarVinculo(schemas, nome, schema, outroUsuario::get));
        assertThrows(AssertionError.class, () -> validarVinculo(schemas, nome, schema, outraConta::get));
    }

    @Test
    void rejeitaSchemaTrocadoOuInvalidoETrilhaDesconhecidaAntesDeLerIdentidades() {
        var schemas = new Properties();
        schemas.setProperty("p01.schemas.A", A.schema());
        schemas.setProperty("p01.schemas.B", "schema?invalido");
        schemas.setProperty("p01.schemas.X", "sinteticox");
        var leituras = new ArrayList<String>();
        Function<String, String> ler = campo -> {
            leituras.add(campo);
            return null;
        };
        assertThrows(AssertionError.class, () -> validarVinculo(schemas, "A", B.schema(), ler));
        assertThrows(AssertionError.class, () -> validarVinculo(schemas, "B", "schema?invalido", ler));
        assertThrows(IllegalArgumentException.class, () -> validarVinculo(schemas, "X", "sinteticox", ler));
        assertTrue(leituras.isEmpty());
    }

    @Test
    void rejeitaReusoDeSchemaOuContaEntreDestinos() {
        validarUnicidade(List.of(CENTRAL, A, B));
        var schemaRepetido = new Destino("B", A.schema(), B.conta(), B.trilha());
        var contaRepetida = new Destino("B", B.schema(), CENTRAL.conta(), B.trilha());
        assertThrows(AssertionError.class, () -> validarUnicidade(List.of(CENTRAL, A, schemaRepetido)));
        assertThrows(AssertionError.class, () -> validarUnicidade(List.of(CENTRAL, A, contaRepetida)));
    }

    @Test
    void revalidaUuidEmCadaConexao() throws SQLException {
        var primeira = new SessaoSimulada();
        assertSame(primeira.conexao, validarOuFecharConexao(primeira.conexao, INSTANCIA, CENTRAL));
        verify(primeira.conexao, never()).close();

        var segunda = new SessaoSimulada();
        when(segunda.servidor.getString(1)).thenReturn("bbbbbbbb-1111-4222-8333-444444444444");
        segunda.exigirRejeicao();
    }

    @ParameterizedTest
    @CsvSource({"2, 8.0.0", "3, sinteticoa"})
    void rejeitaVersaoOuSchemaDivergente(int coluna, String valor) throws SQLException {
        var sessao = new SessaoSimulada();
        when(sessao.servidor.getString(coluna)).thenReturn(valor);
        sessao.exigirRejeicao();
    }

    @Test
    void rejeitaPortaEfetivaDivergente() throws SQLException {
        var sessao = new SessaoSimulada();
        when(sessao.servidor.getInt(4)).thenReturn(INSTANCIA.porta() + 1);
        sessao.exigirRejeicao();
    }

    @Test
    void rejeitaIdentificacaoSemResultado() throws SQLException {
        var sessao = new SessaoSimulada();
        when(sessao.servidor.next()).thenReturn(false);
        sessao.exigirRejeicao();
    }

    @ParameterizedTest
    @CsvSource({"true, false", "false, true"})
    void rejeitaBinlogHabilitadoOuIndeterminado(boolean habilitado, boolean nulo) throws SQLException {
        var sessao = new SessaoSimulada();
        when(sessao.servidor.getBoolean(5)).thenReturn(habilitado);
        when(sessao.servidor.wasNull()).thenReturn(nulo);
        sessao.exigirRejeicao();
    }

    @ParameterizedTest
    @CsvSource({"1, tenant_a@localhost", "2, papel_ativo", "3, papel_obrigatorio"})
    void rejeitaContaOuPapeisIncompativeis(int coluna, String valor) throws SQLException {
        var sessao = new SessaoSimulada();
        when(sessao.identidade.getString(coluna)).thenReturn(valor);
        sessao.exigirRejeicao();
    }

    private static final String MATRIZ = "SELECT, INSERT, UPDATE, DELETE, CREATE, ALTER, INDEX, REFERENCES, TRIGGER";
    private static final String GRANT_CENTRAL = "GRANT " + MATRIZ + " ON `sinteticoc`.* TO 'central'@'localhost'";

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void aceitaMatrizExataComEscopoLiteralConformePartialRevokes(boolean parcial) throws SQLException {
        var sessao = new SessaoSimulada();
        var destino = new Destino("CENTRAL", "base_teste", CENTRAL.conta(), CENTRAL.trilha());
        when(sessao.servidor.getString(3)).thenReturn(destino.schema());
        when(sessao.identidade.getBoolean(4)).thenReturn(parcial);
        String escopo = parcial ? "base_teste" : "base\\_teste";
        var grants = simularGrants(sessao);
        when(grants.next()).thenReturn(true, true, false);
        when(grants.getString(1)).thenReturn("GRANT USAGE ON *.* TO 'central'@'localhost'",
                GRANT_CENTRAL.replace("sinteticoc", escopo));

        assertSame(sessao.conexao, validarOuFecharConexao(sessao.conexao, INSTANCIA, destino));
        verify(grants).close();
        verify(sessao.conexao, never()).close();
    }

    @Test
    void rejeitaSublinhadoComoCuringaNoEscopo() throws SQLException {
        var sessao = new SessaoSimulada();
        var destino = new Destino("CENTRAL", "base_teste", CENTRAL.conta(), CENTRAL.trilha());
        when(sessao.servidor.getString(3)).thenReturn(destino.schema());
        var grants = simularGrants(sessao);
        when(grants.next()).thenReturn(true, false);
        when(grants.getString(1)).thenReturn(GRANT_CENTRAL.replace("sinteticoc", "base_teste"));

        assertThrows(AssertionError.class, () -> validarOuFecharConexao(sessao.conexao, INSTANCIA, destino));
        verify(sessao.conexao).close();
    }

    @ParameterizedTest
    @MethodSource("grantsInvalidos")
    void rejeitaMatrizOuEscopoIncompativel(String linha) throws SQLException {
        var sessao = new SessaoSimulada();
        var grants = simularGrants(sessao);
        when(grants.next()).thenReturn(true, false);
        when(grants.getString(1)).thenReturn(linha);
        sessao.exigirRejeicao();
        verify(grants).close();
    }

    private static Stream<String> grantsInvalidos() {
        return Stream.of(
                GRANT_CENTRAL.replace(", TRIGGER", ""),
                GRANT_CENTRAL.replace("SELECT,", "SELECT, DROP,"),
                GRANT_CENTRAL.replace("`sinteticoc`.*", "*.*"),
                GRANT_CENTRAL.replace("sinteticoc", "sinteticoa"),
                GRANT_CENTRAL + " WITH GRANT OPTION",
                "FORMATO INESPERADO");
    }

    @Test
    void rejeitaGrantAdicionalMesmoDepoisDaMatrizValida() throws SQLException {
        var sessao = new SessaoSimulada();
        var grants = simularGrants(sessao);
        when(grants.next()).thenReturn(true, true, false);
        when(grants.getString(1)).thenReturn(GRANT_CENTRAL, "GRANT SELECT ON *.* TO 'central'@'localhost'");
        sessao.exigirRejeicao();
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void rejeitaGrantsSemLinhasOuComLinhaNula(boolean temLinha) throws SQLException {
        var sessao = new SessaoSimulada();
        var grants = simularGrants(sessao);
        when(grants.next()).thenReturn(temLinha, temLinha, false);
        when(grants.getString(1)).thenReturn(GRANT_CENTRAL).thenReturn(null);
        sessao.exigirRejeicao();
        verify(grants).close();
    }

    private static ResultSet simularGrants(SessaoSimulada sessao) throws SQLException {
        var grants = mock(ResultSet.class);
        var comando = sessao.conexao.createStatement();
        doReturn(grants).when(comando).executeQuery("SHOW GRANTS");
        return grants;
    }

    @Test
    void rejeitaPoliticaIndeterminadaAntesDeConsultarGrants() throws SQLException {
        var sessao = new SessaoSimulada();
        var comando = sessao.conexao.createStatement();
        when(sessao.identidade.wasNull()).thenReturn(true);
        sessao.exigirRejeicao();
        verify(comando, never()).executeQuery("SHOW GRANTS");
        verify(sessao.identidade).close();
        verify(comando).close();
    }

    @Test
    void fechaConexaoSeCriacaoDoComandoFalhar() throws SQLException {
        var sessao = new SessaoSimulada();
        var falha = new SQLException("Falha sintética de criação.");
        doThrow(falha).when(sessao.conexao).createStatement();
        exigirFalhaJdbc(sessao, falha);
    }

    @ParameterizedTest
    @ValueSource(strings = {"SELECT @@server_uuid", "SELECT CURRENT_USER()", "SHOW GRANTS"})
    void interrompeNaConsultaComTimeout(String inicio) throws SQLException {
        var sessao = new SessaoSimulada();
        var comando = sessao.conexao.createStatement();
        var falha = new SQLTimeoutException("Tempo esgotado.");
        doThrow(falha).when(comando).executeQuery(startsWith(inicio));
        exigirFalhaJdbc(sessao, falha);
        verify(comando).close();
    }

    @ParameterizedTest
    @CsvSource({"0, 5000", "1200, 1200", "5000, 5000", "8750, 5000"})
    void limitaVerificacaoERestauraTempoOriginalAntesDaEntrega(int original, int limite) throws SQLException {
        var sessao = new SessaoSimulada();
        var conexao = sessao.conexao;
        when(conexao.getNetworkTimeout()).thenReturn(original);

        assertSame(conexao, validarOuFecharConexao(conexao, INSTANCIA, CENTRAL));

        var ordem = inOrder(conexao, sessao.identidade);
        ordem.verify(conexao).getNetworkTimeout();
        ordem.verify(conexao).setNetworkTimeout(any(), eq(limite));
        ordem.verify(conexao).createStatement();
        ordem.verify(sessao.identidade).close();
        ordem.verify(conexao).setNetworkTimeout(any(), eq(original));
        verify(conexao, never()).close();
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void fechaConexaoSeLeituraOuAplicacaoDoLimiteFalhar(boolean leitura) throws SQLException {
        var sessao = new SessaoSimulada();
        var falha = new SQLException("Timeout indisponível.");
        if (leitura) {
            doThrow(falha).when(sessao.conexao).getNetworkTimeout();
        } else {
            doThrow(falha).when(sessao.conexao).setNetworkTimeout(any(), anyInt());
        }
        exigirFalhaJdbc(sessao, falha);
        verify(sessao.conexao, never()).createStatement();
    }

    @Test
    void rejeitaTempoOriginalNegativoAntesDeConsultar() throws SQLException {
        var sessao = new SessaoSimulada();
        when(sessao.conexao.getNetworkTimeout()).thenReturn(-1);
        sessao.exigirRejeicao();
        verify(sessao.conexao, never()).createStatement();
    }

    @Test
    void falhaNaRestauracaoImpedeEntregaEPreservaFalhaDeFechamento() throws SQLException {
        var sessao = new SessaoSimulada();
        var falha = new SQLException("Restauração.");
        var fechamento = new SQLException("Fechamento.");
        when(sessao.conexao.getNetworkTimeout()).thenReturn(8750);
        doThrow(falha).when(sessao.conexao).setNetworkTimeout(any(), eq(8750));
        doThrow(fechamento).when(sessao.conexao).close();

        exigirFalhaJdbc(sessao, falha);
        verify(sessao.identidade).close();
        assertArrayEquals(new Throwable[]{fechamento}, falha.getSuppressed());
    }

    @Test
    void falhaAoFecharComandoImpedeEntregaDaConexao() throws SQLException {
        var sessao = new SessaoSimulada();
        var comando = sessao.conexao.createStatement();
        var falha = new SQLException("Comando não encerrado.");
        doThrow(falha).when(comando).close();
        exigirFalhaJdbc(sessao, falha);
    }

    @Test
    void preservaFalhaDeLeituraEOrdemDasFalhasDeFechamento() throws SQLException {
        var sessao = new SessaoSimulada();
        var comando = sessao.conexao.createStatement();
        var leitura = new SQLException("Leitura.");
        var resultado = new SQLException("Resultado.");
        var instrucao = new SQLException("Comando.");
        var conexao = new SQLException("Conexão.");
        doThrow(leitura).when(sessao.servidor).getString(1);
        doThrow(resultado).when(sessao.servidor).close();
        doThrow(instrucao).when(comando).close();
        doThrow(conexao).when(sessao.conexao).close();

        exigirFalhaJdbc(sessao, leitura);
        assertArrayEquals(new Throwable[]{resultado, instrucao, conexao}, leitura.getSuppressed());
    }

    @Test
    void evitaAutossupressaoAoFecharConexao() throws SQLException {
        var sessao = new SessaoSimulada();
        var falha = new SQLException("Falha compartilhada.");
        doThrow(falha).when(sessao.conexao).createStatement();
        doThrow(falha).when(sessao.conexao).close();
        exigirFalhaJdbc(sessao, falha);
        assertEquals(0, falha.getSuppressed().length);
    }

    private static void exigirFalhaJdbc(SessaoSimulada sessao, SQLException falha) throws SQLException {
        assertSame(falha, assertThrows(SQLException.class,
                () -> validarOuFecharConexao(sessao.conexao, INSTANCIA, CENTRAL)));
        verify(sessao.conexao).close();
    }

    private static Stream<Error> errosFatais() {
        return Stream.of(new OutOfMemoryError("Simulado"), new InternalError("Simulado"), new ThreadDeath());
    }

    @ParameterizedTest
    @MethodSource("errosFatais")
    void preservaErroFatalDaValidacaoMesmoSeFechamentoFalhar(Error fatal) throws SQLException {
        var sessao = new SessaoSimulada();
        doThrow(fatal).when(sessao.conexao).createStatement();
        doThrow(new SQLException("Fechamento.")).when(sessao.conexao).close();
        exigirErroFatal(sessao, fatal);
    }

    @ParameterizedTest
    @MethodSource("errosFatais")
    void priorizaErroFatalDoFechamentoSobreRejeicaoDeIdentidade(Error fatal) throws SQLException {
        var sessao = new SessaoSimulada();
        when(sessao.servidor.next()).thenReturn(false);
        doThrow(fatal).when(sessao.conexao).close();
        exigirErroFatal(sessao, fatal);
    }

    @ParameterizedTest
    @MethodSource("errosFatais")
    void recuperaErroFatalSuprimidoSeTambemFalharOFechamentoDaConexao(Error fatal) throws SQLException {
        var sessao = new SessaoSimulada();
        doThrow(new SQLException("Leitura.")).when(sessao.servidor).getString(1);
        doThrow(fatal).when(sessao.servidor).close();
        doThrow(new SQLException("Fechamento.")).when(sessao.conexao).close();
        exigirErroFatal(sessao, fatal);
    }

    private static void exigirErroFatal(SessaoSimulada sessao, Error fatal) throws SQLException {
        assertSame(fatal, assertThrows(Error.class,
                () -> validarOuFecharConexao(sessao.conexao, INSTANCIA, CENTRAL)));
        assertEquals(0, fatal.getSuppressed().length);
        verify(sessao.conexao).close();
    }

    @Test
    void confereAsTresFontesEmOrdemEEncerraOsRecursos() throws SQLException {
        var central = new SchemaSimulado();
        var a = new SchemaSimulado();
        var b = new SchemaSimulado();
        conferirSchemasVazios(List.of(central.fonte, a.fonte, b.fonte));

        var ordem = inOrder(central.fonte, central.conexao, a.fonte, a.conexao, b.fonte, b.conexao);
        for (var schema : List.of(central, a, b)) {
            ordem.verify(schema.fonte).getConnection();
            ordem.verify(schema.conexao).close();
            verify(schema.resultado).getLong(1);
            verify(schema.resultado).wasNull();
            schema.verificarSomenteConsulta();
        }
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 1, 2})
    void interrompeConferenciaNoPrimeiroSchemaOcupado(int indice) throws SQLException {
        var schemas = List.of(new SchemaSimulado(), new SchemaSimulado(), new SchemaSimulado());
        when(schemas.get(indice).resultado.getLong(1)).thenReturn(1L);
        var fontes = schemas.stream().map(schema -> schema.fonte).toList();

        assertThrows(AssertionError.class, () -> conferirSchemasVazios(fontes));
        for (int i = 0; i <= indice; i++) {
            schemas.get(i).verificarSomenteConsulta();
        }
        for (int i = indice + 1; i < schemas.size(); i++) {
            verifyNoInteractions(schemas.get(i).fonte);
        }
    }

    @Test
    void recusaQuantidadeIncorretaAntesDeAbrirConexoes() {
        var primeira = mock(DataSource.class);
        var segunda = mock(DataSource.class);
        assertThrows(AssertionError.class, () -> conferirSchemasVazios(List.of(primeira, segunda)));
        verifyNoInteractions(primeira, segunda);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void rejeitaContagemAusenteOuNulaNoUltimoSchema(boolean temLinha) throws SQLException {
        var central = new SchemaSimulado();
        var a = new SchemaSimulado();
        var b = new SchemaSimulado();
        when(b.resultado.next()).thenReturn(temLinha);
        when(b.resultado.wasNull()).thenReturn(temLinha);
        assertThrows(AssertionError.class, () -> conferirSchemasVazios(List.of(central.fonte, a.fonte, b.fonte)));
        if (!temLinha) {
            verify(b.resultado, never()).getLong(1);
        }
        b.verificarSomenteConsulta();
    }

    @Test
    void interrompeSeTerceiraFonteFalharAoAbrir() throws SQLException {
        var central = new SchemaSimulado();
        var a = new SchemaSimulado();
        var b = mock(DataSource.class);
        var falha = new SQLException("Terceira fonte indisponível.");
        when(b.getConnection()).thenThrow(falha);
        assertSame(falha, assertThrows(SQLException.class,
                () -> conferirSchemasVazios(List.of(central.fonte, a.fonte, b))));
        central.verificarSomenteConsulta();
        a.verificarSomenteConsulta();
        verify(b).getConnection();
        verifyNoMoreInteractions(b);
    }

    @Test
    void falhaNoLimiteDoSchemaInterrompeAntesDaConsulta() throws SQLException {
        var central = new SchemaSimulado();
        var a = new SchemaSimulado();
        var b = new SchemaSimulado();
        var falha = new SQLException("Limite indisponível.");
        doThrow(falha).when(a.conexao).setNetworkTimeout(any(), anyInt());

        assertSame(falha, assertThrows(SQLException.class,
                () -> conferirSchemasVazios(List.of(central.fonte, a.fonte, b.fonte))));
        central.verificarSomenteConsulta();
        verify(a.consulta, never()).executeQuery();
        verify(a.consulta).close();
        verify(a.conexao).close();
        verifyNoInteractions(b.fonte);
    }

    @Test
    void falhaDeConsultaPreservaRejeicaoMesmoComFalhaDeFechamento() throws SQLException {
        var central = new SchemaSimulado();
        var a = new SchemaSimulado();
        var b = new SchemaSimulado();
        var falha = new SQLException("Consulta recusada.");
        var fechamento = new SQLException("Fechamento recusado.");
        doThrow(falha).when(a.consulta).executeQuery();
        doThrow(fechamento).when(a.conexao).close();
        assertSame(falha, assertThrows(SQLException.class,
                () -> conferirSchemasVazios(List.of(central.fonte, a.fonte, b.fonte))));
        assertArrayEquals(new Throwable[]{fechamento}, falha.getSuppressed());
        verify(a.consulta).close();
        verifyNoInteractions(b.fonte);
    }

    private static final class SchemaSimulado {
        private final DataSource fonte = mock(DataSource.class);
        private final Connection conexao = mock(Connection.class);
        private final PreparedStatement consulta = mock(PreparedStatement.class);
        private final ResultSet resultado = mock(ResultSet.class);

        private SchemaSimulado() throws SQLException {
            when(fonte.getConnection()).thenReturn(conexao);
            when(conexao.prepareStatement(startsWith("SELECT "))).thenReturn(consulta);
            when(consulta.executeQuery()).thenReturn(resultado);
            when(resultado.next()).thenReturn(true, false);
        }

        private void verificarSomenteConsulta() throws SQLException {
            verify(fonte).getConnection();
            verify(conexao).prepareStatement(startsWith("SELECT "));
            verify(conexao).getNetworkTimeout();
            verify(conexao).setNetworkTimeout(any(), eq(5000));
            verify(consulta).executeQuery();
            verify(resultado).close();
            verify(consulta).close();
            verify(conexao).close();
            verifyNoMoreInteractions(fonte, conexao, consulta);
        }
    }

    private static final class SessaoSimulada {
        private final Connection conexao = mock(Connection.class);
        private final ResultSet servidor = mock(ResultSet.class);
        private final ResultSet identidade = mock(ResultSet.class);

        private SessaoSimulada() throws SQLException {
            var comando = mock(Statement.class);
            var grants = mock(ResultSet.class);
            when(conexao.createStatement()).thenReturn(comando);
            when(comando.executeQuery(startsWith("SELECT @@server_uuid"))).thenReturn(servidor);
            when(comando.executeQuery(startsWith("SELECT CURRENT_USER()"))).thenReturn(identidade);
            when(comando.executeQuery("SHOW GRANTS")).thenReturn(grants);
            when(servidor.next()).thenReturn(true, false);
            when(servidor.getString(1)).thenReturn(UUID_TESTE.toString());
            when(servidor.getString(2)).thenReturn(INSTANCIA.versao());
            when(servidor.getString(3)).thenReturn(CENTRAL.schema());
            when(servidor.getInt(4)).thenReturn(INSTANCIA.porta());
            when(identidade.next()).thenReturn(true, false);
            when(identidade.getString(1)).thenReturn(CENTRAL.conta());
            when(identidade.getString(2)).thenReturn("NONE");
            when(identidade.getString(3)).thenReturn("");
            when(grants.next()).thenReturn(true, false);
            when(grants.getString(1)).thenReturn("GRANT " + String.join(", ", CredenciaisProvisionamentoMySql.GRANTS_MIGRATION)
                    + " ON `sinteticoc`.* TO 'central'@'localhost'");
        }

        private void exigirRejeicao() throws SQLException {
            assertThrows(AssertionError.class, () -> validarOuFecharConexao(conexao, INSTANCIA, CENTRAL));
            verify(conexao).close();
        }
    }
}
