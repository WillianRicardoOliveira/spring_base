package com.empresa.erp.domain.plataforma.tenant.repository;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;

import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.empresa.erp.domain.base.model.StatusEnum;
import com.empresa.erp.domain.plataforma.organizacao.convite.record.ConviteOrganizacaoRecord;
import com.empresa.erp.domain.plataforma.tenant.model.EventoProvisionamentoTenantModel;
import com.empresa.erp.domain.plataforma.tenant.model.EventoProvisionamentoTenantModel.Ator;
import com.empresa.erp.domain.plataforma.tenant.model.EventoProvisionamentoTenantModel.AtorServico;
import com.empresa.erp.domain.plataforma.tenant.model.EventoProvisionamentoTenantModel.ClassificacaoObservacao;
import com.empresa.erp.domain.plataforma.tenant.model.EventoProvisionamentoTenantModel.Marco;
import com.empresa.erp.domain.plataforma.tenant.model.EventoProvisionamentoTenantModel.Resultado;
import com.empresa.erp.domain.plataforma.tenant.model.EventoProvisionamentoTenantModel.TipoAtor;
import com.empresa.erp.domain.plataforma.tenant.model.EventoProvisionamentoTenantModel.TipoEvento;
import com.empresa.erp.domain.plataforma.tenant.model.OperacaoProvisionamentoTenantModel.CodigoFalha;
import com.empresa.erp.domain.plataforma.tenant.model.OperacaoProvisionamentoTenantModel.Estado;
import com.empresa.erp.domain.plataforma.tenant.model.OperacaoProvisionamentoTenantModel.Etapa;
import com.empresa.erp.domain.plataforma.tenant.model.OperacaoProvisionamentoTenantModel.Posse;
import com.empresa.erp.domain.plataforma.tenant.provisionamento.EfeitosExternosProvisionamentoTenantPort.EstadoEfeito;
import com.empresa.erp.domain.plataforma.tenant.provisionamento.EfeitosExternosProvisionamentoTenantPort.Identidade;

import jakarta.persistence.EntityManager;
import jakarta.persistence.FlushModeType;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.Query;

/**
 * Transições autoritativas da operação de provisionamento na plataforma.
 * A transação reúne a atualização condicional e o evento obrigatório de auditoria.
 * Efeitos externos devem ocorrer antes ou depois da chamada, conforme a etapa.
 */
@Repository
@Transactional(transactionManager = "plataformaTransactionManager", propagation = Propagation.REQUIRES_NEW)
public class OperacaoProvisionamentoTenantPlataformaRepository {

    private static final String POSSE_ESPERADA = """
            WHERE id = :id
              AND estado = 'EM_EXECUCAO'
              AND etapa = :etapa
              AND executor_id = :executor
              AND geracao_execucao = :geracao
              AND atualizado_em <= UTC_TIMESTAMP(6)
            """;

    private static final String POSSE_VIGENTE = POSSE_ESPERADA
            + " AND execucao_expira_em > UTC_TIMESTAMP(6)"
            + " AND prazo_automatico_em > UTC_TIMESTAMP(6)";

    private static final String EXPIRACAO_LIMITADA =
            "LEAST(TIMESTAMPADD(MICROSECOND, :vigenciaMicros, UTC_TIMESTAMP(6)), prazo_automatico_em)";

    @PersistenceContext(unitName = "plataforma")
    private EntityManager entityManager;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private GuardaAdministrativaTenant guarda;

    /**
     * Serializa a admissão pelo tenant antes de consultar a chave e a vaga de
     * operação aberta. Uma repetição mantém o solicitante e o prazo originais.
     */
    public Admissao criarIdempotente(long tenantId, long localizacaoId, UUID chave,
            long solicitanteId, int prazoMillis, ConviteOrganizacaoRecord convite) {
        return criarIdempotente(entityManager, tenantId, localizacaoId, chave, solicitanteId, prazoMillis, convite,
                Modalidade.CRIACAO);
    }

    @Transactional(transactionManager = TRANSACAO_CENTRAL, propagation = Propagation.NOT_SUPPORTED)
    public Admissao admitirAdocaoDev(EntityManager sessao, long tenantId, long localizacaoId, UUID chave,
            long solicitanteId, int prazoMillis, ConviteOrganizacaoRecord convite) {
        if (guarda != null || !existeLinha(sessao, """
                SELECT l.id FROM localizacao_banco_tenant l
                JOIN tenant_localizacao_registro r ON r.localizacao_id = l.id
                JOIN tenant_cadastro_inicial_evento i ON i.servidor_banco_id = l.servidor_banco_id
                JOIN servidor_banco s ON s.id = i.servidor_banco_id
                JOIN servidor_banco_habilitacao_dev h ON h.servidor_banco_id = s.id
                    AND h.revisao_resultante = s.revisao_catalogo
                WHERE DATABASE() = 'erp_dpt_dev_central' AND @@port = 63268
                    AND @@server_uuid = '9ad6808a-f33d-11f1-bc95-f854f684813e'
                    AND CURRENT_USER() = 'dpt_dev_adocao@localhost'
                    AND s.id = 1 AND s.hostname = 'localhost' AND s.porta = 63268 AND s.estado_servidor = 'ATIVO'
                    AND l.id = :localizacao AND l.tenant_id = :tenant
                    AND ((l.tenant_id = i.tenant_a_id AND l.nome_banco = 'erp_dpt_dev_a')
                         OR (l.tenant_id = i.tenant_b_id AND l.nome_banco = 'erp_dpt_dev_b'))
                FOR SHARE
                """, consulta -> consulta.setParameter("tenant", tenantId).setParameter("localizacao", localizacaoId))) {
            return new Admissao(ResultadoAdmissao.CATALOGO_INELEGIVEL, null);
        }
        return criarIdempotente(sessao, tenantId, localizacaoId, chave, solicitanteId, prazoMillis, convite,
                Modalidade.ADOCAO);
    }

    private Admissao criarIdempotente(EntityManager sessao, long tenantId, long localizacaoId, UUID chave,
            long solicitanteId, int prazoMillis, ConviteOrganizacaoRecord convite, Modalidade modalidade) {
        if (tenantId <= 0 || localizacaoId <= 0 || chave == null
                || solicitanteId <= 0 || prazoMillis <= 0 || convite == null
                || convite.nomeOrganizacao() == null || convite.emailAdministrador() == null) {
            return new Admissao(ResultadoAdmissao.CATALOGO_INELEGIVEL, null);
        }

        if (!existeLinha(sessao, """
                SELECT id FROM tenant WHERE id = :tenant %s
                """.formatted(modalidade == Modalidade.ADOCAO ? "FOR SHARE" : "FOR UPDATE"),
                consulta -> consulta.setParameter("tenant", tenantId))) {
            return new Admissao(ResultadoAdmissao.CATALOGO_INELEGIVEL, null);
        }

        boolean guardaLivre = guarda == null || guarda.livre(tenantId);
        if (!existeLinha(sessao, """
                SELECT id FROM usuario WHERE id = :solicitante AND status = :ativo FOR SHARE
                """, consulta -> consulta.setParameter("solicitante", solicitanteId)
                .setParameter("ativo", StatusEnum.ATIVO.ordinal()))) {
            return new Admissao(ResultadoAdmissao.SOLICITANTE_INATIVO, null);
        }

        Object[] existente = localizarSolicitacao(sessao, tenantId, chave);
        if (existente != null) {
            long localizacaoPersistida = ((Number) existente[1]).longValue();
            return localizacaoPersistida == localizacaoId && ((Number) existente[2]).longValue() == solicitanteId
                    && convite.nomeOrganizacao().equals(existente[3]) && convite.emailAdministrador().equals(existente[4]) && modalidade.name().equals(existente[5])
                    ? new Admissao(ResultadoAdmissao.REPETIDA, ((Number) existente[0]).longValue())
                    : new Admissao(ResultadoAdmissao.CHAVE_EM_CONFLITO, null);
        }

        if (!guardaLivre || existeLinha(sessao, """
                SELECT id FROM tenant_provisionamento_operacao
                WHERE tenant_operacao_aberta = :tenant %s
                """.formatted(modalidade == Modalidade.ADOCAO ? "FOR SHARE" : "FOR UPDATE"),
                consulta -> consulta.setParameter("tenant", tenantId))) {
            return new Admissao(ResultadoAdmissao.OPERACAO_ABERTA, null);
        }

        if (!existeLinha(sessao, """
                SELECT localizacao.id
                FROM tenant
                JOIN localizacao_banco_tenant localizacao ON localizacao.tenant_id = tenant.id
                JOIN servidor_banco servidor ON servidor.id = localizacao.servidor_banco_id
                WHERE tenant.id = :tenant AND localizacao.id = :localizacao
                  AND tenant.estado_ciclo_vida = 'EM_PROVISIONAMENTO'
                  AND tenant.acesso_habilitado = FALSE
                  AND (tenant.localizacao_banco_tenant_id IS NULL
                       OR tenant.localizacao_banco_tenant_id = localizacao.id)
                  AND localizacao.estado_localizacao = 'PREPARANDO'
                  AND servidor.estado_servidor = 'ATIVO'
                FOR SHARE
                """, consulta -> consulta.setParameter("tenant", tenantId)
                .setParameter("localizacao", localizacaoId))) {
            return new Admissao(ResultadoAdmissao.CATALOGO_INELEGIVEL, null);
        }

        int inseridas = sessao.createNativeQuery("""
                        INSERT INTO tenant_provisionamento_operacao (
                            tenant_id, localizacao_id, chave_idempotencia, solicitado_por,
                            convite_nome_organizacao, convite_email_destinatario, modalidade, estado, etapa, proxima_tentativa_em, prazo_automatico_em, criado_em, atualizado_em
                        ) VALUES (
                            :tenant, :localizacao, :chave, :solicitante, :nomeOrganizacao, :destinatario, :modalidade,
                            'PENDENTE', 'CRIAR_BANCO', UTC_TIMESTAMP(6),
                            TIMESTAMPADD(MICROSECOND, :prazoMicros, UTC_TIMESTAMP(6)),
                            UTC_TIMESTAMP(6), UTC_TIMESTAMP(6)
                        )
                        """)
                .setFlushMode(FlushModeType.COMMIT)
                .setParameter("tenant", tenantId)
                .setParameter("localizacao", localizacaoId)
                .setParameter("chave", binario(chave))
                .setParameter("solicitante", solicitanteId)
                .setParameter("nomeOrganizacao", convite.nomeOrganizacao())
                .setParameter("destinatario", convite.emailAdministrador())
                .setParameter("modalidade", modalidade.name())
                .setParameter("prazoMicros", prazoMillis * 1_000L)
                .executeUpdate();
        if (inseridas != 1) {
            throw new IllegalStateException("Nao foi possivel registrar a operacao de provisionamento.");
        }
        Object[] criada = localizarSolicitacao(sessao, tenantId, chave);
        if (criada == null) {
            throw new IllegalStateException("Operacao de provisionamento criada nao localizada.");
        }
        long id = ((Number) criada[0]).longValue();
        gravarEvento(sessao, id, null, Auditoria.usuario(TipoEvento.ADMITIDA, solicitanteId, Resultado.REGISTRADO));
        if (guarda != null) {
            guarda.reservar(tenantId, GuardaAdministrativaTenant.Tipo.PROVISIONAMENTO, id);
        }
        return new Admissao(ResultadoAdmissao.CRIADA, id);
    }

    private Object[] localizarSolicitacao(EntityManager sessao, long tenantId, UUID chave) {
        return (Object[]) sessao.createNativeQuery("""
                        SELECT id, localizacao_id, solicitado_por, convite_nome_organizacao, convite_email_destinatario, modalidade
                        FROM tenant_provisionamento_operacao
                        WHERE tenant_id = :tenant AND chave_idempotencia = :chave FOR SHARE
                        """)
                .setFlushMode(FlushModeType.COMMIT)
                .setParameter("tenant", tenantId)
                .setParameter("chave", binario(chave))
                .getSingleResultOrNull();
    }

    private boolean existeLinha(String sql, Consumer<Query> parametros) {
        return existeLinha(entityManager, sql, parametros);
    }

    private static boolean existeLinha(EntityManager sessao, String sql, Consumer<Query> parametros) {
        Query consulta = sessao.createNativeQuery(sql).setFlushMode(FlushModeType.COMMIT);
        parametros.accept(consulta);
        return !consulta.getResultList().isEmpty();
    }

    public enum ResultadoAdmissao {
        CRIADA, REPETIDA, CHAVE_EM_CONFLITO, OPERACAO_ABERTA, CATALOGO_INELEGIVEL, SOLICITANTE_INATIVO
    }

    public enum Modalidade {
        CRIACAO, ADOCAO;

        public boolean bloqueiaDespacho(Etapa etapa) {
            return this == ADOCAO && (etapa == Etapa.CRIAR_BANCO
                    || etapa == Etapa.PREPARAR_CREDENCIAIS || etapa == Etapa.APLICAR_MIGRATIONS);
        }
    }

    @Transactional(transactionManager = TRANSACAO_CENTRAL, propagation = Propagation.REQUIRES_NEW, readOnly = true)
    public Optional<Modalidade> consultarModalidade(Identidade identidade) {
        if (identidade == null) {
            return Optional.empty();
        }
        Object valor = entityManager.createNativeQuery("""
                SELECT modalidade FROM tenant_provisionamento_operacao
                WHERE id = :id AND tenant_id = :tenant AND localizacao_id = :localizacao AND etapa = :etapa
                """).setParameter("id", identidade.operacaoId()).setParameter("tenant", identidade.tenantId())
                .setParameter("localizacao", identidade.localizacaoId())
                .setParameter("etapa", identidade.etapa().name()).getSingleResultOrNull();
        if ("CRIACAO".equals(valor)) {
            return Optional.of(Modalidade.CRIACAO);
        }
        return "ADOCAO".equals(valor) ? Optional.of(Modalidade.ADOCAO) : Optional.empty();
    }

    public record Admissao(ResultadoAdmissao resultado, Long operacaoId) {
    }

    @Transactional(transactionManager = "plataformaTransactionManager", readOnly = true)
    public Optional<Long> buscarIdPorChave(long tenantId, UUID chave) {
        if (tenantId <= 0 || chave == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(entityManager.createQuery("""
                        select operacao.id from OperacaoProvisionamentoTenantModel operacao
                        where operacao.tenantId = :tenant and operacao.chaveIdempotencia = :chave
                        """, Long.class)
                .setParameter("tenant", tenantId)
                .setParameter("chave", chave)
                .getSingleResultOrNull());
    }

    /**
     * A posse retornada só é válida após o commit desta transação.
     */
    public Optional<Posse> adquirirExecucao(long id, Etapa etapa, long geracaoEsperada,
            UUID executor, int vigenciaMillis, int limiteTentativas) {
        return adquirirExecucao(entityManager, id, etapa, geracaoEsperada, executor, vigenciaMillis, limiteTentativas);
    }

    private Optional<Posse> adquirirExecucao(EntityManager sessao, long id, Etapa etapa, long geracaoEsperada,
            UUID executor, int vigenciaMillis, int limiteTentativas) {
        if (id <= 0 || etapa == null || executor == null || geracaoEsperada < 0
                || geracaoEsperada == Long.MAX_VALUE || vigenciaMillis <= 0 || limiteTentativas <= 0) {
            return Optional.empty();
        }

        boolean alterada = atualizar(sessao, id, Auditoria.servico(TipoEvento.POSSE_ADQUIRIDA, AtorServico.COORDENADOR, Resultado.CONFIRMADO),
                """
                UPDATE tenant_provisionamento_operacao
                SET estado = 'EM_EXECUCAO',
                    executor_id = :executor,
                    geracao_execucao = geracao_execucao + 1,
                    tentativas_etapa = tentativas_etapa + 1,
                    proxima_tentativa_em = NULL,
                    ultima_tentativa_em = UTC_TIMESTAMP(6),
                    atualizado_em = UTC_TIMESTAMP(6),
                    execucao_expira_em =
                """ + EXPIRACAO_LIMITADA + "\n" + """
                WHERE id = :id AND estado = 'PENDENTE' AND etapa = :etapa
                  AND geracao_execucao = :geracao AND tentativas_etapa < :limite
                  AND proxima_tentativa_em <= UTC_TIMESTAMP(6)
                  AND prazo_automatico_em > UTC_TIMESTAMP(6)
                  AND atualizado_em <= UTC_TIMESTAMP(6)
                """, consulta -> consulta.setParameter("etapa", etapa.name())
                .setParameter("geracao", geracaoEsperada)
                .setParameter("executor", binario(executor))
                .setParameter("limite", limiteTentativas)
                .setParameter("vigenciaMicros", vigenciaMillis * 1_000L));
        return alterada ? Optional.of(new Posse(id, executor, geracaoEsperada + 1, etapa)) : Optional.empty();
    }

    public boolean renovarExecucao(Posse posse, int vigenciaMillis) {
        if (!posseValida(posse) || vigenciaMillis <= 0) {
            return false;
        }
        return atualizar(posse.operacaoId(), Auditoria.servico(TipoEvento.POSSE_RENOVADA, AtorServico.COORDENADOR, Resultado.CONFIRMADO),
                """
                UPDATE tenant_provisionamento_operacao
                SET atualizado_em = UTC_TIMESTAMP(6), execucao_expira_em =
                """ + EXPIRACAO_LIMITADA + "\n" + POSSE_VIGENTE
                + " AND execucao_expira_em < " + EXPIRACAO_LIMITADA, consulta -> {
                    vincularPosse(consulta, posse);
                    consulta.setParameter("vigenciaMicros", vigenciaMillis * 1_000L);
                });
    }

    public boolean concluirEtapa(Posse posse) {
        return concluirEtapa(entityManager, posse);
    }

    private boolean concluirEtapa(EntityManager sessao, Posse posse) {
        if (!posseValida(posse)) {
            return false;
        }
        // O MySQL avalia atribuições de UPDATE em tabela única da esquerda
        // para a direita. A etapa é escrita por último para usar a anterior.
        return atualizar(sessao, posse.operacaoId(), Auditoria.servico(posse.etapa() == Etapa.VALIDAR_FINAL ? TipoEvento.CONCLUIDA : TipoEvento.ETAPA_AVANCADA,
                AtorServico.COORDENADOR, Resultado.CONFIRMADO),
                """
                UPDATE tenant_provisionamento_operacao
                SET estado = CASE etapa
                        WHEN 'ENVIAR_CONVITE' THEN 'AGUARDANDO_ACEITE'
                        WHEN 'VALIDAR_FINAL' THEN 'CONCLUIDA'
                        ELSE 'PENDENTE' END,
                    executor_id = NULL,
                    execucao_expira_em = NULL,
                    atualizado_em = UTC_TIMESTAMP(6),
                    proxima_tentativa_em = CASE
                        WHEN etapa IN ('ENVIAR_CONVITE', 'VALIDAR_FINAL') THEN NULL
                        ELSE UTC_TIMESTAMP(6) END,
                    prazo_automatico_em = CASE
                        WHEN etapa IN ('ENVIAR_CONVITE', 'VALIDAR_FINAL') THEN NULL
                        ELSE prazo_automatico_em END,
                    encerrado_em = CASE WHEN etapa = 'VALIDAR_FINAL' THEN UTC_TIMESTAMP(6) ELSE NULL END,
                    tentativas_etapa = CASE
                        WHEN etapa IN ('ENVIAR_CONVITE', 'VALIDAR_FINAL') THEN tentativas_etapa
                        ELSE 0 END,
                    etapa = CASE etapa
                        WHEN 'CRIAR_BANCO' THEN 'PREPARAR_CREDENCIAIS'
                        WHEN 'PREPARAR_CREDENCIAIS' THEN 'APLICAR_MIGRATIONS'
                        WHEN 'APLICAR_MIGRATIONS' THEN 'PREPARAR_DADOS'
                        WHEN 'PREPARAR_DADOS' THEN 'VALIDAR_PRE_CONVITE'
                        WHEN 'VALIDAR_PRE_CONVITE' THEN 'REGISTRAR_CONVITE'
                        WHEN 'REGISTRAR_CONVITE' THEN 'ENVIAR_CONVITE'
                        WHEN 'ENVIAR_CONVITE' THEN 'AGUARDAR_ACEITE'
                        WHEN 'PROVISIONAR_ADMIN' THEN 'VALIDAR_FINAL'
                        ELSE etapa END
                """ + POSSE_VIGENTE + " AND etapa <> 'AGUARDAR_ACEITE'",
                consulta -> vincularPosse(consulta, posse));
    }

    /**
     * O chamador deve comprovar o consumo do convite no tenant e correlacioná-lo
     * à operação. Esta transição invalida eventual posse da etapa de envio.
     */
    public boolean registrarAceiteConfirmado(long id, long tenantId, long localizacaoId,
            long geracaoEsperada, int prazoMillis, Long interventor, LocalDateTime revisaoEsperada) {
        if (id <= 0 || tenantId <= 0 || localizacaoId <= 0 || geracaoEsperada < 0 || prazoMillis <= 0) {
            return false;
        }
        if (interventor != null && (interventor <= 0 || revisaoEsperada == null || !existeLinha("""
                SELECT id FROM usuario WHERE id = :interventor AND status = :ativo FOR SHARE
                """, consulta -> consulta.setParameter("interventor", interventor)
                .setParameter("ativo", StatusEnum.ATIVO.ordinal())))) {
            return false;
        }
        var auditoria = interventor == null
                ? Auditoria.servico(TipoEvento.ACEITE_CONFIRMADO, AtorServico.ONBOARDING, Resultado.CONFIRMADO)
                : Auditoria.usuario(TipoEvento.ACEITE_CONFIRMADO, interventor, Resultado.CONFIRMADO);
        return atualizar(id, auditoria,
                """
                UPDATE tenant_provisionamento_operacao
                SET estado = 'PENDENTE', etapa = 'PROVISIONAR_ADMIN',
                    tentativas_etapa = 0, executor_id = NULL, execucao_expira_em = NULL,
                    proxima_tentativa_em = UTC_TIMESTAMP(6), atualizado_em = UTC_TIMESTAMP(6),
                    prazo_automatico_em = TIMESTAMPADD(MICROSECOND, :prazoMicros, UTC_TIMESTAMP(6))
                WHERE id = :id AND tenant_id = :tenant AND localizacao_id = :localizacao
                  AND geracao_execucao = :geracao AND atualizado_em <= UTC_TIMESTAMP(6)
                  AND (:revisaoAceite IS NULL OR atualizado_em = CAST(:revisaoAceite AS DATETIME(6)))
                  AND (
                      (estado = 'AGUARDANDO_ACEITE' AND etapa = 'AGUARDAR_ACEITE')
                      OR (etapa = 'ENVIAR_CONVITE' AND (
                          estado IN ('PENDENTE', 'EM_EXECUCAO')
                          OR (estado = 'REQUER_RECONCILIACAO'
                              AND ultima_falha_codigo = 'EFEITO_INDETERMINADO')
                      ))
                  )
                """, consulta -> consulta.setParameter("tenant", tenantId)
                .setParameter("localizacao", localizacaoId)
                .setParameter("geracao", geracaoEsperada)
                .setParameter("revisaoAceite", revisaoEsperada == null ? null : revisaoEsperada.format(CURSOR_SQL))
                .setParameter("prazoMicros", prazoMillis * 1_000L));
    }

    public boolean recuperarExecucaoExpirada(Posse posse) {
        return recuperarExecucaoExpirada(entityManager, posse);
    }

    private boolean recuperarExecucaoExpirada(EntityManager sessao, Posse posse) {
        if (!posseValida(posse)) {
            return false;
        }
        return atualizar(sessao, posse.operacaoId(), Auditoria.servico(TipoEvento.POSSE_EXPIRADA, AtorServico.RECUPERADOR, Resultado.INDETERMINADO),
                """
                UPDATE tenant_provisionamento_operacao
                SET estado = 'REQUER_RECONCILIACAO', executor_id = NULL,
                    execucao_expira_em = NULL, proxima_tentativa_em = NULL, prazo_automatico_em = NULL,
                    ultima_falha_codigo = 'EFEITO_INDETERMINADO', ultima_falha_em = UTC_TIMESTAMP(6),
                    atualizado_em = UTC_TIMESTAMP(6)
                """ + POSSE_ESPERADA + " AND execucao_expira_em <= UTC_TIMESTAMP(6)",
                consulta -> vincularPosse(consulta, posse));
    }

    public boolean registrarPrazoPendenteExpirado(long id, Etapa etapa, long geracaoEsperada) {
        return registrarPrazoPendenteExpirado(entityManager, id, etapa, geracaoEsperada);
    }

    private boolean registrarPrazoPendenteExpirado(EntityManager sessao, long id, Etapa etapa, long geracaoEsperada) {
        if (id <= 0 || etapa == null || geracaoEsperada < 0) {
            return false;
        }
        return atualizar(sessao, id, Auditoria.servico(TipoEvento.FALHA_REGISTRADA, AtorServico.RECUPERADOR, Resultado.RECUSADO),
                """
                UPDATE tenant_provisionamento_operacao
                SET estado = 'REQUER_RECONCILIACAO', proxima_tentativa_em = NULL, prazo_automatico_em = NULL,
                    ultima_falha_codigo = 'PRAZO_EXPIRADO', ultima_falha_em = UTC_TIMESTAMP(6),
                    atualizado_em = UTC_TIMESTAMP(6)
                WHERE id = :id AND estado = 'PENDENTE' AND etapa = :etapa
                  AND geracao_execucao = :geracao
                  AND prazo_automatico_em <= UTC_TIMESTAMP(6) AND atualizado_em <= UTC_TIMESTAMP(6)
                """, consulta -> consulta.setParameter("etapa", etapa.name())
                .setParameter("geracao", geracaoEsperada));
    }

    private static final String AGENDA_RETRY =
            "TIMESTAMPADD(MICROSECOND, :atrasoMicros, UTC_TIMESTAMP(6))";
    private static final String RETRY_PERMITIDO =
            "(tentativas_etapa < :limite AND geracao_execucao < 9223372036854775807 AND "
                    + AGENDA_RETRY + " < prazo_automatico_em)";

    /**
     * Reagenda a etapa somente quando o efeito anterior tem resultado conhecido.
     * Falhas sem essa comprovação devem seguir para reconciliação.
     */
    public boolean reagendarFalhaConfirmada(Posse posse, CodigoFalha codigo, int atrasoMillis,
            int limiteTentativas) {
        if (!posseValida(posse) || (codigo != CodigoFalha.INFRAESTRUTURA && codigo != CodigoFalha.CONVITE)
                || atrasoMillis <= 0 || limiteTentativas <= 0) {
            return false;
        }
        // As expressões de retry leem a janela original. Ela é alterada por último.
        return atualizar(posse.operacaoId(), Auditoria.servico(TipoEvento.FALHA_REGISTRADA, AtorServico.COORDENADOR, Resultado.RECUSADO),
                """
                UPDATE tenant_provisionamento_operacao
                SET executor_id = NULL, execucao_expira_em = NULL,
                    atualizado_em = UTC_TIMESTAMP(6), ultima_falha_em = UTC_TIMESTAMP(6),
                    proxima_tentativa_em = CASE WHEN
                """ + RETRY_PERMITIDO + " THEN " + AGENDA_RETRY + """
                
                        ELSE NULL END,
                    estado = CASE WHEN
                """ + RETRY_PERMITIDO + """
                
                        THEN 'PENDENTE' ELSE 'REQUER_RECONCILIACAO' END,
                    ultima_falha_codigo = CASE
                        WHEN tentativas_etapa >= :limite OR geracao_execucao = 9223372036854775807
                            THEN 'LIMITE_TENTATIVAS'
                        WHEN
                """ + AGENDA_RETRY + """
                 >= prazo_automatico_em THEN 'PRAZO_EXPIRADO'
                        ELSE :codigo END,
                    prazo_automatico_em = CASE WHEN
                """ + RETRY_PERMITIDO + """
                 THEN prazo_automatico_em ELSE NULL END
                """ + POSSE_VIGENTE, consulta -> {
                    vincularPosse(consulta, posse);
                    consulta.setParameter("codigo", codigo.name())
                            .setParameter("limite", limiteTentativas)
                            .setParameter("atrasoMicros", atrasoMillis * 1_000L);
                });
    }

    public boolean exigirReconciliacao(Posse posse, CodigoFalha codigo) {
        if (!posseValida(posse) || codigo == null) {
            return false;
        }
        return atualizar(posse.operacaoId(), Auditoria.servico(TipoEvento.FALHA_REGISTRADA, AtorServico.COORDENADOR,
                codigo == CodigoFalha.EFEITO_INDETERMINADO ? Resultado.INDETERMINADO : Resultado.RECUSADO),
                """
                UPDATE tenant_provisionamento_operacao
                SET estado = 'REQUER_RECONCILIACAO', executor_id = NULL,
                    execucao_expira_em = NULL, proxima_tentativa_em = NULL, prazo_automatico_em = NULL,
                    ultima_falha_codigo = :codigo, ultima_falha_em = UTC_TIMESTAMP(6),
                    atualizado_em = UTC_TIMESTAMP(6)
                """ + POSSE_VIGENTE, consulta -> {
                    vincularPosse(consulta, posse);
                    consulta.setParameter("codigo", codigo.name());
                });
    }

    public boolean registrarTentativasEsgotadas(long id, Etapa etapa, long geracao, int limiteTentativas) {
        if (id <= 0 || etapa == null || geracao < 0 || limiteTentativas <= 0) {
            return false;
        }
        return atualizar(id, Auditoria.servico(TipoEvento.FALHA_REGISTRADA, AtorServico.RECUPERADOR, Resultado.RECUSADO),
                """
                UPDATE tenant_provisionamento_operacao
                SET estado = 'REQUER_RECONCILIACAO', proxima_tentativa_em = NULL, prazo_automatico_em = NULL,
                    ultima_falha_codigo = 'LIMITE_TENTATIVAS', ultima_falha_em = UTC_TIMESTAMP(6),
                    atualizado_em = UTC_TIMESTAMP(6)
                WHERE id = :id AND estado = 'PENDENTE' AND etapa = :etapa
                  AND geracao_execucao = :geracao AND proxima_tentativa_em <= UTC_TIMESTAMP(6)
                  AND (tentativas_etapa >= :limite OR geracao_execucao = 9223372036854775807)
                  AND prazo_automatico_em > UTC_TIMESTAMP(6) AND atualizado_em <= UTC_TIMESTAMP(6)
                """, consulta -> consulta.setParameter("etapa", etapa.name())
                .setParameter("geracao", geracao)
                .setParameter("limite", limiteTentativas));
    }

    /**
     * O chamador deve autorizar o interventor e comprovar a reconciliação.
     * A revisão observada evita que uma decisão antiga reabra outra ocorrência.
     */
    public boolean retomarAposReconciliacaoConfirmada(long id, Etapa etapa, long geracao,
            LocalDateTime revisaoUtc, long interventorId, int prazoMillis) {
        return retomarAposReconciliacaoConfirmada(entityManager, id, etapa, geracao, revisaoUtc, interventorId, prazoMillis);
    }

    private boolean retomarAposReconciliacaoConfirmada(EntityManager sessao, long id, Etapa etapa, long geracao,
            LocalDateTime revisaoUtc, long interventorId, int prazoMillis) {
        if (id <= 0 || etapa == null || geracao < 0 || geracao == Long.MAX_VALUE || interventorId <= 0
                || prazoMillis <= 0 || revisaoUtc == null || revisaoUtc.getYear() < 1000
                || revisaoUtc.getYear() > 9999 || revisaoUtc.getNano() % 1_000 != 0) {
            return false;
        }

        if (!existeLinha(sessao, """
                SELECT id FROM usuario WHERE id = :interventor AND status = :ativo FOR SHARE
                """, consulta -> consulta.setParameter("interventor", interventorId)
                .setParameter("ativo", StatusEnum.ATIVO.ordinal()))) {
            return false;
        }

        return atualizar(sessao, id, Auditoria.usuario(TipoEvento.RETOMADA_AUTORIZADA, interventorId, Resultado.CONFIRMADO),
                """
                UPDATE tenant_provisionamento_operacao
                SET estado = 'PENDENTE', tentativas_etapa = 0,
                    proxima_tentativa_em = UTC_TIMESTAMP(6), atualizado_em = UTC_TIMESTAMP(6),
                    prazo_automatico_em = TIMESTAMPADD(MICROSECOND, :prazoMicros, UTC_TIMESTAMP(6))
                WHERE id = :id AND estado = 'REQUER_RECONCILIACAO' AND etapa = :etapa
                  AND geracao_execucao = :geracao AND atualizado_em = CAST(:revisao AS DATETIME(6))
                  AND atualizado_em <= UTC_TIMESTAMP(6)
                """, consulta -> consulta.setParameter("etapa", etapa.name())
                .setParameter("geracao", geracao)
                .setParameter("revisao", revisaoUtc.format(CURSOR_SQL))
                .setParameter("prazoMicros", prazoMillis * 1_000L));
    }

    private static final int LIMITE_LOTE = 128;
    private static final DateTimeFormatter CURSOR_SQL = DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm:ss.SSSSSS");
    private static final String TRANSACAO_CENTRAL = "plataformaTransactionManager";

    /**
     * Lista candidatas cuja agenda, prazo e tentativas permitem aquisição.
     * O resultado não confere posse e pode ficar obsoleto antes da aquisição.
     */
    @Transactional(transactionManager = TRANSACAO_CENTRAL, readOnly = true)
    public List<OperacaoPendente> buscarAptas(Cursor cursor, int tamanhoLote, int limiteTentativas) {
        validarLimiteTentativas(limiteTentativas);
        return consultarLote("""
                SELECT id, etapa, geracao_execucao, CAST(proxima_tentativa_em AS CHAR)
                FROM tenant_provisionamento_operacao
                WHERE estado = 'PENDENTE' AND proxima_tentativa_em <= UTC_TIMESTAMP(6)
                  AND prazo_automatico_em > UTC_TIMESTAMP(6)
                  AND tentativas_etapa < :limite AND geracao_execucao < 9223372036854775807
                """, "proxima_tentativa_em", cursor, tamanhoLote,
                consulta -> consulta.setParameter("limite", limiteTentativas))
                .stream().map(OperacaoProvisionamentoTenantPlataformaRepository::mapearPendente).toList();
    }

    /**
     * Lista posses expiradas para a transição condicional de recuperação.
     */
    @Transactional(transactionManager = TRANSACAO_CENTRAL, readOnly = true)
    public List<ExecucaoExpirada> buscarExecucoesExpiradas(Cursor cursor, int tamanhoLote) {
        return consultarLote("""
                SELECT id, etapa, geracao_execucao, CAST(execucao_expira_em AS CHAR), executor_id
                FROM tenant_provisionamento_operacao
                WHERE estado = 'EM_EXECUCAO' AND execucao_expira_em <= UTC_TIMESTAMP(6)
                """, "execucao_expira_em", cursor, tamanhoLote, consulta -> { })
                .stream().map(linha -> {
                    Cursor proximo = mapearCursor(linha);
                    ByteBuffer executor = ByteBuffer.wrap((byte[]) linha[4]);
                    var posse = new Posse(proximo.id(), new UUID(executor.getLong(), executor.getLong()),
                            ((Number) linha[2]).longValue(), Etapa.valueOf((String) linha[1]));
                    return new ExecucaoExpirada(posse, proximo);
                }).toList();
    }

    /**
     * Lista pendências fora da janela automática ou com a cota esgotada.
     * Operações já em REQUER_RECONCILIACAO ficam fora da fila automática.
     */
    @Transactional(transactionManager = TRANSACAO_CENTRAL, readOnly = true)
    public List<PendenteParaReconciliacao> buscarPendentesParaReconciliacao(
            Cursor cursor, int tamanhoLote, int limiteTentativas) {
        validarLimiteTentativas(limiteTentativas);
        return consultarLote("""
                SELECT id, etapa, geracao_execucao, CAST(proxima_tentativa_em AS CHAR),
                       CASE WHEN prazo_automatico_em <= UTC_TIMESTAMP(6) THEN 'PRAZO_EXPIRADO'
                           ELSE 'LIMITE_TENTATIVAS' END
                FROM tenant_provisionamento_operacao
                WHERE estado = 'PENDENTE' AND proxima_tentativa_em <= UTC_TIMESTAMP(6)
                  AND (prazo_automatico_em <= UTC_TIMESTAMP(6)
                       OR tentativas_etapa >= :limite OR geracao_execucao = 9223372036854775807)
                """, "proxima_tentativa_em", cursor, tamanhoLote,
                consulta -> consulta.setParameter("limite", limiteTentativas))
                .stream().map(linha -> new PendenteParaReconciliacao(
                        mapearPendente(linha), CodigoFalha.valueOf((String) linha[4]))).toList();
    }

    private List<Object[]> consultarLote(String sql, String colunaAgenda, Cursor cursor,
            int tamanhoLote, Consumer<Query> parametros) {
        if (tamanhoLote < 1 || tamanhoLote > LIMITE_LOTE) {
            throw new IllegalArgumentException("Tamanho do lote de provisionamento invalido.");
        }

        String filtroCursor = cursor == null ? "" :
                " AND (" + colunaAgenda + " > CAST(:horario AS DATETIME(6)) OR ("
                        + colunaAgenda + " = CAST(:horario AS DATETIME(6)) AND id > :cursorId))";
        var consulta = entityManager.createNativeQuery(
                        sql + filtroCursor + " ORDER BY " + colunaAgenda + ", id", Object[].class)
                .setFlushMode(FlushModeType.COMMIT)
                .setMaxResults(tamanhoLote);
        if (cursor != null) {
            consulta.setParameter("horario", cursor.horarioUtc().format(CURSOR_SQL));
            consulta.setParameter("cursorId", cursor.id());
        }
        parametros.accept(consulta);
        List<?> linhas = consulta.getResultList();
        return linhas.stream().map(Object[].class::cast).toList();
    }

    private static void validarLimiteTentativas(int limiteTentativas) {
        if (limiteTentativas <= 0) {
            throw new IllegalArgumentException("Limite de tentativas de provisionamento invalido.");
        }
    }

    private static OperacaoPendente mapearPendente(Object[] linha) {
        return new OperacaoPendente(Etapa.valueOf((String) linha[1]),
                ((Number) linha[2]).longValue(), mapearCursor(linha));
    }

    private static Cursor mapearCursor(Object[] linha) {
        LocalDateTime horario = LocalDateTime.parse(((String) linha[3]).replace(' ', 'T'));
        return new Cursor(horario, ((Number) linha[0]).longValue());
    }

    public record Cursor(LocalDateTime horarioUtc, long id) {
        public Cursor {
            if (horarioUtc == null || horarioUtc.getYear() < 1000 || horarioUtc.getYear() > 9999
                    || horarioUtc.getNano() % 1_000 != 0 || id <= 0) {
                throw new IllegalArgumentException("Cursor de provisionamento invalido.");
            }
        }
    }

    public record OperacaoPendente(Etapa etapa, long geracao, Cursor cursor) {
    }

    public record ExecucaoExpirada(Posse posse, Cursor cursor) {
    }

    public record PendenteParaReconciliacao(OperacaoPendente operacao, CodigoFalha motivo) {
    }

    /**
     * Registra a observação sem avançar a operação. A geração e a revisão
     * observadas devem permanecer vigentes após a consulta ao destino.
     */
    public boolean registrarObservacaoDestino(Identidade identidade, Posse posse, long geracao,
            LocalDateTime revisaoUtc, EstadoEfeito observado) {
        return registrarObservacaoDestino(entityManager, identidade, posse, geracao, revisaoUtc, observado);
    }

    private boolean registrarObservacaoDestino(EntityManager sessao, Identidade identidade, Posse posse, long geracao,
            LocalDateTime revisaoUtc, EstadoEfeito observado) {
        if (identidade == null || geracao < 0 || revisaoUtc == null || observado == null
                || (posse != null && (!posseValida(posse) || posse.operacaoId() != identidade.operacaoId()
                    || posse.etapa() != identidade.etapa() || posse.geracao() != geracao))) {
            return false;
        }

        long id = identidade.operacaoId();
        MarcoPersistido marco = lerMarco(sessao, id, true);
        if (marco == null) {
            return false;
        }
        String condicao = posse == null ? """
                WHERE id = :id AND estado = 'REQUER_RECONCILIACAO' AND etapa = :etapa
                  AND geracao_execucao = :geracao AND atualizado_em <= UTC_TIMESTAMP(6)
                """ : POSSE_VIGENTE;
        if (!existeLinha(sessao, "SELECT id FROM tenant_provisionamento_operacao " + condicao + """
                
                  AND tenant_id = :tenant AND localizacao_id = :localizacao
                  AND atualizado_em = CAST(:revisao AS DATETIME(6))
                """, consulta -> {
                    consulta.setParameter("id", id)
                            .setParameter("tenant", identidade.tenantId())
                            .setParameter("localizacao", identidade.localizacaoId())
                            .setParameter("revisao", revisaoUtc.format(CURSOR_SQL));
                    if (posse != null) {
                        vincularPosse(consulta, posse);
                    } else {
                        consulta.setParameter("etapa", identidade.etapa().name()).setParameter("geracao", geracao);
                    }
                })) {
            return false;
        }

        Resultado resultado = switch (observado) {
            case AUSENTE_CONFIRMADO, PROPRIEDADE_CONFIRMADA, PARCIAL_CONFIRMADO, CONCLUIDO_CONFIRMADO -> Resultado.CONFIRMADO;
            case CONFLITO_DE_PROPRIEDADE -> Resultado.RECUSADO;
            case INDETERMINADO -> Resultado.INDETERMINADO;
        };
        CodigoFalha falha = switch (observado) {
            case CONFLITO_DE_PROPRIEDADE -> CodigoFalha.CONFLITO;
            case INDETERMINADO -> CodigoFalha.EFEITO_INDETERMINADO;
            default -> null;
        };
        var auditoria = Auditoria.servico(TipoEvento.EFEITO_OBSERVADO,
                posse == null ? AtorServico.RECUPERADOR : AtorServico.COORDENADOR, resultado);
        persistirEvento(sessao, id, marco, marco, auditoria, falha,
                ClassificacaoObservacao.valueOf(observado.name()), UUID.randomUUID());
        return true;
    }

    /**
     * Reserva um único despacho de criação para a operação. Uma intenção anterior
     * exige reconciliação, ainda que a ausência do banco seja observada novamente.
     */
    public boolean registrarIntencaoEfeito(Identidade identidade, Posse posse, LocalDateTime revisaoUtc,
            long servidorId, UUID servidorUuid, String banco) {
        if (identidade == null || !posseValida(posse) || revisaoUtc == null
                || servidorId <= 0 || servidorUuid == null || banco == null || !banco.matches("[a-z][a-z0-9_]{0,63}")
                || identidade.operacaoId() != posse.operacaoId() || identidade.etapa() != posse.etapa()
                || (posse.etapa() != Etapa.CRIAR_BANCO && posse.etapa() != Etapa.PREPARAR_CREDENCIAIS
                    && posse.etapa() != Etapa.APLICAR_MIGRATIONS && posse.etapa() != Etapa.REGISTRAR_CONVITE
                    && posse.etapa() != Etapa.ENVIAR_CONVITE && posse.etapa() != Etapa.PROVISIONAR_ADMIN)) {
            return false;
        }
        long id = identidade.operacaoId();
        MarcoPersistido marco = lerMarco(id, true);
        if (marco == null || !existeLinha("SELECT id FROM tenant_provisionamento_operacao " + POSSE_VIGENTE + """
                
                  AND tenant_id = :tenant AND localizacao_id = :localizacao
                  AND (etapa <> 'CRIAR_BANCO' OR modalidade = 'CRIACAO')
                  AND atualizado_em = CAST(:revisao AS DATETIME(6))
                  AND NOT EXISTS (
                      SELECT 1 FROM tenant_provisionamento_evento
                      WHERE operacao_id = :id AND tipo_evento = 'EFEITO_SOLICITADO'
                        AND etapa_posterior = :etapa
                  )
                """, consulta -> {
                    vincularPosse(consulta, posse);
                    consulta.setParameter("id", id)
                            .setParameter("tenant", identidade.tenantId())
                            .setParameter("localizacao", identidade.localizacaoId())
                            .setParameter("revisao", revisaoUtc.format(CURSOR_SQL));
                })) {
            return false;
        }
        persistirEvento(id, marco, marco, Auditoria.servico(
                TipoEvento.EFEITO_SOLICITADO, AtorServico.COORDENADOR, Resultado.REGISTRADO), null, null,
                chaveIntencaoEfeito(identidade, posse.geracao(), servidorId, servidorUuid, banco));
        return true;
    }

    @Transactional(transactionManager = TRANSACAO_CENTRAL, propagation = Propagation.REQUIRES_NEW, readOnly = true)
    public Optional<IntencaoEfeito> consultarIntencaoEfeito(Identidade identidade) {
        return consultarIntencaoEfeito(entityManager, identidade);
    }

    private Optional<IntencaoEfeito> consultarIntencaoEfeito(EntityManager sessao, Identidade identidade) {
        Object[] linha = (Object[]) sessao.createNativeQuery("""
                SELECT evento.chave_evento, evento.geracao_execucao, CAST(evento.ocorrido_em AS CHAR)
                FROM tenant_provisionamento_evento evento
                JOIN tenant_provisionamento_operacao operacao ON operacao.id = evento.operacao_id
                WHERE evento.operacao_id = :id AND operacao.tenant_id = :tenant
                  AND operacao.localizacao_id = :localizacao AND evento.tipo_evento = 'EFEITO_SOLICITADO'
                  AND evento.etapa_posterior = :etapa
                """).setParameter("id", identidade.operacaoId())
                .setParameter("tenant", identidade.tenantId())
                .setParameter("localizacao", identidade.localizacaoId())
                .setParameter("etapa", identidade.etapa().name()).getSingleResultOrNull();
        if (linha == null) {
            return Optional.empty();
        }
        return Optional.of(new IntencaoEfeito(uuidBinario((byte[]) linha[0]), ((Number) linha[1]).longValue(),
                LocalDateTime.parse(((String) linha[2]).replace(' ', 'T')).toInstant(ZoneOffset.UTC)));
    }

    public record IntencaoEfeito(UUID chave, long geracao, Instant ocorridoEm) {

        public boolean corresponde(Identidade identidade, long servidorId, UUID servidorUuid,
                String banco, UUID chavePublicada, long geracaoPublicada, Instant atestadoEm) {
            return geracao == geracaoPublicada && chave.equals(chavePublicada)
                    && atestadoEm.isAfter(ocorridoEm)
                    && vinculada(identidade, servidorId, servidorUuid, banco);
        }

        public boolean vinculadaAdocao(Identidade identidade, long servidorId, UUID servidorUuid, String banco) {
            return identidade.etapa() == Etapa.CRIAR_BANCO
                    && chave.equals(chaveIntencao("adotar-banco", identidade, geracao, servidorId, servidorUuid, banco));
        }

        public boolean vinculada(Identidade identidade, long servidorId, UUID servidorUuid, String banco) {
            return chave.equals(chaveIntencaoEfeito(identidade, geracao, servidorId, servidorUuid, banco));
        }
    }

    public Optional<IntencaoEfeito> reservarDespachoAdocao(Identidade identidade, Posse posse,
            LocalDateTime revisaoUtc, long servidorId, UUID instancia, String banco) {
        return reservarDespachoAdocao(entityManager, identidade, posse, revisaoUtc, servidorId, instancia, banco);
    }

    private Optional<IntencaoEfeito> reservarDespachoAdocao(EntityManager sessao, Identidade identidade, Posse posse,
            LocalDateTime revisaoUtc, long servidorId, UUID instancia, String banco) {
        if (identidade == null || !posseValida(posse) || revisaoUtc == null
                || identidade.operacaoId() != posse.operacaoId() || identidade.etapa() != Etapa.CRIAR_BANCO
                || posse.etapa() != identidade.etapa() || servidorId != 1L || banco == null
                || !UUID.fromString("9ad6808a-f33d-11f1-bc95-f854f684813e").equals(instancia)) {
            return Optional.empty();
        }
        long id = identidade.operacaoId();
        MarcoPersistido marco = lerMarco(sessao, id, true);
        if (marco == null || !existeLinha(sessao, "SELECT id FROM tenant_provisionamento_operacao " + POSSE_VIGENTE + """
                  AND modalidade = 'ADOCAO' AND tenant_id = :tenant AND localizacao_id = :localizacao
                  AND atualizado_em = CAST(:revisao AS DATETIME(6))
                  AND DATABASE() = 'erp_dpt_dev_central' AND @@port = 63268 AND @@server_uuid = :instancia
                  AND EXISTS (
                    SELECT l.id FROM localizacao_banco_tenant l
                    JOIN tenant t ON t.id = l.tenant_id
                    JOIN servidor_banco s ON s.id = l.servidor_banco_id
                    JOIN tenant_localizacao_registro r ON r.localizacao_id = l.id
                    JOIN tenant_cadastro_inicial_evento i ON i.servidor_banco_id = s.id
                    JOIN servidor_banco_habilitacao_dev h ON h.servidor_banco_id = s.id
                      AND h.revisao_resultante = s.revisao_catalogo
                    WHERE l.id = :localizacao AND l.tenant_id = :tenant
                      AND l.nome_banco = :banco AND l.estado_localizacao = 'PREPARANDO'
                      AND t.estado_ciclo_vida = 'EM_PROVISIONAMENTO' AND t.acesso_habilitado = FALSE
                      AND s.id = :servidor AND s.porta = 63268 AND s.hostname = 'localhost'
                      AND s.estado_servidor = 'ATIVO'
                      AND ((l.tenant_id = i.tenant_a_id AND l.nome_banco = 'erp_dpt_dev_a')
                        OR (l.tenant_id = i.tenant_b_id AND l.nome_banco = 'erp_dpt_dev_b'))
                    FOR SHARE
                  )
                """, consulta -> {
                    vincularPosse(consulta, posse);
                    consulta.setParameter("id", id).setParameter("tenant", identidade.tenantId())
                            .setParameter("localizacao", identidade.localizacaoId())
                            .setParameter("revisao", revisaoUtc.format(CURSOR_SQL))
                            .setParameter("instancia", instancia.toString())
                            .setParameter("servidor", servidorId)
                            .setParameter("banco", banco);
                })) {
            return Optional.empty();
        }
        var anterior = consultarIntencaoEfeito(sessao, identidade);
        if (anterior.isPresent()) {
            return anterior.filter(evento -> evento.vinculadaAdocao(identidade, servidorId, instancia, banco));
        }
        UUID chave = chaveIntencao("adotar-banco", identidade, posse.geracao(), servidorId, instancia, banco);
        persistirEvento(sessao, id, marco, marco, Auditoria.servico(
                TipoEvento.EFEITO_SOLICITADO, AtorServico.COORDENADOR, Resultado.REGISTRADO), null, null, chave);
        return consultarIntencaoEfeito(sessao, identidade).filter(evento -> evento.chave().equals(chave));
    }

    @Transactional(transactionManager = TRANSACAO_CENTRAL, propagation = Propagation.NOT_SUPPORTED)
    public IntencaoEfeito retomarEReservarAdocaoDev(EntityManager sessao, long operacao, long ator) {
        if (guarda != null || (operacao != 1 && operacao != 2) || ator <= 0) {
            throw new IllegalStateException("Escopo ou guarda incompatível com a retomada de desenvolvimento.");
        }
        long localizacao = operacao == 1 ? 1 : 3;
        String banco = operacao == 1 ? "erp_dpt_dev_a" : "erp_dpt_dev_b";
        UUID instancia = UUID.fromString("9ad6808a-f33d-11f1-bc95-f854f684813e");
        var identidade = new Identidade(operacao, operacao, localizacao, Etapa.CRIAR_BANCO);
        Query alvo = sessao.createNativeQuery("""
                SELECT estado, geracao_execucao, CAST(atualizado_em AS CHAR)
                FROM tenant_provisionamento_operacao
                WHERE id = :id AND tenant_id = :id AND localizacao_id = :localizacao
                  AND etapa = 'CRIAR_BANCO' AND modalidade = 'ADOCAO'
                  AND DATABASE() = 'erp_dpt_dev_central' AND @@port = 63268 AND @@server_uuid = :instancia
                  AND CURRENT_USER() = 'dpt_dev_posse@localhost'
                FOR UPDATE
                """).setParameter("id", operacao).setParameter("localizacao", localizacao)
                .setParameter("instancia", instancia.toString());
        Object[] linha = (Object[]) alvo.getSingleResultOrNull();
        exigirRetomadaDev(linha != null);
        var anterior = consultarIntencaoEfeito(sessao, identidade);
        if (anterior.isPresent()) {
            return anterior.filter(evento -> evento.vinculadaAdocao(identidade, 1, instancia, banco))
                    .orElseThrow(() -> new IllegalStateException("Despacho original incompatível."));
        }
        long geracao = ((Number) linha[1]).longValue();
        if ("PENDENTE".equals(linha[0])) {
            exigirRetomadaDev(registrarPrazoPendenteExpirado(sessao, operacao, identidade.etapa(), geracao));
            linha = (Object[]) alvo.getSingleResultOrNull();
        }
        exigirRetomadaDev("REQUER_RECONCILIACAO".equals(linha[0]));
        var revisao = LocalDateTime.parse(((String) linha[2]).replace(' ', 'T'));
        exigirRetomadaDev(retomarAposReconciliacaoConfirmada(sessao, operacao, identidade.etapa(),
                geracao, revisao, ator, 900_000));
        var posse = adquirirExecucao(sessao, operacao, identidade.etapa(), geracao, UUID.randomUUID(), 60_000, 1)
                .orElseThrow(() -> new IllegalStateException("Posse não adquirida."));
        linha = (Object[]) alvo.getSingleResultOrNull();
        revisao = LocalDateTime.parse(((String) linha[2]).replace(' ', 'T'));
        return reservarDespachoAdocao(sessao, identidade, posse, revisao, 1, instancia, banco)
                .orElseThrow(() -> new IllegalStateException("Reserva de adoção não confirmada."));
    }

    public record CheckpointAdocaoDev(Identidade identidade, Estado estado, UUID executor, long geracao,
            LocalDateTime revisao, long revisaoTenant, long revisaoLocalizacao, long revisaoServidor,
            String host, int porta, String banco, String referencia, String versao, IntencaoEfeito despacho) {
    }

    @Transactional(transactionManager = TRANSACAO_CENTRAL, propagation = Propagation.NOT_SUPPORTED)
    public CheckpointAdocaoDev prepararCheckpointAdocaoDev(EntityManager sessao, long id) {
        return carregarCheckpointAdocaoDev(sessao, id);
    }

    private CheckpointAdocaoDev carregarCheckpointAdocaoDev(EntityManager sessao, long id) {
        exigirRetomadaDev(guarda == null && (id == 1 || id == 2));
        var linha = (Object[]) sessao.createNativeQuery("""
                SELECT o.estado, o.executor_id, o.geracao_execucao, CAST(o.atualizado_em AS CHAR), o.etapa,
                       t.revisao_catalogo, l.revisao_catalogo, s.revisao_catalogo, s.hostname, CAST(s.porta AS UNSIGNED),
                       l.nome_banco, l.referencia_segredo, l.versao_schema_esperada
                FROM tenant_provisionamento_operacao o
                JOIN tenant t ON t.id = o.tenant_id
                JOIN localizacao_banco_tenant l ON l.id = o.localizacao_id AND l.tenant_id = t.id
                JOIN servidor_banco s ON s.id = l.servidor_banco_id
                JOIN tenant_cadastro_inicial_evento i ON i.servidor_banco_id = s.id
                JOIN tenant_localizacao_registro r ON r.localizacao_id = l.id
                JOIN servidor_banco_habilitacao_dev h ON h.servidor_banco_id = s.id
                     AND h.revisao_resultante = s.revisao_catalogo
                WHERE o.id = :id AND o.tenant_id = :id AND l.id = :localizacao
                  AND o.modalidade = 'ADOCAO'
                  AND o.estado IN ('PENDENTE', 'EM_EXECUCAO', 'REQUER_RECONCILIACAO')
                  AND o.etapa IN ('CRIAR_BANCO', 'PREPARAR_CREDENCIAIS', 'APLICAR_MIGRATIONS', 'PREPARAR_DADOS')
                  AND t.estado_ciclo_vida = 'EM_PROVISIONAMENTO' AND t.acesso_habilitado = FALSE
                  AND (t.localizacao_banco_tenant_id IS NULL OR t.localizacao_banco_tenant_id = l.id)
                  AND l.estado_localizacao = 'PREPARANDO' AND s.id = 1 AND s.estado_servidor = 'ATIVO'
                  AND s.hostname = 'localhost' AND s.porta = 63268 AND l.nome_banco = :banco
                  AND ((o.id = 1 AND i.tenant_a_id = t.id) OR (o.id = 2 AND i.tenant_b_id = t.id))
                  AND DATABASE() = 'erp_dpt_dev_central' AND @@port = 63268
                  AND @@server_uuid = '9ad6808a-f33d-11f1-bc95-f854f684813e'
                  AND CURRENT_USER() = 'dpt_dev_posse@localhost'
                FOR UPDATE OF o FOR SHARE OF t, l, s, i, r, h
                """).setParameter("id", id).setParameter("localizacao", id == 1 ? 1 : 3)
                .setParameter("banco", id == 1 ? "erp_dpt_dev_a" : "erp_dpt_dev_b").getSingleResultOrNull();
        exigirRetomadaDev(linha != null);
        long localizacao = id == 1 ? 1 : 3;
        var inicial = new Identidade(id, id, localizacao, Etapa.CRIAR_BANCO);
        var original = consultarIntencaoEfeito(sessao, inicial).filter(intencao -> intencao.vinculadaAdocao(
                inicial, 1, UUID.fromString("9ad6808a-f33d-11f1-bc95-f854f684813e"), (String) linha[10]))
                .orElseThrow(() -> new IllegalStateException("Despacho original incompatível."));
        return new CheckpointAdocaoDev(new Identidade(id, id, localizacao, Etapa.valueOf((String) linha[4])),
                Estado.valueOf((String) linha[0]), uuidBinario((byte[]) linha[1]), ((Number) linha[2]).longValue(),
                LocalDateTime.parse(((String) linha[3]).replace(' ', 'T')), ((Number) linha[5]).longValue(),
                ((Number) linha[6]).longValue(), ((Number) linha[7]).longValue(), (String) linha[8],
                ((Number) linha[9]).intValue(), (String) linha[10], (String) linha[11], (String) linha[12], original);
    }

    @Transactional(transactionManager = TRANSACAO_CENTRAL, propagation = Propagation.NOT_SUPPORTED)
    public void confirmarCheckpointAdocaoDev(EntityManager sessao, CheckpointAdocaoDev esperado,
            long ator, java.util.function.BooleanSupplier evidenciaVigente) {
        exigirRetomadaDev(esperado != null && ator > 0 && evidenciaVigente.getAsBoolean());
        long id = esperado.identidade().operacaoId();
        var atual = carregarCheckpointAdocaoDev(sessao, id);
        exigirRetomadaDev(esperado.equals(atual));
        var etapa = atual.identidade().etapa();
        exigirRetomadaDev(java.util.Set.of(Etapa.CRIAR_BANCO, Etapa.PREPARAR_CREDENCIAIS, Etapa.APLICAR_MIGRATIONS).contains(etapa));
        if (atual.estado() == Estado.EM_EXECUCAO) {
            exigirRetomadaDev(recuperarExecucaoExpirada(sessao,
                    new Posse(id, atual.executor(), atual.geracao(), etapa)));
            atual = carregarCheckpointAdocaoDev(sessao, id);
        } else if (atual.estado() == Estado.PENDENTE
                && registrarPrazoPendenteExpirado(sessao, id, etapa, atual.geracao())) {
            atual = carregarCheckpointAdocaoDev(sessao, id);
        }
        if (atual.estado() == Estado.REQUER_RECONCILIACAO) {
            exigirRetomadaDev(retomarAposReconciliacaoConfirmada(sessao, id, etapa, atual.geracao(),
                    atual.revisao(), ator, 900_000));
        }
        var posse = adquirirExecucao(sessao, id, etapa, atual.geracao(), UUID.randomUUID(), 60_000, 4)
                .orElseThrow(() -> new IllegalStateException("Posse de checkpoint não adquirida."));
        atual = carregarCheckpointAdocaoDev(sessao, id);
        exigirRetomadaDev(esperado.despacho().equals(atual.despacho()) && evidenciaVigente.getAsBoolean());
        exigirRetomadaDev(registrarObservacaoDestino(sessao, atual.identidade(), posse, posse.geracao(),
                atual.revisao(), EstadoEfeito.CONCLUIDO_CONFIRMADO));
        exigirRetomadaDev(concluirEtapa(sessao, posse) && evidenciaVigente.getAsBoolean());
    }

    private static void exigirRetomadaDev(boolean confirmada) {
        if (!confirmada) {
            throw new IllegalStateException("Pré-condições da retomada auditada não atendidas.");
        }
    }

    private static UUID chaveIntencaoEfeito(Identidade identidade, long geracao,
            long servidorId, UUID servidorUuid, String banco) {
        String etapa = identidade.etapa().name().toLowerCase(java.util.Locale.ROOT).replace('_', '-');
        return chaveIntencao(etapa, identidade, geracao, servidorId, servidorUuid, banco);
    }

    private static UUID chaveIntencao(String dominio, Identidade identidade, long geracao,
            long servidorId, UUID servidorUuid, String banco) {
        String dados = "dpt:" + dominio + ":v1:" + identidade.operacaoId() + ":" + identidade.tenantId()
                + ":" + identidade.localizacaoId() + ":" + geracao + ":" + servidorId
                + ":" + servidorUuid + ":" + banco;
        try {
            ByteBuffer hash = ByteBuffer.wrap(MessageDigest.getInstance("SHA-256")
                    .digest(dados.getBytes(StandardCharsets.US_ASCII)));
            return new UUID(hash.getLong(), hash.getLong());
        } catch (NoSuchAlgorithmException falha) {
            throw new IllegalStateException("Algoritmo de vinculo da intencao indisponivel.");
        }
    }

    private boolean atualizar(long id, Auditoria auditoria, String sql, Consumer<Query> parametros) {
        return atualizar(entityManager, id, auditoria, sql, parametros);
    }

    private boolean atualizar(EntityManager sessao, long id, Auditoria auditoria, String sql, Consumer<Query> parametros) {
        // UTC_TIMESTAMP é constante por instrução. O relógio da atualização
        // só é avaliado depois do bloqueio usado também para obter o marco anterior.
        Long tenantGuardado = null;
        if (guarda != null) {
            if (sessao != entityManager) { return false; }
            Object dono = entityManager.createNativeQuery("""
                    SELECT tenant_id FROM tenant_provisionamento_operacao WHERE id = :id
                    """).setParameter("id", id).getSingleResultOrNull();
            if (!(dono instanceof Number numero) || !guarda.bloquearTenant(numero.longValue())
                    || !guarda.corresponde(numero.longValue(), GuardaAdministrativaTenant.Tipo.PROVISIONAMENTO, id)) {
                return false;
            }
            tenantGuardado = numero.longValue();
        }
        MarcoPersistido anterior = lerMarco(sessao, id, true);
        if (anterior == null) {
            return false;
        }

        Query consulta = sessao.createNativeQuery(sql)
                .setFlushMode(FlushModeType.COMMIT)
                .setParameter("id", id);
        parametros.accept(consulta);
        int alteradas = consulta.executeUpdate();
        if (alteradas == 0) {
            sessao.clear();
            return false;
        }
        if (alteradas != 1) {
            throw new IllegalStateException("Transicao de provisionamento atingiu mais de uma operacao.");
        }
        gravarEvento(sessao, id, anterior, auditoria);
        if (tenantGuardado != null && existeLinha("""
                SELECT id FROM tenant_provisionamento_operacao WHERE id = :id AND estado = 'CONCLUIDA'
                """, consultaFinal -> consultaFinal.setParameter("id", id))) {
            guarda.liberar(tenantGuardado, GuardaAdministrativaTenant.Tipo.PROVISIONAMENTO, id);
        }
        return true;
    }

    private MarcoPersistido lerMarco(long id, boolean bloquear) {
        return lerMarco(entityManager, id, bloquear);
    }

    private static MarcoPersistido lerMarco(EntityManager sessao, long id, boolean bloquear) {
        String sql = """
                SELECT estado, etapa, geracao_execucao, executor_id, ultima_falha_codigo
                FROM tenant_provisionamento_operacao WHERE id = :id
                """;
        Object[] linha = (Object[]) sessao.createNativeQuery(sql + (bloquear ? " FOR UPDATE" : ""))
                .setFlushMode(FlushModeType.COMMIT)
                .setParameter("id", id)
                .getSingleResultOrNull();
        if (linha == null) {
            return null;
        }
        return new MarcoPersistido(
                new Marco(Estado.valueOf((String) linha[0]), Etapa.valueOf((String) linha[1])),
                ((Number) linha[2]).longValue(),
                uuidBinario((byte[]) linha[3]),
                linha[4] == null ? null : CodigoFalha.valueOf((String) linha[4]));
    }

    private void gravarEvento(long id, MarcoPersistido anterior, Auditoria auditoria) {
        gravarEvento(entityManager, id, anterior, auditoria);
    }

    private static void gravarEvento(EntityManager sessao, long id, MarcoPersistido anterior, Auditoria auditoria) {
        MarcoPersistido posterior = lerMarco(sessao, id, false);
        if (posterior == null) {
            throw new IllegalStateException("Operacao de provisionamento sem estado para auditoria.");
        }
        boolean falha = auditoria.resultado() == Resultado.RECUSADO
                || auditoria.resultado() == Resultado.INDETERMINADO;
        persistirEvento(sessao, id, anterior, posterior, auditoria, falha ? posterior.falha() : null, null, UUID.randomUUID());
    }

    private void persistirEvento(long id, MarcoPersistido anterior, MarcoPersistido posterior,
            Auditoria auditoria, CodigoFalha codigoFalha) {
        persistirEvento(id, anterior, posterior, auditoria, codigoFalha, null);
    }

    private void persistirEvento(long id, MarcoPersistido anterior, MarcoPersistido posterior,
            Auditoria auditoria, CodigoFalha codigoFalha, ClassificacaoObservacao classificacao) {
        persistirEvento(id, anterior, posterior, auditoria, codigoFalha, classificacao, UUID.randomUUID());
    }

    private void persistirEvento(long id, MarcoPersistido anterior, MarcoPersistido posterior,
            Auditoria auditoria, CodigoFalha codigoFalha, ClassificacaoObservacao classificacao, UUID chave) {
        persistirEvento(entityManager, id, anterior, posterior, auditoria, codigoFalha, classificacao, chave);
    }

    private static void persistirEvento(EntityManager sessao, long id, MarcoPersistido anterior, MarcoPersistido posterior,
            Auditoria auditoria, CodigoFalha codigoFalha, ClassificacaoObservacao classificacao, UUID chave) {
        UUID executor = posterior.executor() != null || anterior == null
                ? posterior.executor() : anterior.executor();
        // A correlação é estável entre os eventos da mesma geração. Cada
        // transição confirmada tem uma chave de evento própria.
        UUID correlacao = UUID.nameUUIDFromBytes(
                ("provisionamento:" + id + ":" + posterior.geracao()).getBytes(StandardCharsets.UTF_8));

        // Desvincula entidades que possam carregar valores anteriores ao DML.
        sessao.clear();
        sessao.persist(new EventoProvisionamentoTenantModel(id, chave, correlacao,
                auditoria.ator(), executor, posterior.geracao(), auditoria.tipo(),
                anterior == null ? null : anterior.marco(), posterior.marco(),
                auditoria.resultado(), codigoFalha, classificacao));
        sessao.flush();
    }

    private static UUID uuidBinario(byte[] valor) {
        if (valor == null) {
            return null;
        }
        ByteBuffer bytes = ByteBuffer.wrap(valor);
        return new UUID(bytes.getLong(), bytes.getLong());
    }

    private record MarcoPersistido(Marco marco, long geracao, UUID executor, CodigoFalha falha) {
    }

    private record Auditoria(TipoEvento tipo, Ator ator, Resultado resultado) {

        private static Auditoria servico(TipoEvento tipo, AtorServico servico, Resultado resultado) {
            return new Auditoria(tipo, new Ator(TipoAtor.SERVICO, null, servico), resultado);
        }

        private static Auditoria usuario(TipoEvento tipo, long usuario, Resultado resultado) {
            return new Auditoria(tipo, new Ator(TipoAtor.USUARIO, usuario, null), resultado);
        }
    }

    private static boolean posseValida(Posse posse) {
        return posse != null && posse.operacaoId() > 0 && posse.executorId() != null
                && posse.geracao() > 0 && posse.etapa() != null;
    }

    private static void vincularPosse(Query consulta, Posse posse) {
        consulta.setParameter("etapa", posse.etapa().name())
                .setParameter("geracao", posse.geracao())
                .setParameter("executor", binario(posse.executorId()));
    }

    private static byte[] binario(UUID valor) {
        return ByteBuffer.allocate(16).putLong(valor.getMostSignificantBits())
                .putLong(valor.getLeastSignificantBits()).array();
    }
}
