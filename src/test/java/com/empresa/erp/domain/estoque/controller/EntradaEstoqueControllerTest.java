package com.empresa.erp.domain.estoque.controller;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import com.empresa.erp.core.exception.TratarErros;
import com.empresa.erp.domain.estoque.model.MovimentoEstoqueModel;
import com.empresa.erp.domain.estoque.service.EntradaEstoqueService;
import com.empresa.erp.domain.estoque.service.EntradaEstoqueService.EstabelecimentoParaEntrada;
import com.empresa.erp.domain.estoque.service.EntradaEstoqueService.ProdutoParaEntrada;

@org.junit.jupiter.api.Tag("integracao-interna")
class EntradaEstoqueControllerTest {

    private static final UUID CHAVE = UUID.fromString("81566c33-e0da-4bfe-a6c3-844d3dd6cf4d");
    private static final BigDecimal QUANTIDADE = new BigDecimal("10.125000");
    private static final String REFERENCIA = "Recebimento 27";

    private AnnotationConfigApplicationContext contexto;
    private EntradaEstoqueService service;
    private MockMvc mvc;

    @Configuration
    @EnableMethodSecurity
    static class Config {
        @Bean
        EntradaEstoqueService entradaEstoqueService() {
            return mock(EntradaEstoqueService.class);
        }

        @Bean
        EntradaEstoqueController entradaEstoqueController(EntradaEstoqueService service) {
            return new EntradaEstoqueController(service);
        }
    }

    @BeforeEach
    void preparar() {
        contexto = new AnnotationConfigApplicationContext(Config.class);
        service = contexto.getBean(EntradaEstoqueService.class);
        mvc = MockMvcBuilders.standaloneSetup(contexto.getBean(EntradaEstoqueController.class))
                .setControllerAdvice(new TratarErros())
                .build();
        SecurityContextHolder.getContext().setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated("operador", null, List.of()));
    }

    @AfterEach
    void limpar() {
        SecurityContextHolder.clearContext();
        contexto.close();
    }

    @Test
    void retornaEstabelecimentosAutorizados() throws Exception {
        when(service.listarEstabelecimentos()).thenReturn(List.of(new EstabelecimentoParaEntrada(12L, "Matriz")));

        mvc.perform(get("/estoque/entradas/estabelecimentos"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(12))
                .andExpect(jsonPath("$[0].nome").value("Matriz"));
    }

    @Test
    void retornaPaginaDeProdutosComCodigoTextual() throws Exception {
        var paginacao = PageRequest.of(0, 20, Sort.by("nome", "id"));
        var produto = new ProdutoParaEntrada(13L, "9007199254740993", "Motor", "UN");
        when(service.pesquisarProdutos(12L, "Motor", paginacao))
                .thenReturn(new PageImpl<>(List.of(produto), paginacao, 1));

        mvc.perform(get("/estoque/entradas/produtos").param("idEstabelecimento", "12").param("filtro", "Motor"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].id").value(13))
                .andExpect(jsonPath("$.content[0].codigo").isString())
                .andExpect(jsonPath("$.content[0].codigo").value("9007199254740993"))
                .andExpect(jsonPath("$.content[0].codigoUnidadeMedida").value("UN"))
                .andExpect(jsonPath("$.totalElements").value(1));
    }

    @Test
    void rejeitaParametrosInvalidosNaBuscaDeProdutos() throws Exception {
        mvc.perform(get("/estoque/entradas/produtos").param("idEstabelecimento", "0"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/estoque/entradas/produtos").param("idEstabelecimento", "12").param("size", "101"))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(service);
    }

    @Test
    void retornaMovimentoConfirmadoComQuantidadeDecimalTextual() throws Exception {
        var movimento = MovimentoEstoqueModel.entrada(11L, 12L, 13L, 14L, 15L, QUANTIDADE, CHAVE, REFERENCIA);
        ReflectionTestUtils.setField(movimento, "id", 7L);
        when(service.registrar(12L, 13L, QUANTIDADE, CHAVE, REFERENCIA)).thenReturn(movimento);

        solicitar("10.125000")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(7))
                .andExpect(jsonPath("$.idEstabelecimento").value(12))
                .andExpect(jsonPath("$.quantidade").isString())
                .andExpect(jsonPath("$.quantidade").value("10.125000"));
    }

    @Test
    void rejeitaQuantidadeComMaisDeSeisCasasDecimais() throws Exception {
        solicitar("10.1250001").andExpect(status().isBadRequest());

        verifyNoInteractions(service);
    }

    @Test
    void preservaARecusaDeAcessoAoEstabelecimento() throws Exception {
        when(service.registrar(12L, 13L, QUANTIDADE, CHAVE, REFERENCIA))
                .thenThrow(new AccessDeniedException("Acesso negado."));

        solicitar("10.125000").andExpect(status().isForbidden());
    }

    @Test
    void preservaOConflitoDeIdempotencia() throws Exception {
        when(service.registrar(12L, 13L, QUANTIDADE, CHAVE, REFERENCIA))
                .thenThrow(new DataIntegrityViolationException("Chave reutilizada com dados diferentes."));

        solicitar("10.125000").andExpect(status().isConflict());
    }

    @Test
    void retornaEstornoVinculadoAEntradaOriginal() throws Exception {
        var entrada = MovimentoEstoqueModel.entrada(11L, 12L, 13L, 14L, 15L, QUANTIDADE, CHAVE, REFERENCIA);
        ReflectionTestUtils.setField(entrada, "id", 7L);
        UUID chaveEstorno = UUID.fromString("924c85bb-62d8-41d8-839d-7bc18f498057");
        var estorno = entrada.estornar(15L, chaveEstorno, "Recebimento cancelado");
        ReflectionTestUtils.setField(estorno, "id", 8L);
        when(service.estornar(7L, chaveEstorno, "Recebimento cancelado")).thenReturn(estorno);

        mvc.perform(post("/estoque/entradas/7/estorno")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"chaveIdempotencia":"%s","motivo":"Recebimento cancelado"}
                        """.formatted(chaveEstorno)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(8))
                .andExpect(jsonPath("$.idMovimentoOriginal").value(7))
                .andExpect(jsonPath("$.quantidade").value("10.125000"))
                .andExpect(jsonPath("$.motivoEstorno").value("Recebimento cancelado"));
    }

    @Test
    void rejeitaEstornoSemMotivo() throws Exception {
        mvc.perform(post("/estoque/entradas/7/estorno")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"chaveIdempotencia":"%s"}
                        """.formatted(CHAVE)))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(service);
    }

    private ResultActions solicitar(String quantidade) throws Exception {
        return mvc.perform(post("/estoque/entradas")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"idEstabelecimento":12,"idProduto":13,"quantidade":"%s",
                         "chaveIdempotencia":"%s","referenciaOrigem":"Recebimento 27"}
                        """.formatted(quantidade, CHAVE)));
    }
}
