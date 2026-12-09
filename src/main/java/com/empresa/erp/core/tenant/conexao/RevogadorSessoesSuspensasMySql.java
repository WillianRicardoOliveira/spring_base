package com.empresa.erp.core.tenant.conexao;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.UUID;

import javax.sql.DataSource;

import com.empresa.erp.core.tenant.localizacao.NomeBancoTenant;

/** Um lote empresarial. A composição deve fornecer a identidade restrita de revogação. */
final class RevogadorSessoesSuspensasMySql {

    private static final int LIMITE_LOTE = 256;
    private static final int PRAZO_SQL_SEGUNDOS = 3;

    record Destino(long tenant, long revisao, NomeBancoTenant banco, UUID servidor) {
        Destino {
            if (tenant <= 0 || revisao <= 0 || banco == null || servidor == null) {
                throw new IllegalArgumentException("Destino de revogacao invalido.");
            }
        }
    }

    @FunctionalInterface
    interface FonteAutorizada {
        /**
         * Fornece conexão de escrita com prazo finito após revalidar propriedade, revisão e
         * autorização da credencial dedicada, separada de runtime e migration.
         */
        DataSource resolver(Destino destino);
    }

    record Recibo(long tenant, long revisao, long geracao, int revogadas, boolean concluido) {
    }

    private final FonteAutorizada fonte;

    RevogadorSessoesSuspensasMySql(FonteAutorizada fonte) {
        this.fonte = java.util.Objects.requireNonNull(fonte);
    }

    Recibo executarLote(Destino destino) {
        try (var conexao = fonte.resolver(destino).getConnection()) {
            conferirIdentidade(conexao, destino);
            conexao.setAutoCommit(false);
            try {
                long geracao = bloquearEmissao(conexao, destino);
                conexao.commit();
                if (bloquearEmissao(conexao, destino) != geracao) {
                    throw new IllegalStateException("Geracao de revogacao alterada.");
                }
                int alteradas = revogarLote(conexao, geracao);
                boolean concluido = !existeSessaoAtiva(conexao);
                conexao.commit();
                return new Recibo(destino.tenant(), destino.revisao(), geracao, alteradas, concluido);
            } catch (SQLException | RuntimeException falha) {
                conexao.rollback();
                throw falha;
            }
        } catch (SQLException | RuntimeException falha) {
            throw new IllegalStateException("Nao foi possivel confirmar o lote de revogacao.");
        }
    }

    private static void conferirIdentidade(Connection conexao, Destino destino) throws SQLException {
        try (var consulta = conexao.createStatement()) {
            consulta.setQueryTimeout(PRAZO_SQL_SEGUNDOS);
            try (var linha = consulta.executeQuery("SELECT DATABASE(), @@server_uuid, @@autocommit")) {
                if (!linha.next() || !destino.banco().valor().equals(linha.getString(1))
                        || !destino.servidor().toString().equalsIgnoreCase(linha.getString(2)) || !linha.getBoolean(3)) {
                    throw new IllegalStateException("Identidade do destino de revogacao incompativel.");
                }
            }
        }
    }

    private static long bloquearEmissao(Connection conexao, Destino destino) throws SQLException {
        long geracao;
        long revisao;
        boolean bloqueada;
        try (var consulta = conexao.prepareStatement("""
                SELECT geracao, COALESCE(revisao_suspensao, 0), emissao_bloqueada
                FROM tenant_seguranca_sessao WHERE id = 1 AND tenant_id = ? FOR UPDATE
                """)) {
            consulta.setQueryTimeout(PRAZO_SQL_SEGUNDOS);
            consulta.setLong(1, destino.tenant());
            try (var linha = consulta.executeQuery()) {
                if (!linha.next()) {
                    throw new IllegalStateException("Controle empresarial ausente.");
                }
                geracao = linha.getLong(1);
                revisao = linha.getLong(2);
                bloqueada = linha.getBoolean(3);
            }
        }
        if (revisao == destino.revisao() && bloqueada && geracao > 0) {
            return geracao;
        }
        if (revisao >= destino.revisao() || geracao == Long.MAX_VALUE) {
            throw new IllegalStateException("Revisao obsoleta ou geracao esgotada.");
        }
        try (var comando = conexao.prepareStatement("""
                UPDATE tenant_seguranca_sessao SET geracao = geracao + 1, revisao_suspensao = ?,
                    emissao_bloqueada = TRUE WHERE id = 1 AND tenant_id = ? AND geracao = ?
                """)) {
            comando.setQueryTimeout(PRAZO_SQL_SEGUNDOS);
            comando.setLong(1, destino.revisao());
            comando.setLong(2, destino.tenant());
            comando.setLong(3, geracao);
            if (comando.executeUpdate() != 1) {
                throw new IllegalStateException("Bloqueio de emissao nao confirmado.");
            }
        }
        return geracao + 1;
    }

    private static int revogarLote(Connection conexao, long geracao) throws SQLException {
        try (var comando = conexao.prepareStatement("""
                UPDATE usuario_sessao SET status = 1, revogado_em = UTC_TIMESTAMP(),
                    revogado_por = 0, motivo_revogacao = 'TENANT_SUSPENSO', atualizado_em = UTC_TIMESTAMP()
                WHERE status = 0 AND (geracao_seguranca IS NULL OR geracao_seguranca < ?)
                ORDER BY id LIMIT ?
                """)) {
            comando.setQueryTimeout(PRAZO_SQL_SEGUNDOS);
            comando.setLong(1, geracao);
            comando.setInt(2, LIMITE_LOTE);
            return comando.executeUpdate();
        }
    }

    private static boolean existeSessaoAtiva(Connection conexao) throws SQLException {
        // Leitura com bloqueio para enxergar o estado atual, inclusive sob REPEATABLE READ.
        try (var consulta = conexao.prepareStatement("""
                SELECT id FROM usuario_sessao
                WHERE status = 0
                LIMIT 1 FOR SHARE
                """)) {
            consulta.setQueryTimeout(PRAZO_SQL_SEGUNDOS);
            try (var linha = consulta.executeQuery()) {
                return linha.next();
            }
        }
    }
}
