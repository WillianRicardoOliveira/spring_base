package com.empresa.erp.domain.plataforma.tenant.service;

import java.time.Duration;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.Period;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Objects;

import com.empresa.erp.domain.plataforma.tenant.service.AutorizacaoConsultaAuditoriaTenant.Trilha;

final class PoliticaRetencaoAuditoriaTenant {
    enum Preservacao { ATIVA, AUSENCIA_COMPROVADA, INDETERMINADA }
    enum Meio { PRIMARIO, BACKUP, ARQUIVO, COPIA }
    enum CategoriaRegistro { AUDITORIA_GERAL, ACESSO_APLICACAO_MCI, INCIDENTE_DADOS_PESSOAIS_ANPD }
    enum Resultado { PRESERVACAO_OBRIGATORIA, POLITICA_INCOMPLETA, PRAZO_VIGENTE, EXIGE_AUTORIZACAO }

    record Classe(Trilha trilha, Meio meio, CategoriaRegistro categoria) {
        Classe {
            Objects.requireNonNull(trilha);
            Objects.requireNonNull(meio);
            Objects.requireNonNull(categoria);
            if (categoria != CategoriaRegistro.AUDITORIA_GERAL && trilha != Trilha.SEGURANCA) {
                throw new IllegalArgumentException("Categoria legal de retencao exige trilha de seguranca.");
            }
        }

        Classe(Trilha trilha, Meio meio) {
            this(trilha, meio, CategoriaRegistro.AUDITORIA_GERAL);
        }
    }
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
        if (!prazoLegalAtendido(classe.categoria(), politica, marco)) {
            return Resultado.POLITICA_INCOMPLETA;
        }
        return Duration.between(marco, agora).compareTo(politica.duracao()) < 0
                ? Resultado.PRAZO_VIGENTE : Resultado.EXIGE_AUTORIZACAO;
    }

    private static boolean prazoLegalAtendido(CategoriaRegistro categoria, PrazoAprovado politica, Instant marco) {
        Period minimo = switch (categoria) {
            case AUDITORIA_GERAL -> null;
            case ACESSO_APLICACAO_MCI -> Period.ofMonths(6);
            case INCIDENTE_DADOS_PESSOAIS_ANPD -> Period.ofYears(5);
        };
        if (minimo == null) {
            return true;
        }
        if (politica.marcoAlternativo()) {
            return false;
        }
        try {
            Instant limiteLegal = marco.atZone(ZoneOffset.UTC).plus(minimo).toInstant();
            Instant limiteConfigurado = marco.plus(politica.duracao());
            return !limiteConfigurado.isBefore(limiteLegal);
        } catch (DateTimeException | ArithmeticException invalido) {
            return false;
        }
    }

    private PoliticaRetencaoAuditoriaTenant() {}
}
