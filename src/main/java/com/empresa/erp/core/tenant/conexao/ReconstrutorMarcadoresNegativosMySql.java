package com.empresa.erp.core.tenant.conexao;

import java.nio.ByteBuffer;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;

import javax.sql.DataSource;

import com.empresa.erp.core.tenant.conexao.PreflightBackupTenant.Identidade;
import com.empresa.erp.domain.plataforma.tenant.service.DiarioRevogacaoTenant.MarcadorRecuperacao;

/** Restaura exclusivamente marcadores originais de uma localização candidata contida. */
final class ReconstrutorMarcadoresNegativosMySql {
    private static final Map<String, Set<String>> GRANTS =
            Map.of("tenant_recibo_alteracao_seguranca", Set.of("SELECT", "INSERT"));

    boolean reconstruir(Identidade destino, DataSource fonteDedicada, String conta,
            List<MarcadorRecuperacao> registros, BooleanSupplier vigente, long expira) {
        if (expira - System.nanoTime() <= 0 || !vigente.getAsBoolean()) {
            return false;
        }
        try (var conexao = fonteDedicada.getConnection()) {
            if (!conexao.getAutoCommit()
                    || !SondaObservacaoProvisionamentoMySql.confirmarContaInstancia(
                            conexao, destino.instancia(), conta, destino.banco(), expira)
                    || !GrantsProvisionamentoTenant.iguais(conexao, destino.banco(), GRANTS, expira)) {
                return false;
            }
            conexao.setAutoCommit(false);
            try {
                for (var registro : registros) {
                    if (registro.evento().tenant() != destino.tenant() || !vigente.getAsBoolean()
                            || !gravarOuConferir(conexao, registro, expira)
                            || expira - System.nanoTime() <= 0 || !vigente.getAsBoolean()) {
                        return false;
                    }
                    conexao.commit();
                }
                return vigente.getAsBoolean();
            } finally {
                conexao.rollback();
            }
        } catch (SQLException | RuntimeException falha) {
            return false;
        }
    }

    private static boolean gravarOuConferir(Connection conexao, MarcadorRecuperacao registro, long expira)
            throws SQLException {
        var evento = registro.evento();
        try (var consulta = conexao.prepareStatement("""
                SELECT tenant_id, tipo, alvo_id, relacionado_id, organizacao_id, origem_evento,
                       autor_central_id, autor_empresarial_id, autor_sistema, revisao_produtor,
                       digest_intencao, recibo_sha256, resultado
                FROM tenant_recibo_alteracao_seguranca WHERE evento_id = ? FOR UPDATE
                """)) {
            SondaObservacaoProvisionamentoMySql.limitarConsulta(consulta, expira);
            consulta.setBytes(1, bytes(registro));
            try (var linhas = consulta.executeQuery()) {
                if (linhas.next()) {
                    return linhas.getLong(1) == evento.tenant() && evento.tipo().name().equals(linhas.getString(2))
                            && linhas.getLong(3) == evento.alvo() && evento.relacionado().equals(linhas.getObject(4, Long.class))
                            && evento.organizacao().equals(linhas.getObject(5, Long.class))
                            && evento.origem().name().equals(linhas.getString(6)) && linhas.getObject(7) == null
                            && evento.atorEmpresarial().equals(linhas.getObject(8, Long.class)) && linhas.getObject(9) == null
                            && linhas.getLong(10) == evento.revisao()
                            && java.util.Arrays.equals(linhas.getBytes(11), HexFormat.of().parseHex(evento.digest()))
                            && java.util.Arrays.equals(linhas.getBytes(12), HexFormat.of().parseHex(registro.digest()))
                            && "NAO_EXECUTADA".equals(linhas.getString(13)) && !linhas.next();
                }
            }
        }
        try (PreparedStatement gravacao = conexao.prepareStatement("""
                INSERT INTO tenant_recibo_alteracao_seguranca
                    (evento_id, tenant_id, tipo, alvo_id, relacionado_id, organizacao_id, origem_evento,
                     autor_empresarial_id, revisao_produtor, digest_intencao, recibo_sha256, resultado)
                VALUES (?, ?, 'VINCULO_ORGANIZACIONAL', ?, ?, ?, 'EMPRESARIAL', ?, ?, ?, ?, 'NAO_EXECUTADA')
                """)) {
            SondaObservacaoProvisionamentoMySql.limitarConsulta(gravacao, expira);
            gravacao.setBytes(1, bytes(registro));
            gravacao.setLong(2, evento.tenant());
            gravacao.setLong(3, evento.alvo());
            gravacao.setLong(4, evento.relacionado());
            gravacao.setLong(5, evento.organizacao());
            gravacao.setLong(6, evento.atorEmpresarial());
            gravacao.setLong(7, evento.revisao());
            gravacao.setBytes(8, HexFormat.of().parseHex(evento.digest()));
            gravacao.setBytes(9, HexFormat.of().parseHex(registro.digest()));
            return gravacao.executeUpdate() == 1;
        }
    }

    private static byte[] bytes(MarcadorRecuperacao registro) {
        var id = registro.evento().id();
        return ByteBuffer.allocate(16).putLong(id.getMostSignificantBits()).putLong(id.getLeastSignificantBits()).array();
    }
}
