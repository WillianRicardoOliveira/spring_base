package com.empresa.erp.domain.plataforma.tenant.service;

import java.nio.ByteBuffer;
import java.util.Map;
import java.util.UUID;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.empresa.erp.core.tenant.contexto.ContextoOrigemPersistencia;
import com.empresa.erp.domain.plataforma.tenant.service.AutorizacaoConsultaAuditoriaTenant.Trilha;
import com.empresa.erp.domain.plataforma.tenant.service.EvidenciaInventarioRetencaoAuditoriaTenantPort.Alvo;
import com.empresa.erp.domain.plataforma.tenant.service.EvidenciaInventarioRetencaoAuditoriaTenantPort.Evidencia;
import com.empresa.erp.domain.plataforma.tenant.service.PoliticaRetencaoAuditoriaTenant.Preservacao;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;

@Service
@Transactional(transactionManager = "plataformaTransactionManager", timeout = 5)
public class RegistroPreservacaoAuditoriaTenant {
    static final String ABRIR = "PLATAFORMA_AUDITORIA_PRESERVACAO_ABRIR";
    static final String LIBERAR = "PLATAFORMA_AUDITORIA_PRESERVACAO_LIBERAR";

    enum Motivo { INVESTIGACAO, INCIDENTE, AUDITORIA, OBRIGACAO }

    private final ContextoOrigemPersistencia origem;
    private final Map<PoliticaRetencaoAuditoriaTenant.Classe, PoliticaRetencaoAuditoriaTenant.PrazoAprovado>
            politicasRetencao;
    private final ObjectProvider<EvidenciaInventarioRetencaoAuditoriaTenantPort> evidenciasRetencao;
    @PersistenceContext(unitName = "plataforma")
    private EntityManager central;

    public RegistroPreservacaoAuditoriaTenant(ContextoOrigemPersistencia origem,
            @Qualifier("politicasRetencaoAuditoriaTenant") Map<PoliticaRetencaoAuditoriaTenant.Classe,
                    PoliticaRetencaoAuditoriaTenant.PrazoAprovado> politicasRetencao,
            ObjectProvider<EvidenciaInventarioRetencaoAuditoriaTenantPort> evidenciasRetencao) {
        this.origem = origem;
        this.politicasRetencao = Map.copyOf(politicasRetencao);
        this.evidenciasRetencao = evidenciasRetencao;
    }

    boolean abrir(UUID id, long tenant, Trilha trilha, Motivo motivo, UUID referencia) {
        if (id == null || trilha == null || motivo == null || referencia == null || !bloquearTenant(tenant)) {
            return false;
        }
        long ator = OperadorCatalogoTenant.exigir(origem, central, ABRIR);
        return gravar(id, tenant, trilha, ator, null, motivo.name(), referencia);
    }

    boolean liberar(UUID id, long tenant, Trilha trilha, UUID abertura, UUID referencia) {
        if (id == null || trilha == null || abertura == null || id.equals(abertura)
                || referencia == null || !bloquearTenant(tenant)) {
            return false;
        }
        long ator = OperadorCatalogoTenant.exigir(origem, central, LIBERAR);
        Number solicitante = (Number) central.createNativeQuery("""
                SELECT ator_id FROM tenant_auditoria_preservacao_evento
                WHERE id = :abertura AND tenant_id = :tenant AND trilha = :trilha AND acao = 'ABERTURA'
                FOR SHARE
                """).setParameter("abertura", bytes(abertura)).setParameter("tenant", tenant)
                .setParameter("trilha", trilha.name()).getSingleResultOrNull();
        if (solicitante == null || solicitante.longValue() == ator) {
            return false;
        }
        return gravar(id, tenant, trilha, ator, abertura, "LIBERACAO_AUTORIZADA", referencia);
    }

    /** Ausência no banco restaurável não comprova que nenhuma ordem está ativa. */
    Preservacao consultarContencaoLocal(long tenant, Trilha trilha) {
        OperadorCatalogoTenant.exigir(origem, central, ABRIR);
        if (tenant <= 0 || trilha == null) {
            return Preservacao.INDETERMINADA;
        }
        boolean ordemAtiva = central.createNativeQuery("""
                SELECT abertura.id FROM tenant_auditoria_preservacao_evento abertura
                WHERE abertura.tenant_id = :tenant AND abertura.trilha = :trilha
                  AND abertura.acao = 'ABERTURA'
                  AND NOT EXISTS (SELECT 1 FROM tenant_auditoria_preservacao_evento liberacao
                      WHERE liberacao.abertura_id = abertura.id AND liberacao.acao = 'LIBERACAO')
                """).setParameter("tenant", tenant).setParameter("trilha", trilha.name())
                .setMaxResults(1).getSingleResultOrNull() != null;
        return avaliarOrdens(false, ordemAtiva);
    }

    PoliticaRetencaoAuditoriaTenant.Resultado avaliarRetencao(long tenant, PoliticaRetencaoAuditoriaTenant.Classe classe,
            java.time.Instant ocorrido, java.time.Instant marcoAlternativo, java.time.Instant agora) {
        if (tenant <= 0 || classe == null || classe.trilha() == null || classe.meio() == null) {
            return PoliticaRetencaoAuditoriaTenant.Resultado.POLITICA_INCOMPLETA;
        }
        Preservacao local = consultarContencaoLocal(tenant, classe.trilha());
        if (local == Preservacao.ATIVA) {
            return PoliticaRetencaoAuditoriaTenant.Resultado.PRESERVACAO_OBRIGATORIA;
        }
        EvidenciaInventarioRetencaoAuditoriaTenantPort fonte = evidenciasRetencao.getIfAvailable();
        if (fonte == null) {
            return PoliticaRetencaoAuditoriaTenant.Resultado.POLITICA_INCOMPLETA;
        }
        Alvo alvo = new Alvo(tenant, classe);
        Evidencia evidencia = fonte.verificar(alvo);
        if (evidencia == null || !alvo.equals(evidencia.alvo())) {
            return PoliticaRetencaoAuditoriaTenant.Resultado.POLITICA_INCOMPLETA;
        }
        return PoliticaRetencaoAuditoriaTenant.avaliar(politicasRetencao, classe, ocorrido, marcoAlternativo, agora,
                evidencia.inventarioCompleto(), evidencia.preservacao());
    }

    static Preservacao avaliarOrdens(boolean inventarioCompletoAutenticado, boolean ordemAtiva) {
        if (ordemAtiva) {
            return Preservacao.ATIVA;
        }
        return inventarioCompletoAutenticado ? Preservacao.AUSENCIA_COMPROVADA : Preservacao.INDETERMINADA;
    }

    private boolean gravar(UUID id, long tenant, Trilha trilha, long ator, UUID abertura, String motivo,
            UUID referencia) {
        String acao = abertura == null ? "ABERTURA" : "LIBERACAO";
        if (central.createNativeQuery("""
                SELECT id FROM tenant_auditoria_preservacao_evento
                WHERE id = :id AND tenant_id = :tenant AND trilha = :trilha AND ator_id = :ator
                  AND acao = :acao AND abertura_id <=> :abertura AND motivo = :motivo
                  AND referencia_decisao = :referencia
                """).setParameter("id", bytes(id)).setParameter("tenant", tenant).setParameter("trilha", trilha.name())
                .setParameter("ator", ator).setParameter("acao", acao).setParameter("abertura", bytes(abertura))
                .setParameter("motivo", motivo).setParameter("referencia", bytes(referencia))
                .getSingleResultOrNull() != null) {
            return true;
        }
        if (central.createNativeQuery("""
                SELECT id FROM tenant_auditoria_preservacao_evento
                WHERE id = :id OR abertura_id = :abertura FOR SHARE
                """).setParameter("id", bytes(id)).setParameter("abertura", bytes(abertura))
                .setMaxResults(1).getSingleResultOrNull() != null) {
            return false;
        }
        return central.createNativeQuery("""
                INSERT INTO tenant_auditoria_preservacao_evento
                    (id, tenant_id, trilha, ator_id, acao, abertura_id, abertura_acao, motivo, referencia_decisao)
                VALUES (:id, :tenant, :trilha, :ator, :acao, :abertura, :aberturaAcao, :motivo, :referencia)
                """).setParameter("id", bytes(id)).setParameter("tenant", tenant).setParameter("trilha", trilha.name())
                .setParameter("ator", ator).setParameter("acao", acao).setParameter("abertura", bytes(abertura))
                .setParameter("aberturaAcao", abertura == null ? null : "ABERTURA").setParameter("motivo", motivo)
                .setParameter("referencia", bytes(referencia)).executeUpdate() == 1;
    }

    private boolean bloquearTenant(long tenant) {
        return tenant > 0 && central.createNativeQuery("SELECT id FROM tenant WHERE id = :tenant FOR UPDATE")
                .setParameter("tenant", tenant).getSingleResultOrNull() != null;
    }

    private static byte[] bytes(UUID id) {
        return id == null ? null
                : ByteBuffer.allocate(16).putLong(id.getMostSignificantBits()).putLong(id.getLeastSignificantBits()).array();
    }
}
