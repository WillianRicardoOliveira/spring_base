package com.empresa.erp.domain.plataforma.tenant.service;

import java.time.Instant;
import java.util.UUID;

/** Condições do domínio. A futura persistência deve avaliá-las atomicamente usando o relógio MySQL. */
public final class ControlePosseManutencaoTenant {

    private ControlePosseManutencaoTenant() {
    }

    static boolean podeAdquirir(Estado atual, long revisaoEsperada, Instant agora) {
        return atual != null && agora != null && atual.revisao() == revisaoEsperada
                && atual.situacao() == Situacao.PENDENTE && atual.prazoExecucao().isAfter(agora);
    }

    static boolean aceitaCheckpoint(Estado atual, Posse alegada, Instant agora) {
        return atual != null && alegada != null && agora != null && atual.situacao() == Situacao.EM_EXECUCAO
                && alegada.equals(atual.posse()) && atual.revisao() == alegada.revisao()
                && atual.prazoExecucao().isAfter(agora) && alegada.expiraEm().isAfter(agora);
    }

    static boolean podeRenovar(Estado atual, Posse alegada, Instant agora, Instant novaExpiracao) {
        return aceitaCheckpoint(atual, alegada, agora) && novaExpiracao != null
                && novaExpiracao.isAfter(alegada.expiraEm()) && !novaExpiracao.isAfter(atual.prazoExecucao());
    }

    static boolean exigeReconciliacao(Estado atual, Instant agora) {
        return atual != null && agora != null && atual.situacao() == Situacao.EM_EXECUCAO
                && (!atual.posse().expiraEm().isAfter(agora) || !atual.prazoExecucao().isAfter(agora));
    }

    public record Estado(long revisao, Situacao situacao, Instant prazoExecucao, Posse posse) {
        public Estado {
            if (revisao <= 0 || situacao == null || prazoExecucao == null
                    || ((situacao == Situacao.EM_EXECUCAO) != (posse != null))
                    || (posse != null && (posse.revisao() != revisao || posse.expiraEm().isAfter(prazoExecucao)))) {
                throw new IllegalArgumentException("Estado de manutencao invalido.");
            }
        }
    }

    public record Posse(long operacao, long revisao, long geracao, UUID executor, String etapa, Instant expiraEm) {
        public Posse {
            if (operacao <= 0 || revisao <= 0 || geracao <= 0 || executor == null || expiraEm == null
                    || etapa == null || !etapa.matches("[A-Z_]{1,24}")) {
                throw new IllegalArgumentException("Posse de manutencao invalida.");
            }
        }
    }

    public enum Situacao { PENDENTE, EM_EXECUCAO, RECONCILIACAO, CONCLUIDA, CANCELADA }
}
