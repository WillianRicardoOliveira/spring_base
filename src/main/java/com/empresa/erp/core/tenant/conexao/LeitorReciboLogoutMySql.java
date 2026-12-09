package com.empresa.erp.core.tenant.conexao;

import java.nio.ByteBuffer;
import java.sql.SQLException;
import java.util.HexFormat;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.BooleanSupplier;

import javax.sql.DataSource;

import com.empresa.erp.domain.acesso.usuarioSessao.service.ProdutorLogoutTenant.LeitorRecibo;
import com.empresa.erp.domain.acesso.usuarioSessao.service.ProdutorLogoutTenant.LeituraRecibo;
import static com.empresa.erp.domain.acesso.usuarioSessao.service.ProdutorLogoutTenant.EstadoLeitura.*;
import com.empresa.erp.domain.plataforma.tenant.service.DiarioRevogacaoTenant.Evento;
import com.empresa.erp.domain.plataforma.tenant.service.DiarioRevogacaoTenant.Origem;
import com.empresa.erp.domain.plataforma.tenant.service.DiarioRevogacaoTenant.Tipo;

/** Leitor de uma única localização comprovada, sem acesso a credenciais de runtime. */
final class LeitorReciboLogoutMySql implements LeitorRecibo {
    private static final Map<String, Set<String>> GRANTS = Map.of("tenant_recibo_revogacao_sessao", Set.of("SELECT"));

    private final MetadadosConexaoTenant destino;
    private final UUID instancia;
    private final String identidade;
    private final DataSource fonteDedicada;
    private final BooleanSupplier destinoAutorizado;
    private final long expira;

    LeitorReciboLogoutMySql(MetadadosConexaoTenant destino, UUID instancia, String identidade, DataSource fonteDedicada,
            BooleanSupplier destinoAutorizado, long expira) {
        this.destino = Objects.requireNonNull(destino);
        this.instancia = Objects.requireNonNull(instancia);
        this.identidade = Objects.requireNonNull(identidade);
        this.fonteDedicada = Objects.requireNonNull(fonteDedicada);
        this.destinoAutorizado = Objects.requireNonNull(destinoAutorizado);
        this.expira = expira;
    }

    @Override
    public LeituraRecibo ler(Evento evento) {
        if (evento == null || evento.tipo() != Tipo.SESSAO || evento.origem() != Origem.EMPRESARIAL
                || evento.tenant() != destino.tenantId() || !vigente()) {
            return LeituraRecibo.semRecibo(INDISPONIVEL);
        }
        try (var conexao = fonteDedicada.getConnection()) {
            String banco = destino.nomeBanco().valor();
            if (!conexao.getAutoCommit() || !SondaObservacaoProvisionamentoMySql.confirmarContaInstancia(
                    conexao, instancia, identidade, banco, expira)
                    || !GrantsProvisionamentoTenant.iguais(conexao, banco, GRANTS, expira)) {
                return LeituraRecibo.semRecibo(INDISPONIVEL);
            }
            try (var consulta = conexao.prepareStatement("""
                    SELECT tenant_id, sessao_id, usuario_id, geracao, recibo_sha256, evento_id
                    FROM tenant_recibo_revogacao_sessao
                    WHERE evento_id = ? OR (tenant_id = ? AND sessao_id = ? AND geracao = ?)
                    LIMIT 2
                    """)) {
                SondaObservacaoProvisionamentoMySql.limitarConsulta(consulta, expira);
                byte[] id = ByteBuffer.allocate(16).putLong(evento.id().getMostSignificantBits())
                        .putLong(evento.id().getLeastSignificantBits()).array();
                consulta.setBytes(1, id);
                consulta.setLong(2, evento.tenant());
                consulta.setLong(3, evento.relacionado());
                consulta.setLong(4, evento.revisao());
                try (var linhas = consulta.executeQuery()) {
                    if (!linhas.next()) {
                        return LeituraRecibo.semRecibo(vigente() ? AUSENTE : INDISPONIVEL);
                    }
                    byte[] digest = linhas.getBytes(5);
                    boolean corresponde = java.util.Arrays.equals(linhas.getBytes(6), id) && linhas.getLong(1) == evento.tenant()
                            && linhas.getLong(2) == evento.relacionado()
                            && linhas.getLong(3) == evento.alvo()
                            && linhas.getLong(4) == evento.revisao();
                    boolean duplicado = linhas.next();
                    if (!vigente()) {
                        return LeituraRecibo.semRecibo(INDISPONIVEL);
                    }
                    return corresponde && digest != null && digest.length == 32 && !duplicado
                            ? LeituraRecibo.valido(evento, HexFormat.of().formatHex(digest))
                            : LeituraRecibo.semRecibo(DIVERGENTE);
                }
            }
        } catch (SQLException falha) {
            return LeituraRecibo.semRecibo(INDISPONIVEL);
        }
    }

    private boolean vigente() {
        return expira - System.nanoTime() > 0 && destinoAutorizado.getAsBoolean();
    }
}
