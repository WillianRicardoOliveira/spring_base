package com.empresa.erp.core.tenant.conexao;

import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;

@Repository
public class CheckpointRevogacaoSessoesTenant {

    private final org.springframework.context.ApplicationEventPublisher eventos;

    public CheckpointRevogacaoSessoesTenant(org.springframework.context.ApplicationEventPublisher eventos) {
        this.eventos = eventos;
    }

    public record RevogacaoConfirmada() {
    }

    @PersistenceContext(unitName = "plataforma")
    private EntityManager central;

    static final int LIMITE_LOTE = 8;
    private static final String CANDIDATAS = """
            SELECT t.id, r.revisao_catalogo, a.operacao_id, l.id, s.id, s.hostname, s.porta,
                   l.nome_banco, l.referencia_segredo, l.versao_schema_esperada,
                   l.revisao_catalogo, s.revisao_catalogo
            FROM tenant_revogacao_suspensao r
            JOIN tenant t ON t.id = r.tenant_id AND t.revisao_catalogo = r.revisao_catalogo
            JOIN localizacao_banco_tenant l ON l.id = t.localizacao_banco_tenant_id AND l.tenant_id = t.id
            JOIN servidor_banco s ON s.id = l.servidor_banco_id
            JOIN tenant_ativacao a ON a.tenant_id = t.id AND a.localizacao_id = l.id
            WHERE t.estado_ciclo_vida IN ('SUSPENSO', 'EM_ENCERRAMENTO') AND t.acesso_habilitado = FALSE
              AND l.estado_localizacao = 'PRONTA' AND s.estado_servidor = 'ATIVO'
            """;

    @Transactional(transactionManager = "plataformaTransactionManager", propagation = Propagation.REQUIRES_NEW,
            readOnly = true, timeout = 3)
    java.util.List<Pendencia> pendentes(long depois) {
        return lotePendencias(depois).stream().map(linha -> {
            if (linha.pendencia() == null) {
                throw new IllegalStateException("Fila contém pendência inválida.");
            }
            return linha.pendencia();
        }).toList();
    }

    @Transactional(transactionManager = "plataformaTransactionManager", propagation = Propagation.REQUIRES_NEW,
            readOnly = true, timeout = 3)
    java.util.List<LinhaPendencia> lotePendencias(long depois) {
        java.util.List<?> linhas = central.createNativeQuery(
                CANDIDATAS + " AND r.confirmado_em IS NULL AND t.id > :depois ORDER BY t.id")
                .setParameter("depois", depois).setMaxResults(LIMITE_LOTE).getResultList();
        return linhas.stream().map(linha -> mapearLinha((Object[]) linha)).toList();
    }

    private static LinhaPendencia mapearLinha(Object[] linha) {
        long tenant = numero(linha[0]); // PK de ordenação, obtida diretamente do banco.
        try {
            return new LinhaPendencia(tenant, mapear(linha));
        } catch (RuntimeException invalida) {
            return new LinhaPendencia(tenant, null);
        }
    }

    record LinhaPendencia(long tenant, Pendencia pendencia) {
    }

    @Transactional(transactionManager = "plataformaTransactionManager", propagation = Propagation.REQUIRES_NEW,
            readOnly = true, timeout = 3)
    boolean vigente(Pendencia pendencia) {
        Object linha = central.createNativeQuery(CANDIDATAS + " AND r.confirmado_em IS NULL AND t.id = :tenant")
                .setParameter("tenant", pendencia.destino().tenantId()).getSingleResultOrNull();
        return linha != null && pendencia.corresponde(mapear((Object[]) linha));
    }

    private static Pendencia mapear(Object[] linha) {
        var destino = new MetadadosConexaoTenant(numero(linha[0]), numero(linha[3]), numero(linha[4]),
                (String) linha[5], ((Number) linha[6]).intValue(), (String) linha[7], (String) linha[8],
                (String) linha[9]);
        return new Pendencia(destino, numero(linha[1]), numero(linha[2]), numero(linha[10]), numero(linha[11]));
    }

    private static long numero(Object valor) {
        return ((Number) valor).longValue();
    }

    @Transactional(transactionManager = "plataformaTransactionManager", propagation = Propagation.REQUIRES_NEW,
            readOnly = true, timeout = 3)
    Pendencia alvoReativacao(com.empresa.erp.domain.plataforma.tenant.service.ReativacaoTenantCatalogo.Intencao intencao) {
        Object[] linha = (Object[]) central.createNativeQuery(CANDIDATAS + """
                 AND t.id = :tenant AND r.revisao_catalogo = :revisao AND l.id = :localizacao
                 AND l.revisao_catalogo = :revLocal AND s.revisao_catalogo = :revServidor
                 AND t.estado_ciclo_vida = 'SUSPENSO' AND r.confirmado_em IS NOT NULL AND r.geracao_empresarial = :geracao
                 AND EXISTS (SELECT 1 FROM tenant_reativacao i WHERE i.tenant_id = t.id
                    AND i.revisao_suspensao = r.revisao_catalogo AND i.confirmado_em IS NULL)
                """).setParameter("tenant", intencao.tenant()).setParameter("revisao", intencao.revisao())
                .setParameter("localizacao", intencao.localizacao()).setParameter("revLocal", intencao.revisaoLocalizacao())
                .setParameter("revServidor", intencao.revisaoServidor()).setParameter("geracao", intencao.geracao())
                .getSingleResultOrNull();
        return linha == null ? null : mapear(linha);
    }

    record Pendencia(MetadadosConexaoTenant destino, long revisao, long operacao,
            long revisaoLocalizacao, long revisaoServidor) {
        boolean corresponde(Pendencia outra) {
            if (outra == null || revisao != outra.revisao || operacao != outra.operacao
                    || revisaoLocalizacao != outra.revisaoLocalizacao || revisaoServidor != outra.revisaoServidor) {
                return false;
            }
            var d = outra.destino;
            return destino.tenantId().equals(d.tenantId()) && destino.localizacaoId().equals(d.localizacaoId())
                    && destino.servidorBancoId().equals(d.servidorBancoId()) && destino.porta().equals(d.porta())
                    && destino.hostname().valor().equals(d.hostname().valor())
                    && destino.nomeBanco().valor().equals(d.nomeBanco().valor())
                    && destino.versaoSchemaEsperada().equals(d.versaoSchemaEsperada())
                    && destino.referenciaSegredo().equals(d.referenciaSegredo());
        }
    }


    private static final String ALVO_CHECKPOINT = """
                WHERE t.id = :tenant AND r.revisao_catalogo = :revisao
                  AND l.id = :localizacao AND l.revisao_catalogo = :revLocal AND s.revisao_catalogo = :revServidor
                  AND t.estado_ciclo_vida IN ('SUSPENSO', 'EM_ENCERRAMENTO') AND t.acesso_habilitado = FALSE
                  AND l.estado_localizacao = 'PRONTA' AND s.estado_servidor = 'ATIVO'
                  AND EXISTS (SELECT 1 FROM tenant_ativacao a WHERE a.tenant_id = t.id
                      AND a.localizacao_id = l.id AND a.operacao_id = :operacao)
                """;

    @Transactional(transactionManager = "plataformaTransactionManager", propagation = Propagation.REQUIRES_NEW)
    boolean confirmar(RevogadorSessoesSuspensasMySql.Recibo recibo, Pendencia observada) {
        if (recibo == null || observada == null || !recibo.concluido() || recibo.geracao() <= 0
                || recibo.revisao() != observada.revisao()
                || recibo.tenant() != observada.destino().tenantId()) {
            return false;
        }
        int linhas = consultaCheckpoint("""
                UPDATE tenant_revogacao_suspensao r
                JOIN tenant t ON t.id = r.tenant_id AND t.revisao_catalogo = r.revisao_catalogo
                JOIN localizacao_banco_tenant l ON l.id = t.localizacao_banco_tenant_id AND l.tenant_id = t.id
                JOIN servidor_banco s ON s.id = l.servidor_banco_id
                SET r.confirmado_em = UTC_TIMESTAMP(6), r.geracao_empresarial = :geracao
                """, " AND r.confirmado_em IS NULL", recibo, observada).executeUpdate();
        if (linhas == 1) {
            avancarEncerramento(observada);
            eventos.publishEvent(new RevogacaoConfirmada());
            return true;
        }
        if (linhas != 0) {
            throw new IllegalStateException("Checkpoint de revogacao ambiguo.");
        }
        return consultaCheckpoint("""
                SELECT r.tenant_id FROM tenant_revogacao_suspensao r
                JOIN tenant t ON t.id = r.tenant_id AND t.revisao_catalogo = r.revisao_catalogo
                JOIN localizacao_banco_tenant l ON l.id = t.localizacao_banco_tenant_id AND l.tenant_id = t.id
                JOIN servidor_banco s ON s.id = l.servidor_banco_id
                """, " AND r.confirmado_em IS NOT NULL AND r.geracao_empresarial = :geracao FOR SHARE",
                recibo, observada).getSingleResultOrNull() != null;
    }

    private jakarta.persistence.Query consultaCheckpoint(String operacao, String estado,
            RevogadorSessoesSuspensasMySql.Recibo recibo, Pendencia observada) {
        return central.createNativeQuery(operacao + ALVO_CHECKPOINT + estado)
                .setParameter("tenant", recibo.tenant()).setParameter("revisao", recibo.revisao())
                .setParameter("localizacao", observada.destino().localizacaoId())
                .setParameter("revLocal", observada.revisaoLocalizacao())
                .setParameter("revServidor", observada.revisaoServidor())
                .setParameter("operacao", observada.operacao()).setParameter("geracao", recibo.geracao());
    }

    private void avancarEncerramento(Pendencia observada) {
        int alteradas = central.createNativeQuery("""
                UPDATE tenant_encerramento e JOIN tenant t ON t.id = e.tenant_id
                SET e.revisao_operacao = e.revisao_operacao + 1,
                    e.etapa = 'RETIRAR_RECURSOS', e.atualizado_em = UTC_TIMESTAMP(6)
                WHERE e.tenant_id = :tenant AND e.revisao_suspensao = :revisao
                  AND t.revisao_catalogo = :revisao AND t.estado_ciclo_vida = 'EM_ENCERRAMENTO'
                  AND e.estado = 'EM_ANDAMENTO' AND e.etapa = 'REVOGAR_SESSOES'
                """).setParameter("tenant", observada.destino().tenantId())
                .setParameter("revisao", observada.revisao()).executeUpdate();
        if (alteradas == 0) {
            return;
        }
        if (alteradas != 1 || central.createNativeQuery("""
                INSERT INTO tenant_encerramento_evento
                    (operacao_id, revisao_operacao, tipo, estado, etapa, resultado)
                SELECT id, revisao_operacao, 'REVOGACAO_CONFIRMADA', estado, etapa, 'CONFIRMADO'
                FROM tenant_encerramento WHERE tenant_id = :tenant AND revisao_suspensao = :revisao
                """).setParameter("tenant", observada.destino().tenantId())
                .setParameter("revisao", observada.revisao()).executeUpdate() != 1) {
            throw new IllegalStateException("Auditoria de revogacao do encerramento nao confirmada.");
        }
    }
}
