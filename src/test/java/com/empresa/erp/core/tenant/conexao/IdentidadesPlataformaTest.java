package com.empresa.erp.core.tenant.conexao;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockConstruction;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.SQLFeatureNotSupportedException;
import java.sql.Statement;
import java.util.Properties;
import java.util.function.Supplier;

import javax.sql.DataSource;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import com.empresa.erp.core.tenant.conexao.GrantsProvisionamentoTenant.FluxoAuditoria;
import com.zaxxer.hikari.HikariDataSource;

class IdentidadesPlataformaTest {

    private final HikariDataSource runtime = mock(HikariDataSource.class);
    private final MockEnvironment ambiente = new MockEnvironment();
    private final IdentidadesPlataforma identidades = new IdentidadesPlataforma(runtime, ambiente);
    private final DataSource jpa = identidades.fonteJpa();
    private final DataSource dedicada = mock(DataSource.class);

    @Test
    void cadastroNaoDependeDeAcionadoresENaoAceitaCredenciaisAvulsas() throws SQLException {
        var cadastro = mock(Connection.class);
        when(runtime.getConnection()).thenReturn(cadastro);
        assertSame(cadastro, jpa.getConnection());
        assertThrows(SQLFeatureNotSupportedException.class, () -> jpa.getConnection("outro", "sintetico"));
    }

    @ParameterizedTest
    @EnumSource(FluxoAuditoria.class)
    void naoAdmiteCredencialAusente(FluxoAuditoria fluxo) throws SQLException {
        assertThrows(IllegalStateException.class, () -> identidades.preparar(fluxo));
        verify(runtime, never()).getConnection();
    }

    @ParameterizedTest
    @ValueSource(strings = {"cadastro", "migrador", "revogador"})
    void rejeitaSobreposicaoAntesDeConectar(String usuario) throws SQLException {
        configurar(usuario);
        assertThrows(IllegalStateException.class, () -> identidades.preparar(FluxoAuditoria.PROVISIONAMENTO));
        verify(runtime, never()).getConnection();
    }

    private void configurar(String usuario) {
        ambiente.withProperty("app.tenant.auditoria.runtime-schema", "central")
                .withProperty("app.tenant.auditoria.runtime-conta", "cadastro@host")
                .withProperty("app.datasource.plataforma.migracao.usuario", "migrador")
                .withProperty("app.datasource.plataforma.revogacao.conta", "revogador@outro")
                .withProperty("app.datasource.plataforma.provisionamento.conta", usuario + "@host")
                .withProperty("app.datasource.plataforma.provisionamento.senha", "sintetico");
        var tls = new Properties();
        tls.setProperty("sslMode", "VERIFY_IDENTITY");
        when(runtime.getDataSourceProperties()).thenReturn(tls);
        when(runtime.getUsername()).thenReturn("cadastro");
        when(runtime.getJdbcUrl()).thenReturn("jdbc:mysql://teste.invalid/central");
    }

    @ParameterizedTest
    @EnumSource(FluxoAuditoria.class)
    void validaNaComposicaoENovamenteNaConexaoDeTrabalho(FluxoAuditoria fluxo) throws SQLException {
        configurar("provisionador");
        String conta = fluxo == FluxoAuditoria.PROVISIONAMENTO ? "provisionador@host" : "revogador@outro";
        ambiente.withProperty("app.datasource.plataforma.revogacao.senha", "sintetico");
        var central = conexao("servidor", "cadastro@host");
        when(runtime.getConnection()).thenReturn(central);
        var inicial = conexao("servidor", conta);
        var trabalho = conexao("servidor", conta);
        try (var grants = mockStatic(GrantsProvisionamentoTenant.class);
                var fontes = mockConstruction(DriverManagerDataSource.class, (fonte, contexto) -> {
                    assertEquals(conta.split("@")[0], contexto.arguments().get(1));
                    when(fonte.getConnection()).thenReturn(inicial, trabalho);
                })) {
            for (var conexao : new Connection[]{inicial, trabalho}) {
                grants.when(() -> GrantsProvisionamentoTenant.auditoriaEssencial(eq(conexao), eq("central"),
                        eq(conta), eq(fluxo), anyLong())).thenReturn(true);
            }
            var finalidade = identidades.preparar(fluxo);
            verify(inicial).close();
            finalidade.executar(() -> {
                try (var aberta = jpa.getConnection()) {
                    assertSame(trabalho, aberta);
                } catch (SQLException falha) {
                    throw new AssertionError(falha);
                }
            });
            assertEquals(1, fontes.constructed().size());
            verify(trabalho).close();
            verify(central).close();
        }
    }

    @ParameterizedTest
    @EnumSource(FluxoAuditoria.class)
    void requiresNewUsaOutraConexaoDaMesmaFinalidadeERetomaAExterna(FluxoAuditoria fluxo) throws SQLException {
        var primeira = conexao("servidor");
        var segunda = conexao("servidor");
        when(dedicada.getConnection()).thenReturn(primeira, segunda);
        var gerente = new DataSourceTransactionManager(jpa);
        var externa = new TransactionTemplate(gerente);
        var nova = new TransactionTemplate(gerente);
        nova.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        var finalidade = finalidade(fluxo);
        try (var grants = mockStatic(GrantsProvisionamentoTenant.class)) {
            for (var conexao : new Connection[]{primeira, segunda}) {
                grants.when(() -> GrantsProvisionamentoTenant.auditoriaEssencial(eq(conexao), eq("central"),
                        eq("servico@host"), eq(fluxo), anyLong())).thenReturn(true);
            }
            finalidade.executar(() -> externa.executeWithoutResult(status -> {
                assertSame(primeira, DataSourceUtils.getConnection(jpa));
                nova.executeWithoutResult(interna -> {
                    assertSame(segunda, DataSourceUtils.getConnection(jpa));
                    interna.setRollbackOnly();
                });
                assertSame(primeira, DataSourceUtils.getConnection(jpa));
            }));
        }
        verify(primeira).commit();
        verify(segunda).rollback();
        verify(primeira).close();
        verify(segunda).close();
        verify(runtime, never()).getConnection();
    }

    @Test
    void naoTrocaIdentidadeDuranteTransacaoDeCadastro() throws SQLException {
        when(runtime.getConnection()).thenReturn(mock(Connection.class));
        var finalidade = finalidade(FluxoAuditoria.REVOGACAO);
        new TransactionTemplate(new DataSourceTransactionManager(jpa)).executeWithoutResult(status -> {
            assertThrows(IllegalStateException.class, () -> finalidade.executar(() -> {}));
        });
        verify(dedicada, never()).getConnection();
    }

    @Test
    void capturaSomenteFinalidadeERestauraRuntimeMesmoAposFalha() throws SQLException {
        var cadastro = mock(Connection.class);
        when(runtime.getConnection()).thenReturn(cadastro);
        var falha = new SQLException();
        when(dedicada.getConnection()).thenThrow(falha);
        Supplier<Void> tarefa = finalidade(FluxoAuditoria.PROVISIONAMENTO).executar(() ->
                IdentidadesPlataforma.capturarFinalidade(() -> {
                    assertSame(falha, assertThrows(SQLException.class, jpa::getConnection));
                    throw new IllegalArgumentException();
                }));
        assertSame(cadastro, jpa.getConnection());
        assertThrows(IllegalArgumentException.class, tarefa::get);
        assertSame(cadastro, jpa.getConnection());
        verify(dedicada).getConnection();
    }

    @ParameterizedTest
    @ValueSource(strings = {"outro", "servidor"})
    void rejeitaServidorDivergenteOuGrantsInvalidosSemUsarCadastro(String servidor) throws SQLException {
        var rejeitada = conexao(servidor);
        when(dedicada.getConnection()).thenReturn(rejeitada);
        try (var grants = mockStatic(GrantsProvisionamentoTenant.class)) {
            finalidade(FluxoAuditoria.REVOGACAO).executar(() -> {
                assertThrows(IllegalStateException.class, jpa::getConnection);
            });
            if ("outro".equals(servidor)) {
                grants.verifyNoInteractions();
            } else {
                grants.verify(() -> GrantsProvisionamentoTenant.auditoriaEssencial(eq(rejeitada), eq("central"),
                        eq("servico@host"), eq(FluxoAuditoria.REVOGACAO), anyLong()));
            }
        }
        verify(rejeitada).close();
        verify(runtime, never()).getConnection();
    }

    @ParameterizedTest
    @EnumSource(FluxoAuditoria.class)
    void rejeitaContaTrocadaAntesDosGrantsEFechaAConexao(FluxoAuditoria fluxo) throws SQLException {
        verificarRejeicaoAntesDosGrants(fluxo, conexao("servidor", "cadastro@host"));
    }

    @ParameterizedTest
    @EnumSource(FluxoAuditoria.class)
    void rejeitaSchemaDivergenteAntesDosGrantsEFechaAConexao(FluxoAuditoria fluxo) throws SQLException {
        verificarRejeicaoAntesDosGrants(fluxo, conexao("servidor", "servico@host", "outro_banco"));
    }

    private void verificarRejeicaoAntesDosGrants(FluxoAuditoria fluxo, Connection rejeitada) throws SQLException {
        when(dedicada.getConnection()).thenReturn(rejeitada);
        try (var grants = mockStatic(GrantsProvisionamentoTenant.class)) {
            finalidade(fluxo).executar(() -> {
                assertThrows(IllegalStateException.class, jpa::getConnection);
            });
            grants.verifyNoInteractions();
        }
        verify(rejeitada).close();
        verify(runtime, never()).getConnection();
    }

    @Test
    void recusaFinalidadeDeOutraFabricaSemAbrirConexao() throws SQLException {
        var outroRuntime = mock(HikariDataSource.class);
        var outraFonte = new IdentidadesPlataforma(outroRuntime, ambiente).fonteJpa();
        finalidade(FluxoAuditoria.PROVISIONAMENTO).executar(() -> {
            assertThrows(IllegalStateException.class, outraFonte::getConnection);
        });
        verify(outroRuntime, never()).getConnection();
        verify(dedicada, never()).getConnection();
        verify(runtime, never()).getConnection();
    }

    private IdentidadesPlataforma.Finalidade finalidade(FluxoAuditoria fluxo) {
        return identidades.new Finalidade(dedicada, fluxo, "central", "servico@host", "servidor", 0);
    }

    private static Connection conexao(String servidor) throws SQLException {
        return conexao(servidor, "servico@host");
    }

    private static Connection conexao(String servidor, String conta) throws SQLException {
        return conexao(servidor, conta, "central");
    }

    private static Connection conexao(String servidor, String conta, String banco) throws SQLException {
        var conexao = mock(Connection.class);
        var consulta = mock(Statement.class);
        var linha = mock(ResultSet.class);
        when(conexao.createStatement()).thenReturn(consulta);
        when(consulta.executeQuery("SELECT @@server_uuid, DATABASE(), CURRENT_USER()")).thenReturn(linha);
        when(linha.next()).thenReturn(true, false);
        when(linha.getString(1)).thenReturn(servidor);
        when(linha.getString(2)).thenReturn(banco);
        when(linha.getString(3)).thenReturn(conta);
        return conexao;
    }
}
