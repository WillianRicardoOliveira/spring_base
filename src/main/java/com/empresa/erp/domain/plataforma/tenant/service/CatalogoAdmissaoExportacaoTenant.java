package com.empresa.erp.domain.plataforma.tenant.service;

import java.nio.ByteBuffer;
import java.util.Objects;
import java.util.UUID;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.empresa.erp.core.tenant.contexto.ContextoOrigemPersistencia;
import com.empresa.erp.domain.plataforma.tenant.service.AdmissaoExportacaoTenant.Aprovacao;
import com.empresa.erp.domain.plataforma.tenant.service.AdmissaoExportacaoTenant.Pedido;
import com.empresa.erp.domain.plataforma.tenant.service.AdmissaoExportacaoTenant.PoliticaComprovada;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.Query;

/** Registra somente a decisão administrativa. Não oferece qualquer caminho de execução da exportação. */
@Service
public class CatalogoAdmissaoExportacaoTenant {

    private static final String SOLICITAR = "PLATAFORMA_TENANT_EXPORTACAO_SOLICITAR";
    private static final String APROVAR = "PLATAFORMA_TENANT_EXPORTACAO_APROVAR";
    private static final String PEDIDO_EXATO = """
            WHERE pedido_id = :pedido AND tenant_id = :tenant AND solicitante_id = :solicitante AND revisao = :revisao
              AND escopo = :escopo AND destinatario_id = :destinatario AND destino_id = :destino
            """;

    @PersistenceContext(unitName = "plataforma")
    private EntityManager central;

    private final ContextoOrigemPersistencia origem;
    private final ObjectProvider<Politica> politicas;
    private final TransactionTemplate transacao;

    public CatalogoAdmissaoExportacaoTenant(ContextoOrigemPersistencia origem, ObjectProvider<Politica> politicas,
            @Qualifier("plataformaTransactionManager") PlatformTransactionManager gerenciador) {
        this.origem = origem;
        this.politicas = politicas;
        transacao = new TransactionTemplate(gerenciador);
        transacao.setTimeout(5);
    }

    public boolean solicitar(Pedido pedido) {
        Objects.requireNonNull(pedido);
        exigirFora();
        long solicitante = transacao.execute(status -> autorizar(SOLICITAR));
        var politica = politicas.getIfAvailable();
        if (solicitante != pedido.solicitante() || politica == null || !politica.solicitacaoPermitida(pedido)) {
            return false;
        }
        return Boolean.TRUE.equals(transacao.execute(status -> {
            if (autorizar(SOLICITAR) != solicitante || !bloquearTenant(pedido.tenant())) {
                return false;
            }
            if (central.createNativeQuery("SELECT pedido_id FROM tenant_exportacao_admissao WHERE pedido_id = :id FOR UPDATE")
                    .setParameter("id", bytes(pedido.id())).getSingleResultOrNull() != null) {
                return vincular("SELECT pedido_id FROM tenant_exportacao_admissao " + PEDIDO_EXATO, pedido)
                        .getSingleResultOrNull() != null;
            }
            exigirUma(vincular("""
                    INSERT INTO tenant_exportacao_admissao
                        (pedido_id, tenant_id, solicitante_id, revisao, escopo, destinatario_id, destino_id)
                    VALUES (:pedido, :tenant, :solicitante, :revisao, :escopo, :destinatario, :destino)
                    """, pedido).executeUpdate());
            auditar(pedido, "SOLICITADA", solicitante);
            return true;
        }));
    }

    public boolean aprovar(Pedido pedido) {
        Objects.requireNonNull(pedido);
        exigirFora();
        long aprovador = transacao.execute(status -> autorizar(APROVAR));
        var politica = politicas.getIfAvailable();
        if (aprovador == pedido.solicitante() || politica == null
                || !AdmissaoExportacaoTenant.podeAdmitir(pedido, new Aprovacao(aprovador, pedido),
                        politica.confirmar(pedido, aprovador))) {
            return false;
        }
        return Boolean.TRUE.equals(transacao.execute(status -> {
            if (autorizar(APROVAR) != aprovador || !bloquearTenant(pedido.tenant())) {
                return false;
            }
            var estado = (Object[]) vincular("""
                    SELECT estado, aprovador_id FROM tenant_exportacao_admissao
                    """ + PEDIDO_EXATO + " FOR UPDATE", pedido).getSingleResultOrNull();
            if (estado == null) {
                return false;
            }
            if ("APROVADA".equals(estado[0])) {
                return estado[1] instanceof Number id && id.longValue() == aprovador;
            }
            exigirUma(vincular("""
                    UPDATE tenant_exportacao_admissao SET estado = 'APROVADA',
                        aprovador_id = :aprovador, aprovado_em = UTC_TIMESTAMP(6)
                    """ + PEDIDO_EXATO + " AND estado = 'SOLICITADA' AND solicitante_id <> :aprovador", pedido)
                    .setParameter("aprovador", aprovador).executeUpdate());
            auditar(pedido, "APROVADA", aprovador);
            return true;
        }));
    }

    /** Consulta somente os pedidos do solicitante autenticado no contexto central. */
    public java.util.Optional<EstadoPedido> consultarProprio(long tenant, UUID pedido) {
        exigirFora();
        if (tenant <= 0 || pedido == null) {
            return java.util.Optional.empty();
        }
        return transacao.execute(status -> {
            long ator = autorizar(SOLICITAR);
            Object[] linha = (Object[]) central.createNativeQuery("""
                    SELECT revisao, estado FROM tenant_exportacao_admissao
                    WHERE pedido_id = :pedido AND tenant_id = :tenant AND solicitante_id = :ator
                    """).setParameter("pedido", bytes(pedido)).setParameter("tenant", tenant)
                    .setParameter("ator", ator).getSingleResultOrNull();
            return linha == null ? java.util.Optional.empty()
                    : java.util.Optional.of(new EstadoPedido(((Number) linha[0]).longValue(), (String) linha[1]));
        });
    }

    public record EstadoPedido(long revisao, String estado) {
    }

    private long autorizar(String autoridade) {
        return OperadorCatalogoTenant.exigir(origem, central, autoridade);
    }

    private boolean bloquearTenant(long tenant) {
        return central.createNativeQuery("SELECT id FROM tenant WHERE id = :tenant FOR UPDATE")
                .setParameter("tenant", tenant).getSingleResultOrNull() != null;
    }

    private void auditar(Pedido pedido, String tipo, long ator) {
        exigirUma(central.createNativeQuery("""
                INSERT INTO tenant_exportacao_evento (pedido_id, tipo, ator_id) VALUES (:pedido, :tipo, :ator)
                """).setParameter("pedido", bytes(pedido.id())).setParameter("tipo", tipo).setParameter("ator", ator)
                .executeUpdate());
    }

    private Query vincular(String sql, Pedido pedido) {
        return central.createNativeQuery(sql).setParameter("pedido", bytes(pedido.id()))
                .setParameter("tenant", pedido.tenant()).setParameter("solicitante", pedido.solicitante())
                .setParameter("revisao", pedido.revisao())
                .setParameter("escopo", String.join(",", pedido.escopo().stream().sorted().toList()))
                .setParameter("destinatario", bytes(pedido.destinatario())).setParameter("destino", bytes(pedido.destino()));
    }

    private static byte[] bytes(UUID id) {
        return ByteBuffer.allocate(16).putLong(id.getMostSignificantBits()).putLong(id.getLeastSignificantBits()).array();
    }

    private static void exigirUma(int linhas) {
        if (linhas != 1) {
            throw new IllegalStateException("Registro de admissao de exportacao nao confirmado.");
        }
    }

    private static void exigirFora() {
        if (TransactionSynchronizationManager.isActualTransactionActive()
                || TransactionSynchronizationManager.isSynchronizationActive()) {
            throw new IllegalStateException("Admissao de exportacao exige chamada fora de transacao.");
        }
    }

    /** Implementar apenas após aprovação da política vigente e da verificação de destinatário e destino. */
    public interface Politica {
        boolean solicitacaoPermitida(Pedido pedido);
        PoliticaComprovada confirmar(Pedido pedido, long aprovador);
    }
}
