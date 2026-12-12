package com.empresa.erp.domain.estoque.controller;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import com.empresa.erp.domain.estoque.model.MovimentoEstoqueModel;
import com.empresa.erp.domain.estoque.service.ConsultaEstoqueService;
import com.empresa.erp.domain.estoque.service.ConsultaEstoqueService.MovimentoHistorico;
import com.empresa.erp.domain.estoque.service.ConsultaEstoqueService.SaldoEstoque;

class ConsultaEstoqueControllerTest {

    @Test
    void retornaCodigoDaUnidadeComSaldoDecimalTextual() throws Exception {
        var service = mock(ConsultaEstoqueService.class);
        var mvc = MockMvcBuilders.standaloneSetup(new ConsultaEstoqueController(service)).build();
        when(service.consultarSaldo(12L, 13L))
                .thenReturn(new SaldoEstoque(12L, 13L, 14L, "KG", new BigDecimal("1234567890123.123456")));

        mvc.perform(get("/estoque/saldo").param("idEstabelecimento", "12").param("idProduto", "13"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.idUnidadeMedida").value(14))
                .andExpect(jsonPath("$.codigoUnidadeMedida").value("KG"))
                .andExpect(jsonPath("$.saldoFisico").isString())
                .andExpect(jsonPath("$.saldoFisico").value("1234567890123.123456"));
    }

    @Test
    void serializaIndicadorDeEntradaEstornadaComoBooleano() throws Exception {
        var service = mock(ConsultaEstoqueService.class);
        var mvc = MockMvcBuilders.standaloneSetup(new ConsultaEstoqueController(service)).build();
        var entradaEstornada = criarEntrada(30L);
        var outraEntrada = criarEntrada(29L);
        var paginacao = PageRequest.of(1, 2);
        when(service.consultarHistorico(12L, 13L, null, null, null, paginacao))
                .thenReturn(new PageImpl<>(List.of(
                        new MovimentoHistorico(entradaEstornada, true),
                        new MovimentoHistorico(outraEntrada, false)), paginacao, 4));

        mvc.perform(get("/estoque/movimentos")
                .param("idEstabelecimento", "12").param("idProduto", "13")
                .param("page", "1").param("size", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].id").value(30))
                .andExpect(jsonPath("$.content[0].entradaEstornada").isBoolean())
                .andExpect(jsonPath("$.content[0].entradaEstornada").value(true))
                .andExpect(jsonPath("$.content[1].entradaEstornada").value(false))
                .andExpect(jsonPath("$.page").value(1))
                .andExpect(jsonPath("$.totalElements").value(4));
    }

    @Test
    void repassaReferenciaEDatasAoServicoDeHistorico() throws Exception {
        var service = mock(ConsultaEstoqueService.class);
        var mvc = MockMvcBuilders.standaloneSetup(new ConsultaEstoqueController(service)).build();
        var inicio = LocalDate.of(2026, 12, 1);
        var fim = LocalDate.of(2026, 12, 11);
        when(service.consultarHistorico(12L, 13L, "NF 123", inicio, fim, PageRequest.of(0, 20)))
                .thenReturn(Page.empty());

        mvc.perform(get("/estoque/movimentos").param("idEstabelecimento", "12").param("idProduto", "13")
                .param("referencia", "NF 123").param("dataInicial", "2026-12-01").param("dataFinal", "2026-12-11"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(0));
        verify(service).consultarHistorico(12L, 13L, "NF 123", inicio, fim, PageRequest.of(0, 20));
    }

    @Test
    void rejeitaReferenciaComMaisDe160Caracteres() throws Exception {
        var service = mock(ConsultaEstoqueService.class);
        var mvc = MockMvcBuilders.standaloneSetup(new ConsultaEstoqueController(service)).build();

        mvc.perform(get("/estoque/movimentos").param("idEstabelecimento", "12").param("idProduto", "13")
                .param("referencia", "X".repeat(161)))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(service);
    }

    @Test
    void rejeitaDataForaDoFormatoIso() throws Exception {
        var service = mock(ConsultaEstoqueService.class);
        var mvc = MockMvcBuilders.standaloneSetup(new ConsultaEstoqueController(service)).build();

        mvc.perform(get("/estoque/movimentos").param("idEstabelecimento", "12").param("idProduto", "13")
                .param("dataInicial", "11/12/2026"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(service);
    }

    private MovimentoEstoqueModel criarEntrada(long id) {
        var entrada = MovimentoEstoqueModel.entrada(11L, 12L, 13L, 14L, 15L,
                new BigDecimal("1.250000"), UUID.randomUUID(), "Documento " + id);
        ReflectionTestUtils.setField(entrada, "id", id);
        return entrada;
    }
}
