package com.empresa.erp.domain.cadastro.produto.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.BeanUtils;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.domain.Page;
import org.springframework.data.web.PageableHandlerMethodArgumentResolver;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import com.empresa.erp.core.exception.TratarErros;
import com.empresa.erp.domain.base.model.StatusEnum;
import com.empresa.erp.domain.cadastro.produto.model.ProdutoModel;
import com.empresa.erp.domain.cadastro.produto.record.AtualizaProdutoRecord;
import com.empresa.erp.domain.cadastro.produto.record.DetalheProdutoRecord;
import com.empresa.erp.domain.cadastro.produto.record.ProdutoRecord;
import com.empresa.erp.domain.cadastro.produto.service.ProdutoService;
import com.empresa.erp.domain.cadastro.unidademedida.model.UnidadeMedidaModel;
import com.empresa.erp.domain.organizacao.model.OrganizacaoModel;

/**
 * Verifica contratos HTTP, validação de entrada e permissões por método,
 * com o serviço simulado e sem os filtros de autenticação da aplicação.
 */
@org.junit.jupiter.api.Tag("integracao-interna")
class ProdutoControllerTest {
    private AnnotationConfigApplicationContext contexto;
    private ProdutoService service;
    private MockMvc mvc;

    @Configuration
    @EnableMethodSecurity
    static class Config {
        @Bean ProdutoService produtoService() { return mock(ProdutoService.class); }
        @Bean ProdutoController produtoController(ProdutoService service) { return new ProdutoController(service); }
    }

    @BeforeEach
    void preparar() {
        contexto = new AnnotationConfigApplicationContext(Config.class);
        service = contexto.getBean(ProdutoService.class);
        mvc = MockMvcBuilders.standaloneSetup(contexto.getBean(ProdutoController.class))
                .setControllerAdvice(new TratarErros())
                .setCustomArgumentResolvers(new PageableHandlerMethodArgumentResolver()).build();
    }

    @AfterEach
    void limpar() {
        SecurityContextHolder.clearContext();
        contexto.close();
    }

    private void autorizar(String acao) {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                "teste", "", List.of(new SimpleGrantedAuthority("CADASTRO_PRODUTO_" + acao))));
    }

    private ProdutoModel produto() {
        var organizacao = new OrganizacaoModel("Org");
        ReflectionTestUtils.setField(organizacao, "id", 7L);

        var unidadeMedida = BeanUtils.instantiateClass(UnidadeMedidaModel.class);
        ReflectionTestUtils.setField(unidadeMedida, "id", 11L);
        ReflectionTestUtils.setField(unidadeMedida, "organizacao", organizacao);
        ReflectionTestUtils.setField(unidadeMedida, "codigo", "UN");
        ReflectionTestUtils.setField(unidadeMedida, "descricao", "Unidade");
        ReflectionTestUtils.setField(unidadeMedida, "status", StatusEnum.ATIVO);

        var produto = new ProdutoModel(
                organizacao, 9007199254740993L, "Motor", null, unidadeMedida);
        ReflectionTestUtils.setField(produto, "id", 3L);
        return produto;
    }

    @Test
    void cadastroDevolveCodigoTextualEIgnoraCamposControladosPeloServidor() throws Exception {
        autorizar("CRIAR");
        when(service.cadastrar(any())).thenReturn(produto());
        mvc.perform(post("/cadastro/produto").contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"nome":"Motor","unidadeMedida":11,"codigo":"99","idOrganizacao":99,"status":"REMOVIDO"}
                        """))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", "http://localhost/cadastro/produto/3"))
                .andExpect(jsonPath("$.codigo").value("9007199254740993"))
                .andExpect(jsonPath("$.status").value("ATIVO"))
                .andExpect(jsonPath("$.unidadeMedida").value(11));
        verify(service).cadastrar(new ProdutoRecord("Motor", null, 11L));
    }

    @Test
    void edicaoNaoRecebeCodigoOuStatusNoContrato() throws Exception {
        autorizar("EDITAR");
        when(service.atualizar(any())).thenReturn(new DetalheProdutoRecord(produto()));
        mvc.perform(put("/cadastro/produto").contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"id":3,"nome":"Motor","descricao":null,"unidadeMedida":11,"codigo":"99","status":"REMOVIDO"}
                        """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.codigo").value("9007199254740993"))
                .andExpect(jsonPath("$.unidadeMedida").value(11));
        verify(service).atualizar(new AtualizaProdutoRecord(3L, "Motor", null, 11L));
    }

    @Test
    void validaCamposObrigatoriosELimitesNosDoisContratos() throws Exception {
        autorizar("CRIAR");
        for (String body : List.of(
                "{\"unidadeMedida\":11}",
                "{\"nome\":\" \",\"unidadeMedida\":11}",
                "{\"nome\":\"" + "a".repeat(101) + "\",\"unidadeMedida\":11}",
                "{\"nome\":\"Motor\",\"descricao\":\"" + "a".repeat(251) + "\",\"unidadeMedida\":11}",
                "{\"nome\":\"Motor\"}",
                "{\"nome\":\"Motor\",\"unidadeMedida\":0}",
                "{\"nome\":\"Motor\",\"unidadeMedida\":-1}")) {
            mvc.perform(post("/cadastro/produto").contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.erro").value("VALIDACAO"));
        }

        autorizar("EDITAR");
        for (String body : List.of(
                "{\"id\":3,\"unidadeMedida\":11}",
                "{\"id\":3,\"nome\":\" \",\"unidadeMedida\":11}",
                "{\"id\":3,\"nome\":\"" + "a".repeat(101) + "\",\"unidadeMedida\":11}",
                "{\"id\":3,\"nome\":\"Motor\",\"descricao\":\"" + "a".repeat(251) + "\",\"unidadeMedida\":11}",
                "{\"id\":3,\"nome\":\"Motor\"}",
                "{\"id\":3,\"nome\":\"Motor\",\"unidadeMedida\":0}",
                "{\"id\":3,\"nome\":\"Motor\",\"unidadeMedida\":-1}")) {
            mvc.perform(put("/cadastro/produto").contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.erro").value("VALIDACAO"));
        }

        verifyNoInteractions(service);
    }

    @Test
    void aceitaLimitesExatos() throws Exception {
        autorizar("CRIAR");
        when(service.cadastrar(any())).thenReturn(produto());
        mvc.perform(post("/cadastro/produto").contentType(MediaType.APPLICATION_JSON)
                .content("{\"nome\":\"" + "a".repeat(100) + "\",\"descricao\":\""
                        + "a".repeat(250) + "\",\"unidadeMedida\":11}"))
                .andExpect(status().isCreated());
    }

    @Test
    void exigePermissaoEspecificaEmTodasAsAcoes() throws Exception {
        autorizar("OUTRA");
        mvc.perform(get("/cadastro/produto")).andExpect(status().isForbidden());
        mvc.perform(get("/cadastro/produto/3")).andExpect(status().isForbidden());
        mvc.perform(post("/cadastro/produto").contentType(MediaType.APPLICATION_JSON)
                .content("{\"nome\":\"Motor\",\"unidadeMedida\":11}"))
                .andExpect(status().isForbidden());
        mvc.perform(put("/cadastro/produto").contentType(MediaType.APPLICATION_JSON)
                .content("{\"id\":3,\"nome\":\"Motor\",\"unidadeMedida\":11}"))
                .andExpect(status().isForbidden());
        mvc.perform(delete("/cadastro/produto/3")).andExpect(status().isForbidden());
        verifyNoInteractions(service);
    }

    @Test
    void permiteHabilitarEstoqueComPermissaoDeEdicao() throws Exception {
        autorizar("EDITAR");

        mvc.perform(put("/cadastro/produto/3/estoque/habilitacao"))
                .andExpect(status().isNoContent());

        verify(service).habilitarEstoque(3L);
    }

    @Test
    void rejeitaHabilitacaoDeEstoqueSemPermissaoDeEdicao() throws Exception {
        autorizar("DETALHAR");

        mvc.perform(put("/cadastro/produto/3/estoque/habilitacao"))
                .andExpect(status().isForbidden());

        verifyNoInteractions(service);
    }

    @Test
    void rejeitaIdentificadorInvalidoNaHabilitacaoDeEstoque() throws Exception {
        autorizar("EDITAR");

        mvc.perform(put("/cadastro/produto/abc/estoque/habilitacao"))
                .andExpect(status().isBadRequest());
        mvc.perform(put("/cadastro/produto/0/estoque/habilitacao"))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(service);
    }

    @Test
    void permiteListarDetalharERemoverComAsPermissoesCertas() throws Exception {
        autorizar("LISTAR");
        when(service.listar(any(), any()))
                .thenReturn(Page.empty(org.springframework.data.domain.PageRequest.of(0, 10)));
        mvc.perform(get("/cadastro/produto").param("filtro", "1"))
                .andExpect(result -> {
                    if (result.getResolvedException() != null) {
                        throw new AssertionError(
                                "Falha inesperada ao listar produtos", result.getResolvedException());
                    }
                }).andExpect(status().isOk());

        autorizar("DETALHAR");
        when(service.detalhar(3L)).thenReturn(new DetalheProdutoRecord(produto()));
        mvc.perform(get("/cadastro/produto/3"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.unidadeMedida").value(11))
                .andExpect(jsonPath("$.codigoUnidadeMedida").value("UN"))
                .andExpect(jsonPath("$.descricaoUnidadeMedida").value("Unidade"));

        autorizar("EXCLUIR");
        mvc.perform(delete("/cadastro/produto/3")).andExpect(status().isNoContent());
        verify(service).excluir(3L);
    }
}
