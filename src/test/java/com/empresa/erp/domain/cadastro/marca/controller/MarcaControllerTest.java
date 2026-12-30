package com.empresa.erp.domain.cadastro.marca.controller;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDateTime;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableHandlerMethodArgumentResolver;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import com.empresa.erp.core.exception.TratarErros;
import com.empresa.erp.domain.base.model.StatusEnum;
import com.empresa.erp.domain.base.record.AuditoriaRecord;
import com.empresa.erp.domain.cadastro.marca.record.DetalheMarcaRecord;
import com.empresa.erp.domain.cadastro.marca.record.ListaMarcaRecord;
import com.empresa.erp.domain.cadastro.marca.record.MarcaRecord;
import com.empresa.erp.domain.cadastro.marca.service.MarcaService;

/**
 * Verifica contratos HTTP e permissões por método com serviço simulado, sem os filtros de autenticação da aplicação.
 */
@org.junit.jupiter.api.Tag("integracao-interna")
class MarcaControllerTest {

    private AnnotationConfigApplicationContext contexto;
    private MarcaService service;
    private MockMvc mvc;

    @Configuration
    @EnableMethodSecurity
    static class Config {

        @Bean
        MarcaService marcaService() {
            return mock(MarcaService.class);
        }

        @Bean
        MarcaController marcaController(MarcaService service) {
            return new MarcaController(service);
        }
    }

    @BeforeEach
    void preparar() {
        contexto = new AnnotationConfigApplicationContext(Config.class);
        service = contexto.getBean(MarcaService.class);
        mvc = MockMvcBuilders.standaloneSetup(contexto.getBean(MarcaController.class))
                .setControllerAdvice(new TratarErros())
                .setCustomArgumentResolvers(new PageableHandlerMethodArgumentResolver())
                .build();
    }

    @AfterEach
    void limpar() {
        SecurityContextHolder.clearContext();
        if (contexto != null) {
            contexto.close();
        }
    }

    @Test
    void consultarOpcoesRejeitaPermissaoApenasDeManutencaoDeMarca() throws Exception {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(
                        "teste", "", List.of(new SimpleGrantedAuthority("CADASTRO_MARCA_LISTAR"))));

        mvc.perform(get("/cadastro/marca/opcoes"))
                .andExpect(status().isForbidden());

        verifyNoInteractions(service);
    }

    @ParameterizedTest
    @ValueSource(strings = {"CADASTRO_PRODUTO_CRIAR", "CADASTRO_PRODUTO_EDITAR"})
    void consultarOpcoesPermitePermissaoDeProdutoERetornaListaVazia(String permissao) throws Exception {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(
                        "teste", "", List.of(new SimpleGrantedAuthority(permissao))));
        when(service.listarOpcoes()).thenReturn(List.of());

        mvc.perform(get("/cadastro/marca/opcoes"))
                .andExpect(status().isOk())
                .andExpect(content().json("[]"));

        verify(service).listarOpcoes();
    }

    @Test
    void detalharRejeitaIdentificadorNaoNumericoSemChamarService() throws Exception {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(
                        "teste", "", List.of(new SimpleGrantedAuthority("CADASTRO_MARCA_DETALHAR"))));

        mvc.perform(get("/cadastro/marca/abc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.erro").value("REQUISICAO_INVALIDA"));

        verifyNoInteractions(service);
    }

    @Test
    void cadastrarRejeitaNomeEmBrancoSemChamarService() throws Exception {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(
                        "teste", "", List.of(new SimpleGrantedAuthority("CADASTRO_MARCA_CRIAR"))));

        mvc.perform(post("/cadastro/marca")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"nome\":\"   \"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.erro").value("VALIDACAO"))
                .andExpect(jsonPath("$.campos[0].campo").value("nome"));

        verifyNoInteractions(service);
    }

    @Test
    void listarExigeSituacaoSemChamarService() throws Exception {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(
                        "teste", "", List.of(new SimpleGrantedAuthority("CADASTRO_MARCA_LISTAR"))));

        mvc.perform(get("/cadastro/marca"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.erro").value("REQUISICAO_INVALIDA"));

        verifyNoInteractions(service);
    }

    @ParameterizedTest
    @EnumSource(value = StatusEnum.class, names = {"ATIVO", "INATIVO", "REMOVIDO"})
    void listarAceitaSituacaoInformadaComPaginacaoPadrao(StatusEnum situacao) throws Exception {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(
                        "teste", "", List.of(new SimpleGrantedAuthority("CADASTRO_MARCA_LISTAR"))));

        var paginacao = PageRequest.of(0, 10, Sort.by(Sort.Direction.DESC, "id"));
        var marca = new ListaMarcaRecord(3L, "Marca consultada", situacao);
        when(service.listar(paginacao, null, situacao))
                .thenReturn(new PageImpl<>(List.of(marca), paginacao, 1L));

        mvc.perform(get("/cadastro/marca").param("status", situacao.name()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].id").value(3))
                .andExpect(jsonPath("$.content[0].nome").value("Marca consultada"))
                .andExpect(jsonPath("$.content[0].status").value(situacao.name()));

        verify(service).listar(paginacao, null, situacao);
    }

    @ParameterizedTest
    @ValueSource(strings = {"CADASTRO_PRODUTO_CRIAR", "CADASTRO_PRODUTO_EDITAR"})
    void listarMarcasRejeitaPermissaoApenasDeProduto(String permissao) throws Exception {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(
                        "teste", "", List.of(new SimpleGrantedAuthority(permissao))));

        mvc.perform(get("/cadastro/marca").param("status", "ATIVO"))
                .andExpect(status().isForbidden());

        verifyNoInteractions(service);
    }

    @Test
    void cadastrarAceitaNomeComCemCaracteresERetornaDetalheELocalizacao() throws Exception {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(
                        "teste", "", List.of(new SimpleGrantedAuthority("CADASTRO_MARCA_CRIAR"))));

        String nome = "a".repeat(100);
        var instante = LocalDateTime.of(2026, 1, 2, 10, 15, 30);
        var auditoria = new AuditoriaRecord(instante, 10L, instante, 10L, null, null);
        var detalhe = new DetalheMarcaRecord(3L, nome, StatusEnum.ATIVO, auditoria);
        when(service.cadastrar(new MarcaRecord(nome))).thenReturn(detalhe);

        mvc.perform(post("/cadastro/marca")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"nome\":\"" + nome + "\"}"))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", "http://localhost/cadastro/marca/3"))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.id").value(3))
                .andExpect(jsonPath("$.nome").value(nome))
                .andExpect(jsonPath("$.status").value("ATIVO"))
                .andExpect(jsonPath("$.auditoria.criadoEm").value("2026-01-02T10:15:30"))
                .andExpect(jsonPath("$.auditoria.criadoPor").value(10))
                .andExpect(jsonPath("$.auditoria.atualizadoEm").value("2026-01-02T10:15:30"))
                .andExpect(jsonPath("$.auditoria.atualizadoPor").value(10));

        verify(service).cadastrar(new MarcaRecord(nome));
    }

    @Test
    void cadastrarRejeitaNomeAcimaDeCemCaracteresSemChamarService() throws Exception {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(
                        "teste", "", List.of(new SimpleGrantedAuthority("CADASTRO_MARCA_CRIAR"))));

        mvc.perform(post("/cadastro/marca")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"nome\":\"" + "a".repeat(101) + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.erro").value("VALIDACAO"))
                .andExpect(jsonPath("$.campos[0].campo").value("nome"));

        verifyNoInteractions(service);
    }

    @Test
    void atualizarRejeitaIdentificadorAusenteSemChamarService() throws Exception {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(
                        "teste", "", List.of(new SimpleGrantedAuthority("CADASTRO_MARCA_EDITAR"))));

        mvc.perform(put("/cadastro/marca")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"nome\":\"Marca atualizada\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.erro").value("VALIDACAO"))
                .andExpect(jsonPath("$.campos[0].campo").value("id"));

        verifyNoInteractions(service);
    }
}
