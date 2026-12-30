package com.empresa.erp.core.organizacao.filter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.only;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.List;

import org.aopalliance.intercept.MethodInvocation;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.ApplicationListener;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.authorization.AuthorizationEventPublisher;
import org.springframework.security.authorization.SpringAuthorizationEventPublisher;
import org.springframework.security.authorization.event.AuthorizationDeniedEvent;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;

import com.empresa.erp.core.exception.TratarErros;
import com.empresa.erp.core.organizacao.service.ContextoOrganizacaoService;
import com.empresa.erp.core.security.config.ConfigSecurity;
import com.empresa.erp.core.security.filter.FilterSecurity;
import com.empresa.erp.core.security.handler.AcessoNegadoHandler;
import com.empresa.erp.core.security.handler.AutenticacaoEntryPoint;
import com.empresa.erp.core.security.jwt.TokenSecurity;
import com.empresa.erp.core.security.model.UsuarioAutenticado;
import com.empresa.erp.core.security.service.AutoridadesOrganizacaoService;
import com.empresa.erp.core.security.service.AutoridadesPlataformaService;
import com.empresa.erp.core.security.service.UsuarioAutenticadoService;
import com.empresa.erp.core.tenant.contexto.ContextoOrigemPersistencia;
import com.empresa.erp.core.tenant.contexto.ContextoTenant;
import com.empresa.erp.core.tenant.identificador.SubdominioTenant;
import com.empresa.erp.core.tenant.service.ResolucaoTenantService;
import com.empresa.erp.domain.acesso.usuarioSessao.service.UsuarioSessaoService;
import com.empresa.erp.domain.base.model.StatusEnum;
import com.empresa.erp.domain.usuario.model.UsuarioModel;

@WebMvcTest(
        controllers = {
                ContextoOrganizacaoSecurityIntegrationTest
                        .OperacionalControllerTeste.class,
                ContextoOrganizacaoSecurityIntegrationTest
                        .PlataformaControllerTeste.class
        },
        properties = {
                "app.security.swagger-public=false",
                "app.tenant.base-domain=clientes.teste",
                "app.tenant.platform-hosts[0]=plataforma.teste"
        }
)
@ActiveProfiles("test")
@ContextConfiguration(classes = ContextoOrganizacaoSecurityIntegrationTest.ContextoMvc.class)
@Import({
        ConfigSecurity.class,
        FilterSecurity.class,
        AutenticacaoEntryPoint.class,
        AcessoNegadoHandler.class,
        TratarErros.class,
        ContextoTenant.class,
        ContextoOrigemPersistencia.class,
        ContextoOrganizacaoSecurityIntegrationTest
                .OperacionalControllerTeste.class,
        ContextoOrganizacaoSecurityIntegrationTest
                .PlataformaControllerTeste.class
})
@org.junit.jupiter.api.Tag("integracao-interna")
class ContextoOrganizacaoSecurityIntegrationTest {

    @Configuration(proxyBeanMethods = false)
    static class ContextoMvc {

        @Bean
        AuthorizationEventPublisher authorizationEventPublisher(
                ApplicationEventPublisher applicationEventPublisher
        ) {
            return new SpringAuthorizationEventPublisher(
                    applicationEventPublisher
            );
        }

        @Bean
        ObservadorNegacaoEmpresarial observadorNegacaoEmpresarial() {
            return new ObservadorNegacaoEmpresarial();
        }
    }

    private static final Long ID_USUARIO = 10L;
    private static final Long ID_ORGANIZACAO = 20L;
    private static final Long ID_TENANT = 30L;

    private static final String EMAIL = "admin@teste.com";

    private static final String PERMISSAO_ORGANIZACIONAL =
            "TENANT_TESTE";

    private static final String PERMISSAO_PLATAFORMA =
            "PLATAFORMA_TESTE";

    private static final String ATRIBUTO_COLETOR_NEGACAO_EMPRESARIAL =
            ColetorNegacaoEmpresarial.class.getName();

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ContextoTenant contextoTenant;

    @Autowired
    private ContextoOrigemPersistencia contextoOrigemPersistencia;

    @MockitoBean
    private ResolucaoTenantService resolucaoTenantService;

    @MockitoBean
    private TokenSecurity tokenSecurity;

    @MockitoBean
    private UsuarioSessaoService usuarioSessaoService;

    @MockitoBean
    private UsuarioAutenticadoService usuarioAutenticadoService;

    @MockitoBean
    private ContextoOrganizacaoService contextoOrganizacaoService;

    @MockitoBean
    private AutoridadesOrganizacaoService autoridadesOrganizacaoService;

    @MockitoBean
    private AutoridadesPlataformaService autoridadesPlataformaService;

    @BeforeEach
    void setUp() {
        SecurityContextHolder.clearContext();

        when(autoridadesPlataformaService.buscar(ID_USUARIO))
                .thenReturn(List.of());
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName(
            "Deve bloquear endpoint operacional sem header de organizacao"
    )
    void deveBloquearEndpointOperacionalSemHeaderDeOrganizacao()
            throws Exception {
        mockMvc.perform(
                getAutenticado("/operacional/teste")
        )
                .andExpect(status().isForbidden())
                .andExpect(
                        content().contentTypeCompatibleWith(
                                MediaType.APPLICATION_JSON
                        )
                )
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.erro").value("ACESSO_NEGADO"));

        verifyNoInteractions(
                contextoOrganizacaoService,
                autoridadesOrganizacaoService
        );
    }

    @Test
    @DisplayName(
            "Deve retornar 400 para header de organizacao invalido"
    )
    void deveRetornar400ParaHeaderDeOrganizacaoInvalido()
            throws Exception {
        mockMvc.perform(
                getAutenticado("/operacional/teste")
                        .header(
                                ContextoOrganizacaoFilter
                                        .HEADER_ORGANIZACAO,
                                "abc"
                        )
        )
                .andExpect(status().isBadRequest())
                .andExpect(
                        content().contentTypeCompatibleWith(
                                MediaType.APPLICATION_JSON
                        )
                )
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.erro").value("REGRA_DE_NEGOCIO"))
                .andExpect(
                        jsonPath("$.mensagem")
                                .value("Organizacao invalida.")
                );

        verifyNoInteractions(
                contextoOrganizacaoService,
                autoridadesOrganizacaoService
        );
    }

    @Test
    @DisplayName(
            "Deve retornar 403 quando usuario nao possui vinculo ativo"
    )
    void deveRetornar403QuandoUsuarioNaoPossuiVinculoAtivo()
            throws Exception {
        doThrow(new AccessDeniedException("Acesso negado."))
                .when(contextoOrganizacaoService)
                .definir(ID_ORGANIZACAO);

        mockMvc.perform(
                getAutenticado("/operacional/teste")
                        .header(
                                ContextoOrganizacaoFilter
                                        .HEADER_ORGANIZACAO,
                                ID_ORGANIZACAO
                        )
        )
                .andExpect(status().isForbidden())
                .andExpect(
                        content().contentTypeCompatibleWith(
                                MediaType.APPLICATION_JSON
                        )
                )
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.erro").value("ACESSO_NEGADO"));

        verify(contextoOrganizacaoService)
                .definir(ID_ORGANIZACAO);

        verifyNoInteractions(autoridadesOrganizacaoService);
    }

    @Test
    @DisplayName(
            "Deve negar acesso operacional com organizacao valida "
                    + "e sem permissao organizacional"
    )
    void deveNegarAcessoOperacionalComOrganizacaoValidaSemPermissao()
            throws Exception {
        when(autoridadesOrganizacaoService.buscar(
                ID_USUARIO,
                ID_ORGANIZACAO
        )).thenReturn(List.of());

        mockMvc.perform(
                getAutenticado("/operacional/teste")
                        .header(
                                ContextoOrganizacaoFilter
                                        .HEADER_ORGANIZACAO,
                                ID_ORGANIZACAO
                        )
        )
                .andExpect(status().isForbidden())
                .andExpect(
                        content().contentTypeCompatibleWith(
                                MediaType.APPLICATION_JSON
                        )
                )
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.erro").value("ACESSO_NEGADO"));

        verify(contextoOrganizacaoService)
                .definir(ID_ORGANIZACAO);

        verify(autoridadesOrganizacaoService)
                .buscar(
                        ID_USUARIO,
                        ID_ORGANIZACAO
                );
    }

    @Test
    @DisplayName(
            "Deve permitir endpoint operacional com organizacao valida "
                    + "e permissao organizacional"
    )
    void devePermitirEndpointOperacionalComOrganizacaoValidaEPermissao()
            throws Exception {
        doAnswer(invocacao -> {
            assertThat(contextoOrigemPersistencia.getOrigem())
                    .isEqualTo(
                            ContextoOrigemPersistencia.Origem.TENANT
                    );

            assertThat(contextoTenant.getIdTenant())
                    .isEqualTo(ID_TENANT);

            return null;
        }).when(contextoOrganizacaoService)
                .definir(ID_ORGANIZACAO);

        when(autoridadesOrganizacaoService.buscar(
                ID_USUARIO,
                ID_ORGANIZACAO
        )).thenReturn(
                List.of(
                        new SimpleGrantedAuthority(
                                PERMISSAO_ORGANIZACIONAL
                        )
                )
        );

        mockMvc.perform(
                getAutenticado("/operacional/teste")
                        .header(
                                ContextoOrganizacaoFilter
                                        .HEADER_ORGANIZACAO,
                                ID_ORGANIZACAO
                        )
        )
                .andExpect(status().isOk())
                .andExpect(content().string("operacional-ok"));

        verify(resolucaoTenantService, only())
                .resolver(new SubdominioTenant("empresa"));

        verify(contextoOrganizacaoService)
                .definir(ID_ORGANIZACAO);

        verify(autoridadesOrganizacaoService)
                .buscar(
                        ID_USUARIO,
                        ID_ORGANIZACAO
                );
    }

    @Test
    @DisplayName("Deve negar acesso apos perda de vinculo entre requisicoes")
    void deveNegarAcessoAposPerdaDeVinculoEntreRequisicoes()
            throws Exception {
        when(autoridadesOrganizacaoService.buscar(
                ID_USUARIO,
                ID_ORGANIZACAO
        )).thenReturn(
                List.of(new SimpleGrantedAuthority(PERMISSAO_ORGANIZACIONAL))
        );

        mockMvc.perform(
                getAutenticado("/operacional/teste").header(
                        ContextoOrganizacaoFilter.HEADER_ORGANIZACAO,
                        ID_ORGANIZACAO
                )
        )
                .andExpect(status().isOk())
                .andExpect(content().string("operacional-ok"));

        verify(contextoOrganizacaoService).definir(ID_ORGANIZACAO);
        verify(autoridadesOrganizacaoService).buscar(ID_USUARIO, ID_ORGANIZACAO);

        doThrow(new AccessDeniedException("Acesso negado."))
                .when(contextoOrganizacaoService)
                .definir(ID_ORGANIZACAO);

        mockMvc.perform(
                getAutenticado("/operacional/teste").header(
                        ContextoOrganizacaoFilter.HEADER_ORGANIZACAO,
                        ID_ORGANIZACAO
                )
        )
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.erro").value("ACESSO_NEGADO"));

        verify(contextoOrganizacaoService, times(2)).definir(ID_ORGANIZACAO);
        verify(autoridadesOrganizacaoService, only())
                .buscar(ID_USUARIO, ID_ORGANIZACAO);
    }

    @Test
    @DisplayName(
            "Deve ignorar contexto de organizacao em endpoint da plataforma"
    )
    void deveIgnorarContextoDeOrganizacaoEmEndpointDaPlataforma()
            throws Exception {
        when(autoridadesPlataformaService.buscar(ID_USUARIO))
                .thenAnswer(invocacao -> {
                    assertThat(contextoOrigemPersistencia.getOrigem())
                            .isEqualTo(
                                    ContextoOrigemPersistencia.Origem.PLATAFORMA
                            );

                    return List.of(
                            new SimpleGrantedAuthority(
                                    PERMISSAO_PLATAFORMA
                            )
                    );
                });

        mockMvc.perform(
                getAutenticado("/plataforma/teste")
                        .header(
                                ContextoOrganizacaoFilter
                                        .HEADER_ORGANIZACAO,
                                "abc"
                        )
        )
                .andExpect(status().isOk())
                .andExpect(content().string("plataforma-ok"));

        verify(autoridadesPlataformaService)
                .buscar(ID_USUARIO);

        verifyNoInteractions(
                resolucaoTenantService,
                contextoOrganizacaoService,
                autoridadesOrganizacaoService
        );
    }

    @Test
    @DisplayName(
            "Deve manter o contexto do tenant independente "
                    + "entre requisicoes empresariais sucessivas"
    )
    void deveManterContextoTenantIndependenteEntreRequisicoesSucessivas()
            throws Exception {
        Long idTenantA = ID_TENANT;
        Long idTenantB = 40L;

        configurarResolucaoTenant("empresa-a", idTenantA);
        configurarResolucaoTenant("empresa-b", idTenantB);

        var tenantsObservados = new ArrayList<Long>();

        doAnswer(invocacao -> {
            tenantsObservados.add(contextoTenant.getIdTenant());
            return null;
        }).when(contextoOrganizacaoService)
                .definir(ID_ORGANIZACAO);

        when(autoridadesOrganizacaoService.buscar(
                ID_USUARIO,
                ID_ORGANIZACAO
        )).thenReturn(
                List.of(
                        new SimpleGrantedAuthority(
                                PERMISSAO_ORGANIZACIONAL
                        )
                )
        );

        mockMvc.perform(
                getAutenticado(
                        "/operacional/teste",
                        "empresa-a.clientes.teste"
                ).header(
                        ContextoOrganizacaoFilter.HEADER_ORGANIZACAO,
                        ID_ORGANIZACAO
                )
        )
                .andExpect(status().isOk())
                .andExpect(content().string("operacional-ok"));

        assertThat(tenantsObservados)
                .containsExactly(idTenantA);

        mockMvc.perform(
                getAutenticado(
                        "/operacional/teste",
                        "empresa-b.clientes.teste"
                ).header(
                        ContextoOrganizacaoFilter.HEADER_ORGANIZACAO,
                        ID_ORGANIZACAO
                )
        )
                .andExpect(status().isOk())
                .andExpect(content().string("operacional-ok"));

        assertThat(tenantsObservados)
                .containsExactly(idTenantA, idTenantB);

        mockMvc.perform(
                getAutenticado(
                        "/operacional/teste",
                        "empresa-a.clientes.teste"
                ).header(
                        ContextoOrganizacaoFilter.HEADER_ORGANIZACAO,
                        ID_ORGANIZACAO
                )
        )
                .andExpect(status().isOk())
                .andExpect(content().string("operacional-ok"));

        assertThat(tenantsObservados)
                .containsExactly(idTenantA, idTenantB, idTenantA);

        var subdominiosResolvidos =
                ArgumentCaptor.forClass(SubdominioTenant.class);

        verify(resolucaoTenantService, times(3))
                .resolver(subdominiosResolvidos.capture());

        assertThat(subdominiosResolvidos.getAllValues())
                .containsExactly(
                        new SubdominioTenant("empresa-a"),
                        new SubdominioTenant("empresa-b"),
                        new SubdominioTenant("empresa-a")
                );
    }

    @Test
    @DisplayName(
            "Deve manter as permissoes organizacionais independentes "
                    + "entre tenants em requisicoes sucessivas"
    )
    void deveManterPermissoesOrganizacionaisIndependentesEntreTenants()
            throws Exception {
        Long idTenantA = ID_TENANT;
        Long idTenantB = 40L;

        configurarResolucaoTenant("empresa-a", idTenantA);
        configurarResolucaoTenant("empresa-b", idTenantB);

        var tenantsConsultados = new ArrayList<Long>();

        when(autoridadesOrganizacaoService.buscar(
                ID_USUARIO,
                ID_ORGANIZACAO
        )).thenAnswer(invocacao -> {
            Long idTenant = contextoTenant.getIdTenant();

            tenantsConsultados.add(idTenant);

            if (idTenantA.equals(idTenant)) {
                return List.of(
                        new SimpleGrantedAuthority(
                                PERMISSAO_ORGANIZACIONAL
                        )
                );
            }

            return List.of();
        });

        mockMvc.perform(
                getAutenticado(
                        "/operacional/teste",
                        "empresa-a.clientes.teste"
                ).header(
                        ContextoOrganizacaoFilter.HEADER_ORGANIZACAO,
                        ID_ORGANIZACAO
                )
        )
                .andExpect(status().isOk())
                .andExpect(content().string("operacional-ok"));

        assertThat(tenantsConsultados)
                .containsExactly(idTenantA);

        mockMvc.perform(
                getAutenticado(
                        "/operacional/teste",
                        "empresa-b.clientes.teste"
                ).header(
                        ContextoOrganizacaoFilter.HEADER_ORGANIZACAO,
                        ID_ORGANIZACAO
                )
        )
                .andExpect(status().isForbidden())
                .andExpect(
                        content().contentTypeCompatibleWith(
                                MediaType.APPLICATION_JSON
                        )
                )
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.erro").value("ACESSO_NEGADO"));

        assertThat(tenantsConsultados)
                .containsExactly(idTenantA, idTenantB);

        mockMvc.perform(
                getAutenticado(
                        "/operacional/teste",
                        "empresa-a.clientes.teste"
                ).header(
                        ContextoOrganizacaoFilter.HEADER_ORGANIZACAO,
                        ID_ORGANIZACAO
                )
        )
                .andExpect(status().isOk())
                .andExpect(content().string("operacional-ok"));

        assertThat(tenantsConsultados)
                .containsExactly(idTenantA, idTenantB, idTenantA);

        verify(contextoOrganizacaoService, times(3))
                .definir(ID_ORGANIZACAO);
    }

    @Test
    @DisplayName(
            "Deve manter a origem da persistencia independente "
                    + "entre tenant e plataforma em requisicoes sucessivas"
    )
    void deveManterOrigemPersistenciaIndependenteEntreTenantEPlataforma()
            throws Exception {
        configurarResolucaoTenant("empresa-a", ID_TENANT);

        var origensObservadas =
                new ArrayList<ContextoOrigemPersistencia.Origem>();

        doAnswer(invocacao -> {
            var origem = contextoOrigemPersistencia.getOrigem();

            assertThat(origem)
                    .isEqualTo(
                            ContextoOrigemPersistencia.Origem.TENANT
                    );

            assertThat(contextoTenant.getIdTenant())
                    .isEqualTo(ID_TENANT);

            origensObservadas.add(origem);

            return null;
        }).when(contextoOrganizacaoService)
                .definir(ID_ORGANIZACAO);

        when(autoridadesPlataformaService.buscar(ID_USUARIO))
                .thenAnswer(invocacao -> {
                    var origem = contextoOrigemPersistencia.getOrigem();

                    assertThat(origem)
                            .isEqualTo(
                                    ContextoOrigemPersistencia.Origem.PLATAFORMA
                            );

                    origensObservadas.add(origem);

                    return List.of(
                            new SimpleGrantedAuthority(
                                    PERMISSAO_PLATAFORMA
                            )
                    );
                });

        when(autoridadesOrganizacaoService.buscar(
                ID_USUARIO,
                ID_ORGANIZACAO
        )).thenReturn(
                List.of(
                        new SimpleGrantedAuthority(
                                PERMISSAO_ORGANIZACIONAL
                        )
                )
        );

        mockMvc.perform(
                getAutenticado(
                        "/operacional/teste",
                        "empresa-a.clientes.teste"
                ).header(
                        ContextoOrganizacaoFilter.HEADER_ORGANIZACAO,
                        ID_ORGANIZACAO
                )
        )
                .andExpect(status().isOk())
                .andExpect(content().string("operacional-ok"));

        assertThat(origensObservadas)
                .containsExactly(
                        ContextoOrigemPersistencia.Origem.TENANT
                );

        verify(resolucaoTenantService, only())
                .resolver(new SubdominioTenant("empresa-a"));

        verify(contextoOrganizacaoService, only())
                .definir(ID_ORGANIZACAO);

        verify(autoridadesOrganizacaoService, only())
                .buscar(
                        ID_USUARIO,
                        ID_ORGANIZACAO
                );

        verifyNoInteractions(
                autoridadesPlataformaService
        );

        mockMvc.perform(
                getAutenticado("/plataforma/teste")
        )
                .andExpect(status().isOk())
                .andExpect(content().string("plataforma-ok"));

        assertThat(origensObservadas)
                .containsExactly(
                        ContextoOrigemPersistencia.Origem.TENANT,
                        ContextoOrigemPersistencia.Origem.PLATAFORMA
                );

        verify(autoridadesPlataformaService)
                .buscar(ID_USUARIO);

        verifyNoMoreInteractions(
                resolucaoTenantService,
                contextoOrganizacaoService,
                autoridadesOrganizacaoService,
                autoridadesPlataformaService
        );

        mockMvc.perform(
                getAutenticado(
                        "/operacional/teste",
                        "empresa-a.clientes.teste"
                ).header(
                        ContextoOrganizacaoFilter.HEADER_ORGANIZACAO,
                        ID_ORGANIZACAO
                )
        )
                .andExpect(status().isOk())
                .andExpect(content().string("operacional-ok"));

        assertThat(origensObservadas)
                .containsExactly(
                        ContextoOrigemPersistencia.Origem.TENANT,
                        ContextoOrigemPersistencia.Origem.PLATAFORMA,
                        ContextoOrigemPersistencia.Origem.TENANT
                );

        verify(resolucaoTenantService, times(2))
                .resolver(new SubdominioTenant("empresa-a"));

        verify(contextoOrganizacaoService, times(2))
                .definir(ID_ORGANIZACAO);

        verify(autoridadesOrganizacaoService, times(2))
                .buscar(
                        ID_USUARIO,
                        ID_ORGANIZACAO
                );

        verify(autoridadesPlataformaService)
                .buscar(ID_USUARIO);

        verifyNoMoreInteractions(
                resolucaoTenantService,
                contextoOrganizacaoService,
                autoridadesOrganizacaoService,
                autoridadesPlataformaService
        );
    }

    @Test
    @DisplayName(
            "Deve negar acesso operacional apenas com permissao "
                    + "de plataforma entre requisicoes sucessivas"
    )
    void deveNegarAcessoOperacionalApenasComPermissaoDePlataforma()
            throws Exception {
        configurarResolucaoTenant("empresa-a", ID_TENANT);

        when(autoridadesPlataformaService.buscar(ID_USUARIO))
                .thenReturn(
                        List.of(
                                new SimpleGrantedAuthority(
                                        PERMISSAO_PLATAFORMA
                                )
                        )
                );

        when(autoridadesOrganizacaoService.buscar(
                ID_USUARIO,
                ID_ORGANIZACAO
        )).thenReturn(List.of());

        mockMvc.perform(
                getAutenticado("/plataforma/teste")
        )
                .andExpect(status().isOk())
                .andExpect(content().string("plataforma-ok"));

        verify(autoridadesPlataformaService, only())
                .buscar(ID_USUARIO);

        verifyNoInteractions(
                resolucaoTenantService,
                contextoOrganizacaoService,
                autoridadesOrganizacaoService
        );

        var coletorNegacaoEmpresarial =
                new ColetorNegacaoEmpresarial();

        mockMvc.perform(
                getAutenticado(
                        "/operacional/teste",
                        "empresa-a.clientes.teste"
                ).header(
                        ContextoOrganizacaoFilter.HEADER_ORGANIZACAO,
                        ID_ORGANIZACAO
                ).requestAttr(
                        ATRIBUTO_COLETOR_NEGACAO_EMPRESARIAL,
                        coletorNegacaoEmpresarial
                )
        )
                .andExpect(status().isForbidden())
                .andExpect(
                        content().contentTypeCompatibleWith(
                                MediaType.APPLICATION_JSON
                        )
                )
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.erro").value("ACESSO_NEGADO"));

        coletorNegacaoEmpresarial.verificarNegacaoUnica();

        verify(resolucaoTenantService, only())
                .resolver(new SubdominioTenant("empresa-a"));

        verify(contextoOrganizacaoService, only())
                .definir(ID_ORGANIZACAO);

        verify(autoridadesOrganizacaoService, only())
                .buscar(
                        ID_USUARIO,
                        ID_ORGANIZACAO
                );

        verify(autoridadesPlataformaService, only())
                .buscar(ID_USUARIO);

        mockMvc.perform(
                getAutenticado("/plataforma/teste")
        )
                .andExpect(status().isOk())
                .andExpect(content().string("plataforma-ok"));

        verify(autoridadesPlataformaService, times(2))
                .buscar(ID_USUARIO);

        verifyNoMoreInteractions(
                resolucaoTenantService,
                contextoOrganizacaoService,
                autoridadesOrganizacaoService,
                autoridadesPlataformaService
        );
    }

    @Test
    @DisplayName(
            "Deve negar acesso a plataforma apenas com permissao "
                    + "organizacional entre requisicoes sucessivas"
    )
    void deveNegarAcessoPlataformaApenasComPermissaoOrganizacional()
            throws Exception {
        configurarResolucaoTenant("empresa-a", ID_TENANT);

        when(autoridadesOrganizacaoService.buscar(
                ID_USUARIO,
                ID_ORGANIZACAO
        )).thenReturn(
                List.of(
                        new SimpleGrantedAuthority(
                                PERMISSAO_ORGANIZACIONAL
                        )
                )
        );

        mockMvc.perform(
                getAutenticado(
                        "/operacional/teste",
                        "empresa-a.clientes.teste"
                ).header(
                        ContextoOrganizacaoFilter.HEADER_ORGANIZACAO,
                        ID_ORGANIZACAO
                )
        )
                .andExpect(status().isOk())
                .andExpect(content().string("operacional-ok"));

        verify(resolucaoTenantService, only())
                .resolver(new SubdominioTenant("empresa-a"));

        verify(contextoOrganizacaoService, only())
                .definir(ID_ORGANIZACAO);

        verify(autoridadesOrganizacaoService, only())
                .buscar(
                        ID_USUARIO,
                        ID_ORGANIZACAO
                );

        verifyNoInteractions(autoridadesPlataformaService);

        mockMvc.perform(
                getAutenticado("/plataforma/teste")
        )
                .andExpect(status().isForbidden())
                .andExpect(
                        content().contentTypeCompatibleWith(
                                MediaType.APPLICATION_JSON
                        )
                )
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.erro").value("ACESSO_NEGADO"));

        verify(autoridadesPlataformaService, only())
                .buscar(ID_USUARIO);

        verifyNoMoreInteractions(
                resolucaoTenantService,
                contextoOrganizacaoService,
                autoridadesOrganizacaoService,
                autoridadesPlataformaService
        );

        mockMvc.perform(
                getAutenticado(
                        "/operacional/teste",
                        "empresa-a.clientes.teste"
                ).header(
                        ContextoOrganizacaoFilter.HEADER_ORGANIZACAO,
                        ID_ORGANIZACAO
                )
        )
                .andExpect(status().isOk())
                .andExpect(content().string("operacional-ok"));

        verify(resolucaoTenantService, times(2))
                .resolver(new SubdominioTenant("empresa-a"));

        verify(contextoOrganizacaoService, times(2))
                .definir(ID_ORGANIZACAO);

        verify(autoridadesOrganizacaoService, times(2))
                .buscar(
                        ID_USUARIO,
                        ID_ORGANIZACAO
                );

        verify(autoridadesPlataformaService, only())
                .buscar(ID_USUARIO);

        verifyNoMoreInteractions(
                resolucaoTenantService,
                contextoOrganizacaoService,
                autoridadesOrganizacaoService,
                autoridadesPlataformaService
        );
    }

    private MockHttpServletRequestBuilder getAutenticado(
            String endpoint
    ) {
        String host = "plataforma.teste";
        if (endpoint.startsWith("/operacional/")) {
            host = "empresa.clientes.teste";
            configurarResolucaoTenant(
                    "empresa",
                    ID_TENANT
            );
        }

        return getAutenticado(endpoint, host);
    }

    private MockHttpServletRequestBuilder getAutenticado(
            String endpoint,
            String host
    ) {
        return get(endpoint).secure(true).header("Host", host)
                .with(
                        authentication(
                                new UsernamePasswordAuthenticationToken(
                                        usuarioAutenticado(),
                                        null,
                                        List.of()
                                )
                        )
                );
    }

    private void configurarResolucaoTenant(
            String subdominio,
            Long idTenant
    ) {
        doAnswer(invocacao -> {
            contextoTenant.definir(idTenant);
            return null;
        }).when(resolucaoTenantService)
                .resolver(new SubdominioTenant(subdominio));
    }

    private UsuarioAutenticado usuarioAutenticado() {
        var usuario =
                new UsuarioModel();

        ReflectionTestUtils.setField(
                usuario,
                "id",
                ID_USUARIO
        );

        ReflectionTestUtils.setField(
                usuario,
                "email",
                EMAIL
        );

        ReflectionTestUtils.setField(
                usuario,
                "status",
                StatusEnum.ATIVO
        );

        return new UsuarioAutenticado(
                usuario,
                List.of()
        );
    }

    private static final class ColetorNegacaoEmpresarial {

        private int quantidadeObservada;

        private void registrarNegacao() {
            quantidadeObservada++;
        }

        private void verificarNegacaoUnica() {
            assertThat(quantidadeObservada)
                    .isEqualTo(1);
        }
    }

    private static final class ObservadorNegacaoEmpresarial
            implements ApplicationListener<AuthorizationDeniedEvent<?>> {

        @Override
        public boolean supportsAsyncExecution() {
            return false;
        }

        @Override
        public void onApplicationEvent(
                AuthorizationDeniedEvent<?> evento
        ) {
            if (!(evento.getObject() instanceof MethodInvocation invocacao)) {
                return;
            }

            if (!(invocacao.getThis() instanceof OperacionalControllerTeste)) {
                return;
            }

            var metodo = invocacao.getMethod();

            if (!"consultar".equals(metodo.getName())
                    || metodo.getParameterCount() != 0) {
                return;
            }

            var atributos =
                    RequestContextHolder.getRequestAttributes();

            if (atributos == null) {
                return;
            }

            var atributo = atributos.getAttribute(
                    ATRIBUTO_COLETOR_NEGACAO_EMPRESARIAL,
                    RequestAttributes.SCOPE_REQUEST
            );

            if (atributo == null) {
                return;
            }

            assertThat(atributo)
                    .isInstanceOf(ColetorNegacaoEmpresarial.class);

            var autenticacao = evento.getAuthentication().get();

            assertThat(autenticacao)
                    .isNotNull();

            assertThat(autenticacao.isAuthenticated())
                    .isTrue();

            var principal = autenticacao.getPrincipal();

            assertThat(principal)
                    .isInstanceOf(UsuarioAutenticado.class);

            var usuarioAutenticado = (UsuarioAutenticado) principal;

            assertThat(usuarioAutenticado.getId())
                    .isEqualTo(ID_USUARIO);

            assertThat(autenticacao.getAuthorities())
                    .isEmpty();

            var coletor = (ColetorNegacaoEmpresarial) atributo;

            coletor.registrarNegacao();
        }
    }

    @RestController
    @RequestMapping("/operacional/teste")
    public static class OperacionalControllerTeste {

        @GetMapping
        @PreAuthorize("hasAuthority('TENANT_TESTE')")
        public String consultar() {
            return "operacional-ok";
        }
    }

    @RestController
    @RequestMapping("/plataforma/teste")
    public static class PlataformaControllerTeste {

        @GetMapping
        @PreAuthorize("hasAuthority('PLATAFORMA_TESTE')")
        public String consultar() {
            return "plataforma-ok";
        }
    }
}
