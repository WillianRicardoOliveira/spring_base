package com.empresa.erp.core.tenant.conexao;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Properties;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.empresa.erp.core.exception.ValidacaoException;
import com.empresa.erp.core.tenant.conexao.PoliticaDestinoTenant.Ambiente;
import com.empresa.erp.core.tenant.conexao.PoliticaDestinoTenant.AutorizacaoSocket;
import com.empresa.erp.core.tenant.conexao.PoliticaDestinoTenant.DestinoPermitido;
import com.empresa.erp.core.tenant.servidor.HostnameServidorBanco;

/**
 * Valida a selecao, o conteudo e a aplicacao da politica externa de destino
 * dos bancos empresariais, sem estabelecer conexoes.
 */
class PoliticaDestinoTenantTest {

    /**
     * Verifica que o ID seleciona a regra correspondente e que o snapshot
     * contem somente as propriedades da politica autorizada.
     */
    @org.junit.jupiter.api.Tag("integracao-externa")
    @Test
    @DisplayName("Gera snapshot integro para o servidor selecionado")
    void geraSnapshotIntegroParaServidorSelecionado() throws UnknownHostException {
        InetAddress[] loopbacks = Arrays.stream(InetAddress.getAllByName("localhost"))
                .filter(InetAddress::isLoopbackAddress)
                .distinct()
                .toArray(InetAddress[]::new);
        assertThat(loopbacks).isNotEmpty();

        String[] enderecosNumericos = Arrays.stream(loopbacks)
                .map(InetAddress::getHostAddress)
                .toArray(String[]::new);

        PoliticaDestinoTenant politica = criarPolitica(
                Ambiente.DESENVOLVIMENTO,
                true,
                Map.of(
                        11L, destino("localhost", 3306, enderecosNumericos),
                        22L, destino("localhost", 3307, enderecosNumericos)
                ));

        Properties snapshot = politica.paraConexao(22L, "localhost", 3307);

        assertThat(snapshot.stringPropertyNames())
                .containsExactlyInAnyOrder(
                        PoliticaDestinoTenant.PROPRIEDADE_SERVIDOR_ID,
                        PoliticaDestinoTenant.PROPRIEDADE_AMBIENTE,
                        PoliticaDestinoTenant.PROPRIEDADE_LOOPBACK,
                        PoliticaDestinoTenant.PROPRIEDADE_HOSTNAME,
                        PoliticaDestinoTenant.PROPRIEDADE_PORTA,
                        PoliticaDestinoTenant.PROPRIEDADE_ENDERECOS);

        assertThat(snapshot.getProperty(
                PoliticaDestinoTenant.PROPRIEDADE_SERVIDOR_ID))
                .isEqualTo("22");
        assertThat(snapshot.getProperty(
                PoliticaDestinoTenant.PROPRIEDADE_AMBIENTE))
                .isEqualTo("DESENVOLVIMENTO");
        assertThat(snapshot.getProperty(
                PoliticaDestinoTenant.PROPRIEDADE_LOOPBACK))
                .isEqualTo("true");
        assertThat(snapshot.getProperty(
                PoliticaDestinoTenant.PROPRIEDADE_HOSTNAME))
                .isEqualTo("localhost");
        assertThat(snapshot.getProperty(
                PoliticaDestinoTenant.PROPRIEDADE_PORTA))
                .isEqualTo("3307");

        String[] enderecosCodificados = Arrays.stream(loopbacks)
                .map(InetAddress::getAddress)
                .map(PoliticaDestinoTenantTest::codificarEndereco)
                .toArray(String[]::new);
        assertThat(snapshot.getProperty(
                PoliticaDestinoTenant.PROPRIEDADE_ENDERECOS).split(","))
                .containsExactlyInAnyOrder(enderecosCodificados);
    }

    /**
     * Verifica que um identificador ausente na politica e rejeitado.
     */
    @Test
    @DisplayName("Rejeita servidor nao autorizado")
    void rejeitaServidorNaoAutorizado() {
        PoliticaDestinoTenant politica = criarPolitica(
                Ambiente.PRODUCAO,
                false,
                Map.of(11L, destino("db.example", 3306, "10.0.0.10")));

        assertThatThrownBy(() ->
                politica.paraConexao(99L, "db.example", 3306))
                .isInstanceOf(ValidacaoException.class)
                .hasMessage("Destino de banco nao autorizado.");
    }

    /**
     * Verifica a correspondencia exata do hostname e da porta com a regra.
     */
    @Test
    @DisplayName("Rejeita hostname ou porta divergentes da regra")
    void rejeitaHostnameOuPortaDivergentes() {
        PoliticaDestinoTenant politica = criarPolitica(
                Ambiente.PRODUCAO,
                false,
                Map.of(11L, destino("db.example", 3306, "10.0.0.10")));

        assertThatThrownBy(() ->
                politica.paraConexao(11L, "outro.example", 3306))
                .isInstanceOf(ValidacaoException.class);

        assertThatThrownBy(() ->
                politica.paraConexao(11L, "db.example", 3307))
                .isInstanceOf(ValidacaoException.class);
    }

    /**
     * Verifica que a configuracao de enderecos aceita somente literais
     * numericos validos.
     */
    @Test
    @DisplayName("Rejeita hostname e literal IP invalido na lista autorizada")
    void rejeitaHostnameOuLiteralIpInvalidoNaListaAutorizada() {
        for (String endereco : List.of("db.internal", "256.0.0.1")) {
            assertThatThrownBy(() ->
                    destino("db.example", 3306, endereco))
                    .as("Endereco configurado: %s", endereco)
                    .isInstanceOf(ValidacaoException.class);
        }
    }

    /**
     * Verifica que uma resolucao mista falha integralmente quando contem
     * endereco autorizado e endereco fora da lista exata.
     */
    @Test
    @DisplayName("Rejeita resolucao que mistura enderecos autorizados e nao autorizados")
    void rejeitaResolucaoMistaComEnderecoNaoAutorizado() {
        Properties propriedades = propriedadesSocket(
                "PRODUCAO",
                "false",
                "db.example",
                "3306",
                codificarEndereco(new byte[] {10, 0, 0, 10}));

        AutorizacaoSocket autorizacao = PoliticaDestinoTenant.autorizacaoSocket(
                propriedades,
                "db.example",
                3306);

        autorizacao.validarEnderecosResolvidos(
                new InetAddress[] {endereco(new byte[] {10, 0, 0, 10})});

        assertThatThrownBy(() ->
                autorizacao.validarEnderecosResolvidos(new InetAddress[] {
                        endereco(new byte[] {10, 0, 0, 10}),
                        endereco(new byte[] {10, 0, 0, 11})
                }))
                .isInstanceOf(ValidacaoException.class)
                .hasMessage("Destino de banco nao autorizado.");
    }

    /**
     * Verifica que loopback so e aceito com autorizacao explicita em
     * desenvolvimento.
     */
    @Test
    @DisplayName("Restringe loopback ao ambiente de desenvolvimento autorizado")
    void restringeLoopbackAoDesenvolvimentoAutorizado() {
        assertThatThrownBy(() -> criarPolitica(
                Ambiente.DESENVOLVIMENTO,
                false,
                Map.of(11L, destino("localhost", 3306, "127.0.0.1"))))
                .isInstanceOf(ValidacaoException.class);

        assertThatThrownBy(() -> criarPolitica(
                Ambiente.PRODUCAO,
                false,
                Map.of(11L, destino("localhost", 3306, "127.0.0.1"))))
                .isInstanceOf(ValidacaoException.class);

        assertThatThrownBy(() -> criarPolitica(
                Ambiente.PRODUCAO,
                true,
                Map.of(11L, destino("db.example", 3306, "10.0.0.10"))))
                .isInstanceOf(ValidacaoException.class);
    }

    /**
     * Verifica que snapshots ausentes, corrompidos ou incompatíveis com o
     * endpoint recebido falham de forma fechada.
     */
    @Test
    @DisplayName("Falha fechada diante de snapshot invalido ou endpoint divergente")
    void falhaFechadaParaSnapshotInvalidoOuEndpointDivergente() {
        assertThatThrownBy(() ->
                PoliticaDestinoTenant.autorizacaoSocket(
                        new Properties(),
                        "db.example",
                        3306))
                .isInstanceOf(ValidacaoException.class)
                .hasMessage("Destino de banco nao autorizado.");

        Properties snapshotCorrompido = propriedadesSocket(
                "PRODUCAO",
                "false",
                "db.example",
                "3306",
                "!");

        assertThatThrownBy(() ->
                PoliticaDestinoTenant.autorizacaoSocket(
                        snapshotCorrompido,
                        "db.example",
                        3306))
                .isInstanceOf(ValidacaoException.class)
                .hasMessage("Destino de banco nao autorizado.");

        Properties snapshotValido = propriedadesSocket(
                "PRODUCAO",
                "false",
                "db.example",
                "3306",
                codificarEndereco(new byte[] {10, 0, 0, 10}));

        assertThatThrownBy(() ->
                PoliticaDestinoTenant.autorizacaoSocket(
                        snapshotValido,
                        "outro.example",
                        3306))
                .isInstanceOf(ValidacaoException.class)
                .hasMessage("Destino de banco nao autorizado.");

        assertThatThrownBy(() ->
                PoliticaDestinoTenant.autorizacaoSocket(
                        snapshotValido,
                        "db.example",
                        3307))
                .isInstanceOf(ValidacaoException.class)
                .hasMessage("Destino de banco nao autorizado.");
    }

    private static PoliticaDestinoTenant criarPolitica(
            Ambiente ambiente,
            boolean loopbackAutorizado,
            Map<Long, DestinoPermitido> destinos) {
        return new PoliticaDestinoTenant(ambiente, loopbackAutorizado, destinos);
    }

    private static DestinoPermitido destino(
            String hostname,
            int porta,
            String... enderecosNumericos) {
        return new DestinoPermitido(
                new HostnameServidorBanco(hostname),
                porta,
                List.of(enderecosNumericos));
    }

    private static Properties propriedadesSocket(
            String ambiente,
            String loopback,
            String hostname,
            String porta,
            String enderecos) {
        Properties propriedades = new Properties();
        propriedades.setProperty(
                PoliticaDestinoTenant.PROPRIEDADE_AMBIENTE,
                ambiente);
        propriedades.setProperty(
                PoliticaDestinoTenant.PROPRIEDADE_LOOPBACK,
                loopback);
        propriedades.setProperty(
                PoliticaDestinoTenant.PROPRIEDADE_HOSTNAME,
                hostname);
        propriedades.setProperty(
                PoliticaDestinoTenant.PROPRIEDADE_PORTA,
                porta);
        propriedades.setProperty(
                PoliticaDestinoTenant.PROPRIEDADE_ENDERECOS,
                enderecos);
        return propriedades;
    }

    private static String codificarEndereco(byte[] endereco) {
        return Base64.getUrlEncoder()
                .withoutPadding()
                .encodeToString(endereco);
    }

    private static InetAddress endereco(byte[] endereco) {
        try {
            return InetAddress.getByAddress(endereco);
        } catch (UnknownHostException excecao) {
            throw new AssertionError("Bytes de endereco invalidos no teste.", excecao);
        }
    }

    @org.junit.jupiter.api.Test
    void rejeitaContaOuInstanciaDivergenteNaSonda() throws Exception {
        var conexao = org.mockito.Mockito.mock(java.sql.Connection.class);
        var comando = org.mockito.Mockito.mock(java.sql.Statement.class);
        var dados = org.mockito.Mockito.mock(java.sql.ResultSet.class);
        var servidor = java.util.UUID.randomUUID();
        org.mockito.Mockito.when(conexao.createStatement()).thenReturn(comando);
        org.mockito.Mockito.when(comando.executeQuery("SELECT DATABASE(), @@server_uuid, CURRENT_USER(), CURRENT_ROLE()"))
                .thenReturn(dados);
        org.mockito.Mockito.when(dados.next()).thenReturn(true, false);
        org.mockito.Mockito.when(dados.getString(1)).thenReturn("erp_tenant");
        org.mockito.Mockito.when(dados.getString(2)).thenReturn(servidor.toString());
        org.mockito.Mockito.when(dados.getString(3)).thenReturn("outra_conta@localhost");
        org.mockito.Mockito.when(dados.getString(4)).thenReturn("NONE");
        org.junit.jupiter.api.Assertions.assertFalse(SondaObservacaoProvisionamentoMySql.confirmarContaInstancia(
                conexao, servidor, "observador@localhost", "erp_tenant",
                System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(5)));
    }
}
