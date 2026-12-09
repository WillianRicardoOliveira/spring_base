package com.empresa.erp.domain.plataforma.tenant.service;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.Arrays;

import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import com.empresa.erp.core.tenant.contexto.ContextoOrigemPersistencia;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;

/** Admissão central. Mantida sem entrada operacional enquanto os outros fluxos não adotarem a guarda. */
@Repository
public class CatalogoManutencaoTenant {

    public static final String AUTORIDADE = "PLATAFORMA_TENANT_MANUTENCAO";

    private final ContextoOrigemPersistencia origem;

    @PersistenceContext(unitName = "plataforma")
    private EntityManager central;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.empresa.erp.domain.plataforma.tenant.repository.GuardaAdministrativaTenant guardaComissionada;

    public CatalogoManutencaoTenant(ContextoOrigemPersistencia origem) {
        this.origem = origem;
    }

    @Transactional(transactionManager = "plataformaTransactionManager", timeout = 5)
    public Admissao admitir(Pedido pedido) {
        long ator = OperadorCatalogoTenant.exigir(origem, central, AUTORIDADE);
        if (guardaComissionada == null) {
            return new Admissao(Resultado.INELEGIVEL, null);
        }
        byte[] chave = pedido.idempotencia().getBytes(StandardCharsets.US_ASCII);
        Object[] tenant = (Object[]) central.createNativeQuery("""
                SELECT estado_ciclo_vida, acesso_habilitado, revisao_catalogo, localizacao_banco_tenant_id
                FROM tenant WHERE id = :tenant FOR UPDATE
                """).setParameter("tenant", pedido.tenant()).getSingleResultOrNull();
        if (tenant == null) {
            return new Admissao(Resultado.INELEGIVEL, null);
        }
        Object guarda = central.createNativeQuery("""
                SELECT tenant_id FROM tenant_guarda_operacao_administrativa WHERE tenant_id = :tenant FOR UPDATE
                """).setParameter("tenant", pedido.tenant()).getSingleResultOrNull();
        Object[] anterior = (Object[]) central.createNativeQuery("""
                SELECT id, solicitante_id, localizacao_origem_id, localizacao_destino_id, versao_origem_observada,
                       versao_backup, versao_pretendida, manifesto_sha256, revisao_tenant, revisao_origem,
                       revisao_destino, revisao_servidor_origem, revisao_servidor_destino, prazo_execucao_em
                FROM tenant_manutencao_operacao WHERE tenant_id = :tenant AND tipo = :tipo AND chave_idempotencia = :chave
                FOR UPDATE
                """).setParameter("tenant", pedido.tenant()).setParameter("tipo", pedido.tipo().name())
                .setParameter("chave", chave).getSingleResultOrNull();
        if (anterior != null) {
            return equivale(anterior, pedido, ator) ? new Admissao(Resultado.JA_ADMITIDA, numero(anterior[0]))
                    : new Admissao(Resultado.CONFLITO, null);
        }
        if (guarda != null || !suspenso(tenant, pedido)) {
            return new Admissao(Resultado.CONFLITO, null);
        }
        long primeiro = Math.min(pedido.origem(), pedido.destino());
        long segundo = Math.max(pedido.origem(), pedido.destino());
        if (!localizacaoVigente(pedido, primeiro) || (segundo != primeiro && !localizacaoVigente(pedido, segundo))) {
            return new Admissao(Resultado.INELEGIVEL, null);
        }
        int linhas = central.createNativeQuery("""
                INSERT INTO tenant_manutencao_operacao (tenant_id, localizacao_origem_id, localizacao_destino_id,
                    tipo, chave_idempotencia, solicitante_id, versao_origem_observada, versao_backup, versao_pretendida,
                    manifesto_sha256, revisao_tenant, revisao_origem, revisao_destino, revisao_servidor_origem,
                    revisao_servidor_destino, prazo_execucao_em)
                SELECT :tenant, :origem, :destino, :tipo, :chave, :ator, :versaoOrigem, :versaoBackup, :versaoDestino,
                    :manifesto, :revTenant, :revOrigem, :revDestino, :revServidorOrigem, :revServidorDestino, :prazo
                WHERE :prazo > UTC_TIMESTAMP(6)
                  AND NOT EXISTS (SELECT 1 FROM tenant_provisionamento_operacao WHERE tenant_operacao_aberta = :tenant)
                  AND NOT EXISTS (SELECT 1 FROM tenant_reativacao WHERE tenant_id = :tenant AND confirmado_em IS NULL)
                  AND EXISTS (SELECT 1 FROM tenant_revogacao_suspensao WHERE tenant_id = :tenant
                      AND revisao_catalogo = :revTenant AND confirmado_em IS NOT NULL AND geracao_empresarial > 0)
                """).setParameter("tenant", pedido.tenant()).setParameter("origem", pedido.origem())
                .setParameter("destino", pedido.destino()).setParameter("tipo", pedido.tipo().name())
                .setParameter("chave", chave).setParameter("ator", ator)
                .setParameter("versaoOrigem", pedido.versaoOrigem()).setParameter("versaoBackup", pedido.versaoBackup())
                .setParameter("versaoDestino", pedido.versaoPretendida())
                .setParameter("manifesto", java.util.HexFormat.of().parseHex(pedido.manifestoSha256()))
                .setParameter("revTenant", pedido.revisaoTenant()).setParameter("revOrigem", pedido.revisaoOrigem())
                .setParameter("revDestino", pedido.revisaoDestino())
                .setParameter("revServidorOrigem", pedido.revisaoServidorOrigem())
                .setParameter("revServidorDestino", pedido.revisaoServidorDestino()).setParameter("prazo", pedido.prazoUtc())
                .executeUpdate();
        if (linhas == 0) {
            return new Admissao(Resultado.INELEGIVEL, null);
        }
        exigirUma(linhas);
        long operacao = numero(central.createNativeQuery("""
                SELECT id FROM tenant_manutencao_operacao WHERE tenant_id = :tenant AND tipo = :tipo AND chave_idempotencia = :chave
                """).setParameter("tenant", pedido.tenant()).setParameter("tipo", pedido.tipo().name())
                .setParameter("chave", chave).getSingleResult());
        exigirUma(central.createNativeQuery("""
                INSERT INTO tenant_guarda_operacao_administrativa (tenant_id, manutencao_id) VALUES (:tenant, :operacao)
                """).setParameter("tenant", pedido.tenant()).setParameter("operacao", operacao).executeUpdate());
        exigirUma(central.createNativeQuery("""
                INSERT INTO tenant_manutencao_evento (operacao_id, revisao_operacao, geracao_posse, ator_id, evento, etapa)
                VALUES (:operacao, 1, 0, :ator, 'ADMITIDA', 'PREFLIGHT')
                """).setParameter("operacao", operacao).setParameter("ator", ator).executeUpdate());
        return new Admissao(Resultado.ADMITIDA, operacao);
    }

    private boolean localizacaoVigente(Pedido pedido, long id) {
        boolean origemLocal = pedido.origem() == id;
        return central.createNativeQuery("""
                SELECT l.id FROM localizacao_banco_tenant l JOIN servidor_banco s ON s.id = l.servidor_banco_id
                WHERE l.tenant_id = :tenant AND l.id = :id AND l.revisao_catalogo = :rev
                  AND s.revisao_catalogo = :revServidor AND s.estado_servidor = 'ATIVO'
                  AND l.estado_localizacao = :estado
                FOR UPDATE
                """).setParameter("tenant", pedido.tenant()).setParameter("id", id)
                .setParameter("rev", origemLocal ? pedido.revisaoOrigem() : pedido.revisaoDestino())
                .setParameter("revServidor", origemLocal ? pedido.revisaoServidorOrigem() : pedido.revisaoServidorDestino())
                .setParameter("estado", origemLocal ? "PRONTA" : "PREPARANDO").getSingleResultOrNull() != null;
    }

    private static boolean suspenso(Object[] tenant, Pedido pedido) {
        return "SUSPENSO".equals(tenant[0]) && (Boolean.FALSE.equals(tenant[1])
                || tenant[1] instanceof Number numero && numero.intValue() == 0)
                && numero(tenant[2]) == pedido.revisaoTenant() && tenant[3] != null && numero(tenant[3]) == pedido.origem();
    }

    private static boolean equivale(Object[] anterior, Pedido pedido, long ator) {
        return numero(anterior[1]) == ator && numero(anterior[2]) == pedido.origem() && numero(anterior[3]) == pedido.destino()
                && pedido.versaoOrigem().equals(anterior[4]) && pedido.versaoBackup().equals(anterior[5])
                && pedido.versaoPretendida().equals(anterior[6])
                && Arrays.equals(java.util.HexFormat.of().parseHex(pedido.manifestoSha256()), (byte[]) anterior[7])
                && numero(anterior[8]) == pedido.revisaoTenant() && numero(anterior[9]) == pedido.revisaoOrigem()
                && numero(anterior[10]) == pedido.revisaoDestino()
                && numero(anterior[11]) == pedido.revisaoServidorOrigem()
                && numero(anterior[12]) == pedido.revisaoServidorDestino()
                && pedido.prazoUtc().equals(anterior[13] instanceof java.sql.Timestamp timestamp
                    ? timestamp.toLocalDateTime() : anterior[13]);
    }

    private static long numero(Object valor) {
        return ((Number) valor).longValue();
    }

    private static void exigirUma(int linhas) {
        if (linhas != 1) {
            throw new IllegalStateException("Admissao de manutencao nao confirmada.");
        }
    }

    public enum Tipo { EVOLUCAO, RECUPERACAO }
    public enum Resultado { ADMITIDA, JA_ADMITIDA, CONFLITO, INELEGIVEL }
    public record Admissao(Resultado resultado, Long operacao) {
    }

    public record Pedido(long tenant, long origem, long destino, Tipo tipo, String idempotencia, String versaoOrigem,
            String versaoBackup, String versaoPretendida, String manifestoSha256, long revisaoTenant,
            long revisaoOrigem, long revisaoDestino, long revisaoServidorOrigem, long revisaoServidorDestino,
            LocalDateTime prazoUtc) {
        public Pedido {
            if (tenant <= 0 || origem <= 0 || destino <= 0 || tipo == null || (tipo == Tipo.EVOLUCAO) != (origem == destino)
                    || revisaoTenant <= 0 || revisaoOrigem <= 0 || revisaoDestino <= 0 || revisaoServidorOrigem <= 0
                    || revisaoServidorDestino <= 0 || prazoUtc == null || prazoUtc.getNano() % 1000 != 0
                    || idempotencia == null || !idempotencia.matches("[A-Za-z0-9._-]{1,128}")
                    || manifestoSha256 == null || !manifestoSha256.matches("[0-9a-f]{64}")
                    || !versaoValida(versaoOrigem) || !versaoValida(versaoBackup) || !versaoValida(versaoPretendida)
                    || (origem == destino && (revisaoOrigem != revisaoDestino || revisaoServidorOrigem != revisaoServidorDestino))) {
                throw new IllegalArgumentException("Pedido de manutencao invalido.");
            }
        }

        private static boolean versaoValida(String valor) {
            return valor != null && valor.length() <= 50 && valor.matches("[0-9]+([._][0-9]+)*");
        }
    }
}
