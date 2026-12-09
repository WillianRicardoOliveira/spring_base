package com.empresa.erp.domain.plataforma.tenant.service;

import static org.junit.jupiter.api.Assertions.*;
import static com.empresa.erp.domain.plataforma.tenant.service.AutorizacaoConsultaAuditoriaTenantTest.*;

import java.util.List;
import java.util.ArrayList;
import org.junit.jupiter.api.Test;

class RegistroConsultaAuditoriaTenantTest {
    @Test
    void confirmaAuditoriaAntesDaLeitura() {
        var ordem = new ArrayList<String>();
        var resultado = RegistroConsultaAuditoriaTenant.ler(java.util.UUID.randomUUID(), 3, true, true, false,
                ESCOPO, CONSULTA, INICIO,
                evento -> {
                    assertEquals(4, evento.mascara());
                    ordem.add(evento.resultado().name());
                    return true;
                }, consulta -> {
                    ordem.add("leitura");
                    assertEquals(CONSULTA, consulta);
                    return List.of("resultado");
                });
        assertEquals(List.of("resultado"), resultado.orElseThrow());
        assertEquals(List.of("AUTORIZADA", "leitura", "RESPOSTA_PREPARADA"), ordem);
    }

    @Test
    void negaOperadorERegistraSemUsarTenantNaoAutorizado() {
        assertTrue(RegistroConsultaAuditoriaTenant.ler(3, true, true, true, ESCOPO, CONSULTA, INICIO,
                evento -> {
                    assertEquals(RegistroConsultaAuditoriaTenant.Resultado.NEGADA, evento.resultado());
                    assertNull(evento.tenant());
                    assertNull(evento.concessao());
                    assertNull(evento.trilha());
                    assertNull(evento.finalidade());
                    assertNull(evento.inicio());
                    assertNull(evento.fim());
                    assertNull(evento.mascara());
                    return true;
                }, consulta -> fail("Leitura indevida.")).isEmpty());
        assertTrue(RegistroConsultaAuditoriaTenant.ler(3, true, true, false, ESCOPO, CONSULTA, INICIO,
                evento -> false, consulta -> fail("Leitura sem registro confirmado.")).isEmpty());
    }
    @Test
    void falhaNoSegundoCommitNaoEntregaPaginaNemRegistraEntregaComprovada() {
        var eventos = new ArrayList<RegistroConsultaAuditoriaTenant.Evento>();
        var retorno = RegistroConsultaAuditoriaTenant.ler(java.util.UUID.randomUUID(), 3, true, true, false,
                ESCOPO, CONSULTA, INICIO,
                evento -> {
                    eventos.add(evento);
                    return eventos.size() == 1;
                }, consulta -> List.of("resultado"));
        assertTrue(retorno.isEmpty());
        assertEquals(2, eventos.size());
        assertEquals(eventos.get(0).correlacao(), eventos.get(1).correlacao());
        assertNotEquals(eventos.get(0).id(), eventos.get(1).id());
        assertEquals(RegistroConsultaAuditoriaTenant.Resultado.RESPOSTA_PREPARADA, eventos.get(1).resultado());
    }

    @Test
    void revogacaoEntreOsDoisEventosImpedeDisponibilizacao() {
        var concessao = java.util.UUID.randomUUID();
        var eventos = new ArrayList<RegistroConsultaAuditoriaTenant.Evento>();
        var disponibilidade = RegistroConsultaAuditoriaTenant.ler(concessao, 3, true, true, false,
                ESCOPO, CONSULTA, INICIO, evento -> {
                    eventos.add(evento);
                    return evento.resultado() == RegistroConsultaAuditoriaTenant.Resultado.AUTORIZADA;
                }, consulta -> List.of("pagina"));
        assertTrue(disponibilidade.isEmpty());
        assertEquals(2, eventos.size());
        assertTrue(eventos.stream().allMatch(evento -> concessao.equals(evento.concessao())));
    }

    @Test
    void testemunhoIndisponivelImpedeAteAMaterializacaoDaPagina() {
        var concessao = java.util.UUID.randomUUID();
        assertTrue(RegistroConsultaAuditoriaTenant.ler(concessao, 3, true, true, false,
                ESCOPO, CONSULTA, INICIO, evento -> false,
                consulta -> fail("A leitura nao deve iniciar sem a primeira confirmacao.")).isEmpty());
    }
}
