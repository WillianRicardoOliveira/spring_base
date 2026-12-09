package com.empresa.erp.domain.plataforma.tenant.service;

import java.time.Instant;
import java.util.Objects;
import java.util.Set;

/** Decisão interna. O vínculo de autoridade e escopo deve vir da plataforma. */
final class AutorizacaoConsultaAuditoriaTenant {
    enum Trilha { PROVISIONAMENTO, CICLO_VIDA, AUTORIDADES, MANUTENCAO, EXPORTACAO, SEGURANCA }
    enum Finalidade { AUDITORIA, INVESTIGACAO, INCIDENTE, OBRIGACAO }
    enum Campo { OCORRIDO_EM, EVENTO, RESULTADO, ATOR_ID, CORRELACAO }

    record Consulta(long tenant, Trilha trilha, Finalidade finalidade, Instant inicio, Instant fim,
            Set<Campo> campos, int limite) {
        Consulta {
            Objects.requireNonNull(trilha);
            Objects.requireNonNull(finalidade);
            Objects.requireNonNull(inicio);
            Objects.requireNonNull(fim);
            campos = Set.copyOf(campos);
            if (tenant <= 0 || !inicio.isBefore(fim) || inicio.getNano() % 1000 != 0 || fim.getNano() % 1000 != 0
                    || campos.isEmpty() || limite < 1 || limite > 100) {
                throw new IllegalArgumentException("Escopo de consulta invalido.");
            }
        }
    }

    record Escopo(long ator, long tenant, Trilha trilha, Finalidade finalidade, Instant inicio, Instant fim,
            Set<Campo> campos, Instant validoAte) {
        Escopo {
            campos = Set.copyOf(campos);
            Objects.requireNonNull(inicio);
            Objects.requireNonNull(fim);
            Objects.requireNonNull(validoAte);
            Objects.requireNonNull(trilha);
            Objects.requireNonNull(finalidade);
            if (ator <= 0 || tenant <= 0 || !inicio.isBefore(fim)) {
                throw new IllegalArgumentException("Autorizacao de consulta invalida.");
            }
        }
    }

    static boolean permite(long ator, boolean plataforma, boolean autoridadeVigente, boolean operador,
            Escopo escopo, Consulta consulta, Instant agora) {
        return ator > 0 && plataforma && autoridadeVigente && !operador
                && escopo != null && consulta != null && agora != null && agora.isBefore(escopo.validoAte())
                && ator == escopo.ator() && consulta.tenant() == escopo.tenant()
                && consulta.trilha() == escopo.trilha() && consulta.finalidade() == escopo.finalidade()
                && !consulta.inicio().isBefore(escopo.inicio()) && !consulta.fim().isAfter(escopo.fim())
                && escopo.campos().containsAll(consulta.campos());
    }

    static final String CONSULTAR = "PLATAFORMA_AUDITORIA_CONSULTAR";
    static final String GERIR_ESCOPO = "PLATAFORMA_AUDITORIA_GERIR_ESCOPO";

    private AutorizacaoConsultaAuditoriaTenant() {}
}
