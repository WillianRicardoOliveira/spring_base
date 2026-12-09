package com.empresa.erp.core.tenant.conexao;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.io.ByteArrayInputStream;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;

import org.junit.jupiter.api.Test;

class CompromissoConteudoMySqlTest {
    private final CompromissoConteudoMySql.Perfil perfil = new CompromissoConteudoMySql.Perfil("piloto_v1",
            List.of(new CompromissoConteudoMySql.Tabela("produto", List.of("id", "nome"), List.of("id"))));
    private final long prazo = System.nanoTime() + 10_000_000_000L;

    @Test
    void deterministicoEDistingueNuloDeVazio() throws Exception {
        var calculador = new CompromissoConteudoMySql();
        String nulo = calculador.calcular(conexao(null, false), "erp_candidato", perfil, prazo);
        assertEquals(nulo, calculador.calcular(conexao(null, false), "erp_candidato", perfil, prazo));
        assertNotEquals(nulo, calculador.calcular(conexao(new byte[0], false), "erp_candidato", perfil, prazo));
    }

    @Test
    void recusaInventarioComTabelaForaDoPerfil() throws Exception {
        var c = conexao(null, true);
        assertThrows(SQLException.class, () -> new CompromissoConteudoMySql().calcular(c, "erp_candidato", perfil, prazo));
        verify(c, never()).createStatement(anyInt(), anyInt());
    }

    private Connection conexao(byte[] nome, boolean excedente) throws Exception {
        var conexao = mock(Connection.class);
        when(conexao.isReadOnly()).thenReturn(true);
        when(conexao.getTransactionIsolation()).thenReturn(Connection.TRANSACTION_REPEATABLE_READ);
        var inventario = mock(ResultSet.class);
        when(inventario.next()).thenReturn(true, excedente);
        when(inventario.getString(1)).thenReturn("produto");
        when(inventario.getString(2)).thenReturn("InnoDB");
        var colunas = mock(ResultSet.class);
        when(colunas.next()).thenReturn(true, true, false);
        when(colunas.getString(1)).thenReturn("id", "nome");
        when(colunas.getString(2)).thenReturn("bigint", "varchar");
        when(colunas.getString(3)).thenReturn("bigint", "varchar(40)");
        var pk = mock(ResultSet.class);
        when(pk.next()).thenReturn(true, false);
        when(pk.getString(1)).thenReturn("id");
        for (var entrada : List.of(inventario, colunas, pk)) {
            var consulta = mock(PreparedStatement.class);
            when(consulta.executeQuery()).thenReturn(entrada);
            String fonte = entrada == inventario ? "TABLES" : entrada == colunas ? "COLUMNS" : "STATISTICS";
            when(conexao.prepareStatement(contains("information_schema." + fonte))).thenReturn(consulta);
        }
        var consulta = mock(Statement.class);
        var linhas = mock(ResultSet.class);
        when(linhas.next()).thenReturn(true, false);
        when(linhas.getBinaryStream(2)).thenReturn(new ByteArrayInputStream(new byte[]{49}));
        when(linhas.getBinaryStream(3)).thenReturn(nome == null ? null : new ByteArrayInputStream(nome));
        when(consulta.executeQuery(contains("ORDER BY `id`"))).thenReturn(linhas);
        when(conexao.createStatement(anyInt(), anyInt())).thenReturn(consulta);
        return conexao;
    }
}
