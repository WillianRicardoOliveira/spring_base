package com.empresa.erp.core.tenant.conexao;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.sql.Connection;
import java.sql.SQLException;

import org.hibernate.engine.jdbc.connections.spi.MultiTenantConnectionProvider;
import org.hibernate.service.UnknownUnwrapTypeException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.support.ScopeNotActiveException;

import com.empresa.erp.core.exception.ValidacaoException;
import com.empresa.erp.core.tenant.contexto.ContextoTenant;

/**
 * Verifica a seleção do tenant e o contrato de aquisição e devolução JDBC.
 */
class ProvedorConexaoTenantTest {

    private final GerenciadorPoolsTenant gerenciador =
            mock(GerenciadorPoolsTenant.class);
    private final ContextoTenant contexto = mock(ContextoTenant.class);
    private final ProvedorConexaoTenant provedor =
            new ProvedorConexaoTenant(gerenciador, contexto);

    @Test
    void adquireAConexaoNativaQuandoOIdentificadorCorrespondeAoContexto()
            throws SQLException {
        Connection conexao = mock(Connection.class);
        when(contexto.getIdTenant()).thenReturn(10L);
        when(gerenciador.obterConexao()).thenReturn(conexao);

        assertThat(provedor.getConnection(10L)).isSameAs(conexao);

        verify(gerenciador).obterConexao();
        verifyNoInteractions(conexao);
    }

    @Test
    void rejeitaTenantAnteriorEAceitaOAtualAposTrocaDeContexto() throws SQLException {
        Connection conexaoA = mock(Connection.class);
        Connection conexaoB = mock(Connection.class);
        when(gerenciador.obterConexao()).thenReturn(conexaoA, conexaoB);
        when(contexto.getIdTenant()).thenReturn(10L);

        assertThat(provedor.getConnection(10L)).isSameAs(conexaoA);
        verify(gerenciador).obterConexao();
        clearInvocations(gerenciador);

        when(contexto.getIdTenant()).thenReturn(20L);
        assertThatThrownBy(() -> provedor.getConnection(10L))
                .isInstanceOf(SQLException.class);
        verifyNoInteractions(gerenciador);

        assertThat(provedor.getConnection(20L)).isSameAs(conexaoB);
        verify(gerenciador).obterConexao();
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(longs = {0, -1})
    void rejeitaIdentificadorAusenteOuInvalidoAntesDeConsultarOContexto(
            Long identificador
    ) {
        assertThatThrownBy(() -> provedor.getConnection(identificador))
                .isInstanceOf(SQLException.class);

        verifyNoInteractions(contexto, gerenciador);
    }

    @Test
    void rejeitaIdentificadorDivergenteInclusiveNaAquisicaoDeLeitura() {
        when(contexto.getIdTenant()).thenReturn(10L);

        assertThatThrownBy(() -> provedor.getConnection(20L))
                .isInstanceOf(SQLException.class);
        assertThatThrownBy(() -> provedor.getReadOnlyConnection(20L))
                .isInstanceOf(SQLException.class);

        verifyNoInteractions(gerenciador);
    }

    @Test
    void rejeitaContextoSemTenantDefinido() {
        when(contexto.getIdTenant())
                .thenThrow(new ValidacaoException("Tenant nao informado."));

        assertThatThrownBy(() -> provedor.getConnection(10L))
                .isInstanceOf(SQLException.class)
                .hasMessage("Conexão empresarial não permitida.");

        verifyNoInteractions(gerenciador);
    }

    @Test
    void rejeitaContextoQueRetornaIdentificadorNulo() {
        when(contexto.getIdTenant()).thenReturn(null);

        assertThatThrownBy(() -> provedor.getConnection(10L))
                .isInstanceOf(SQLException.class)
                .hasMessage("Conexão empresarial não permitida.");

        verify(contexto).getIdTenant();
        verifyNoInteractions(gerenciador);
    }

    @Test
    void rejeitaAquisicaoForaDoEscopoDaRequisicao() {
        when(contexto.getIdTenant()).thenThrow(new ScopeNotActiveException(
                "contextoTenant",
                "request",
                new IllegalStateException("Escopo indisponível no teste.")
        ));

        assertThatThrownBy(() -> provedor.getConnection(10L))
                .isInstanceOf(SQLException.class)
                .hasMessage("Conexão empresarial não permitida.");

        verifyNoInteractions(gerenciador);
    }

    @Test
    void recusaAquisicaoSemIdentificadorMesmoComContextoDisponivel() {
        when(contexto.getIdTenant()).thenReturn(10L);

        assertThatThrownBy(provedor::getAnyConnection)
                .isInstanceOf(SQLException.class);

        verifyNoInteractions(contexto, gerenciador);
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(longs = 20)
    void devolveAPropriaConexaoSemConsultarOContextoOuSelecionarOutroPool(
            Long identificadorNaDevolucao
    ) throws SQLException {
        Connection conexao = mock(Connection.class);

        provedor.releaseConnection(identificadorNaDevolucao, conexao);

        verify(conexao).close();
        verifyNoInteractions(contexto, gerenciador);
    }

    @Test
    void usaOMesmoFluxoDeAquisicaoEDevolucaoParaLeitura()
            throws SQLException {
        Connection conexao = mock(Connection.class);
        when(contexto.getIdTenant()).thenReturn(10L);
        when(gerenciador.obterConexao()).thenReturn(conexao);

        Connection emprestada = provedor.getReadOnlyConnection(10L);
        assertThat(emprestada).isSameAs(conexao);

        verify(contexto).getIdTenant();
        verify(gerenciador).obterConexao();
        clearInvocations(contexto, gerenciador);
        when(contexto.getIdTenant())
                .thenThrow(new ValidacaoException("Tenant nao informado."));

        provedor.releaseReadOnlyConnection(10L, emprestada);

        verify(conexao).close();
        verifyNoInteractions(contexto, gerenciador);
    }

    @Test
    void fechaORecursoRecebidoNaLimpezaSemTenancy() throws SQLException {
        Connection conexao = mock(Connection.class);

        provedor.releaseAnyConnection(conexao);

        verify(conexao).close();
        verifyNoInteractions(contexto, gerenciador);
    }

    @Test
    void preservaAFalhaDeAquisicaoProduzidaPeloGerenciador() {
        ValidacaoException falha = new ValidacaoException("Tenant indisponível.");
        when(contexto.getIdTenant()).thenReturn(10L);
        when(gerenciador.obterConexao()).thenThrow(falha);

        assertThatThrownBy(() -> provedor.getConnection(10L))
                .isSameAs(falha);

        verify(gerenciador).obterConexao();
    }

    @Test
    void preservaAFalhaJDBCDeDevolucao() throws SQLException {
        Connection conexao = mock(Connection.class);
        SQLException falha = new SQLException("Falha sintética de devolução.");
        doThrow(falha).when(conexao).close();

        assertThatThrownBy(() -> provedor.releaseConnection(10L, conexao))
                .isSameAs(falha);

        verify(conexao).close();
        verifyNoInteractions(contexto, gerenciador);
    }

    @Test
    void rejeitaLiberacaoAgressivaETiposIncompativeisNoUnwrap() {
        assertThat(provedor.supportsAggressiveRelease()).isFalse();
        assertThat(provedor.isUnwrappableAs(MultiTenantConnectionProvider.class))
                .isTrue();
        assertThat(provedor.unwrap(MultiTenantConnectionProvider.class))
                .isSameAs(provedor);
        assertThat(provedor.isUnwrappableAs(Connection.class)).isFalse();
        assertThatThrownBy(() -> provedor.unwrap(Connection.class))
                .isInstanceOf(UnknownUnwrapTypeException.class);

        verifyNoInteractions(contexto, gerenciador);
    }
}
