package com.empresa.erp.domain.plataforma.tenant.repository;

import java.time.LocalDateTime;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.Query;

/** Consulta e transição locais do catálogo. Nenhuma chamada empresarial ocorre aqui. */
@Repository
@Transactional(transactionManager = "plataformaTransactionManager", propagation = Propagation.REQUIRES_NEW)
public class AtivacaoTenantPlataformaRepository {

    public static final String AUTORIDADE = "PLATAFORMA_TENANT_ATIVAR";
    private static final String CANDIDATA = """
            SELECT localizacao.id, operacao.geracao_execucao, CAST(operacao.atualizado_em AS CHAR),
                   tenant.revisao_catalogo, localizacao.revisao_catalogo, servidor.revisao_catalogo,
                   localizacao.estado_localizacao
            FROM tenant
            JOIN tenant_provisionamento_operacao operacao ON operacao.tenant_id = tenant.id
            JOIN localizacao_banco_tenant localizacao
              ON localizacao.id = operacao.localizacao_id AND localizacao.tenant_id = tenant.id
            JOIN servidor_banco servidor ON servidor.id = localizacao.servidor_banco_id
            WHERE tenant.id = :tenant AND operacao.id = :operacao
              AND tenant.estado_ciclo_vida = 'EM_PROVISIONAMENTO' AND tenant.acesso_habilitado = FALSE
              AND (tenant.localizacao_banco_tenant_id IS NULL OR tenant.localizacao_banco_tenant_id = localizacao.id)
              AND localizacao.estado_localizacao IN ('PREPARANDO', 'PRONTA') AND servidor.estado_servidor = 'ATIVO'
              AND operacao.estado = 'CONCLUIDA' AND operacao.etapa = 'VALIDAR_FINAL' AND operacao.encerrado_em IS NOT NULL
              AND operacao.executor_id IS NULL AND operacao.execucao_expira_em IS NULL
              AND EXISTS (
                  SELECT 1 FROM tenant_provisionamento_evento evento WHERE evento.operacao_id = operacao.id
                    AND evento.geracao_execucao = operacao.geracao_execucao
                    AND evento.tipo_evento = 'CONCLUIDA' AND evento.resultado = 'CONFIRMADO'
                    AND evento.etapa_posterior = 'VALIDAR_FINAL'
              )
              AND NOT EXISTS (
                  SELECT 1 FROM tenant_provisionamento_operacao em_aberto
                  WHERE em_aberto.tenant_operacao_aberta = tenant.id
              )
              AND NOT EXISTS (SELECT 1 FROM tenant_ativacao ativacao WHERE ativacao.tenant_id = tenant.id)
            """;

    @PersistenceContext(unitName = "plataforma")
    private EntityManager entityManager;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private GuardaAdministrativaTenant guarda;

    @Transactional(transactionManager = "plataformaTransactionManager",
            propagation = Propagation.REQUIRES_NEW, readOnly = true)
    public Candidata pesquisar(long tenant, long operacao, long solicitante) {
        exigirAutorizacao(solicitante, false);
        return carregar(tenant, operacao, false);
    }

    @Transactional(transactionManager = "plataformaTransactionManager",
            propagation = Propagation.REQUIRES_NEW, readOnly = true)
    public boolean jaAtivada(long tenant, long operacao, long solicitante) {
        exigirAutorizacao(solicitante, false);
        return ativacaoVigente(tenant, operacao);
    }

    /** Reserva antes de qualquer verificação empresarial que possa abrir emissão. */
    public boolean reservarAtivacao(Candidata observada, long solicitante) {
        if (guarda == null) {
            return true;
        }
        exigirAutorizacao(solicitante, true);
        if (!guarda.bloquearTenant(observada.tenant())
                || (!guarda.livre(observada.tenant()) && !guarda.corresponde(observada.tenant(),
                        GuardaAdministrativaTenant.Tipo.ATIVACAO, observada.operacao()))
                || !observada.equals(carregar(observada.tenant(), observada.operacao(), true))) {
            return false;
        }
        if (guarda.corresponde(observada.tenant(), GuardaAdministrativaTenant.Tipo.ATIVACAO, observada.operacao())) {
            return entityManager.createNativeQuery("""
                    SELECT operacao_id FROM tenant_ativacao_intencao
                    WHERE tenant_id = :tenant AND operacao_id = :operacao
                      AND revisao_tenant = :revisao AND solicitado_por = :ator
                    FOR SHARE
                    """).setParameter("tenant", observada.tenant()).setParameter("operacao", observada.operacao())
                    .setParameter("revisao", observada.revisaoTenant()).setParameter("ator", solicitante)
                    .getSingleResultOrNull() != null;
        }
        exigirUmaLinha(entityManager.createNativeQuery("""
                INSERT INTO tenant_ativacao_intencao (tenant_id, operacao_id, revisao_tenant, solicitado_por)
                VALUES (:tenant, :operacao, :revisao, :ator)
                """).setParameter("tenant", observada.tenant()).setParameter("operacao", observada.operacao())
                .setParameter("revisao", observada.revisaoTenant()).setParameter("ator", solicitante).executeUpdate());
        guarda.reservar(observada.tenant(), GuardaAdministrativaTenant.Tipo.ATIVACAO, observada.operacao());
        return true;
    }

    public Resultado confirmar(Candidata observada, long solicitante) {
        var tenant = entityManager.createNativeQuery("SELECT id FROM tenant WHERE id = :id FOR UPDATE")
                .setParameter("id", observada.tenant()).getSingleResultOrNull();
        exigirAutorizacao(solicitante, true);
        if (tenant == null) {
            return Resultado.INELEGIVEL;
        }
        if (ativacaoVigente(observada.tenant(), observada.operacao())) {
            return Resultado.JA_ATIVADA;
        }
        if (guarda != null && !guarda.corresponde(observada.tenant(),
                GuardaAdministrativaTenant.Tipo.ATIVACAO, observada.operacao())) {
            return Resultado.INELEGIVEL;
        }
        Candidata atual = carregar(observada.tenant(), observada.operacao(), true);
        if (!observada.equals(atual)) {
            return Resultado.INELEGIVEL;
        }
        if ("PREPARANDO".equals(atual.estadoLocalizacao())) {
            exigirUmaLinha(entityManager.createNativeQuery("""
                    UPDATE localizacao_banco_tenant SET estado_localizacao = 'PRONTA'
                    WHERE id = :localizacao AND tenant_id = :tenant AND revisao_catalogo = :revisao
                    """).setParameter("localizacao", atual.localizacao()).setParameter("tenant", atual.tenant())
                    .setParameter("revisao", atual.revisaoLocalizacao()).executeUpdate());
        }
        exigirUmaLinha(entityManager.createNativeQuery("""
                UPDATE tenant SET localizacao_banco_tenant_id = :localizacao,
                    estado_ciclo_vida = 'ATIVO', acesso_habilitado = TRUE
                WHERE id = :tenant AND revisao_catalogo = :revisao
                  AND estado_ciclo_vida = 'EM_PROVISIONAMENTO' AND acesso_habilitado = FALSE
                """).setParameter("localizacao", atual.localizacao()).setParameter("tenant", atual.tenant())
                .setParameter("revisao", atual.revisaoTenant()).executeUpdate());
        exigirUmaLinha(entityManager.createNativeQuery("""
                INSERT INTO tenant_ativacao (operacao_id, tenant_id, localizacao_id, autorizado_por,
                    geracao_provisionamento, revisao_operacao, revisao_tenant, revisao_localizacao, revisao_servidor)
                VALUES (:operacao, :tenant, :localizacao, :solicitante, :geracao, :revisaoOperacao,
                    :revisaoTenant, :revisaoLocalizacao, :revisaoServidor)
                """).setParameter("operacao", atual.operacao()).setParameter("tenant", atual.tenant())
                .setParameter("localizacao", atual.localizacao()).setParameter("solicitante", solicitante)
                .setParameter("geracao", atual.geracao()).setParameter("revisaoOperacao", atual.revisaoOperacao())
                .setParameter("revisaoTenant", atual.revisaoTenant()).setParameter("revisaoLocalizacao", atual.revisaoLocalizacao())
                .setParameter("revisaoServidor", atual.revisaoServidor()).executeUpdate());
        if (guarda != null) {
            guarda.liberar(atual.tenant(), GuardaAdministrativaTenant.Tipo.ATIVACAO, atual.operacao());
        }
        return Resultado.ATIVADA;
    }

    private Candidata carregar(long tenant, long operacao, boolean bloquear) {
        Object[] linha = (Object[]) vincular(entityManager.createNativeQuery(
                CANDIDATA + (bloquear ? " FOR UPDATE OF tenant, localizacao FOR SHARE OF operacao, servidor" : "")), tenant, operacao).getSingleResultOrNull();
        return linha == null ? null : new Candidata(tenant, operacao, numero(linha[0]), numero(linha[1]),
                LocalDateTime.parse(((String) linha[2]).replace(' ', 'T')), numero(linha[3]),
                numero(linha[4]), numero(linha[5]), (String) linha[6]);
    }

    private boolean ativacaoVigente(long tenant, long operacao) {
        return vincular(entityManager.createNativeQuery("""
                SELECT ativacao.operacao_id
                FROM tenant_ativacao ativacao JOIN tenant ON tenant.id = ativacao.tenant_id
                WHERE tenant.id = :tenant AND ativacao.operacao_id = :operacao
                  AND tenant.estado_ciclo_vida = 'ATIVO' AND tenant.acesso_habilitado = TRUE
                  AND tenant.localizacao_banco_tenant_id = ativacao.localizacao_id
                """), tenant, operacao).getSingleResultOrNull() != null;
    }

    private void exigirAutorizacao(long solicitante, boolean bloquear) {
        if (entityManager.createNativeQuery("""
                SELECT usuario.id
                FROM usuario
                JOIN usuario_perfil_plataforma membro ON membro.id_usuario = usuario.id AND membro.status = 0
                JOIN perfil_plataforma perfil ON perfil.id = membro.id_perfil_plataforma AND perfil.status = 0
                JOIN perfil_plataforma_permissao acesso ON acesso.id_perfil_plataforma = perfil.id AND acesso.status = 0
                JOIN permissao ON permissao.id = acesso.id_permissao
                  AND permissao.status = 0 AND permissao.escopo = 'PLATAFORMA' AND permissao.sistema = TRUE
                WHERE usuario.id = :solicitante AND usuario.status = 0
                  AND CAST(permissao.chave AS BINARY) = CAST(:autoridade AS BINARY)
                """ + (bloquear ? " FOR SHARE" : ""))
                .setParameter("solicitante", solicitante).setParameter("autoridade", AUTORIDADE)
                .getResultList().isEmpty()) {
            throw new AccessDeniedException("Solicitante nao autorizado para ativacao.");
        }
    }

    private static Query vincular(Query consulta, long tenant, long operacao) {
        return consulta.setParameter("tenant", tenant).setParameter("operacao", operacao);
    }

    private static long numero(Object valor) {
        return ((Number) valor).longValue();
    }

    private static void exigirUmaLinha(int quantidade) {
        if (quantidade != 1) {
            throw new IllegalStateException("Transicao central de ativacao inconclusiva.");
        }
    }

    public record Candidata(long tenant, long operacao, long localizacao, long geracao, LocalDateTime revisaoOperacao,
            long revisaoTenant, long revisaoLocalizacao, long revisaoServidor, String estadoLocalizacao) {
    }

    public enum Resultado {
        ATIVADA, JA_ATIVADA, INELEGIVEL, PRONTIDAO_INCONCLUSIVA
    }
}
