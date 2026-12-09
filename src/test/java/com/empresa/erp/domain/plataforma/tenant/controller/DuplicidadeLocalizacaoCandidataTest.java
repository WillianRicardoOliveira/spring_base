

package com.empresa.erp.domain.plataforma.tenant.controller;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.sql.SQLException;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import com.empresa.erp.domain.plataforma.tenant.service.RegistroLocalizacaoCandidataService;
import com.empresa.erp.domain.plataforma.tenant.service.RegistroLocalizacaoCandidataService.Resultado;

class DuplicidadeLocalizacaoCandidataTest {
    private static final RegistroLocalizacaoCandidataController.Dados DADOS =
            new RegistroLocalizacaoCandidataController.Dados(3L, "erp_dpt_p03_a", "ref-a", "20");

    @Test
    void somenteDuplicidadeDaChaveDeDestinoAdmiteReleitura() {
        assertTrue(RegistroLocalizacaoCandidataController.duplicidadeDoDestino(duplicidade()));
        assertFalse(RegistroLocalizacaoCandidataController.duplicidadeDoDestino(
                new SQLException("Duplicate entry for key 'uk_outra'", "23000", 1062)));
        assertFalse(RegistroLocalizacaoCandidataController.duplicidadeDoDestino(
                new SQLException("Deadlock", "40001", 1213)));
    }

    @Test
    void duplicidadeRelidaEmChamadaSeparadaNaoRedisparaRegistro() {
        var servico = mock(RegistroLocalizacaoCandidataService.class);
        when(servico.registrar(1, 3, "erp_dpt_p03_a", "ref-a", "20")).thenThrow(duplicidade());
        when(servico.reler(1, 3, "erp_dpt_p03_a", "ref-a", "20")).thenReturn(new Resultado(9L, false));
        var resposta = new RegistroLocalizacaoCandidataController(servico).registrar(1, DADOS);
        assertEquals(HttpStatus.OK, resposta.getStatusCode());
        assertEquals(9L, resposta.getBody().localizacaoId());
        verify(servico).registrar(1, 3, "erp_dpt_p03_a", "ref-a", "20");
        verify(servico).reler(1, 3, "erp_dpt_p03_a", "ref-a", "20");
        verifyNoMoreInteractions(servico);
    }

    @Test
    void deadlockPropagaSemReleituraOuNovoDespacho() {
        var servico = mock(RegistroLocalizacaoCandidataService.class);
        var deadlock = new RuntimeException(new SQLException("Deadlock", "40001", 1213));
        when(servico.registrar(1, 3, "erp_dpt_p03_a", "ref-a", "20")).thenThrow(deadlock);
        assertSame(deadlock, assertThrows(RuntimeException.class,
                () -> new RegistroLocalizacaoCandidataController(servico).registrar(1, DADOS)));
        verify(servico).registrar(1, 3, "erp_dpt_p03_a", "ref-a", "20");
        verifyNoMoreInteractions(servico);
    }

    private static RuntimeException duplicidade() {
        return new RuntimeException(new SQLException(
                "Duplicate entry '1-a' for key 'localizacao_banco_tenant.uk_localizacao_servidor_banco'", "23000", 1062));
    }
}

