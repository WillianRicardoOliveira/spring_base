package com.empresa.erp.domain.plataforma.tenant.service;

import java.nio.ByteBuffer;
import java.util.HexFormat;
import java.util.UUID;

import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import com.empresa.erp.core.tenant.contexto.ContextoOrigemPersistencia;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.Query;

/** Transações centrais curtas. O acionamento operacional permanece fora desta configuração. */
@Repository
@Transactional(transactionManager = "plataformaTransactionManager", timeout = 5)
public class PosseManutencaoTenantRepository {

    private final ContextoOrigemPersistencia origem;
    private final org.springframework.beans.factory.ObjectProvider<VerificadorRecibo> verificadores;
    private final org.springframework.transaction.support.TransactionTemplate transacao;

    @PersistenceContext(unitName = "plataforma")
    private EntityManager central;

    public PosseManutencaoTenantRepository(ContextoOrigemPersistencia origem,
            org.springframework.beans.factory.ObjectProvider<VerificadorRecibo> verificadores,
            @org.springframework.beans.factory.annotation.Qualifier("plataformaTransactionManager")
                    org.springframework.transaction.PlatformTransactionManager transacoes) {
        this.origem = origem;
        this.verificadores = verificadores;
        this.transacao = new org.springframework.transaction.support.TransactionTemplate(transacoes);
        this.transacao.setTimeout(5);
    }

    public boolean adquirir(Chave chave, UUID executor, int segundos) {
        long ator = autorizar();
        if (executor == null || !prazoValido(segundos) || !bloquear(chave)) {
            return false;
        }
        int linhas = consulta(chave, """
                UPDATE tenant_manutencao_operacao
                SET estado = 'EM_EXECUCAO', executor_id = :executor, geracao_posse = geracao_posse + 1,
                    revisao_operacao = revisao_operacao + 1, atualizado_em = UTC_TIMESTAMP(6),
                    posse_expira_em = LEAST(prazo_execucao_em, UTC_TIMESTAMP(6) + INTERVAL :segundos SECOND)
                WHERE id = :id AND tenant_id = :tenant AND revisao_operacao = :revisao
                  AND estado = 'PENDENTE' AND prazo_execucao_em > UTC_TIMESTAMP(6)
                """).setParameter("executor", bytes(executor)).setParameter("segundos", segundos).executeUpdate();
        return auditar(chave, linhas, ator, "POSSE_ADQUIRIDA", null);
    }

    /** Adquire a próxima etapa de uma evolução sem efeito externo já despachado. */
    public Posse adquirirEvolucao(Chave chave, UUID executor, int segundos) {
        long ator = autorizar();
        if (executor == null || !prazoValido(segundos) || !bloquear(chave)) {
            return null;
        }
        Object[] operacao = (Object[]) consulta(chave, """
                SELECT o.geracao_posse, o.etapa
                FROM tenant_manutencao_operacao o
                JOIN tenant t ON t.id = o.tenant_id
                JOIN tenant_revogacao_suspensao r ON r.tenant_id = t.id AND r.revisao_catalogo = t.revisao_catalogo
                WHERE o.id = :id AND o.tenant_id = :tenant AND o.revisao_operacao = :revisao
                  AND o.tipo = 'EVOLUCAO' AND o.etapa IN ('PREFLIGHT', 'DRENAGEM', 'APLICACAO')
                  AND o.prazo_execucao_em > UTC_TIMESTAMP(6)
                  AND (o.estado = 'PENDENTE'
                       OR (o.estado = 'EM_EXECUCAO' AND o.posse_expira_em <= UTC_TIMESTAMP(6)))
                  AND r.confirmado_em IS NOT NULL AND r.geracao_empresarial > 0
                  AND NOT EXISTS (SELECT 1 FROM tenant_manutencao_intencao i WHERE i.operacao_id = o.id)
                FOR UPDATE
                """).getSingleResultOrNull();
        if (operacao == null) {
            return null;
        }
        int linhas = consulta(chave, """
                UPDATE tenant_manutencao_operacao
                SET estado = 'EM_EXECUCAO', executor_id = :executor, geracao_posse = geracao_posse + 1,
                    revisao_operacao = revisao_operacao + 1, atualizado_em = UTC_TIMESTAMP(6),
                    posse_expira_em = LEAST(prazo_execucao_em, UTC_TIMESTAMP(6) + INTERVAL :segundos SECOND)
                WHERE id = :id AND tenant_id = :tenant AND revisao_operacao = :revisao
                  AND prazo_execucao_em > UTC_TIMESTAMP(6)
                """).setParameter("executor", bytes(executor)).setParameter("segundos", segundos).executeUpdate();
        if (!auditar(chave, linhas, ator, "POSSE_ADQUIRIDA", null)) {
            return null;
        }
        return new Posse(new Chave(chave.tenant(), chave.operacao(), Math.incrementExact(chave.revisao())),
                executor, Math.incrementExact(((Number) operacao[0]).longValue()), (String) operacao[1]);
    }

    boolean avancarPreparacaoEvolucao(Posse posse, String evidencia) {
        long ator = autorizar();
        String proxima = switch (posse.etapa()) {
            case "PREFLIGHT" -> "DRENAGEM";
            case "DRENAGEM" -> "APLICACAO";
            default -> null;
        };
        if (proxima == null || !digestValido(evidencia) || !bloquear(posse.chave())) {
            return false;
        }
        int linhas = posse(posse, """
                UPDATE tenant_manutencao_operacao
                SET etapa = :proxima, revisao_operacao = revisao_operacao + 1, atualizado_em = UTC_TIMESTAMP(6)
                """ + FILTRO_POSSE + """
                  AND tipo = 'EVOLUCAO' AND localizacao_origem_id = localizacao_destino_id
                  AND EXISTS (
                    SELECT 1 FROM tenant t
                    JOIN tenant_revogacao_suspensao r ON r.tenant_id = t.id AND r.revisao_catalogo = t.revisao_catalogo
                    JOIN localizacao_banco_tenant l ON l.id = t.localizacao_banco_tenant_id AND l.tenant_id = t.id
                    JOIN servidor_banco s ON s.id = l.servidor_banco_id
                    WHERE t.id = :tenant AND r.confirmado_em IS NOT NULL AND r.geracao_empresarial > 0
                      AND l.estado_localizacao = 'PRONTA' AND s.estado_servidor = 'ATIVO'
                      AND l.revisao_catalogo = tenant_manutencao_operacao.revisao_origem
                      AND l.revisao_catalogo = tenant_manutencao_operacao.revisao_destino
                      AND s.revisao_catalogo = tenant_manutencao_operacao.revisao_servidor_origem
                      AND s.revisao_catalogo = tenant_manutencao_operacao.revisao_servidor_destino
                      AND l.versao_schema_esperada = tenant_manutencao_operacao.versao_origem_observada
                  )
                """).setParameter("proxima", proxima).executeUpdate();
        return auditar(posse.chave(), linhas, ator, "CHECKPOINT", evidencia);
    }

    public boolean renovar(Posse posse, int segundos) {
        long ator = autorizar();
        if (!prazoValido(segundos) || !bloquear(posse.chave())) {
            return false;
        }
        int linhas = posse(posse, """
                UPDATE tenant_manutencao_operacao
                SET posse_expira_em = LEAST(prazo_execucao_em, UTC_TIMESTAMP(6) + INTERVAL :segundos SECOND),
                    revisao_operacao = revisao_operacao + 1, atualizado_em = UTC_TIMESTAMP(6)
                """ + FILTRO_POSSE + """
                  AND LEAST(prazo_execucao_em, UTC_TIMESTAMP(6) + INTERVAL :segundos SECOND) > posse_expira_em
                  AND NOT EXISTS (SELECT 1 FROM tenant_manutencao_intencao i
                      WHERE i.operacao_id = :id AND i.estado <> 'CONFIRMADA')
                """).setParameter("segundos", segundos).executeUpdate();
        return auditar(posse.chave(), linhas, ator, "POSSE_RENOVADA", null);
    }

    public boolean expirar(Chave chave) {
        long ator = autorizar();
        if (!bloquear(chave)) {
            return false;
        }
        int linhas = consulta(chave, """
                UPDATE tenant_manutencao_operacao
                SET estado = 'RECONCILIACAO', codigo_falha = 'POSSE_EXPIRADA', executor_id = NULL,
                    posse_expira_em = NULL, revisao_operacao = revisao_operacao + 1, atualizado_em = UTC_TIMESTAMP(6)
                WHERE id = :id AND tenant_id = :tenant AND revisao_operacao = :revisao AND estado = 'EM_EXECUCAO'
                  AND (posse_expira_em <= UTC_TIMESTAMP(6) OR prazo_execucao_em <= UTC_TIMESTAMP(6))
                """).executeUpdate();
        if (!auditar(chave, linhas, ator, "RECONCILIACAO", null)) {
            return false;
        }
        marcarPendenteIndeterminado(chave);
        return true;
    }

    public boolean expirarEvolucao(Chave chave, UUID despacho) {
        return expirarDespacho(chave, despacho, "EVOLUCAO", "APLICACAO");
    }

    public boolean expirarRestauracao(Chave chave, UUID despacho) {
        return expirarDespacho(chave, despacho, "RECUPERACAO", "RESTAURACAO");
    }

    private boolean expirarDespacho(Chave chave, UUID despacho, String tipo, String etapa) {
        autorizar();
        if (despacho == null || !bloquear(chave) || consulta(chave, """
                SELECT i.operacao_id FROM tenant_manutencao_intencao i
                JOIN tenant_manutencao_operacao o ON o.id = i.operacao_id
                WHERE o.id = :id AND o.tenant_id = :tenant AND o.revisao_operacao = :revisao
                  AND o.tipo = :tipo AND o.etapa = :etapa
                  AND i.etapa = o.etapa AND i.estado = 'INTENCAO' AND i.chave_despacho = :despacho
                FOR UPDATE
                """).setParameter("despacho", bytes(despacho)).setParameter("tipo", tipo)
                .setParameter("etapa", etapa).getSingleResultOrNull() == null) {
            return false;
        }
        return expirar(chave);
    }

    public boolean registrarIntencao(Posse posse, UUID despacho, String digest, String atestado) {
        long ator = autorizar();
        if (despacho == null || !digestValido(digest) || !digestValido(atestado) || !bloquear(posse.chave())) {
            return false;
        }
        if (!("APLICACAO".equals(posse.etapa()) || "RESTAURACAO".equals(posse.etapa()))) {
            return false;
        }
        int inseridas = posse(posse, """
                INSERT INTO tenant_manutencao_intencao (operacao_id, etapa, chave_despacho, geracao_posse,
                    revisao_despacho, executor_id, digest_requisicao, atestado_destino_sha256, estado, despacho_expira_em)
                SELECT id, etapa, :despacho, geracao_posse, revisao_operacao + 1, executor_id, :digest,
                    :atestado, 'INTENCAO', posse_expira_em
                FROM tenant_manutencao_operacao
                """ + FILTRO_POSSE + """
                  AND NOT EXISTS (SELECT 1 FROM tenant_manutencao_intencao i
                      WHERE i.operacao_id = :id AND i.etapa = :etapa)
                """).setParameter("despacho", bytes(despacho)).setParameter("digest", HexFormat.of().parseHex(digest))
                .setParameter("atestado", HexFormat.of().parseHex(atestado)).executeUpdate();
        if (inseridas == 0) {
            return false;
        }
        exigirUma(inseridas);
        int alteradas = posse(posse, """
                UPDATE tenant_manutencao_operacao
                SET revisao_operacao = revisao_operacao + 1, atualizado_em = UTC_TIMESTAMP(6)
                """ + FILTRO_POSSE).executeUpdate();
        exigirUma(alteradas);
        return auditar(posse.chave(), alteradas, ator, "INTENCAO_EXTERNA", digest);
    }

    Posse avancarSegurancaRecuperacao(Posse posse, long origem, long candidata, String banco) {
        long ator = autorizar();
        if (posse == null || !"VALIDACAO".equals(posse.etapa())
                || !validacaoRecuperacaoVigente(posse, origem, candidata, banco)) {
            return null;
        }
        byte[] recibo = (byte[]) consulta(posse.chave(), """
                SELECT i.recibo_sha256 FROM tenant_manutencao_intencao i
                JOIN tenant_manutencao_operacao o ON o.id = i.operacao_id
                WHERE o.id = :id AND o.tenant_id = :tenant AND o.revisao_operacao = :revisao
                  AND i.etapa = 'RESTAURACAO' AND i.estado = 'CONFIRMADA'
                """).getSingleResultOrNull();
        if (recibo == null || recibo.length != 32) {
            return null;
        }
        int linhas = posse(posse, """
                UPDATE tenant_manutencao_operacao SET etapa = 'SEGURANCA',
                    revisao_operacao = revisao_operacao + 1, atualizado_em = UTC_TIMESTAMP(6)
                """ + FILTRO_POSSE).executeUpdate();
        return auditar(posse.chave(), linhas, ator, "CHECKPOINT", HexFormat.of().formatHex(recibo))
                ? novaPosseSeguranca(posse, "SEGURANCA") : null;
    }

    IntencaoSeguranca intencaoSeguranca(Posse posse, String digest) {
        autorizar();
        if (posse == null || !"SEGURANCA".equals(posse.etapa()) || !digestValido(digest) || !bloquear(posse.chave())) {
            return null;
        }
        byte[] chave = (byte[]) posse(posse, """
                SELECT i.chave_despacho FROM tenant_manutencao_operacao
                JOIN tenant_manutencao_intencao i ON i.operacao_id = tenant_manutencao_operacao.id
                """ + FILTRO_POSSE_OPERACAO_SEGURANCA + """
                  AND i.etapa = 'SEGURANCA' AND i.estado IN ('INTENCAO', 'INDETERMINADA')
                  AND i.digest_requisicao = :digest
                """).setParameter("digest", HexFormat.of().parseHex(digest)).getSingleResultOrNull();
        if (chave == null) {
            return null;
        }
        var uuid = ByteBuffer.wrap(chave);
        return new IntencaoSeguranca(posse, new UUID(uuid.getLong(), uuid.getLong()), digest);
    }

    IntencaoSeguranca reservarGeracaoRecuperacao(Posse posse, UUID despacho, String digest,
            long origem, long candidata, String banco) {
        long ator = autorizar();
        if (posse == null || !"SEGURANCA".equals(posse.etapa()) || despacho == null || !digestValido(digest)
                || !validacaoRecuperacaoVigente(posse, origem, candidata, banco)) {
            return null;
        }
        int reservas = posse(posse, """
                INSERT INTO tenant_manutencao_intencao (operacao_id, etapa, chave_despacho, geracao_posse,
                    revisao_despacho, executor_id, digest_requisicao, atestado_destino_sha256, estado, despacho_expira_em)
                SELECT id, etapa, :despacho, geracao_posse, revisao_operacao + 1, executor_id, :digest,
                    r.atestado_destino_sha256, 'INTENCAO', posse_expira_em
                FROM tenant_manutencao_operacao
                JOIN (SELECT operacao_id, atestado_destino_sha256 FROM tenant_manutencao_intencao
                      WHERE etapa = 'RESTAURACAO' AND estado = 'CONFIRMADA') r
                  ON r.operacao_id = tenant_manutencao_operacao.id
                """ + FILTRO_POSSE + """
                  AND NOT EXISTS (SELECT 1 FROM tenant_manutencao_intencao i
                      WHERE i.operacao_id = :id AND i.etapa = 'SEGURANCA')
                """).setParameter("despacho", bytes(despacho)).setParameter("digest", HexFormat.of().parseHex(digest))
                .executeUpdate();
        if (reservas == 0) {
            return null;
        }
        exigirUma(reservas);
        int linhas = posse(posse, """
                UPDATE tenant_manutencao_operacao SET revisao_operacao = revisao_operacao + 1,
                    atualizado_em = UTC_TIMESTAMP(6)
                """ + FILTRO_POSSE).executeUpdate();
        exigirUma(linhas);
        auditar(posse.chave(), linhas, ator, "INTENCAO_EXTERNA", digest);
        return new IntencaoSeguranca(novaPosseSeguranca(posse, "SEGURANCA"), despacho, digest);
    }

    Posse retomarPosseSeguranca(Chave chave, UUID executor, int segundos) {
        long ator = autorizar();
        if (chave == null || executor == null || !prazoValido(segundos) || !bloquear(chave)) {
            return null;
        }
        Object[] pendente = (Object[]) consulta(chave, """
                SELECT o.geracao_posse, i.digest_requisicao
                FROM tenant_manutencao_operacao o JOIN tenant_manutencao_intencao i ON i.operacao_id = o.id
                WHERE o.id = :id AND o.tenant_id = :tenant AND o.revisao_operacao = :revisao
                  AND o.tipo = 'RECUPERACAO' AND o.etapa = 'SEGURANCA'
                  AND o.estado = 'RECONCILIACAO' AND o.codigo_falha = 'POSSE_EXPIRADA'
                  AND o.prazo_execucao_em > UTC_TIMESTAMP(6)
                  AND i.etapa = 'SEGURANCA' AND i.estado = 'INDETERMINADA'
                FOR UPDATE
                """).getSingleResultOrNull();
        if (pendente == null) {
            return null;
        }
        int linhas = consulta(chave, """
                UPDATE tenant_manutencao_operacao
                SET estado = 'EM_EXECUCAO', codigo_falha = NULL, executor_id = :executor,
                    geracao_posse = geracao_posse + 1, revisao_operacao = revisao_operacao + 1,
                    atualizado_em = UTC_TIMESTAMP(6),
                    posse_expira_em = LEAST(prazo_execucao_em, UTC_TIMESTAMP(6) + INTERVAL :segundos SECOND)
                WHERE id = :id AND tenant_id = :tenant AND revisao_operacao = :revisao
                  AND etapa = 'SEGURANCA' AND estado = 'RECONCILIACAO' AND prazo_execucao_em > UTC_TIMESTAMP(6)
                """).setParameter("executor", bytes(executor)).setParameter("segundos", segundos).executeUpdate();
        if (!auditar(chave, linhas, ator, "RETOMADA_AUTORIZADA", HexFormat.of().formatHex((byte[]) pendente[1]))) {
            return null;
        }
        return new Posse(new Chave(chave.tenant(), chave.operacao(), Math.incrementExact(chave.revisao())),
                executor, Math.incrementExact(((Number) pendente[0]).longValue()), "SEGURANCA");
    }

    boolean confirmarCheckpointSeguranca(IntencaoSeguranca intencao, long origem, long candidata, String banco) {
        long ator = autorizar();
        if (intencao == null || !validacaoRecuperacaoVigente(intencao.posse(), origem, candidata, banco)
                || !intencao.equals(intencaoSeguranca(intencao.posse(), intencao.digest()))) {
            return false;
        }
        var posse = intencao.posse();
        var digest = HexFormat.of().parseHex(intencao.digest());
        exigirUma(central.createNativeQuery("""
                UPDATE tenant_manutencao_intencao SET estado = 'CONFIRMADA', confirmado_em = UTC_TIMESTAMP(6),
                    recibo_sha256 = :digest
                WHERE operacao_id = :operacao AND etapa = 'SEGURANCA' AND chave_despacho = :despacho
                  AND estado IN ('INTENCAO', 'INDETERMINADA') AND digest_requisicao = :digest
                """).setParameter("operacao", posse.chave().operacao()).setParameter("despacho", bytes(intencao.despacho()))
                .setParameter("digest", digest).executeUpdate());
        int linhas = posse(posse, """
                UPDATE tenant_manutencao_operacao SET etapa = 'CHECKPOINT',
                    revisao_operacao = revisao_operacao + 1, atualizado_em = UTC_TIMESTAMP(6)
                """ + FILTRO_POSSE).executeUpdate();
        exigirUma(linhas);
        return auditar(posse.chave(), linhas, ator, "CHECKPOINT", intencao.digest());
    }

    private static Posse novaPosseSeguranca(Posse posse, String etapa) {
        var chave = posse.chave();
        return new Posse(new Chave(chave.tenant(), chave.operacao(), Math.incrementExact(chave.revisao())),
                posse.executor(), posse.geracao(), etapa);
    }

    record IntencaoSeguranca(Posse posse, UUID despacho, String digest) {
    }

    private static final String FILTRO_POSSE_OPERACAO_SEGURANCA = """
            WHERE tenant_manutencao_operacao.id = :id AND tenant_id = :tenant AND revisao_operacao = :revisao
              AND tenant_manutencao_operacao.etapa = :etapa
              AND tenant_manutencao_operacao.executor_id = :executor
              AND tenant_manutencao_operacao.geracao_posse = :geracao
              AND tenant_manutencao_operacao.estado = 'EM_EXECUCAO'
              AND posse_expira_em > UTC_TIMESTAMP(6) AND prazo_execucao_em > UTC_TIMESTAMP(6)
            """;

    public boolean validacaoRecuperacaoVigente(Posse posse, long localizacaoOrigem, long localizacaoCandidata, String bancoCandidato) {
        autorizar();
        if (posse == null || localizacaoOrigem <= 0 || localizacaoCandidata <= 0 || bancoCandidato == null
                || !("VALIDACAO".equals(posse.etapa()) || "SEGURANCA".equals(posse.etapa())) || !bloquear(posse.chave())) {
            return false;
        }
        return posse(posse, """
                SELECT id FROM tenant_manutencao_operacao
                """ + FILTRO_POSSE + """
                  AND tipo = 'RECUPERACAO' AND localizacao_origem_id = :origem AND localizacao_destino_id = :destino
                  AND localizacao_destino_id <> localizacao_origem_id
                  AND EXISTS (SELECT 1 FROM localizacao_banco_tenant l JOIN servidor_banco s ON s.id = l.servidor_banco_id
                      WHERE l.id = :destino AND l.tenant_id = :tenant AND l.estado_localizacao = 'PREPARANDO'
                        AND l.nome_banco = :banco
                        AND l.revisao_catalogo = tenant_manutencao_operacao.revisao_destino
                        AND s.revisao_catalogo = tenant_manutencao_operacao.revisao_servidor_destino
                        AND s.estado_servidor = 'ATIVO')
                  AND EXISTS (SELECT 1 FROM tenant_manutencao_intencao i WHERE i.operacao_id = :id
                        AND i.etapa = 'RESTAURACAO' AND i.estado = 'CONFIRMADA')
                """).setParameter("origem", localizacaoOrigem)
                .setParameter("destino", localizacaoCandidata).setParameter("banco", bancoCandidato).getSingleResultOrNull() != null;
    }

    public boolean despachoVigente(Posse posse, UUID despacho) {
        autorizar();
        return despacho != null && bloquear(posse.chave()) && posse(posse, """
                SELECT id FROM tenant_manutencao_operacao
                """ + FILTRO_POSSE + """
                  AND EXISTS (SELECT 1 FROM tenant_manutencao_intencao i WHERE i.operacao_id = :id
                      AND i.chave_despacho = :despacho AND i.revisao_despacho = :revisao AND i.geracao_posse = :geracao
                      AND i.executor_id = :executor AND i.estado = 'INTENCAO'
                      AND i.despacho_expira_em > UTC_TIMESTAMP(6))
                """).setParameter("despacho", bytes(despacho)).getSingleResultOrNull() != null;
    }

    @Transactional(transactionManager = "plataformaTransactionManager",
            propagation = org.springframework.transaction.annotation.Propagation.NEVER)
    public boolean verificadorDisponivel() {
        autorizar();
        return verificador("APLICACAO") != null;
    }

    @Transactional(transactionManager = "plataformaTransactionManager",
            propagation = org.springframework.transaction.annotation.Propagation.NEVER)
    public boolean verificadorRestauracaoDisponivel() {
        autorizar();
        return verificador("RESTAURACAO") != null;
    }

    private VerificadorRecibo verificador(String etapa) {
        var candidatos = verificadores.stream().filter(v -> etapa.equals(v.etapa())).limit(2).toList();
        return candidatos.size() == 1 ? candidatos.get(0) : null;
    }

    @Transactional(transactionManager = "plataformaTransactionManager",
            propagation = org.springframework.transaction.annotation.Propagation.NEVER)
    public boolean observadorEvolucaoDisponivel() {
        autorizar();
        var fontes = verificadores.stream().limit(2).toList();
        return fontes.size() == 1 && fontes.get(0).historicoAtualDisponivel();
    }

    @Transactional(transactionManager = "plataformaTransactionManager",
            propagation = org.springframework.transaction.annotation.Propagation.NEVER)
    public boolean autenticarRecibo(IntencaoObservada intencao, String recibo) {
        if (intencao == null || !digestValido(recibo)) {
            return false;
        }
        var verificador = verificador(intencao.etapa());
        return verificador != null && recibo.equals(verificador.confirmar(intencao));
    }

    @Transactional(transactionManager = "plataformaTransactionManager",
            propagation = org.springframework.transaction.annotation.Propagation.NEVER)
    String observarRecibo(IntencaoObservada intencao) {
        var verificador = intencao == null ? null : verificador(intencao.etapa());
        if (verificador == null) {
            return null;
        }
        boolean corresponde = Boolean.TRUE.equals(transacao.execute(status -> {
            autorizar();
            if (!bloquear(intencao.chave())) {
                return false;
            }
            return consulta(intencao.chave(), """
                    SELECT i.operacao_id
                    FROM tenant_manutencao_intencao i JOIN tenant_manutencao_operacao o ON o.id = i.operacao_id
                    WHERE o.id = :id AND o.tenant_id = :tenant AND o.revisao_operacao = :revisao
                      AND o.estado = 'EM_EXECUCAO' AND o.etapa = i.etapa
                      AND o.posse_expira_em > UTC_TIMESTAMP(6) AND o.prazo_execucao_em > UTC_TIMESTAMP(6)
                      AND i.chave_despacho = :despacho AND i.estado = 'INTENCAO'
                      AND i.revisao_despacho = :revisao AND i.geracao_posse = :geracao
                      AND i.etapa = :etapa AND i.despacho_expira_em > UTC_TIMESTAMP(6)
                      AND i.digest_requisicao = :digest AND i.atestado_destino_sha256 = :atestado
                    """).setParameter("despacho", bytes(intencao.despacho()))
                    .setParameter("geracao", intencao.geracao()).setParameter("etapa", intencao.etapa())
                    .setParameter("digest", HexFormat.of().parseHex(intencao.digestRequisicao()))
                    .setParameter("atestado", HexFormat.of().parseHex(intencao.atestadoDestino()))
                    .getSingleResultOrNull() != null;
        }));
        return corresponde ? verificador.confirmar(intencao) : null;
    }

    /** Recebe somente um recibo autenticado pelo coordenador. */
    boolean confirmarEfeito(Posse posse, UUID despacho, String recibo) {
        long ator = autorizar();
        if (despacho == null || !digestValido(recibo) || !bloquear(posse.chave())) {
            return false;
        }
        int alteradas = posse(posse, """
                UPDATE tenant_manutencao_intencao i JOIN tenant_manutencao_operacao o ON o.id = i.operacao_id
                SET i.estado = 'CONFIRMADA', i.confirmado_em = UTC_TIMESTAMP(6), i.recibo_sha256 = :recibo
                WHERE o.id = :id AND o.tenant_id = :tenant AND o.revisao_operacao = :revisao
                  AND o.etapa = :etapa AND o.executor_id = :executor AND o.geracao_posse = :geracao
                  AND o.estado = 'EM_EXECUCAO' AND o.posse_expira_em > UTC_TIMESTAMP(6)
                  AND o.prazo_execucao_em > UTC_TIMESTAMP(6) AND i.estado = 'INTENCAO'
                  AND i.chave_despacho = :despacho AND i.revisao_despacho = :revisao
                  AND i.geracao_posse = :geracao AND i.executor_id = :executor
                  AND i.despacho_expira_em > UTC_TIMESTAMP(6)
                """).setParameter("despacho", bytes(despacho)).setParameter("recibo", HexFormat.of().parseHex(recibo))
                .executeUpdate();
        if (alteradas == 0) {
            return false;
        }
        exigirUma(alteradas);
        int checkpoint = posse(posse, """
                UPDATE tenant_manutencao_operacao
                SET etapa = 'VALIDACAO', revisao_operacao = revisao_operacao + 1, atualizado_em = UTC_TIMESTAMP(6)
                """ + FILTRO_POSSE).executeUpdate();
        exigirUma(checkpoint);
        return auditar(posse.chave(), checkpoint, ator, "CHECKPOINT", recibo);
    }

    // O checkpoint pertence ao despacho original, mesmo quando registrado durante a reconciliação.
    private static final String CHECKPOINT_ORIGINAL = """
                  AND i.etapa = 'APLICACAO' AND i.estado = 'CONFIRMADA' AND i.chave_despacho = :despacho
                  AND i.recibo_sha256 IS NOT NULL
                  AND EXISTS (
                      SELECT 1 FROM tenant_manutencao_evento c
                      WHERE c.operacao_id = o.id AND c.evento = 'CHECKPOINT' AND c.etapa = 'VALIDACAO'
                        AND c.geracao_posse = i.geracao_posse AND c.evidencia_sha256 = i.recibo_sha256
                        AND c.revisao_operacao > i.revisao_despacho AND c.revisao_operacao <= o.revisao_operacao
                  )
                """;

    private static final String RETOMADA_DA_GERACAO_ATUAL = """
                  EXISTS (
                      SELECT 1 FROM tenant_manutencao_evento a
                      WHERE a.operacao_id = o.id AND a.evento = 'RETOMADA_AUTORIZADA' AND a.etapa = 'VALIDACAO'
                        AND a.geracao_posse = o.geracao_posse AND a.evidencia_sha256 = i.recibo_sha256
                        AND a.revisao_operacao > i.revisao_despacho AND a.revisao_operacao <= o.revisao_operacao
                  )
                """;

    private static final String POSSE_DE_VALIDACAO_COMPATIVEL =
            " AND ((i.geracao_posse = o.geracao_posse AND i.executor_id = o.executor_id)"
            + " OR (i.geracao_posse < o.geracao_posse AND " + RETOMADA_DA_GERACAO_ATUAL + "))";

    @Transactional(transactionManager = "plataformaTransactionManager", readOnly = true, timeout = 5)
    boolean conclusaoEvolucaoConfirmada(Chave chave, UUID despacho) {
        autorizar();
        return chave != null && despacho != null && consulta(chave, """
                SELECT o.id FROM tenant_manutencao_operacao o
                JOIN tenant_manutencao_intencao i ON i.operacao_id = o.id
                JOIN tenant_manutencao_evento e ON e.operacao_id = o.id AND e.revisao_operacao = o.revisao_operacao
                WHERE o.id = :id AND o.tenant_id = :tenant AND o.tipo = 'EVOLUCAO'
                  AND o.estado = 'CONCLUIDA' AND o.etapa = 'CONCLUIDA'
                  AND o.revisao_operacao IN (:revisao, :revisao + 1)
                  AND i.recibo_sha256 = e.evidencia_sha256 AND e.geracao_posse = o.geracao_posse
                  AND e.evento = 'CONCLUIDA' AND e.etapa = 'CONCLUIDA'
                """ + CHECKPOINT_ORIGINAL
                + " AND (i.geracao_posse = o.geracao_posse OR (i.geracao_posse < o.geracao_posse AND "
                + RETOMADA_DA_GERACAO_ATUAL + "))")
                .setParameter("despacho", bytes(despacho)).getSingleResultOrNull() != null;
    }

    @Transactional(transactionManager = "plataformaTransactionManager",
            propagation = org.springframework.transaction.annotation.Propagation.NEVER)
    boolean retomarConclusaoEvolucao(Chave chave, UUID despacho) {
        var verificador = verificador("APLICACAO");
        if (chave == null || despacho == null || verificador == null) {
            return false;
        }
        Object[] registro = transacao.execute(status -> {
            autorizar();
            if (!bloquear(chave)) {
                return null;
            }
            return (Object[]) consulta(chave, """
                    SELECT o.executor_id, o.geracao_posse, i.revisao_despacho,
                           i.digest_requisicao, i.atestado_destino_sha256, i.recibo_sha256, i.geracao_posse
                    FROM tenant_manutencao_operacao o JOIN tenant_manutencao_intencao i ON i.operacao_id = o.id
                    WHERE o.id = :id AND o.tenant_id = :tenant AND o.revisao_operacao = :revisao
                      AND o.tipo = 'EVOLUCAO' AND o.etapa = 'VALIDACAO' AND o.estado = 'EM_EXECUCAO'
                      AND o.posse_expira_em > UTC_TIMESTAMP(6) AND o.prazo_execucao_em > UTC_TIMESTAMP(6)
                    """ + CHECKPOINT_ORIGINAL + POSSE_DE_VALIDACAO_COMPATIVEL)
                    .setParameter("despacho", bytes(despacho)).getSingleResultOrNull();
        });
        if (registro == null) {
            return false;
        }
        var hex = HexFormat.of();
        long geracao = ((Number) registro[1]).longValue();
        var intencao = new IntencaoObservada(chave, despacho, ((Number) registro[6]).longValue(),
                ((Number) registro[2]).longValue(),
                "APLICACAO", hex.formatHex((byte[]) registro[3]), hex.formatHex((byte[]) registro[4]));
        String recibo = hex.formatHex((byte[]) registro[5]);
        if (!recibo.equals(verificador.confirmarComHistoricoAtual(intencao))) {
            return false;
        }
        ByteBuffer executor = ByteBuffer.wrap((byte[]) registro[0]);
        var posse = new Posse(chave, new UUID(executor.getLong(), executor.getLong()), geracao, "VALIDACAO");
        return Boolean.TRUE.equals(transacao.execute(status -> concluirEvolucaoValidada(posse, despacho, recibo)));
    }

    boolean encaminharConclusaoExpirada(Chave chave, UUID despacho) {
        autorizar();
        if (chave == null || despacho == null || !bloquear(chave)) {
            return false;
        }
        Object registro = consulta(chave, """
                SELECT i.operacao_id
                FROM tenant_manutencao_intencao i JOIN tenant_manutencao_operacao o ON o.id = i.operacao_id
                WHERE o.id = :id AND o.tenant_id = :tenant AND o.revisao_operacao = :revisao
                  AND o.tipo = 'EVOLUCAO' AND o.estado = 'EM_EXECUCAO' AND o.etapa = 'VALIDACAO'
                  AND (o.posse_expira_em <= UTC_TIMESTAMP(6) OR o.prazo_execucao_em <= UTC_TIMESTAMP(6))
                """ + CHECKPOINT_ORIGINAL + POSSE_DE_VALIDACAO_COMPATIVEL + " FOR UPDATE")
                .setParameter("despacho", bytes(despacho)).getSingleResultOrNull();
        return registro != null && expirar(chave);
    }

    public Posse autorizarNovaValidacao(Chave chave, UUID despacho, UUID executor, int segundos) {
        long ator = autorizar();
        if (chave == null || despacho == null || executor == null || !prazoValido(segundos) || !bloquear(chave)) {
            return null;
        }
        Object[] checkpoint = (Object[]) consulta(chave, """
                SELECT o.geracao_posse, i.recibo_sha256
                FROM tenant_manutencao_operacao o
                JOIN tenant_manutencao_intencao i ON i.operacao_id = o.id
                WHERE o.id = :id AND o.tenant_id = :tenant AND o.revisao_operacao = :revisao
                  AND o.tipo = 'EVOLUCAO' AND o.etapa = 'VALIDACAO'
                  AND o.executor_id IS NULL AND o.posse_expira_em IS NULL
                  AND ((o.estado = 'RECONCILIACAO' AND o.codigo_falha = 'POSSE_EXPIRADA')
                       OR (o.estado = 'PENDENTE' AND o.codigo_falha IS NULL))
                  AND o.prazo_execucao_em > UTC_TIMESTAMP(6)
                """ + CHECKPOINT_ORIGINAL
                + " AND (i.geracao_posse = o.geracao_posse OR (i.geracao_posse < o.geracao_posse AND "
                + RETOMADA_DA_GERACAO_ATUAL + ")) FOR UPDATE")
                .setParameter("despacho", bytes(despacho)).getSingleResultOrNull();
        if (checkpoint == null) {
            return null;
        }
        int linhas = consulta(chave, """
                UPDATE tenant_manutencao_operacao
                SET estado = 'EM_EXECUCAO', codigo_falha = NULL, executor_id = :executor,
                    geracao_posse = geracao_posse + 1, revisao_operacao = revisao_operacao + 1,
                    atualizado_em = UTC_TIMESTAMP(6),
                    posse_expira_em = LEAST(prazo_execucao_em, UTC_TIMESTAMP(6) + INTERVAL :segundos SECOND)
                WHERE id = :id AND tenant_id = :tenant AND revisao_operacao = :revisao
                  AND tipo = 'EVOLUCAO' AND etapa = 'VALIDACAO' AND prazo_execucao_em > UTC_TIMESTAMP(6)
                  AND executor_id IS NULL AND posse_expira_em IS NULL
                  AND ((estado = 'RECONCILIACAO' AND codigo_falha = 'POSSE_EXPIRADA')
                       OR (estado = 'PENDENTE' AND codigo_falha IS NULL))
                """).setParameter("executor", bytes(executor)).setParameter("segundos", segundos).executeUpdate();
        if (!auditar(chave, linhas, ator, "RETOMADA_AUTORIZADA", HexFormat.of().formatHex((byte[]) checkpoint[1]))) {
            return null;
        }
        return new Posse(new Chave(chave.tenant(), chave.operacao(), Math.incrementExact(chave.revisao())),
                executor, Math.incrementExact(((Number) checkpoint[0]).longValue()), "VALIDACAO");
    }

    /** Conclusão após o checkpoint do executor com validação estrutural. */
    boolean concluirEvolucaoValidada(Posse posse, UUID despacho, String recibo) {
        long ator = autorizar();
        var chave = posse.chave();
        if (!"VALIDACAO".equals(posse.etapa()) || despacho == null || !digestValido(recibo) || !bloquear(chave)) {
            return false;
        }
        Object[] destino = (Object[]) posse(posse, """
                SELECT l.id, l.revisao_catalogo, o.versao_pretendida
                FROM tenant_manutencao_operacao o
                JOIN tenant t ON t.id = o.tenant_id
                JOIN localizacao_banco_tenant l ON l.id = t.localizacao_banco_tenant_id AND l.tenant_id = t.id
                JOIN servidor_banco s ON s.id = l.servidor_banco_id
                JOIN tenant_revogacao_suspensao r ON r.tenant_id = t.id AND r.revisao_catalogo = t.revisao_catalogo
                JOIN tenant_manutencao_intencao i ON i.operacao_id = o.id
                WHERE o.id = :id AND o.tenant_id = :tenant AND o.revisao_operacao = :revisao
                  AND o.etapa = :etapa AND o.executor_id = :executor AND o.geracao_posse = :geracao
                  AND o.tipo = 'EVOLUCAO' AND o.estado = 'EM_EXECUCAO'
                  AND o.posse_expira_em > UTC_TIMESTAMP(6) AND o.prazo_execucao_em > UTC_TIMESTAMP(6)
                  AND r.confirmado_em IS NOT NULL AND r.geracao_empresarial > 0
                  AND l.id = o.localizacao_origem_id AND l.id = o.localizacao_destino_id
                  AND l.revisao_catalogo = o.revisao_origem AND l.revisao_catalogo = o.revisao_destino
                  AND l.versao_schema_esperada = o.versao_origem_observada AND l.estado_localizacao = 'PRONTA'
                  AND s.revisao_catalogo = o.revisao_servidor_origem
                  AND s.revisao_catalogo = o.revisao_servidor_destino AND s.estado_servidor = 'ATIVO'
                  AND i.recibo_sha256 = :recibo
                """ + CHECKPOINT_ORIGINAL + POSSE_DE_VALIDACAO_COMPATIVEL + " FOR UPDATE")
                .setParameter("despacho", bytes(despacho)).setParameter("recibo", HexFormat.of().parseHex(recibo))
                .getSingleResultOrNull();
        if (destino == null) {
            return false;
        }
        exigirUma(central.createNativeQuery("""
                UPDATE localizacao_banco_tenant SET versao_schema_esperada = :nova
                WHERE id = :localizacao AND tenant_id = :tenant AND revisao_catalogo = :revisao
                """).setParameter("nova", destino[2]).setParameter("localizacao", destino[0])
                .setParameter("tenant", chave.tenant()).setParameter("revisao", destino[1]).executeUpdate());
        int linhas = posse(posse, """
                UPDATE tenant_manutencao_operacao
                SET estado = 'CONCLUIDA', etapa = 'CONCLUIDA', executor_id = NULL, posse_expira_em = NULL,
                    revisao_operacao = revisao_operacao + 1, atualizado_em = UTC_TIMESTAMP(6),
                    encerrado_em = UTC_TIMESTAMP(6)
                """ + FILTRO_POSSE).executeUpdate();
        exigirUma(linhas);
        auditar(chave, linhas, ator, "CONCLUIDA", recibo);
        exigirUma(central.createNativeQuery("""
                DELETE FROM tenant_guarda_operacao_administrativa WHERE tenant_id = :tenant AND manutencao_id = :id
                """).setParameter("tenant", chave.tenant()).setParameter("id", chave.operacao()).executeUpdate());
        return true;
    }

    @Transactional(transactionManager = "plataformaTransactionManager",
            propagation = org.springframework.transaction.annotation.Propagation.NEVER)
    public boolean reconciliar(Chave chave, UUID despacho) {
        return reconciliarEtapa(chave, despacho, "APLICACAO");
    }

    @Transactional(transactionManager = "plataformaTransactionManager",
            propagation = org.springframework.transaction.annotation.Propagation.NEVER)
    public boolean reconciliarRestauracao(Chave chave, UUID despacho) {
        return reconciliarEtapa(chave, despacho, "RESTAURACAO");
    }

    private boolean reconciliarEtapa(Chave chave, UUID despacho, String etapa) {
        if (chave == null || despacho == null) {
            return false;
        }
        var verificador = verificador(etapa);
        if (verificador == null) {
            return false;
        }
        IntencaoObservada intencao = transacao.execute(status -> {
            autorizar();
            return carregarIndeterminada(chave, despacho);
        });
        if (intencao == null || !etapa.equals(intencao.etapa())) {
            return false;
        }
        String recibo = "APLICACAO".equals(intencao.etapa())
                ? verificador.confirmarComHistoricoAtual(intencao) : verificador.confirmar(intencao);
        if (!digestValido(recibo)) {
            return false;
        }
        return Boolean.TRUE.equals(transacao.execute(status -> {
            long ator = autorizar();
            if (!intencao.equals(carregarIndeterminada(chave, despacho))) {
                return false;
            }
            exigirUma(central.createNativeQuery("""
                    UPDATE tenant_manutencao_intencao SET estado = 'CONFIRMADA', confirmado_em = UTC_TIMESTAMP(6),
                        recibo_sha256 = :recibo WHERE operacao_id = :id AND chave_despacho = :despacho
                        AND estado = 'INDETERMINADA'
                    """).setParameter("id", chave.operacao()).setParameter("despacho", bytes(despacho))
                    .setParameter("recibo", HexFormat.of().parseHex(recibo)).executeUpdate());
            int linhas = consulta(chave, """
                    UPDATE tenant_manutencao_operacao SET estado = 'PENDENTE', etapa = 'VALIDACAO',
                        codigo_falha = NULL, revisao_operacao = revisao_operacao + 1, atualizado_em = UTC_TIMESTAMP(6)
                    WHERE id = :id AND tenant_id = :tenant AND revisao_operacao = :revisao AND estado = 'RECONCILIACAO'
                    """).executeUpdate();
            exigirUma(linhas);
            return auditar(chave, linhas, ator, "CHECKPOINT", recibo);
        }));
    }

    private IntencaoObservada carregarIndeterminada(Chave chave, UUID despacho) {
        if (!bloquear(chave)) {
            return null;
        }
        Object[] linha = (Object[]) consulta(chave, """
                SELECT i.geracao_posse, i.revisao_despacho, i.etapa, i.digest_requisicao, i.atestado_destino_sha256
                FROM tenant_manutencao_intencao i JOIN tenant_manutencao_operacao o ON o.id = i.operacao_id
                WHERE o.id = :id AND o.tenant_id = :tenant AND o.revisao_operacao = :revisao
                  AND o.estado = 'RECONCILIACAO' AND o.etapa = i.etapa
                  AND i.etapa IN ('APLICACAO', 'RESTAURACAO')
                  AND i.estado = 'INDETERMINADA' AND i.chave_despacho = :despacho FOR UPDATE
                """).setParameter("despacho", bytes(despacho)).getSingleResultOrNull();
        return linha == null ? null : new IntencaoObservada(chave, despacho, ((Number) linha[0]).longValue(),
                ((Number) linha[1]).longValue(), (String) linha[2], HexFormat.of().formatHex((byte[]) linha[3]),
                HexFormat.of().formatHex((byte[]) linha[4]));
    }

    @Transactional(transactionManager = "plataformaTransactionManager", readOnly = true, timeout = 5)
    public DestinoObservacaoEvolucao destinoObservacaoEvolucao(IntencaoObservada intencao) {
        autorizar();
        if (intencao == null || intencao.chave() == null || intencao.despacho() == null
                || !"APLICACAO".equals(intencao.etapa()) || intencao.geracao() <= 0 || intencao.revisaoDespacho() <= 0
                || !digestValido(intencao.digestRequisicao()) || !digestValido(intencao.atestadoDestino())) {
            return null;
        }
        Object[] linha = (Object[]) consulta(intencao.chave(), """
                SELECT l.id, s.id, s.hostname, s.porta, l.nome_banco, o.versao_pretendida,
                       l.revisao_catalogo, s.revisao_catalogo, t.revisao_catalogo
                FROM tenant_manutencao_operacao o
                JOIN tenant t ON t.id = o.tenant_id
                JOIN tenant_guarda_operacao_administrativa g ON g.tenant_id = t.id AND g.manutencao_id = o.id
                JOIN localizacao_banco_tenant l ON l.id = t.localizacao_banco_tenant_id AND l.tenant_id = t.id
                JOIN servidor_banco s ON s.id = l.servidor_banco_id
                JOIN tenant_revogacao_suspensao r ON r.tenant_id = t.id AND r.revisao_catalogo = t.revisao_catalogo
                JOIN tenant_manutencao_intencao i ON i.operacao_id = o.id
                WHERE o.id = :id AND o.tenant_id = :tenant AND o.revisao_operacao = :revisao
                  AND o.tipo = 'EVOLUCAO' AND i.etapa = 'APLICACAO'
                  AND ((o.estado = 'RECONCILIACAO' AND o.etapa = 'APLICACAO' AND i.estado = 'INDETERMINADA')
                    OR (o.estado = 'EM_EXECUCAO' AND o.etapa = 'VALIDACAO' AND i.estado = 'CONFIRMADA'
                        AND o.posse_expira_em > UTC_TIMESTAMP(6) AND o.prazo_execucao_em > UTC_TIMESTAMP(6)))
                  AND i.chave_despacho = :despacho AND i.revisao_despacho = :revisaoDespacho
                  AND i.geracao_posse = :geracao AND i.digest_requisicao = :digest
                  AND i.atestado_destino_sha256 = :atestado
                  AND t.estado_ciclo_vida = 'SUSPENSO' AND t.acesso_habilitado = FALSE
                  AND t.revisao_catalogo = o.revisao_tenant AND r.confirmado_em IS NOT NULL
                  AND r.geracao_empresarial > 0
                  AND l.id = o.localizacao_origem_id AND l.id = o.localizacao_destino_id
                  AND l.revisao_catalogo = o.revisao_origem AND l.revisao_catalogo = o.revisao_destino
                  AND l.versao_schema_esperada = o.versao_origem_observada AND l.estado_localizacao = 'PRONTA'
                  AND s.revisao_catalogo = o.revisao_servidor_origem
                  AND s.revisao_catalogo = o.revisao_servidor_destino AND s.estado_servidor = 'ATIVO'
                """).setParameter("despacho", bytes(intencao.despacho()))
                .setParameter("revisaoDespacho", intencao.revisaoDespacho()).setParameter("geracao", intencao.geracao())
                .setParameter("digest", HexFormat.of().parseHex(intencao.digestRequisicao()))
                .setParameter("atestado", HexFormat.of().parseHex(intencao.atestadoDestino())).getSingleResultOrNull();
        if (linha == null) {
            return null;
        }
        return new DestinoObservacaoEvolucao(((Number) linha[0]).longValue(), ((Number) linha[1]).longValue(),
                (String) linha[2], ((Number) linha[3]).intValue(), (String) linha[4], (String) linha[5],
                ((Number) linha[6]).longValue(), ((Number) linha[7]).longValue(), ((Number) linha[8]).longValue());
    }

    public record DestinoObservacaoEvolucao(long localizacao, long servidor, String hostname, int porta,
            String banco, String versaoPretendida, long revisaoLocalizacao, long revisaoServidor, long revisaoTenant) {
    }

    @Transactional(transactionManager = "plataformaTransactionManager", readOnly = true, timeout = 5)
    public DestinoExecucaoRestauracao destinoExecucaoRestauracao(UUID despacho) {
        autorizar();
        if (despacho == null) {
            return null;
        }
        var resultados = central.createNativeQuery("""
                SELECT o.tenant_id, o.id, o.revisao_operacao, i.geracao_posse, i.revisao_despacho,
                       i.digest_requisicao, i.atestado_destino_sha256, l.id, s.id, s.hostname, s.porta,
                       l.nome_banco, l.referencia_segredo, l.revisao_catalogo, s.revisao_catalogo
                FROM tenant_manutencao_operacao o
                JOIN tenant t ON t.id = o.tenant_id
                JOIN tenant_guarda_operacao_administrativa g ON g.tenant_id = t.id AND g.manutencao_id = o.id
                JOIN tenant_manutencao_intencao i ON i.operacao_id = o.id
                JOIN localizacao_banco_tenant l ON l.id = o.localizacao_destino_id AND l.tenant_id = t.id
                JOIN servidor_banco s ON s.id = l.servidor_banco_id
                WHERE o.tipo = 'RECUPERACAO' AND o.etapa = 'RESTAURACAO' AND o.estado = 'RECONCILIACAO'
                  AND i.etapa = 'RESTAURACAO' AND i.estado = 'INTENCAO' AND i.chave_despacho = :despacho
                  AND i.revisao_despacho = o.revisao_operacao AND i.despacho_expira_em > UTC_TIMESTAMP(6)
                  AND t.estado_ciclo_vida = 'SUSPENSO' AND t.acesso_habilitado = FALSE
                  AND t.revisao_catalogo = o.revisao_tenant
                  AND t.localizacao_banco_tenant_id = o.localizacao_origem_id
                  AND l.id <> o.localizacao_origem_id AND l.estado_localizacao = 'PREPARANDO'
                  AND l.revisao_catalogo = o.revisao_destino AND s.revisao_catalogo = o.revisao_servidor_destino
                  AND s.estado_servidor = 'ATIVO'
                  AND NOT EXISTS (
                      SELECT 1 FROM localizacao_banco_tenant outra
                      WHERE outra.servidor_banco_id = s.id AND outra.tenant_id <> t.id
                  )
                """).setParameter("despacho", bytes(despacho)).setMaxResults(2).getResultList();
        if (resultados.size() != 1) {
            return null;
        }
        Object[] linha = (Object[]) resultados.get(0);
        long tenant = ((Number) linha[0]).longValue();
        long operacao = ((Number) linha[1]).longValue();
        long revisao = ((Number) linha[2]).longValue();
        String digest = HexFormat.of().formatHex((byte[]) linha[5]);
        String atestado = HexFormat.of().formatHex((byte[]) linha[6]);
        if (tenant <= 0 || operacao <= 0 || revisao <= 0 || !digestValido(digest) || !digestValido(atestado)
                || linha[12] == null || ((String) linha[12]).isBlank()) {
            return null;
        }
        var chave = new Chave(tenant, operacao, revisao);
        var intencao = new IntencaoObservada(chave, despacho, ((Number) linha[3]).longValue(),
                ((Number) linha[4]).longValue(), "RESTAURACAO", digest, atestado);
        return new DestinoExecucaoRestauracao(intencao, ((Number) linha[7]).longValue(),
                ((Number) linha[8]).longValue(), (String) linha[9], ((Number) linha[10]).intValue(),
                (String) linha[11], (String) linha[12], ((Number) linha[13]).longValue(),
                ((Number) linha[14]).longValue());
    }

    @Transactional(transactionManager = "plataformaTransactionManager", readOnly = true, timeout = 5)
    public DestinoObservacaoRestauracao destinoObservacaoRestauracao(Chave chave, UUID despacho) {
        autorizar();
        if (chave == null || despacho == null) {
            return null;
        }
        Object[] linha = (Object[]) consulta(chave, """
                SELECT i.geracao_posse, i.revisao_despacho, i.digest_requisicao, i.atestado_destino_sha256,
                       l.id, s.id, s.hostname, s.porta, l.nome_banco, l.revisao_catalogo, s.revisao_catalogo
                FROM tenant_manutencao_operacao o
                JOIN tenant t ON t.id = o.tenant_id
                JOIN tenant_guarda_operacao_administrativa g ON g.tenant_id = t.id AND g.manutencao_id = o.id
                JOIN tenant_manutencao_intencao i ON i.operacao_id = o.id
                JOIN localizacao_banco_tenant l ON l.id = o.localizacao_destino_id AND l.tenant_id = t.id
                JOIN servidor_banco s ON s.id = l.servidor_banco_id
                WHERE o.id = :id AND o.tenant_id = :tenant AND o.revisao_operacao = :revisao
                  AND o.tipo = 'RECUPERACAO' AND o.etapa = 'RESTAURACAO' AND o.estado = 'RECONCILIACAO'
                  AND i.etapa = 'RESTAURACAO' AND i.estado = 'INDETERMINADA' AND i.chave_despacho = :despacho
                  AND t.estado_ciclo_vida = 'SUSPENSO' AND t.acesso_habilitado = FALSE
                  AND t.revisao_catalogo = o.revisao_tenant AND t.localizacao_banco_tenant_id = o.localizacao_origem_id
                  AND l.id <> o.localizacao_origem_id AND l.estado_localizacao = 'PREPARANDO'
                  AND l.revisao_catalogo = o.revisao_destino AND s.revisao_catalogo = o.revisao_servidor_destino
                  AND s.estado_servidor = 'ATIVO'
                """).setParameter("despacho", bytes(despacho)).getSingleResultOrNull();
        if (linha == null) {
            return null;
        }
        var intencao = new IntencaoObservada(chave, despacho, ((Number) linha[0]).longValue(),
                ((Number) linha[1]).longValue(), "RESTAURACAO", HexFormat.of().formatHex((byte[]) linha[2]),
                HexFormat.of().formatHex((byte[]) linha[3]));
        return new DestinoObservacaoRestauracao(intencao, ((Number) linha[4]).longValue(),
                ((Number) linha[5]).longValue(), (String) linha[6], ((Number) linha[7]).intValue(),
                (String) linha[8], ((Number) linha[9]).longValue(), ((Number) linha[10]).longValue());
    }

    public record DestinoObservacaoRestauracao(IntencaoObservada intencao, long localizacao, long servidor,
            String host, int porta, String banco, long revisaoLocalizacao, long revisaoServidor) {
    }

    public record DestinoExecucaoRestauracao(IntencaoObservada intencao, long localizacao, long servidor,
            String host, int porta, String banco, String referenciaSegredo,
            long revisaoLocalizacao, long revisaoServidor) {
    }

    /** Observação autenticada e de prazo finito da intenção original. Não deve realizar efeitos externos. */
    public interface VerificadorRecibo {
        String confirmar(IntencaoObservada intencao);

        default String etapa() {
            return "APLICACAO";
        }

        default boolean historicoAtualDisponivel() {
            return false;
        }

        default String confirmarComHistoricoAtual(IntencaoObservada intencao) {
            return null;
        }
    }

    public record IntencaoObservada(Chave chave, UUID despacho, long geracao, long revisaoDespacho,
            String etapa, String digestRequisicao, String atestadoDestino) {
    }

    private static final String FILTRO_POSSE = """
            WHERE id = :id AND tenant_id = :tenant AND revisao_operacao = :revisao
              AND etapa = :etapa AND executor_id = :executor AND geracao_posse = :geracao
              AND estado = 'EM_EXECUCAO' AND posse_expira_em > UTC_TIMESTAMP(6)
              AND prazo_execucao_em > UTC_TIMESTAMP(6)
            """;

    private boolean bloquear(Chave chave) {
        return central.createNativeQuery("""
                SELECT id FROM tenant WHERE id = :tenant AND estado_ciclo_vida = 'SUSPENSO'
                  AND acesso_habilitado = FALSE FOR UPDATE
                """).setParameter("tenant", chave.tenant()).getSingleResultOrNull() != null
                && central.createNativeQuery("""
                SELECT tenant_id FROM tenant_guarda_operacao_administrativa
                WHERE tenant_id = :tenant AND manutencao_id = :id FOR UPDATE
                """).setParameter("tenant", chave.tenant()).setParameter("id", chave.operacao()).getSingleResultOrNull() != null
                && consulta(chave, """
                SELECT o.id FROM tenant_manutencao_operacao o JOIN tenant t ON t.id = o.tenant_id
                WHERE o.id = :id AND o.tenant_id = :tenant AND o.revisao_operacao = :revisao
                  AND t.revisao_catalogo = o.revisao_tenant AND t.localizacao_banco_tenant_id = o.localizacao_origem_id
                FOR UPDATE
                """).getSingleResultOrNull() != null;
    }

    private Query consulta(Chave chave, String sql) {
        return central.createNativeQuery(sql).setParameter("id", chave.operacao()).setParameter("tenant", chave.tenant())
                .setParameter("revisao", chave.revisao());
    }

    private Query posse(Posse posse, String sql) {
        return consulta(posse.chave(), sql).setParameter("etapa", posse.etapa())
                .setParameter("executor", bytes(posse.executor())).setParameter("geracao", posse.geracao());
    }

    private boolean auditar(Chave chave, int linhas, long ator, String evento, String evidencia) {
        if (linhas == 0) {
            return false;
        }
        exigirUma(linhas);
        exigirUma(consulta(chave, """
                INSERT INTO tenant_manutencao_evento
                    (operacao_id, revisao_operacao, geracao_posse, ator_id, evento, etapa, evidencia_sha256)
                SELECT id, revisao_operacao, geracao_posse, :ator, :evento, etapa, :evidencia
                FROM tenant_manutencao_operacao WHERE id = :id AND tenant_id = :tenant AND revisao_operacao = :revisao + 1
                """).setParameter("ator", ator).setParameter("evento", evento)
                .setParameter("evidencia", evidencia == null ? null : HexFormat.of().parseHex(evidencia)).executeUpdate());
        return true;
    }

    private void marcarPendenteIndeterminado(Chave chave) {
        central.createNativeQuery("""
                UPDATE tenant_manutencao_intencao SET estado = 'INDETERMINADA'
                WHERE operacao_id = :id AND estado = 'INTENCAO'
                """).setParameter("id", chave.operacao()).executeUpdate();
    }

    private long autorizar() {
        return OperadorCatalogoTenant.exigir(origem, central, CatalogoManutencaoTenant.AUTORIDADE);
    }

    private static boolean digestValido(String digest) {
        return digest != null && digest.matches("[0-9a-f]{64}");
    }

    private static boolean prazoValido(int segundos) {
        return segundos > 0 && segundos <= 300;
    }

    private static byte[] bytes(UUID chave) {
        return ByteBuffer.allocate(16).putLong(chave.getMostSignificantBits()).putLong(chave.getLeastSignificantBits()).array();
    }

    private static void exigirUma(int linhas) {
        if (linhas != 1) {
            throw new IllegalStateException("Transicao de manutencao nao confirmada.");
        }
    }

    public record Chave(long tenant, long operacao, long revisao) {
        public Chave {
            if (tenant <= 0 || operacao <= 0 || revisao <= 0) {
                throw new IllegalArgumentException("Identidade da manutencao invalida.");
            }
        }
    }

    public record Posse(Chave chave, UUID executor, long geracao, String etapa) {
        public Posse {
            if (chave == null || executor == null || geracao <= 0 || etapa == null || !etapa.matches("[A-Z_]{1,24}")) {
                throw new IllegalArgumentException("Posse de manutencao invalida.");
            }
        }
    }
}
