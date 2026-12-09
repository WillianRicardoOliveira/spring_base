package com.empresa.erp.domain.plataforma.tenant.service;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;

import com.empresa.erp.domain.plataforma.tenant.service.AutorizacaoConsultaAuditoriaTenant.Trilha;

final class PoliticaRetencaoAuditoriaTenant {
    enum Preservacao { ATIVA, AUSENCIA_COMPROVADA, INDETERMINADA }
    enum Meio { PRIMARIO, BACKUP, ARQUIVO, COPIA }
    enum Resultado { PRESERVACAO_OBRIGATORIA, POLITICA_INCOMPLETA, PRAZO_VIGENTE, EXIGE_AUTORIZACAO }

    record Classe(Trilha trilha, Meio meio) {}
    record PrazoAprovado(Duration duracao, boolean marcoAlternativo) {
        PrazoAprovado {
            if (duracao == null || duracao.isZero() || duracao.isNegative()) {
                throw new IllegalArgumentException("Prazo de retencao invalido.");
            }
        }
    }

    static Resultado avaliar(Map<Classe, PrazoAprovado> politicas, Classe classe, Instant ocorrido,
            Instant marcoAlternativo, Instant agora, boolean inventarioConfirmado, Preservacao preservacao) {
        if (preservacao == Preservacao.ATIVA) {
            return Resultado.PRESERVACAO_OBRIGATORIA;
        }
        var politica = politicas == null || classe == null ? null : politicas.get(classe);
        if (politica == null || preservacao != Preservacao.AUSENCIA_COMPROVADA || !inventarioConfirmado || ocorrido == null || agora == null) {
            return Resultado.POLITICA_INCOMPLETA;
        }
        Instant marco = politica.marcoAlternativo() ? marcoAlternativo : ocorrido;
        if (marco == null || marco.isBefore(ocorrido) || agora.isBefore(marco)) {
            return Resultado.POLITICA_INCOMPLETA;
        }
        return Duration.between(marco, agora).compareTo(politica.duracao()) < 0
                ? Resultado.PRAZO_VIGENTE : Resultado.EXIGE_AUTORIZACAO;
    }

    private PoliticaRetencaoAuditoriaTenant() {}
}
