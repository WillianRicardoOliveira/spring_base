package com.empresa.erp.core.tenant.conexao;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

import javax.sql.DataSource;

import org.junit.jupiter.api.Test;

import com.empresa.erp.core.tenant.conexao.PreflightBackupTenant.Identidade;
import com.empresa.erp.domain.plataforma.tenant.service.DiarioRevogacaoTenant.Evento;
import com.empresa.erp.domain.plataforma.tenant.service.DiarioRevogacaoTenant.MarcadorRecuperacao;
import com.empresa.erp.domain.plataforma.tenant.service.DiarioRevogacaoTenant.Origem;
import com.empresa.erp.domain.plataforma.tenant.service.DiarioRevogacaoTenant.Tipo;

class ReconstrutorMarcadoresNegativosMySqlTest {
    private final ReconstrutorMarcadoresNegativosMySql reconstrutor = new ReconstrutorMarcadoresNegativosMySql();
    private final Identidade destino = new Identidade(1, 2, UUID.randomUUID(), "erp_candidato");
    private final Evento evento = new Evento(1, UUID.randomUUID(), Tipo.VINCULO_ORGANIZACIONAL,
            3, 4L, 5L, Origem.EMPRESARIAL, null, 6L, null, 7, "a".repeat(64));
    private final MarcadorRecuperacao marcador = new MarcadorRecuperacao(evento, "b".repeat(64));
    private final String conta = "recuperacao@localhost";

    @Test
    void repeticaoConfereMarcadorOriginalSemNovoInsert() throws Exception {
        var fonte = mock(DataSource.class);
        var conexao = mock(Connection.class);
        var linhas = preparar(fonte, conexao);
        marcadorExistente(linhas, marcador.digest());

        assertTrue(reconstrutor.reconstruir(destino, fonte, conta, List.of(marcador), () -> true, prazo()));
        verify(conexao).prepareStatement(org.mockito.ArgumentMatchers.contains("FOR UPDATE"));
        verify(conexao, never()).prepareStatement(org.mockito.ArgumentMatchers.contains("INSERT"));
        verify(conexao).commit();
    }

    @Test
    void divergenciaBloqueiaSemSobrescreverMarcador() throws Exception {
        var fonte = mock(DataSource.class);
        var conexao = mock(Connection.class);
        var linhas = preparar(fonte, conexao);
        marcadorExistente(linhas, "c".repeat(64));

        assertFalse(reconstrutor.reconstruir(destino, fonte, conta, List.of(marcador), () -> true, prazo()));
        verify(conexao, never()).prepareStatement(org.mockito.ArgumentMatchers.contains("INSERT"));
        verify(conexao, never()).commit();
        verify(conexao).rollback();
    }

    @Test
    void perdaDaContencaoImpedeCommit() throws Exception {
        var fonte = mock(DataSource.class);
        var conexao = mock(Connection.class);
        var linhas = preparar(fonte, conexao);
        marcadorExistente(linhas, marcador.digest());
        var verificacoes = new java.util.concurrent.atomic.AtomicInteger();

        assertFalse(reconstrutor.reconstruir(destino, fonte, conta, List.of(marcador),
                () -> verificacoes.incrementAndGet() < 3, prazo()));
        verify(conexao, never()).commit();
        verify(conexao).rollback();
    }

    @Test
    void prazoExpiradoNaoAbreConexao() throws Exception {
        var fonte = mock(DataSource.class);

        assertFalse(reconstrutor.reconstruir(destino, fonte, conta, List.of(marcador), () -> true, System.nanoTime() - 1));
        verify(fonte, never()).getConnection();
    }

    @Test
    void retomaDeAposCommitParcialSemRegravarPrimeiroMarcador() throws Exception {
        var outroEvento = new Evento(1, UUID.randomUUID(), Tipo.VINCULO_ORGANIZACIONAL,
                8, 9L, 5L, Origem.EMPRESARIAL, null, 6L, null, 7, "c".repeat(64));
        var outro = new MarcadorRecuperacao(outroEvento, "d".repeat(64));
        var registros = List.of(marcador, outro);
        var fonte = mock(DataSource.class);
        var primeira = mock(Connection.class);
        preparar(fonte, primeira);
        var vigente = new java.util.concurrent.atomic.AtomicBoolean(true);
        org.mockito.Mockito.doAnswer(invocacao -> {
            vigente.set(false);
            return null;
        }).when(primeira).commit();

        assertFalse(reconstrutor.reconstruir(destino, fonte, conta, registros, vigente::get, prazo()));
        verify(primeira).commit();
        verify(primeira).prepareStatement(org.mockito.ArgumentMatchers.contains("INSERT"));

        var segunda = mock(Connection.class);
        var linhas = preparar(fonte, segunda);
        marcadorExistente(linhas, marcador.digest());
        when(linhas.next()).thenReturn(true, false, false);
        assertTrue(reconstrutor.reconstruir(destino, fonte, conta, registros, () -> true, prazo()));
        verify(segunda, times(2)).commit();
        verify(segunda).prepareStatement(org.mockito.ArgumentMatchers.contains("INSERT"));
    }

    @Test
    void identidadeDeOutraInstanciaBloqueiaAcessoMesmoSemMarcadores() throws Exception {
        var fonte = mock(DataSource.class);
        var conexao = mock(Connection.class);
        preparar(fonte, conexao);
        var identidade = conexao.createStatement().executeQuery("SELECT DATABASE(), @@server_uuid, CURRENT_USER(), CURRENT_ROLE()");
        when(identidade.getString(2)).thenReturn(UUID.randomUUID().toString());

        assertFalse(reconstrutor.reconstruir(destino, fonte, conta, List.of(), () -> true, prazo()));
        verify(conexao, never()).prepareStatement(anyString());
        verify(conexao, never()).commit();
        verify(conexao).close();
    }

    private ResultSet preparar(DataSource fonte, Connection conexao) throws Exception {
        when(fonte.getConnection()).thenReturn(conexao);
        when(conexao.getAutoCommit()).thenReturn(true);
        var comando = mock(Statement.class);
        when(conexao.createStatement()).thenReturn(comando);
        var identidade = mock(ResultSet.class);
        when(comando.executeQuery(org.mockito.ArgumentMatchers.contains("@@server_uuid"))).thenReturn(identidade);
        when(identidade.next()).thenReturn(true, false);
        when(identidade.getString(1)).thenReturn(destino.banco());
        when(identidade.getString(2)).thenReturn(destino.instancia().toString());
        when(identidade.getString(3)).thenReturn(conta);
        when(identidade.getString(4)).thenReturn("NONE");
        var papeis = mock(ResultSet.class);
        when(comando.executeQuery("SELECT CURRENT_ROLE(), @@GLOBAL.mandatory_roles")).thenReturn(papeis);
        when(papeis.next()).thenReturn(true);
        when(papeis.getString(1)).thenReturn("NONE");
        when(papeis.getString(2)).thenReturn("");
        var grants = mock(ResultSet.class);
        when(comando.executeQuery(org.mockito.ArgumentMatchers.contains("SHOW GRANTS"))).thenReturn(grants);
        when(grants.next()).thenReturn(true, false);
        when(grants.getString(1)).thenReturn("GRANT SELECT, INSERT ON `erp_candidato`.`tenant_recibo_alteracao_seguranca` TO conta");
        var consulta = mock(PreparedStatement.class);
        when(conexao.prepareStatement(anyString())).thenReturn(consulta);
        var linhas = mock(ResultSet.class);
        when(consulta.executeQuery()).thenReturn(linhas);
        when(consulta.executeUpdate()).thenReturn(1);
        return linhas;
    }

    private void marcadorExistente(ResultSet linhas, String digest) throws Exception {
        when(linhas.next()).thenReturn(true, false);
        when(linhas.getLong(1)).thenReturn(evento.tenant());
        when(linhas.getString(2)).thenReturn(evento.tipo().name());
        when(linhas.getLong(3)).thenReturn(evento.alvo());
        when(linhas.getObject(4, Long.class)).thenReturn(evento.relacionado());
        when(linhas.getObject(5, Long.class)).thenReturn(evento.organizacao());
        when(linhas.getString(6)).thenReturn(evento.origem().name());
        when(linhas.getObject(8, Long.class)).thenReturn(evento.atorEmpresarial());
        when(linhas.getLong(10)).thenReturn(evento.revisao());
        when(linhas.getBytes(11)).thenReturn(HexFormat.of().parseHex(evento.digest()));
        when(linhas.getBytes(12)).thenReturn(HexFormat.of().parseHex(digest));
        when(linhas.getString(13)).thenReturn("NAO_EXECUTADA");
    }

    private static long prazo() {
        return System.nanoTime() + java.time.Duration.ofSeconds(15).toNanos();
    }
}
