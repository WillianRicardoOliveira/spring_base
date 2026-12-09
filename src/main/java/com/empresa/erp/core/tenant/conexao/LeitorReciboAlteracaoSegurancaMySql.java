package com.empresa.erp.core.tenant.conexao;

import java.nio.ByteBuffer;
import java.sql.SQLException;
import java.util.HexFormat;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.BooleanSupplier;

import javax.sql.DataSource;

import com.empresa.erp.domain.acesso.perfil.service.RevogacaoPerfisTenantService.Comprovante;
import com.empresa.erp.domain.plataforma.tenant.service.DiarioRevogacaoTenant.Evento;
import com.empresa.erp.domain.plataforma.tenant.service.DiarioRevogacaoTenant.Tipo;

/** Consulta a V0013 com uma fonte de leitura segregada e destino comprovado pelo chamador interno. */
final class LeitorReciboAlteracaoSegurancaMySql {
    private static final Map<String, Set<String>> GRANTS =
            Map.of("tenant_recibo_alteracao_seguranca", Set.of("SELECT"));

    private final MetadadosConexaoTenant destino;
    private final UUID instancia;
    private final String identidade;
    private final DataSource fonte;
    private final BooleanSupplier autorizacaoVigente;
    private final long expira;

    LeitorReciboAlteracaoSegurancaMySql(MetadadosConexaoTenant destino, UUID instancia, String identidade,
            DataSource fonte, BooleanSupplier autorizacaoVigente, long expira) {
        this.destino = Objects.requireNonNull(destino);
        this.instancia = Objects.requireNonNull(instancia);
        this.identidade = Objects.requireNonNull(identidade);
        this.fonte = Objects.requireNonNull(fonte);
        this.autorizacaoVigente = Objects.requireNonNull(autorizacaoVigente);
        this.expira = expira;
    }

    Optional<String> ler(Evento evento) {
        return lerResultado(evento, "EXECUTADA").map(Comprovante::digest);
    }

    Optional<String> lerMarcador(Evento evento) {
        return evento != null && evento.tipo() == Tipo.VINCULO_ORGANIZACIONAL
                ? lerResultado(evento, "NAO_EXECUTADA").map(Comprovante::digest) : Optional.empty();
    }

    Optional<Comprovante> lerPerfil(Evento evento) {
        return lerResultado(evento, "EXECUTADA");
    }

    private Optional<Comprovante> lerResultado(Evento evento, String resultado) {
        if (evento == null || evento.tipo() == Tipo.SESSAO || evento.tenant() != destino.tenantId()
                || !vigente()) {
            return Optional.empty();
        }
        try (var conexao = fonte.getConnection()) {
            String banco = destino.nomeBanco().valor();
            if (!conexao.getAutoCommit()
                    || !SondaObservacaoProvisionamentoMySql.confirmarContaInstancia(conexao, instancia, identidade, banco, expira)
                    || !GrantsProvisionamentoTenant.iguais(conexao, banco, GRANTS, expira)) {
                return Optional.empty();
            }
            try (var consulta = conexao.prepareStatement("""
                    SELECT recibo_sha256, revisao_perfil_resultante FROM tenant_recibo_alteracao_seguranca
                    WHERE evento_id = ? AND tenant_id = ? AND CAST(tipo AS BINARY) = CAST(? AS BINARY)
                      AND alvo_id = ? AND relacionado_id <=> ? AND organizacao_id <=> ?
                      AND CAST(origem_evento AS BINARY) = CAST(? AS BINARY)
                      AND autor_central_id <=> ? AND autor_empresarial_id <=> ?
                      AND CAST(autor_sistema AS BINARY) <=> CAST(? AS BINARY)
                      AND revisao_produtor = ? AND digest_intencao = ? AND resultado = ?
                    """)) {
                SondaObservacaoProvisionamentoMySql.limitarConsulta(consulta, expira);
                consulta.setBytes(1, ByteBuffer.allocate(16).putLong(evento.id().getMostSignificantBits())
                        .putLong(evento.id().getLeastSignificantBits()).array());
                consulta.setLong(2, evento.tenant());
                consulta.setString(3, evento.tipo().name());
                consulta.setLong(4, evento.alvo());
                consulta.setObject(5, evento.relacionado(), java.sql.Types.BIGINT);
                consulta.setObject(6, evento.organizacao(), java.sql.Types.BIGINT);
                consulta.setString(7, evento.origem().name());
                consulta.setObject(8, evento.atorCentral(), java.sql.Types.BIGINT);
                consulta.setObject(9, evento.atorEmpresarial(), java.sql.Types.BIGINT);
                consulta.setString(10, evento.atorSistema());
                consulta.setLong(11, evento.revisao());
                consulta.setBytes(12, HexFormat.of().parseHex(evento.digest()));
                consulta.setString(13, resultado);
                try (var linhas = consulta.executeQuery()) {
                    if (!linhas.next()) {
                        return Optional.empty();
                    }
                    byte[] digest = linhas.getBytes(1);
                    Long revisao = linhas.getObject(2, Long.class);
                    return digest != null && digest.length == 32 && !linhas.next() && vigente()
                            ? Optional.of(new Comprovante(HexFormat.of().formatHex(digest), revisao)) : Optional.empty();
                }
            }
        } catch (SQLException falha) {
            return Optional.empty();
        }
    }

    private boolean vigente() {
        return expira - System.nanoTime() > 0 && autorizacaoVigente.getAsBoolean();
    }
}
