package com.empresa.erp.core.tenant.conexao;

import static com.empresa.erp.core.tenant.conexao.OnboardingMySqlIsoladoFixture.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.UUID;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

class OnboardingMySqlIsoladoFixtureTest {
    private static final UUID INSTANCIA = UUID.fromString("11111111-2222-4333-8444-555555555555");
    private static final String SCHEMA = "sintetico_a";
    private static final int PORTA = 15432;
    private static final String CONTA = "simulado@origem.test";
    private static final String CONSULTA = "SELECT @@server_uuid, DATABASE(), @@port, CURRENT_USER()";

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"   "})
    void rejeitaValorAusenteSemExporConteudo(String valor) {
        var falha = assertThrows(AssertionError.class, () -> validarValorObrigatorio("CAMPO_TESTE", valor));
        assertTrue(falha.getMessage().startsWith("Configuração ausente: CAMPO_TESTE"));
    }

    @Test
    void preservaValorObrigatorioSemNormalizar() {
        String valor = "  valor sintético  ";
        assertEquals(valor, validarValorObrigatorio("CAMPO_TESTE", valor));
    }

    @ParameterizedTest
    @CsvSource({
            "simulado, simulado@origem.test, false",
            "dpt_p03_simulado, dpt_p03_simulado@localhost, true"
    })
    void aceitaContaCompativelComAModalidade(String usuario, String conta, boolean p03) {
        validarConta(usuario, conta, p03);
    }

    @ParameterizedTest
    @CsvSource({
            "simulado, outro@origem.test",
            "simulado, simulado",
            "simulado, simulado@",
            "simulado, simulado@origem@outra"
    })
    void rejeitaContaIncompativelMesmoForaDoP03(String usuario, String conta) {
        var falha = assertThrows(AssertionError.class, () -> validarConta(usuario, conta, false));
        assertFalse(falha.getMessage().contains(conta));
        assertTrue(falha.getMessage().startsWith("Conta incompatível com o usuário da fixture."));
    }

    @ParameterizedTest
    @CsvSource({
            "simulado, simulado@localhost",
            "dpt_p03_simulado, dpt_p03_simulado@origem.test"
    })
    void exigePrefixoEOrigemDoP03(String usuario, String conta) {
        var falha = assertThrows(AssertionError.class, () -> validarConta(usuario, conta, true));
        assertFalse(falha.getMessage().contains(conta));
        assertTrue(falha.getMessage().startsWith("Conta fora do escopo P03."));
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void entregaMesmaConexaoNaModalidadeSolicitadaSemAlterarTransacao(boolean leitura) throws SQLException {
        var sessao = new SessaoSimulada();
        assertSame(sessao.conexao, sessao.validar(leitura));

        var ordem = inOrder(sessao.conexao, sessao.comando, sessao.linha);
        ordem.verify(sessao.conexao).setReadOnly(leitura);
        ordem.verify(sessao.conexao).createStatement();
        ordem.verify(sessao.comando).executeQuery(CONSULTA);
        ordem.verify(sessao.linha).next();
        ordem.verify(sessao.linha).getString(1);
        ordem.verify(sessao.linha).getString(2);
        ordem.verify(sessao.linha).getInt(3);
        ordem.verify(sessao.linha).getString(4);
        ordem.verify(sessao.linha).next();
        ordem.verify(sessao.linha).close();
        ordem.verify(sessao.comando).close();
        verifyNoMoreInteractions(sessao.conexao, sessao.comando, sessao.linha);
    }

    @ParameterizedTest
    @CsvSource({
            "1, aaaaaaaa-2222-4333-8444-555555555555",
            "2, sintetico_b",
            "4, outro@origem.test",
            "4, simulado@outra.test",
            "4,"
    })
    void rejeitaInstanciaSchemaOuContaEfetivaIncompativel(int coluna, String valor) throws SQLException {
        var sessao = new SessaoSimulada();
        when(sessao.linha.getString(coluna)).thenReturn(valor);
        sessao.exigirRejeicao();
    }

    @Test
    void rejeitaPortaDivergenteNaSessao() throws SQLException {
        var sessao = new SessaoSimulada();
        when(sessao.linha.getInt(3)).thenReturn(PORTA + 1);
        sessao.exigirRejeicao();
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void rejeitaConsultaDeIdentidadeSemLinhaOuComLinhaExtra(boolean temLinhas) throws SQLException {
        var sessao = new SessaoSimulada();
        when(sessao.linha.next()).thenReturn(temLinhas, temLinhas, false);
        sessao.exigirRejeicao();
        verify(sessao.linha, times(temLinhas ? 2 : 1)).next();
    }

    @Test
    void fechaConexaoSemConsultarSeModalidadeFalhar() throws SQLException {
        var sessao = new SessaoSimulada();
        var falha = new SQLException("Modalidade.");
        doThrow(falha).when(sessao.conexao).setReadOnly(false);
        sessao.exigirFalha(falha);
        verify(sessao.conexao, never()).createStatement();
    }

    @Test
    void fechaConexaoSeCriacaoDoComandoFalhar() throws SQLException {
        var sessao = new SessaoSimulada();
        var falha = new SQLException("Criação.");
        doThrow(falha).when(sessao.conexao).createStatement();
        sessao.exigirFalha(falha);
        verifyNoInteractions(sessao.comando, sessao.linha);
    }

    @Test
    void fechaComandoEConexaoSeConsultaFalhar() throws SQLException {
        var sessao = new SessaoSimulada();
        var falha = new SQLException("Consulta.");
        doThrow(falha).when(sessao.comando).executeQuery(CONSULTA);
        sessao.exigirFalha(falha);
        verify(sessao.comando).close();
        verifyNoInteractions(sessao.linha);
    }

    @Test
    void fechaRecursosSeLeituraDaContaFalhar() throws SQLException {
        var sessao = new SessaoSimulada();
        var falha = new SQLException("Leitura.");
        doThrow(falha).when(sessao.linha).getString(4);
        sessao.exigirFalha(falha);
        verify(sessao.linha).close();
        verify(sessao.comando).close();
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void falhaAoFecharResultadoOuComandoImpedeEntrega(boolean resultado) throws SQLException {
        var sessao = new SessaoSimulada();
        var falha = new SQLException("Fechamento.");
        if (resultado) {
            doThrow(falha).when(sessao.linha).close();
        } else {
            doThrow(falha).when(sessao.comando).close();
        }
        sessao.exigirFalha(falha);
        verify(sessao.linha).close();
        verify(sessao.comando).close();
    }

    @Test
    void preservaRejeicaoDaContaQuandoFechamentoFalha() throws SQLException {
        var sessao = new SessaoSimulada();
        var fechamento = new SQLException("Conexão.");
        when(sessao.linha.getString(4)).thenReturn("outro@origem.test");
        doThrow(fechamento).when(sessao.conexao).close();
        var falha = sessao.exigirRejeicao();
        assertArrayEquals(new Throwable[]{fechamento}, falha.getSuppressed());
    }

    @Test
    void preservaFalhaInicialEOrdemDosFechamentosSimultaneos() throws SQLException {
        var sessao = new SessaoSimulada();
        var leitura = new SQLException("Leitura.");
        var resultado = new SQLException("Resultado.");
        var comando = new SQLException("Comando.");
        var conexao = new SQLException("Conexão.");
        doThrow(leitura).when(sessao.linha).getString(4);
        doThrow(resultado).when(sessao.linha).close();
        doThrow(comando).when(sessao.comando).close();
        doThrow(conexao).when(sessao.conexao).close();
        sessao.exigirFalha(leitura);
        assertArrayEquals(new Throwable[]{resultado, comando, conexao}, leitura.getSuppressed());
    }

    @Test
    void evitaAutossupressaoNaRejeicaoDaConexao() throws SQLException {
        var sessao = new SessaoSimulada();
        var falha = new SQLException("Falha compartilhada.");
        doThrow(falha).when(sessao.conexao).setReadOnly(false);
        doThrow(falha).when(sessao.conexao).close();
        sessao.exigirFalha(falha);
        assertEquals(0, falha.getSuppressed().length);
    }

    private static Stream<Error> errosFatais() {
        return Stream.of(new InternalError("Simulado"), new ThreadDeath());
    }

    @ParameterizedTest
    @MethodSource("errosFatais")
    void propagaErroFatalDaValidacaoMesmoSeConexaoNaoFechar(Error fatal) throws SQLException {
        var sessao = new SessaoSimulada();
        doThrow(fatal).when(sessao.linha).getString(4);
        doThrow(new SQLException("Conexão.")).when(sessao.conexao).close();
        sessao.exigirErroFatal(fatal);
        verify(sessao.linha).close();
        verify(sessao.comando).close();
    }

    @ParameterizedTest
    @MethodSource("errosFatais")
    void priorizaErroFatalDoFechamentoSobreFalhaDeModalidade(Error fatal) throws SQLException {
        var sessao = new SessaoSimulada();
        doThrow(new SQLException("Modalidade.")).when(sessao.conexao).setReadOnly(true);
        doThrow(fatal).when(sessao.conexao).close();
        sessao.exigirErroFatal(fatal);
        verify(sessao.conexao, never()).createStatement();
    }

    @ParameterizedTest
    @MethodSource("errosFatais")
    void propagaErroFatalSuprimidoNoResultadoMesmoQuandoConexaoFecha(Error fatal) throws SQLException {
        var sessao = new SessaoSimulada();
        var falha = new SQLException("Leitura.");
        doThrow(falha).when(sessao.linha).getString(4);
        doThrow(fatal).when(sessao.linha).close();
        sessao.exigirErroFatal(fatal);
        assertArrayEquals(new Throwable[]{fatal}, falha.getSuppressed());
        verify(sessao.comando).close();
    }

    private static final class SessaoSimulada {
        private final Connection conexao = mock(Connection.class);
        private final Statement comando = mock(Statement.class);
        private final ResultSet linha = mock(ResultSet.class);

        private SessaoSimulada() throws SQLException {
            when(conexao.createStatement()).thenReturn(comando);
            when(comando.executeQuery(CONSULTA)).thenReturn(linha);
            when(linha.next()).thenReturn(true, false);
            when(linha.getString(1)).thenReturn(INSTANCIA.toString());
            when(linha.getString(2)).thenReturn(SCHEMA);
            when(linha.getInt(3)).thenReturn(PORTA);
            when(linha.getString(4)).thenReturn(CONTA);
        }

        private Connection validar(boolean leitura) throws SQLException {
            return validarOuFecharConexao(conexao, leitura, INSTANCIA, SCHEMA, PORTA, CONTA);
        }

        private AssertionError exigirRejeicao() throws SQLException {
            var falha = assertThrows(AssertionError.class, () -> validar(false));
            assertTrue(falha.getMessage().startsWith("Instância, schema ou conta diverge da fixture."));
            assertFalse(falha.getMessage().contains(CONTA));
            verify(linha).close();
            verify(comando).close();
            verify(conexao).close();
            return falha;
        }

        private void exigirFalha(SQLException esperada) throws SQLException {
            assertSame(esperada, assertThrows(SQLException.class, () -> validar(false)));
            verify(conexao).close();
        }

        private void exigirErroFatal(Error fatal) throws SQLException {
            assertSame(fatal, assertThrows(Error.class, () -> validar(true)));
            verify(conexao).close();
        }
    }
}
