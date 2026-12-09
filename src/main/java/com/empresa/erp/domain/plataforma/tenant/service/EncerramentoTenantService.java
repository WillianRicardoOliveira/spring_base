package com.empresa.erp.domain.plataforma.tenant.service;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.empresa.erp.core.tenant.contexto.ContextoOrigemPersistencia;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;

@Service
public class EncerramentoTenantService {

    public static final String AUTORIDADE = "PLATAFORMA_TENANT_ENCERRAR";

    @PersistenceContext(unitName = "plataforma")
    private EntityManager central;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.empresa.erp.domain.plataforma.tenant.repository.GuardaAdministrativaTenant guarda;

    private final ContextoOrigemPersistencia origem;
    private final MonitorEncerramentoTenant monitor;
    private final AuditoriaSuspensaoTenant auditoria;
    private final AuditoriaFinalEncerramentoTenant auditoriaFinal;
    private final org.springframework.beans.factory.ObjectProvider<ExecutorRetiradaEncerramentoTenant> retirada;
    private final ApplicationEventPublisher eventos;
    private final org.springframework.beans.factory.ObjectProvider<EvidenciaEncerramentoTenantPort> evidencias;
    private final org.springframework.transaction.support.TransactionTemplate transacao;

    public EncerramentoTenantService(ContextoOrigemPersistencia origem, AuditoriaSuspensaoTenant auditoria,
            ApplicationEventPublisher eventos, AuditoriaFinalEncerramentoTenant auditoriaFinal,
            MonitorEncerramentoTenant monitor,
            org.springframework.beans.factory.ObjectProvider<EvidenciaEncerramentoTenantPort> evidencias,
            org.springframework.beans.factory.ObjectProvider<ExecutorRetiradaEncerramentoTenant> retirada,
            @org.springframework.beans.factory.annotation.Qualifier("plataformaTransactionManager")
                    org.springframework.transaction.PlatformTransactionManager transacoes) {
        this.origem = origem;
        this.monitor = monitor;
        this.auditoria = auditoria;
        this.auditoriaFinal = auditoriaFinal;
        this.eventos = eventos;
        this.evidencias = evidencias;
        this.retirada = retirada;
        this.transacao = new org.springframework.transaction.support.TransactionTemplate(transacoes);
        this.transacao.setTimeout(5);
    }

    @Transactional(transactionManager = "plataformaTransactionManager", timeout = 5)
    public Resultado admitir(long tenant, String idempotencia) {
        long ator = exigirOperador();
        if (tenant <= 0 || idempotencia == null || !idempotencia.matches("[A-Za-z0-9._-]{1,128}")) {
            return Resultado.INELEGIVEL;
        }
        byte[] chave = idempotencia.getBytes(StandardCharsets.US_ASCII);
        Object[] atual = (Object[]) central.createNativeQuery("""
                SELECT estado_ciclo_vida, revisao_catalogo, localizacao_banco_tenant_id
                FROM tenant WHERE id = :tenant FOR UPDATE
                """).setParameter("tenant", tenant).getSingleResultOrNull();
        if (atual == null) {
            return Resultado.INELEGIVEL;
        }
        boolean guardaLivre = guarda == null || guarda.livre(tenant);
        Object[] anterior = (Object[]) central.createNativeQuery("""
                SELECT chave_idempotencia, solicitante_id FROM tenant_encerramento WHERE tenant_id = :tenant FOR UPDATE
                """).setParameter("tenant", tenant).getSingleResultOrNull();
        if (anterior != null) {
            return numero(anterior[1]) == ator && Arrays.equals(chave, (byte[]) anterior[0])
                    ? Resultado.JA_ADMITIDO : Resultado.CONFLITO;
        }
        if (!guardaLivre) {
            return Resultado.CONFLITO;
        }
        if (atual[2] == null || !("ATIVO".equals(atual[0]) || "SUSPENSO".equals(atual[0]))) {
            return Resultado.INELEGIVEL;
        }
        long revisaoAnterior = numero(atual[1]);
        long localizacao = numero(atual[2]);
        int alteradas = central.createNativeQuery("""
                UPDATE tenant t SET estado_ciclo_vida = 'EM_ENCERRAMENTO', acesso_habilitado = FALSE
                WHERE t.id = :tenant AND t.revisao_catalogo = :revisao
                  AND EXISTS (SELECT 1 FROM tenant_ativacao a WHERE a.tenant_id = t.id
                              AND a.localizacao_id = :localizacao)
                  AND NOT EXISTS (SELECT 1 FROM tenant_reativacao i
                                  WHERE i.tenant_id = t.id AND i.confirmado_em IS NULL)
                  AND NOT EXISTS (SELECT 1 FROM tenant_provisionamento_operacao p
                                  WHERE p.tenant_id = t.id AND p.tenant_operacao_aberta IS NOT NULL)
                """).setParameter("tenant", tenant).setParameter("revisao", revisaoAnterior)
                .setParameter("localizacao", localizacao).executeUpdate();
        if (alteradas == 0) {
            return Resultado.CONFLITO;
        }
        exigirUma(alteradas);
        long revisao = Math.incrementExact(revisaoAnterior);
        auditoria.registrar(tenant, ator);
        exigirUma(central.createNativeQuery("""
                INSERT INTO tenant_revogacao_suspensao (tenant_id, revisao_catalogo) VALUES (:tenant, :revisao)
                """).setParameter("tenant", tenant).setParameter("revisao", revisao).executeUpdate());
        exigirUma(central.createNativeQuery("""
                INSERT INTO tenant_encerramento (tenant_id, localizacao_id, solicitante_id,
                    chave_idempotencia, revisao_catalogo, revisao_suspensao, estado, etapa)
                VALUES (:tenant, :localizacao, :ator, :chave, :revisao, :revisao, 'EM_ANDAMENTO', 'REVOGAR_SESSOES')
                """).setParameter("tenant", tenant).setParameter("localizacao", localizacao)
                .setParameter("ator", ator).setParameter("chave", chave).setParameter("revisao", revisao)
                .executeUpdate());
        exigirUma(central.createNativeQuery("""
                INSERT INTO tenant_encerramento_evento (operacao_id, revisao_operacao, ator_id, tipo, estado, etapa, resultado)
                SELECT id, revisao_operacao, :ator, 'ADMITIDO', estado, etapa, 'CONFIRMADO'
                FROM tenant_encerramento WHERE tenant_id = :tenant AND revisao_catalogo = :revisao
                """).setParameter("ator", ator).setParameter("tenant", tenant).setParameter("revisao", revisao)
                .executeUpdate());
        if (guarda != null) {
            long operacao = numero(central.createNativeQuery("""
                    SELECT id FROM tenant_encerramento WHERE tenant_id = :tenant AND revisao_catalogo = :revisao
                    """).setParameter("tenant", tenant).setParameter("revisao", revisao).getSingleResult());
            guarda.reservar(tenant, com.empresa.erp.domain.plataforma.tenant.repository.GuardaAdministrativaTenant.Tipo.ENCERRAMENTO,
                    operacao);
        }
        eventos.publishEvent(new SuspensaoTenantService.TenantSuspenso(tenant, revisao));
        return Resultado.ADMITIDO;
    }

    public ExecutorRetiradaEncerramentoTenant.Resultado retirar(
            long tenant, long revisao, EvidenciaEncerramentoTenantPort.Tipo tipo, String referencia) {
        return monitor.observar(MonitorEncerramentoTenant.Etapa.RETIRADA,
                () -> retirarComContexto(tenant, revisao, tipo, referencia), resultado -> switch (resultado) {
                    case CONFIRMADO -> MonitorEncerramentoTenant.Situacao.CONFIRMADO;
                    case INDETERMINADO -> MonitorEncerramentoTenant.Situacao.INDETERMINADO;
                    case RECONCILIACAO -> MonitorEncerramentoTenant.Situacao.PENDENTE;
                    case INELEGIVEL -> MonitorEncerramentoTenant.Situacao.REJEITADO;
                    case INDISPONIVEL -> MonitorEncerramentoTenant.Situacao.INFRAESTRUTURA_INDISPONIVEL;
                });
    }

    private ExecutorRetiradaEncerramentoTenant.Resultado retirarComContexto(
            long tenant, long revisao, EvidenciaEncerramentoTenantPort.Tipo tipo, String referencia) {
        if (org.springframework.transaction.support.TransactionSynchronizationManager.isSynchronizationActive()
                || org.springframework.transaction.support.TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("A retirada exige chamada fora de transacao.");
        }
        var alvo = transacao.execute(status -> {
            exigirOperador();
            return alvoAtual(tenant, revisao);
        });
        if (alvo == null || referencia == null || !referencia.matches("[A-Za-z0-9._:-]{1,128}")) {
            return ExecutorRetiradaEncerramentoTenant.Resultado.INELEGIVEL;
        }
        var executor = retirada.getIfAvailable();
        return executor == null ? ExecutorRetiradaEncerramentoTenant.Resultado.INDISPONIVEL
                : executor.executar(alvo, tipo, referencia);
    }

    public Resultado reconciliar(long tenant, long revisao) {
        return monitor.observar(MonitorEncerramentoTenant.Etapa.RECONCILIACAO,
                () -> reconciliarComContexto(tenant, revisao), resultado -> switch (resultado) {
                    case ENCERRADO -> MonitorEncerramentoTenant.Situacao.CONFIRMADO;
                    case PENDENTE -> MonitorEncerramentoTenant.Situacao.PENDENTE;
                    case INDISPONIVEL -> MonitorEncerramentoTenant.Situacao.INFRAESTRUTURA_INDISPONIVEL;
                    default -> MonitorEncerramentoTenant.Situacao.REJEITADO;
                });
    }

    private Resultado reconciliarComContexto(long tenant, long revisao) {
        if (org.springframework.transaction.support.TransactionSynchronizationManager.isSynchronizationActive()
                || org.springframework.transaction.support.TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("A reconciliacao exige chamada fora de transacao.");
        }
        var alvo = transacao.execute(status -> {
            exigirOperador();
            return alvoAtual(tenant, revisao);
        });
        if (alvo == null) {
            return Resultado.CONFLITO;
        }
        var fonte = evidencias.getIfAvailable();
        if (fonte == null) {
            return Resultado.INDISPONIVEL;
        }
        var prova = fonte.verificar(alvo);
        if (prova == null || !alvo.equals(prova.alvo()) || !prova.inventarioCompleto()
                || prova.recursos().isEmpty() || prova.recursos().size() > 256
                || prova.recursos().stream().map(r -> r.tipo().name() + ":" + r.referencia()).distinct().count()
                        != prova.recursos().size()) {
            return Resultado.PENDENTE;
        }
        return transacao.execute(status -> {
            long ator = exigirOperador();
            if (!alvo.equals(alvoAtual(tenant, revisao))) {
                return Resultado.CONFLITO;
            }
            return registrarEvidencia(prova, ator);
        });
    }

    EvidenciaEncerramentoTenantPort.Alvo alvoAtual(long tenant, long revisao) {
        if (guarda != null && (!guarda.bloquearTenant(tenant) || guarda.livre(tenant))) {
            return null;
        }
        Object[] linha = (Object[]) central.createNativeQuery("""
                SELECT e.id, e.localizacao_id, e.revisao_catalogo, r.geracao_empresarial,
                       l.revisao_catalogo, s.revisao_catalogo
                FROM tenant t JOIN tenant_encerramento e ON e.tenant_id = t.id
                JOIN tenant_revogacao_suspensao r ON r.tenant_id = t.id AND r.revisao_catalogo = e.revisao_suspensao
                JOIN localizacao_banco_tenant l ON l.id = e.localizacao_id AND l.tenant_id = t.id
                JOIN servidor_banco s ON s.id = l.servidor_banco_id
                WHERE t.id = :tenant AND e.revisao_operacao = :revisao AND e.revisao_catalogo = t.revisao_catalogo
                  AND e.localizacao_id = t.localizacao_banco_tenant_id AND t.acesso_habilitado = FALSE
                  AND t.estado_ciclo_vida = 'EM_ENCERRAMENTO' AND e.etapa = 'RETIRAR_RECURSOS'
                  AND r.confirmado_em IS NOT NULL AND r.geracao_empresarial > 0
                FOR UPDATE
                """).setParameter("tenant", tenant).setParameter("revisao", revisao).getSingleResultOrNull();
        if (linha != null && guarda != null && !guarda.corresponde(tenant,
                com.empresa.erp.domain.plataforma.tenant.repository.GuardaAdministrativaTenant.Tipo.ENCERRAMENTO, numero(linha[0]))) {
            return null;
        }
        return linha == null ? null : new EvidenciaEncerramentoTenantPort.Alvo(
                numero(linha[0]), tenant, numero(linha[1]), numero(linha[2]), revisao, numero(linha[3]),
                numero(linha[4]), numero(linha[5]));
    }

    private Resultado registrarEvidencia(EvidenciaEncerramentoTenantPort.Evidencia prova, long ator) {
        var alvo = prova.alvo();
        long novaRevisao = Math.incrementExact(alvo.revisaoOperacao());
        for (var r : prova.recursos()) {
            if (r.situacao() == EvidenciaEncerramentoTenantPort.Situacao.RETIRADO
                    && central.createNativeQuery("""
                            SELECT id FROM tenant_encerramento_recurso
                            WHERE operacao_id = :id AND tipo = :tipo AND referencia = :referencia
                              AND estado_despacho = 'CONFIRMADO' AND recibo = :recibo FOR UPDATE
                            """).setParameter("id", alvo.operacao()).setParameter("tipo", r.tipo().name())
                            .setParameter("referencia", r.referencia().getBytes(StandardCharsets.US_ASCII))
                            .setParameter("recibo", java.util.HexFormat.of().parseHex(r.recibo()))
                            .getSingleResultOrNull() == null) {
                return Resultado.PENDENTE;
            }
        }
        for (var r : prova.recursos()) {
            byte[] recibo = r.recibo() == null ? null : java.util.HexFormat.of().parseHex(r.recibo());
            central.createNativeQuery("""
                    INSERT INTO tenant_encerramento_recurso
                        (operacao_id, tipo, referencia, estado, revisao_operacao, recibo)
                    VALUES (:id, :tipo, :referencia, :estado, :revisao, :recibo) AS novo
                    ON DUPLICATE KEY UPDATE estado = IF(chave_despacho IS NULL, novo.estado, estado),
                        recibo = IF(chave_despacho IS NULL, novo.recibo, recibo),
                        revisao_operacao = IF(chave_despacho IS NULL OR
                            (estado_despacho = 'CONFIRMADO' AND novo.estado = 'RETIRADO' AND recibo = novo.recibo),
                            novo.revisao_operacao, tenant_encerramento_recurso.revisao_operacao),
                        verificado_em = UTC_TIMESTAMP(6)
                    """).setParameter("id", alvo.operacao()).setParameter("tipo", r.tipo().name())
                    .setParameter("referencia", r.referencia().getBytes(StandardCharsets.US_ASCII))
                    .setParameter("estado", r.situacao().name()).setParameter("revisao", novaRevisao)
                    .setParameter("recibo", recibo).executeUpdate();
        }
        boolean retirados = prova.recursos().stream().allMatch(r -> r.situacao().confirmada())
                && central.createNativeQuery("""
                        SELECT id FROM tenant_encerramento_recurso
                        WHERE operacao_id = :id AND (revisao_operacao <> :revisao
                            OR estado_despacho IN ('RESERVADO', 'RECONCILIACAO')) LIMIT 1
                        """).setParameter("id", alvo.operacao()).setParameter("revisao", novaRevisao)
                        .getSingleResultOrNull() == null;
        boolean concluir = retirados && prova.emissaoBloqueada() && prova.drenagemConfirmada();
        String estado = concluir ? "ENCERRADO" : "RECONCILIACAO";
        String etapa = concluir ? "CONCLUIDO" : "RETIRAR_RECURSOS";
        exigirUma(central.createNativeQuery("""
                UPDATE tenant_encerramento SET estado = :estado, etapa = :etapa, revisao_operacao = :nova,
                    atualizado_em = UTC_TIMESTAMP(6), concluido_em = IF(:concluir, UTC_TIMESTAMP(6), NULL)
                WHERE id = :id AND revisao_operacao = :anterior
                """).setParameter("estado", estado).setParameter("etapa", etapa).setParameter("nova", novaRevisao)
                .setParameter("concluir", concluir).setParameter("id", alvo.operacao())
                .setParameter("anterior", alvo.revisaoOperacao()).executeUpdate());
        if (concluir) {
            exigirUma(central.createNativeQuery("""
                    UPDATE tenant SET estado_ciclo_vida = 'ENCERRADO', acesso_habilitado = FALSE
                    WHERE id = :tenant AND revisao_catalogo = :revisao AND estado_ciclo_vida = 'EM_ENCERRAMENTO'
                      AND acesso_habilitado = FALSE
                    """).setParameter("tenant", alvo.tenant()).setParameter("revisao", alvo.revisaoCatalogo())
                    .executeUpdate());
            auditoriaFinal.registrar(alvo.operacao(), novaRevisao, ator);
            if (guarda != null) {
                guarda.liberar(alvo.tenant(),
                        com.empresa.erp.domain.plataforma.tenant.repository.GuardaAdministrativaTenant.Tipo.ENCERRAMENTO,
                        alvo.operacao());
            }
            return Resultado.ENCERRADO;
        }
        exigirUma(central.createNativeQuery("""
                INSERT INTO tenant_encerramento_evento
                    (operacao_id, revisao_operacao, ator_id, tipo, estado, etapa, resultado, codigo_falha)
                VALUES (:id, :revisao, :ator, 'RECURSO_OBSERVADO', 'RECONCILIACAO',
                        'RETIRAR_RECURSOS', 'INDETERMINADO', 'EFEITO_INDETERMINADO')
                """).setParameter("id", alvo.operacao()).setParameter("revisao", novaRevisao)
                .setParameter("ator", ator).executeUpdate());
        return Resultado.PENDENTE;
    }

    private long exigirOperador() {
        return OperadorCatalogoTenant.exigir(origem, central, AUTORIDADE);
    }

    private static long numero(Object valor) {
        return ((Number) valor).longValue();
    }

    private static void exigirUma(int linhas) {
        if (linhas != 1) {
            throw new IllegalStateException("Transicao de encerramento nao confirmada.");
        }
    }

    public enum Resultado {
        ADMITIDO, JA_ADMITIDO, INELEGIVEL, CONFLITO, PENDENTE, INDISPONIVEL, ENCERRADO
    }
}
