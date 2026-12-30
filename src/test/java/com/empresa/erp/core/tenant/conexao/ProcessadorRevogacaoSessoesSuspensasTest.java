package com.empresa.erp.core.tenant.conexao;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.empresa.erp.core.tenant.localizacao.NomeBancoTenant;

class ProcessadorRevogacaoSessoesSuspensasTest {

    private final RevogadorSessoesSuspensasMySql revogador = mock(RevogadorSessoesSuspensasMySql.class);
    private final CheckpointRevogacaoSessoesTenant checkpoint = mock(CheckpointRevogacaoSessoesTenant.class);
    private final ProcessadorRevogacaoSessoesSuspensas processador =
            new ProcessadorRevogacaoSessoesSuspensas(revogador, checkpoint);
    private final RevogadorSessoesSuspensasMySql.Destino destino =
            new RevogadorSessoesSuspensasMySql.Destino(11, 8, new NomeBancoTenant("erpdptonboarda"),
                    UUID.fromString("00000000-0000-0000-0000-000000000011"));
    private final CheckpointRevogacaoSessoesTenant.Pendencia pendencia =
            new CheckpointRevogacaoSessoesTenant.Pendencia(new MetadadosConexaoTenant(11L, 12L, 13L,
                    "dpt-mysql.test", 63265, "erpdptonboarda", "teste-a", "11"), 8, 14, 3, 4);

    @Test
    void credencialIndisponivelELoteParcialMantemCheckpointPendenteAteRetomada() {
        var parcial = new RevogadorSessoesSuspensasMySql.Recibo(11, 8, 3, 256, false);
        var ultimo = new RevogadorSessoesSuspensasMySql.Recibo(11, 8, 3, 1, true);
        when(revogador.executarLote(destino)).thenThrow(new IllegalStateException("Revogacao indisponivel."))
                .thenReturn(parcial, ultimo);
        when(checkpoint.confirmar(ultimo, pendencia)).thenReturn(true);

        assertThrows(IllegalStateException.class, () -> processador.processarLote(destino, pendencia));
        assertEquals(ProcessadorRevogacaoSessoesSuspensas.Resultado.SESSOES_REMANESCENTES,
                processador.processarLote(destino, pendencia));
        verifyNoInteractions(checkpoint);
        assertEquals(ProcessadorRevogacaoSessoesSuspensas.Resultado.CONCLUIDO,
                processador.processarLote(destino, pendencia));
        verify(checkpoint).confirmar(ultimo, pendencia);
    }

    @Test
    void filaSeparaLinhaInvalidaDaPendenciaValida() {
        var catalogo = new CheckpointRevogacaoSessoesTenant(mock(org.springframework.context.ApplicationEventPublisher.class));
        var central = mock(jakarta.persistence.EntityManager.class);
        var query = mock(jakarta.persistence.Query.class, org.mockito.Mockito.RETURNS_SELF);
        org.springframework.test.util.ReflectionTestUtils.setField(catalogo, "central", central);
        when(central.createNativeQuery(org.mockito.ArgumentMatchers.anyString())).thenReturn(query);
        when(query.getResultList()).thenReturn(java.util.List.of(
                new Object[]{10L, 8L, 14L, 12L, 13L, "host invalido", 63265, "erpdptonboarda", "teste-a", "11", 3L, 4L},
                new Object[]{11L, 8L, 14L, 12L, 13L, "dpt-mysql.test", 63265, "erpdptonboarda", "teste-a", "11", 3L, 4L}));
        var lote = catalogo.lotePendencias(0);
        assertEquals(2, lote.size());
        assertEquals(10, lote.get(0).tenant());
        org.junit.jupiter.api.Assertions.assertNull(lote.get(0).pendencia());
        assertEquals(11, lote.get(1).tenant());
        org.junit.jupiter.api.Assertions.assertTrue(lote.get(1).pendencia().corresponde(pendencia));
    }

    @Test
    void cursorAvancaNaLinhaInvalidaEVoltaDepoisDoFimDaFila() {
        var conexoes = mock(ConexaoRevogacaoSuspensaoMySql.class);
        long inicioLote = 4L;
        var lote = new java.util.ArrayList<CheckpointRevogacaoSessoesTenant.LinhaPendencia>();
        for (long tenant = inicioLote; tenant < 11; tenant++) {
            lote.add(new CheckpointRevogacaoSessoesTenant.LinhaPendencia(tenant, null));
        }
        lote.add(new CheckpointRevogacaoSessoesTenant.LinhaPendencia(11, pendencia));
        when(checkpoint.lotePendencias(0)).thenReturn(lote);
        when(checkpoint.lotePendencias(11)).thenReturn(java.util.List.of());
        var identidades = new IdentidadesPlataforma(mock(com.zaxxer.hikari.HikariDataSource.class),
                new org.springframework.mock.env.MockEnvironment());
        var finalidade = identidades.new Finalidade(mock(javax.sql.DataSource.class),
                GrantsProvisionamentoTenant.FluxoAuditoria.REVOGACAO, "central", "servico@host", "servidor", 0);
        var acionador = new ConfiguracaoRevogacaoSuspensaoIsolada.AcionadorRevogacao(
                checkpoint, conexoes, java.time.Duration.ofSeconds(5), (item, prazo) -> true, finalidade);
        acionador.processar();
        acionador.processar();
        acionador.processar();
        var ordem = org.mockito.Mockito.inOrder(checkpoint, conexoes);
        ordem.verify(checkpoint).lotePendencias(0);
        ordem.verify(conexoes).processar(org.mockito.ArgumentMatchers.eq(pendencia), org.mockito.ArgumentMatchers.anyLong());
        ordem.verify(checkpoint).lotePendencias(11);
        ordem.verify(checkpoint).lotePendencias(0);
        ordem.verify(conexoes).processar(org.mockito.ArgumentMatchers.eq(pendencia), org.mockito.ArgumentMatchers.anyLong());
    }

    @Test
    void mesmaAtivacaoEDestinoSaoExigidosTambemNaConsultaIdempotente() {
        var eventos = mock(org.springframework.context.ApplicationEventPublisher.class);
        var catalogo = new CheckpointRevogacaoSessoesTenant(eventos);
        var central = mock(jakarta.persistence.EntityManager.class);
        var atualizar = mock(jakarta.persistence.Query.class, org.mockito.Mockito.RETURNS_SELF);
        var reler = mock(jakarta.persistence.Query.class, org.mockito.Mockito.RETURNS_SELF);
        org.springframework.test.util.ReflectionTestUtils.setField(catalogo, "central", central);
        var exigeAlvo = "a.operacao_id = :operacao";
        when(central.createNativeQuery(org.mockito.ArgumentMatchers.argThat(sql -> sql != null && sql.startsWith("UPDATE")
                && sql.contains(exigeAlvo) && sql.contains("l.estado_localizacao = 'PRONTA'")))).thenReturn(atualizar);
        when(central.createNativeQuery(org.mockito.ArgumentMatchers.argThat(sql -> sql != null && sql.startsWith("SELECT")
                && sql.contains(exigeAlvo) && sql.contains("s.estado_servidor = 'ATIVO'")))).thenReturn(reler);
        when(atualizar.executeUpdate()).thenReturn(0);
        when(reler.getSingleResultOrNull()).thenReturn(null, 11L);
        var recibo = new RevogadorSessoesSuspensasMySql.Recibo(11, 8, 3, 0, true);
        org.junit.jupiter.api.Assertions.assertFalse(catalogo.confirmar(recibo, pendencia));
        org.junit.jupiter.api.Assertions.assertTrue(catalogo.confirmar(recibo, pendencia));
        verify(atualizar, org.mockito.Mockito.times(2)).setParameter("operacao", 14L);
        verify(reler, org.mockito.Mockito.times(2)).setParameter("operacao", 14L);
        verifyNoInteractions(eventos);
    }

    @Test
    void revisaoObsoletaNaoProduzConclusao() {
        var recibo = new RevogadorSessoesSuspensasMySql.Recibo(11, 8, 3, 0, true);
        when(revogador.executarLote(destino)).thenReturn(recibo);
        when(checkpoint.confirmar(recibo, pendencia)).thenReturn(false);

        assertEquals(ProcessadorRevogacaoSessoesSuspensas.Resultado.REVISAO_OBSOLETA,
                processador.processarLote(destino, pendencia));
    }
}
