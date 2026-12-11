package com.empresa.erp.domain.plataforma.tenant.service;

import java.time.Instant;
import java.util.Objects;

import com.empresa.erp.domain.plataforma.tenant.service.PoliticaRetencaoAuditoriaTenant.Classe;
import com.empresa.erp.domain.plataforma.tenant.service.PoliticaRetencaoAuditoriaTenant.Preservacao;

/** Fonte de evidência autenticada e vinculada ao escopo exato da avaliação de retenção. */
public interface EvidenciaInventarioRetencaoAuditoriaTenantPort {

    /** Retorna null quando não houver evidência autenticada, vigente e compatível com o alvo. */
    Evidencia verificar(Alvo alvo);

    record Alvo(long tenant, Classe classe) {
        public Alvo {
            Objects.requireNonNull(classe);
            if (tenant <= 0) {
                throw new IllegalArgumentException("Tenant do inventario de retencao invalido.");
            }
        }
    }

    record Evidencia(Alvo alvo, boolean inventarioCompleto, Preservacao preservacao,
            Instant emitidoEm, Instant expiraEm, String reciboSha256) {
        public Evidencia {
            Objects.requireNonNull(alvo);
            Objects.requireNonNull(preservacao);
            Objects.requireNonNull(emitidoEm);
            Objects.requireNonNull(expiraEm);
            if (!emitidoEm.isBefore(expiraEm)
                    || (!inventarioCompleto && preservacao == Preservacao.AUSENCIA_COMPROVADA)
                    || reciboSha256 == null || !reciboSha256.matches("[0-9a-f]{64}")) {
                throw new IllegalArgumentException("Evidencia de inventario de retencao invalida.");
            }
        }
    }
}
