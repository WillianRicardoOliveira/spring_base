package com.empresa.erp.domain.plataforma.tenant.service;

import static org.junit.jupiter.api.Assertions.*;
import static com.empresa.erp.domain.plataforma.tenant.service.PoliticaRetencaoAuditoriaTenant.*;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import org.junit.jupiter.api.Test;

class PoliticaRetencaoAuditoriaTenantTest {
    @Test
    void preservaCopiasENaoAutorizaDescarteAoVencerPrazo() {
        var classe = new Classe(AutorizacaoConsultaAuditoriaTenant.Trilha.MANUTENCAO, Meio.BACKUP);
        var inicio = Instant.parse("2026-01-01T00:00:00Z");
        var agora = inicio.plusSeconds(2);
        var politica = Map.of(classe, new PrazoAprovado(Duration.ofSeconds(1), false));
        assertEquals(Resultado.PRESERVACAO_OBRIGATORIA,
                avaliar(politica, classe, inicio, null, agora, true, Preservacao.ATIVA));
        assertEquals(Resultado.POLITICA_INCOMPLETA,
                avaliar(politica, classe, inicio, null, agora, false, Preservacao.AUSENCIA_COMPROVADA));
        assertEquals(Resultado.POLITICA_INCOMPLETA,
                avaliar(Map.of(), classe, inicio, null, agora, true, Preservacao.AUSENCIA_COMPROVADA));
        assertEquals(Resultado.POLITICA_INCOMPLETA,
                avaliar(politica, classe, inicio, null, agora, true, Preservacao.INDETERMINADA));
        assertEquals(Resultado.PRAZO_VIGENTE,
                avaliar(politica, classe, inicio, null, inicio, true, Preservacao.AUSENCIA_COMPROVADA));
        assertEquals(Resultado.EXIGE_AUTORIZACAO,
                avaliar(politica, classe, inicio, null, agora, true, Preservacao.AUSENCIA_COMPROVADA));
    }

    @Test
    void exigeSeisMesesCalendarioParaAcessoAplicacao() {
        var classe = new Classe(AutorizacaoConsultaAuditoriaTenant.Trilha.SEGURANCA, Meio.PRIMARIO,
                CategoriaRegistro.ACESSO_APLICACAO_MCI);
        var inicio = Instant.parse("2026-01-31T00:00:00Z");
        var limiteLegal = inicio.atZone(ZoneOffset.UTC).plusMonths(6).toInstant();
        var prazoLegal = Duration.between(inicio, limiteLegal);
        var elegivel = Preservacao.AUSENCIA_COMPROVADA;

        assertEquals(Resultado.EXIGE_AUTORIZACAO,
                avaliar(Map.of(classe, new PrazoAprovado(prazoLegal, false)), classe, inicio, null,
                        limiteLegal, true, elegivel));
        assertEquals(Resultado.POLITICA_INCOMPLETA,
                avaliar(Map.of(classe, new PrazoAprovado(prazoLegal.minusSeconds(1), false)), classe, inicio, null,
                        limiteLegal, true, elegivel));
        assertEquals(Resultado.POLITICA_INCOMPLETA,
                avaliar(Map.of(classe, new PrazoAprovado(prazoLegal, true)), classe, inicio,
                        inicio.plusSeconds(1), limiteLegal, true, elegivel));
    }

    @Test
    void exigeCincoAnosCalendarioParaRegistroDeIncidentePessoal() {
        var classe = new Classe(AutorizacaoConsultaAuditoriaTenant.Trilha.SEGURANCA, Meio.ARQUIVO,
                CategoriaRegistro.INCIDENTE_DADOS_PESSOAIS_ANPD);
        var inicio = Instant.parse("2024-02-29T00:00:00Z");
        var limiteLegal = inicio.atZone(ZoneOffset.UTC).plusYears(5).toInstant();
        var prazoLegal = Duration.between(inicio, limiteLegal);
        var elegivel = Preservacao.AUSENCIA_COMPROVADA;

        assertEquals(Resultado.EXIGE_AUTORIZACAO,
                avaliar(Map.of(classe, new PrazoAprovado(prazoLegal, false)), classe, inicio, null,
                        limiteLegal, true, elegivel));
        assertEquals(Resultado.POLITICA_INCOMPLETA,
                avaliar(Map.of(classe, new PrazoAprovado(prazoLegal.minusSeconds(1), false)), classe, inicio, null,
                        limiteLegal, true, elegivel));
        assertEquals(Resultado.POLITICA_INCOMPLETA,
                avaliar(Map.of(classe, new PrazoAprovado(prazoLegal, true)), classe, inicio,
                        inicio.plusSeconds(1), limiteLegal, true, elegivel));
    }
}
