package com.empresa.erp.core.security.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import com.empresa.erp.core.organizacao.filter.ContextoOrganizacaoFilter;
import com.empresa.erp.core.organizacao.service.ContextoOrganizacaoService;
import com.empresa.erp.core.security.controller.AutenticacaoController;
import com.empresa.erp.core.security.filter.AutoridadesPlataformaFilter;
import com.empresa.erp.core.security.filter.FilterSecurity;
import com.empresa.erp.core.security.handler.AcessoNegadoHandler;
import com.empresa.erp.core.security.handler.AutenticacaoEntryPoint;
import com.empresa.erp.core.security.jwt.TokenSecurity;
import com.empresa.erp.core.security.service.AutoridadesOrganizacaoService;
import com.empresa.erp.core.security.service.AutoridadesPlataformaService;
import com.empresa.erp.core.security.service.AutenticacaoExternaService;
import com.empresa.erp.core.tenant.contexto.ContextoOrigemPersistencia;
import com.empresa.erp.core.tenant.contexto.ContextoTenant;
import com.empresa.erp.core.tenant.filter.ResolucaoTenantFilter;
import com.empresa.erp.core.tenant.identificador.SubdominioTenant;
import com.empresa.erp.core.tenant.service.ResolucaoTenantService;
import com.empresa.erp.core.security.service.UsuarioAutenticadoService;
import com.empresa.erp.domain.acesso.usuarioLoginTentativa.service.UsuarioLoginTentativaService;
import com.empresa.erp.domain.acesso.usuarioSessao.service.UsuarioSessaoService;
import org.springframework.test.context.ActiveProfiles;
import jakarta.servlet.Filter;

@WebMvcTest(
        controllers = AutenticacaoController.class,
        properties = {
                "app.security.swagger-public=false",
                "app.tenant.base-domain=clientes.teste",
                "app.tenant.platform-hosts[0]=plataforma.teste"
        }
)
@ActiveProfiles("test")
@ContextConfiguration(classes = ConfigSecurityIntegrationTest.ContextoMvc.class)
@Import({
        ConfigSecurity.class,
        CorsSecurity.class,
        AutenticacaoController.class,
        FilterSecurity.class,
        AutenticacaoEntryPoint.class,
        AcessoNegadoHandler.class,
        ContextoTenant.class,
        ContextoOrigemPersistencia.class
})
@org.junit.jupiter.api.Tag("integracao-interna")
class ConfigSecurityIntegrationTest {

    @MockitoBean
    private com.empresa.erp.core.security.controller.SessaoWeb sessaoWeb;

    @Configuration(proxyBeanMethods = false)
    static class ContextoMvc {
    }

    private static final String HOST_PLATAFORMA = "plataforma.teste";
    private static final String HOST_TENANT = "empresa.clientes.teste";

    @Autowired
    private ContextoTenant contextoTenant;

    @MockitoBean
    private ResolucaoTenantService resolucaoTenantService;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private SecurityFilterChain securityFilterChain;

    @MockitoBean
    private AuthenticationManager manager;

    @MockitoBean
    private TokenSecurity tokenSecurity;

    @MockitoBean
    private AutenticacaoExternaService autenticacaoExternaService;

    @MockitoBean
    private UsuarioSessaoService
            usuarioSessaoService;

    @MockitoBean
    private UsuarioLoginTentativaService
            usuarioLoginTentativaService;

    @MockitoBean
    private UsuarioAutenticadoService
            usuarioAutenticadoService;

    @MockitoBean
    private ContextoOrganizacaoService
            contextoOrganizacaoService;

    @MockitoBean
    private AutoridadesOrganizacaoService
            autoridadesOrganizacaoService;

    @MockitoBean
    private AutoridadesPlataformaService
            autoridadesPlataformaService;

    @Test
    @DisplayName(
            "Deve registrar filtros de autenticação e Tenant na ordem correta"
    )
    void deveRegistrarFiltrosDeAutenticacaoETenantNaOrdemCorreta() {
        List<Filter> filtros =
                securityFilterChain.getFilters();

        int indiceAutenticacao =
                localizarFiltro(
                        filtros,
                        FilterSecurity.class
                );

        int indiceAutoridadesPlataforma =
                localizarFiltro(
                        filtros,
                        AutoridadesPlataformaFilter.class
                );

        int indiceContextoOrganizacao =
                localizarFiltro(
                        filtros,
                        ContextoOrganizacaoFilter.class
                );

        assertThat(localizarFiltro(filtros, ResolucaoTenantFilter.class))
                .isBetween(0, indiceAutenticacao - 1);

        assertThat(indiceAutenticacao)
                .isGreaterThanOrEqualTo(0);

        assertThat(indiceAutoridadesPlataforma)
                .isGreaterThan(
                        indiceAutenticacao
                );

        assertThat(indiceContextoOrganizacao)
                .isGreaterThan(
                        indiceAutoridadesPlataforma
                );
    }

    @Test
    @DisplayName(
            "Deve permitir acesso público ao login"
    )
    void devePermitirAcessoPublicoAoLogin()
            throws Exception {
        mockMvc.perform(
                post("/login")
                        .secure(true).header("Host", HOST_PLATAFORMA)
                        .contentType(
                                MediaType.APPLICATION_JSON
                        )
                        .content("{}")
        )
                .andExpect(
                        status().isBadRequest()
                );
    }

    @Test
    @DisplayName(
            "Deve permitir acesso público ao refresh token"
    )
    void devePermitirAcessoPublicoAoRefreshToken()
            throws Exception {
        mockMvc.perform(
                post("/login/refresh")
                        .secure(true).header("Host", HOST_PLATAFORMA)
                        .contentType(
                                MediaType.APPLICATION_JSON
                        )
                        .content("{}")
        )
                .andExpect(
                        status().isBadRequest()
                );
    }

    @Test
    @DisplayName(
            "Deve permitir acesso público ao logout"
    )
    void devePermitirAcessoPublicoAoLogout()
            throws Exception {
        mockMvc.perform(
                post("/login/logout")
                        .secure(true).header("Host", HOST_PLATAFORMA)
                        .contentType(
                                MediaType.APPLICATION_JSON
                        )
                        .content("{}")
        )
                .andExpect(
                        status().isBadRequest()
                );
    }

    @ParameterizedTest
    @ValueSource(strings = {HOST_PLATAFORMA, HOST_TENANT})
    void negaSsoPelaCadeiaMesmoComUsuarioAutenticado(String host) throws Exception {
        if (HOST_TENANT.equals(host)) {
            doAnswer(invocacao -> {
                contextoTenant.definir(9L);
                return null;
            }).when(resolucaoTenantService).resolver(new SubdominioTenant("empresa"));
        }

        mockMvc.perform(post("/login/sso")
                        .secure(true).header("Host", host)
                        .with(user("usuario-teste"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"credencial-sintetica\"}"))
                .andExpect(status().isForbidden())
                .andExpect(result -> assertThat(result.getHandler()).isNull());

        if (HOST_TENANT.equals(host)) {
            verify(resolucaoTenantService).resolver(new SubdominioTenant("empresa"));
        } else {
            verifyNoInteractions(resolucaoTenantService);
        }
        verifyNoInteractions(autenticacaoExternaService, manager, tokenSecurity, usuarioSessaoService);
    }

    @Test
    @DisplayName(
            "Deve permitir consulta pública de convite"
    )
    void devePermitirConsultaPublicaDeConvite()
            throws Exception {
        mockMvc.perform(
                post(
                        "/plataforma/organizacao/"
                                + "convite/consulta"
                ).secure(true).header("Host", HOST_PLATAFORMA)
                        .contentType(
                                MediaType.APPLICATION_JSON
                        )
                        .content("{}")
        )
                .andExpect(
                        status().isNotFound()
                );
    }

    @Test
    @DisplayName(
            "Deve permitir aceite público de convite para novo usuário"
    )
    void devePermitirAceitePublicoDeConviteParaNovoUsuario()
            throws Exception {
        mockMvc.perform(
                post(
                        "/plataforma/organizacao/"
                                + "convite/aceite/novo-usuario"
                ).secure(true).header("Host", HOST_PLATAFORMA)
                        .contentType(
                                MediaType.APPLICATION_JSON
                        )
                        .content("{}")
        )
                .andExpect(
                        status().isNotFound()
                );
    }

    @Test
    @DisplayName(
            "Deve bloquear endpoint protegido sem autenticação"
    )
    void deveBloquearEndpointProtegidoSemAutenticacao()
            throws Exception {
        doAnswer(invocacao -> {
            contextoTenant.definir(9L);
            return null;
        }).when(resolucaoTenantService).resolver(new SubdominioTenant("empresa"));
        mockMvc.perform(
                get("/perfil").secure(true).header("Host", HOST_TENANT)
        )
                .andExpect(
                        status().isUnauthorized()
                )
                .andExpect(
                        content().contentTypeCompatibleWith(
                                MediaType.APPLICATION_JSON
                        )
                );
    }

    @Test
    @DisplayName(
            "Deve bloquear aceite de convite para usuário existente sem autenticação"
    )
    void deveBloquearAceiteDeConviteParaUsuarioExistenteSemAutenticacao()
            throws Exception {
        mockMvc.perform(
                post(
                        "/plataforma/organizacao/"
                                + "convite/aceite/usuario-existente"
                ).secure(true).header("Host", HOST_PLATAFORMA)
                        .contentType(
                                MediaType.APPLICATION_JSON
                        )
                        .content("{}")
        )
                .andExpect(
                        status().isUnauthorized()
                )
                .andExpect(
                        content().contentTypeCompatibleWith(
                                MediaType.APPLICATION_JSON
                        )
                );
    }

    @Test
    @DisplayName(
            "Deve bloquear Swagger quando swagger-public estiver false"
    )
    void deveBloquearSwaggerQuandoNaoPublico()
            throws Exception {
        mockMvc.perform(
                get("/swagger-ui/index.html").secure(true).header("Host", HOST_PLATAFORMA)
        )
                .andExpect(
                        status().isUnauthorized()
                )
                .andExpect(
                        content().contentTypeCompatibleWith(
                                MediaType.APPLICATION_JSON
                        )
                );
    }

    private int localizarFiltro(
            List<Filter> filtros,
            Class<? extends Filter> tipoFiltro
    ) {
        for (int indice = 0;
             indice < filtros.size();
             indice++) {
            if (tipoFiltro.isInstance(
                    filtros.get(indice)
            )) {
                return indice;
            }
        }

        return -1;
    }
    @Test
    void rejeitaPostDeFormularioNosComandosDeCredenciais() throws Exception {
        for (String rota : java.util.List.of("/login", "/login/refresh", "/login/logout",
                "/plataforma/organizacao/convite/consulta", "/plataforma/organizacao/convite/aceite/novo-usuario")) {
            mockMvc.perform(post(rota).secure(true).header("Host", HOST_PLATAFORMA)
                    .contentType(org.springframework.http.MediaType.APPLICATION_FORM_URLENCODED)
                    .content("token=sintetico")).andExpect(status().isForbidden());
        }
    }
    @ParameterizedTest
    @ValueSource(strings = {"Forwarded", "X-Forwarded-Host", "X-Forwarded-Port",
            "X-Forwarded-Proto", "X-Forwarded-Prefix"})
    void rejeitaMetadadosDeProxyQuePodemMudarAOrigemDaRequisicao(String cabecalho) throws Exception {
        mockMvc.perform(post("/login").secure(true).header("Host", HOST_PLATAFORMA)
                .header(cabecalho, "nao-confiavel.teste")
                .contentType(org.springframework.http.MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(
                        MediaType.APPLICATION_JSON
                ))
                .andExpect(content().json("""
                        {
                            "status": 400,
                            "erro": "REGRA_DE_NEGOCIO",
                            "mensagem": "Tenant indisponivel."
                        }
                        """, org.springframework.test.json.JsonCompareMode.STRICT))
                .andExpect(result -> assertThat(result.getHandler()).isNull());

        verifyNoInteractions(
                resolucaoTenantService,
                manager,
                usuarioLoginTentativaService,
                usuarioSessaoService
        );
    }

    @Test
    void negaPreflightDeOrigemNaoConfigurada() throws Exception {
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options("/login")
                .secure(true).header("Host", HOST_PLATAFORMA)
                .header("Origin", "https://origem-nao-configurada.invalid")
                .header("Access-Control-Request-Method", "POST")
                .header("Access-Control-Request-Headers", "content-type"))
                .andExpect(status().isForbidden())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.header()
                        .doesNotExist("Access-Control-Allow-Origin"));
    }

}