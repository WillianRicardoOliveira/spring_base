package com.empresa.erp.core.tenant.conexao;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.DigestOutputStream;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/** Calculador compartilhado; não inicia nem encerra o snapshot do chamador. */
public final class CompromissoConteudoMySql {
    private static final long LIMITE_LINHA = 8L * 1024 * 1024;
    private static final Set<String> TIPOS = Set.of("tinyint", "smallint", "mediumint", "int", "bigint",
            "decimal", "char", "varchar", "tinytext", "text", "mediumtext", "longtext", "binary", "varbinary",
            "tinyblob", "blob", "mediumblob", "longblob", "date", "datetime", "timestamp", "time",
            "year", "enum", "set", "json", "bit");

    public String calcular(Connection conexao, String banco, Perfil perfil, long prazo) throws SQLException, IOException {
        if (conexao.getAutoCommit() || !conexao.isReadOnly()
                || conexao.getTransactionIsolation() != Connection.TRANSACTION_REPEATABLE_READ) {
            throw new SQLException("Snapshot de conteudo invalido.");
        }
        conferirInventario(conexao, banco, perfil, prazo);
        var digest = novoDigest();
        try (var saida = new java.io.DataOutputStream(new DigestOutputStream(java.io.OutputStream.nullOutputStream(), digest))) {
            texto(saida, "dpt-mysql-conteudo-v1");
            texto(saida, perfil.id());
            for (Tabela tabela : perfil.tabelas()) {
                texto(saida, tabela.nome());
                conferirTabela(conexao, banco, tabela, saida, prazo);
                lerTabela(conexao, banco, tabela, saida, prazo);
            }
        }
        exigirPrazo(prazo);
        return HexFormat.of().formatHex(digest.digest());
    }

    private static void conferirInventario(Connection conexao, String banco, Perfil perfil, long prazo) throws SQLException {
        try (var consulta = conexao.prepareStatement("""
                SELECT TABLE_NAME, ENGINE FROM information_schema.TABLES
                WHERE TABLE_SCHEMA = ? AND TABLE_TYPE = 'BASE TABLE' ORDER BY BINARY TABLE_NAME
                """)) {
            consulta.setString(1, banco);
            SondaObservacaoProvisionamentoMySql.limitarConsulta(consulta, prazo);
            try (var linhas = consulta.executeQuery()) {
                for (Tabela tabela : perfil.tabelas()) {
                    if (!linhas.next() || !tabela.nome().equals(linhas.getString(1)) || !"InnoDB".equals(linhas.getString(2))) {
                        throw new SQLException("Inventario de conteudo divergente.");
                    }
                }
                if (linhas.next()) {
                    throw new SQLException("Inventario de conteudo incompleto.");
                }
            }
        }
    }

    private static void conferirTabela(Connection conexao, String banco, Tabela tabela,
            java.io.DataOutputStream saida, long prazo) throws SQLException, IOException {
        try (var consulta = conexao.prepareStatement("""
                SELECT COLUMN_NAME, DATA_TYPE, COLUMN_TYPE, COLLATION_NAME FROM information_schema.COLUMNS
                WHERE TABLE_SCHEMA = ? AND TABLE_NAME = ? ORDER BY ORDINAL_POSITION
                """)) {
            consulta.setString(1, banco);
            consulta.setString(2, tabela.nome());
            SondaObservacaoProvisionamentoMySql.limitarConsulta(consulta, prazo);
            try (var linhas = consulta.executeQuery()) {
                for (String coluna : tabela.colunas()) {
                    if (!linhas.next() || !coluna.equals(linhas.getString(1)) || !TIPOS.contains(linhas.getString(2))) {
                        throw new SQLException("Colunas de conteudo divergentes.");
                    }
                    texto(saida, coluna);
                    texto(saida, linhas.getString(3));
                    texto(saida, java.util.Objects.toString(linhas.getString(4), ""));
                }
                if (linhas.next()) {
                    throw new SQLException("Cobertura de colunas incompleta.");
                }
            }
        }
        try (var consulta = conexao.prepareStatement("""
                SELECT COLUMN_NAME FROM information_schema.STATISTICS
                WHERE TABLE_SCHEMA = ? AND TABLE_NAME = ? AND INDEX_NAME = 'PRIMARY' ORDER BY SEQ_IN_INDEX
                """)) {
            consulta.setString(1, banco);
            consulta.setString(2, tabela.nome());
            SondaObservacaoProvisionamentoMySql.limitarConsulta(consulta, prazo);
            try (var linhas = consulta.executeQuery()) {
                for (String coluna : tabela.chave()) {
                    if (!linhas.next() || !coluna.equals(linhas.getString(1))) {
                        throw new SQLException("Ordenacao de conteudo divergente.");
                    }
                    texto(saida, coluna);
                }
                if (linhas.next()) {
                    throw new SQLException("Chave de ordenacao incompleta.");
                }
            }
        }
    }

    private static void lerTabela(Connection conexao, String banco, Tabela tabela,
            java.io.DataOutputStream saida, long prazo) throws SQLException, IOException {
        String origem = nome(banco) + "." + nome(tabela.nome());
        String tamanho = tabela.colunas().stream().map(c -> "COALESCE(OCTET_LENGTH(CAST(" + nome(c) + " AS BINARY)),0)")
                .collect(Collectors.joining(" + "));
        String ordem = tabela.chave().stream().map(CompromissoConteudoMySql::nome).collect(Collectors.joining(", "));
        try (var consulta = conexao.createStatement(java.sql.ResultSet.TYPE_FORWARD_ONLY, java.sql.ResultSet.CONCUR_READ_ONLY)) {
            SondaObservacaoProvisionamentoMySql.limitarConsulta(consulta, prazo);
            consulta.setFetchSize(Integer.MIN_VALUE); // Streaming de linhas no Connector/J.
            try (var linhas = consulta.executeQuery("SELECT (" + tamanho + ") > " + LIMITE_LINHA
                    + ", " + tabela.colunas().stream()
                            .map(c -> "CASE WHEN (" + tamanho + ") <= " + LIMITE_LINHA
                                    + " THEN CAST(" + nome(c) + " AS BINARY) END")
                            .collect(Collectors.joining(", "))
                    + " FROM " + origem + " ORDER BY " + ordem)) {
                byte[] buffer = new byte[8192];
                while (linhas.next()) {
                    exigirPrazo(prazo);
                    if (linhas.getBoolean(1)) {
                        throw new IOException("Linha excede limite de observacao.");
                    }
                    saida.writeByte(1);
                    for (int i = 1; i <= tabela.colunas().size(); i++) {
                        try (var valor = linhas.getBinaryStream(i + 1)) {
                            if (valor == null) {
                                saida.writeLong(-1);
                                continue;
                            }
                            var campo = novoDigest();
                            long total = 0;
                            int lidos;
                            while ((lidos = valor.read(buffer)) != -1) {
                                exigirPrazo(prazo);
                                if (lidos == 0 || (total += lidos) > LIMITE_LINHA) {
                                    throw new IOException("Valor excede limite de observacao.");
                                }
                                campo.update(buffer, 0, lidos);
                            }
                            saida.writeLong(total);
                            saida.write(campo.digest());
                        }
                    }
                }
                saida.writeByte(0);
            }
        }
    }

    static void iniciarSnapshot(Connection conexao, long prazo) throws SQLException {
        conexao.setReadOnly(true);
        conexao.setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ);
        conexao.setAutoCommit(false);
        try (Statement comando = conexao.createStatement()) {
            SondaObservacaoProvisionamentoMySql.limitarConsulta(comando, prazo);
            comando.execute("SET time_zone = '+00:00'");
            comando.execute("START TRANSACTION WITH CONSISTENT SNAPSHOT, READ ONLY");
        }
    }

    static void exigirPrazo(long prazo) throws IOException {
        if (prazo - System.nanoTime() <= 0 || Thread.currentThread().isInterrupted()) {
            throw new IOException("Prazo de observacao encerrado.");
        }
    }

    private static MessageDigest novoDigest() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (java.security.NoSuchAlgorithmException falha) {
            throw new IllegalStateException("SHA-256 indisponivel.");
        }
    }

    private static void texto(java.io.DataOutputStream saida, String valor) throws IOException {
        byte[] bytes = valor.getBytes(StandardCharsets.UTF_8);
        saida.writeInt(bytes.length);
        saida.write(bytes);
    }

    private static String nome(String valor) {
        if (valor == null || !valor.matches("[a-z0-9_]{1,64}")) {
            throw new IllegalArgumentException("Identificador de conteudo invalido.");
        }
        return "`" + valor + "`";
    }

    public record Perfil(String id, List<Tabela> tabelas) {
        public Perfil {
            nome(id);
            tabelas = List.copyOf(tabelas);
            if (tabelas.isEmpty() || tabelas.size() > 512 || tabelas.stream().map(Tabela::nome).distinct().count() != tabelas.size()) {
                throw new IllegalArgumentException("Perfil de conteudo invalido.");
            }
            tabelas = tabelas.stream().sorted(java.util.Comparator.comparing(Tabela::nome)).toList();
        }
    }

    public record Tabela(String nome, List<String> colunas, List<String> chave) {
        public Tabela {
            CompromissoConteudoMySql.nome(nome);
            colunas = validar(colunas);
            chave = validar(chave);
            if (!colunas.containsAll(chave)) {
                throw new IllegalArgumentException("Chave de conteudo invalida.");
            }
        }

        private static List<String> validar(List<String> valores) {
            var nomes = new ArrayList<>(List.copyOf(valores));
            nomes.forEach(CompromissoConteudoMySql::nome);
            if (nomes.isEmpty() || nomes.size() > 128 || nomes.stream().distinct().count() != nomes.size()) {
                throw new IllegalArgumentException("Colunas de conteudo invalidas.");
            }
            return List.copyOf(nomes);
        }
    }
}
