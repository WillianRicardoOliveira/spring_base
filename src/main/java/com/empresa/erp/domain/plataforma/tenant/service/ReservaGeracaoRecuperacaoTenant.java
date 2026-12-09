package com.empresa.erp.domain.plataforma.tenant.service;

import java.nio.ByteBuffer;
import java.util.OptionalLong;
import java.util.UUID;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.empresa.erp.core.tenant.contexto.ContextoOrigemPersistencia;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;

/** A confirmação da reserva não abre emissão nem altera a elegibilidade do tenant. */
@Service
public class ReservaGeracaoRecuperacaoTenant {

    @PersistenceContext(unitName = "plataforma")
    private EntityManager central;

    private final ContextoOrigemPersistencia origem;
    private final ObjectProvider<Testemunho> testemunhas;
    private final TransactionTemplate transacao;

    public ReservaGeracaoRecuperacaoTenant(ContextoOrigemPersistencia origem, ObjectProvider<Testemunho> testemunhas,
            @Qualifier("plataformaTransactionManager") PlatformTransactionManager gerenciador) {
        this.origem = origem;
        this.testemunhas = testemunhas;
        transacao = new TransactionTemplate(gerenciador);
        transacao.setTimeout(4);
    }

    public OptionalLong reservar(long tenant, long operacao, long revisao) {
        if (tenant <= 0 || operacao <= 0 || revisao <= 0 || TransactionSynchronizationManager.isSynchronizationActive()
                || TransactionSynchronizationManager.isActualTransactionActive()) {
            return OptionalLong.empty();
        }
        if (!Boolean.TRUE.equals(transacao.execute(status -> {
            autorizar();
            return vigente(tenant, operacao, revisao);
        }))) {
            return OptionalLong.empty();
        }
        Testemunho fonte = testemunhas.getIfAvailable();
        if (fonte == null) {
            return OptionalLong.empty();
        }
        Marco externo = fonte.consultar(tenant);
        if (externo == null || externo.tenant() != tenant) {
            return OptionalLong.empty();
        }
        Marco reservado = transacao.execute(status -> gravar(tenant, operacao, revisao, externo));
        if (reservado == null) {
            return OptionalLong.empty();
        }
        Marco confirmado = reservado.equals(externo) ? externo : fonte.confirmar(externo, reservado, operacao, revisao);
        if (!reservado.equals(confirmado) || !Boolean.TRUE.equals(transacao.execute(status -> {
            autorizar();
            return vigente(tenant, operacao, revisao) && reservado.equals(lerMarco(tenant));
        }))) {
            return OptionalLong.empty();
        }
        return OptionalLong.of(reservado.geracao());
    }

    /** Confere cobertura dos desfechos sem transformar a conferência em autorização de acesso. */
    public boolean conferirDesfechos(ControleReconciliacaoSegurancaTenant.Marco marco, DiarioRevogacaoTenant diario) {
        return marco != null && conferirDesfechos(marco, diario, marco.revisao());
    }

    /** Revalida a posse na revisão atual, preservando a revisão autenticada do marco. */
    public boolean conferirDesfechos(ControleReconciliacaoSegurancaTenant.Marco marco, DiarioRevogacaoTenant diario,
            long revisaoVigente) {
        if (marco == null || diario == null || revisaoVigente < marco.revisao()
                || TransactionSynchronizationManager.isSynchronizationActive()
                || TransactionSynchronizationManager.isActualTransactionActive()) {
            return false;
        }
        Marco local = transacao.execute(status -> {
            autorizar();
            return vigente(marco.tenant(), marco.operacao(), revisaoVigente) ? lerMarco(marco.tenant()) : null;
        });
        if (local == null || !local.ancora().equals(marco.ancora())
                || local.geracao() != marco.geracao() || local.sequencia() != marco.ultimaSequencia()) {
            return false;
        }
        Testemunho fonte = testemunhas.getIfAvailable();
        return fonte != null && diario.compromissoDesfechos(marco)
                .filter(digest -> fonte.confirmaDesfechos(local, marco.operacao(), marco.revisao(), digest))
                .filter(digest -> diario.pisosContasConfirmados(marco, digest).isPresent())
                .isPresent();
    }

    private Marco gravar(long tenant, long operacao, long revisao, Marco externo) {
        autorizar();
        if (!vigente(tenant, operacao, revisao)) {
            return null;
        }
        Marco atual = lerMarco(tenant);
        if (atual == null || !atual.ancora().equals(externo.ancora()) || atual.versao() != externo.versao()
                || atual.sequencia() != externo.sequencia()) {
            return null;
        }
        if (central.createNativeQuery("""
                SELECT p.operacao_id FROM tenant_recuperacao_ponto_seguranca p
                JOIN tenant_manutencao_operacao o ON o.id = p.operacao_id AND o.tenant_id = p.tenant_id
                WHERE p.tenant_id = :tenant AND p.operacao_id = :operacao AND p.revisao_operacao = :revisao
                  AND p.manifesto_sha256 = o.manifesto_sha256 AND p.piso_geracao <= :geracao
                  AND p.sequencia_aplicada = :sequencia AND p.geracao_destino IS NULL
                  AND NOT EXISTS (SELECT 1 FROM tenant_revogacao_seguranca d
                      WHERE d.tenant_id = :tenant AND d.estado <> 'CONFIRMADA'
                        AND NOT (d.estado IN ('INTENCAO', 'INDETERMINADA') AND d.tipo = 'VINCULO_ORGANIZACIONAL'
                          AND EXISTS (SELECT 1 FROM tenant_revogacao_desfecho n
                            WHERE n.tenant_id = d.tenant_id AND n.sequencia = d.sequencia
                              AND n.desfecho = 'NAO_EXECUTADA')))
                FOR UPDATE
                """).setParameter("tenant", tenant).setParameter("operacao", operacao).setParameter("revisao", revisao)
                .setParameter("geracao", atual.geracao()).setParameter("sequencia", atual.sequencia())
                .getSingleResultOrNull() == null) {
            return null;
        }
        Object anterior = central.createNativeQuery("""
                SELECT geracao FROM tenant_reserva_geracao_seguranca
                WHERE tenant_id = :tenant AND operacao_id = :operacao AND revisao_operacao = :revisao
                  AND ancora_id = :ancora AND ancora_versao = :versao
                FOR UPDATE
                """).setParameter("tenant", tenant).setParameter("operacao", operacao).setParameter("revisao", revisao)
                .setParameter("ancora", bytes(atual.ancora())).setParameter("versao", atual.versao()).getSingleResultOrNull();
        if (anterior != null) {
            return numero(anterior) == atual.geracao()
                    && (externo.geracao() == atual.geracao() || externo.geracao() == atual.geracao() - 1)
                    ? atual : null;
        }
        if (!atual.equals(externo) || atual.geracao() == Long.MAX_VALUE) {
            return null;
        }
        long geracao = Math.incrementExact(atual.geracao());
        exigirUma(central.createNativeQuery("""
                INSERT INTO tenant_reserva_geracao_seguranca
                    (tenant_id, operacao_id, revisao_operacao, geracao, ancora_id, ancora_versao)
                VALUES (:tenant, :operacao, :revisao, :geracao, :ancora, :versao)
                """).setParameter("tenant", tenant).setParameter("operacao", operacao).setParameter("revisao", revisao)
                .setParameter("geracao", geracao).setParameter("ancora", bytes(atual.ancora()))
                .setParameter("versao", atual.versao()).executeUpdate());
        exigirUma(central.createNativeQuery("""
                UPDATE tenant_marco_seguranca
                SET maior_geracao = :nova, revisao = revisao + 1, atualizado_em = UTC_TIMESTAMP(6)
                WHERE tenant_id = :tenant AND maior_geracao = :anterior
                """).setParameter("nova", geracao).setParameter("tenant", tenant)
                .setParameter("anterior", atual.geracao()).executeUpdate());
        return new Marco(tenant, atual.ancora(), atual.versao(), geracao, atual.sequencia());
    }

    private boolean vigente(long tenant, long operacao, long revisao) {
        if (central.createNativeQuery("""
                SELECT id FROM tenant WHERE id = :tenant AND estado_ciclo_vida = 'SUSPENSO'
                  AND acesso_habilitado = FALSE FOR UPDATE
                """).setParameter("tenant", tenant).getSingleResultOrNull() == null
                || central.createNativeQuery("""
                SELECT tenant_id FROM tenant_guarda_operacao_administrativa
                WHERE tenant_id = :tenant AND manutencao_id = :operacao FOR UPDATE
                """).setParameter("tenant", tenant).setParameter("operacao", operacao).getSingleResultOrNull() == null) {
            return false;
        }
        return central.createNativeQuery("""
                SELECT o.id FROM tenant_manutencao_operacao o JOIN tenant t ON t.id = o.tenant_id
                WHERE o.id = :operacao AND t.id = :tenant AND o.revisao_tenant = t.revisao_catalogo
                  AND o.revisao_operacao = :revisao AND o.tipo = 'RECUPERACAO' AND o.etapa = 'SEGURANCA'
                  AND o.estado = 'EM_EXECUCAO' AND o.posse_expira_em > UTC_TIMESTAMP(6)
                FOR UPDATE
                """).setParameter("tenant", tenant).setParameter("operacao", operacao)
                .setParameter("revisao", revisao).getSingleResultOrNull() != null;
    }

    private Marco lerMarco(long tenant) {
        Object[] linha = (Object[]) central.createNativeQuery("""
                SELECT ancora_id, ancora_versao, maior_geracao, ultima_sequencia
                FROM tenant_marco_seguranca WHERE tenant_id = :tenant FOR UPDATE
                """).setParameter("tenant", tenant).getSingleResultOrNull();
        if (linha == null || !(linha[0] instanceof byte[] identificador) || linha[1] == null) {
            return null;
        }
        var buffer = ByteBuffer.wrap(identificador);
        return new Marco(tenant, new UUID(buffer.getLong(), buffer.getLong()), numero(linha[1]),
                numero(linha[2]), numero(linha[3]));
    }

    private void autorizar() {
        OperadorCatalogoTenant.exigir(origem, central, CatalogoManutencaoTenant.AUTORIDADE);
    }

    private static long numero(Object valor) {
        return ((Number) valor).longValue();
    }

    private static byte[] bytes(UUID chave) {
        return ByteBuffer.allocate(16).putLong(chave.getMostSignificantBits()).putLong(chave.getLeastSignificantBits()).array();
    }

    private static void exigirUma(int linhas) {
        if (linhas != 1) {
            throw new IllegalStateException("Reserva de geracao nao confirmada.");
        }
    }

    /** Infraestrutura independente do backup central, autenticada, monotônica e com prazo finito. */
    public interface Testemunho {
        Marco consultar(long tenant);

        default boolean confirmaDesfechos(Marco marco, long operacao, long revisao, String digestDiario) {
            return false;
        }
        Marco confirmar(Marco anterior, Marco reserva, long operacao, long revisao);
    }

    public record Marco(long tenant, UUID ancora, long versao, long geracao, long sequencia) {
        public Marco {
            if (tenant <= 0 || ancora == null || versao <= 0 || geracao < 0 || sequencia < 0) {
                throw new IllegalArgumentException("Testemunho de geracao invalido.");
            }
        }
    }
}
