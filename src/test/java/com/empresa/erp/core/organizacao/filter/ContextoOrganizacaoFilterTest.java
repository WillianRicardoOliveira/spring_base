package com.empresa.erp.core.organizacao.filter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.test.util.ReflectionTestUtils;

import com.empresa.erp.core.exception.ValidacaoException;
import com.empresa.erp.core.organizacao.service.ContextoOrganizacaoService;
import com.empresa.erp.core.security.model.UsuarioAutenticado;
import com.empresa.erp.core.security.service.AutoridadesOrganizacaoService;
import com.empresa.erp.domain.usuario.model.UsuarioModel;

import jakarta.servlet.FilterChain;
import tools.jackson.databind.ObjectMapper;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ContextoOrganizacaoFilterTest {

    private static final Long ID_USUARIO = 10L;

    @Mock
    private ContextoOrganizacaoService
            contextoOrganizacaoService;

    @Mock
    private AutoridadesOrganizacaoService
            autoridadesOrganizacaoService;

    @Mock
    private AccessDeniedHandler
            acessoNegadoHandler;

    @Mock
    private FilterChain filterChain;

    private ContextoOrganizacaoFilter filter;

    @BeforeEach
    void setUp() {
        SecurityContextHolder.clearContext();

        when(autoridadesOrganizacaoService.buscar(
                eq(ID_USUARIO),
                anyLong()
        )).thenReturn(List.of());

        filter = new ContextoOrganizacaoFilter(
                contextoOrganizacaoService,
                autoridadesOrganizacaoService,
                acessoNegadoHandler,
                new ObjectMapper()
        );
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("Deve seguir sem header de organização")
    void deveSeguirSemHeaderDeOrganizacao()
            throws Exception {
        autenticarUsuario();

        var request =
                new MockHttpServletRequest();

        var response =
                new MockHttpServletResponse();

        filter.doFilter(
                request,
                response,
                filterChain
        );

        verify(filterChain).doFilter(
                request,
                response
        );

        verifyNoInteractions(
                contextoOrganizacaoService,
                autoridadesOrganizacaoService,
                acessoNegadoHandler
        );
    }

    @Test
    @DisplayName(
            "Deve ignorar header sem usuário autenticado"
    )
    void deveIgnorarHeaderSemUsuarioAutenticado()
            throws Exception {
        var request =
                criarRequestComOrganizacao("20");

        var response =
                new MockHttpServletResponse();

        filter.doFilter(
                request,
                response,
                filterChain
        );

        verify(filterChain).doFilter(
                request,
                response
        );

        verifyNoInteractions(
                contextoOrganizacaoService,
                autoridadesOrganizacaoService,
                acessoNegadoHandler
        );
    }

    @Test
    @DisplayName(
            "Deve ignorar contexto em endpoint da plataforma"
    )
    void deveIgnorarContextoEmEndpointDaPlataforma()
            throws Exception {
        autenticarUsuario();

        var request =
                criarRequestComOrganizacao("invalido");

        request.setServletPath(
                "/plataforma/organizacao"
        );

        var response =
                new MockHttpServletResponse();

        filter.doFilter(
                request,
                response,
                filterChain
        );

        verify(filterChain).doFilter(
                request,
                response
        );

        verifyNoInteractions(
                contextoOrganizacaoService,
                autoridadesOrganizacaoService,
                acessoNegadoHandler
        );
    }

    @Test
    @DisplayName(
            "Deve validar organização, carregar autoridades "
                    + "e continuar"
    )
    void deveValidarOrganizacaoCarregarAutoridadesEContinuar()
            throws Exception {
        autenticarUsuario();

        var request =
                criarRequestComOrganizacao("20");

        var response =
                new MockHttpServletResponse();

        filter.doFilter(
                request,
                response,
                filterChain
        );

        verify(contextoOrganizacaoService)
                .definir(20L);

        verify(autoridadesOrganizacaoService)
                .buscar(
                        ID_USUARIO,
                        20L
                );

        verify(filterChain).doFilter(
                request,
                response
        );

        verifyNoInteractions(acessoNegadoHandler);
    }

    @Test
    void preservaOrganizacaoTextualSemArredondamento() throws Exception {
        autenticarUsuario();
        var request = criarRequestComOrganizacao("9007199254740993");
        request.addHeader("X-ERP-Contrato", "2");
        var response = new MockHttpServletResponse();
        filter.doFilter(request, response, filterChain);
        verify(contextoOrganizacaoService).definir(9007199254740993L);
        verify(autoridadesOrganizacaoService).buscar(ID_USUARIO, 9007199254740993L);
        verify(filterChain).doFilter(request, response);
    }

    @Test
    void rejeitaOrganizacaoDuplicadaAntesDeConsultarAutoridades() throws Exception {
        autenticarUsuario();
        var request = criarRequestComOrganizacao("10");
        request.addHeader("X-ERP-Contrato", "2");
        request.addHeader("X-Organizacao-Id", "11");
        var response = new MockHttpServletResponse();
        filter.doFilter(request, response, filterChain);
        assertThat(response.getStatus()).isEqualTo(400);
        verifyNoInteractions(contextoOrganizacaoService, autoridadesOrganizacaoService, filterChain);
    }

    @Test
    @DisplayName(
            "Deve aceitar espaços ao redor do id"
    )
    void deveAceitarEspacosAoRedorDoId()
            throws Exception {
        autenticarUsuario();

        var request =
                criarRequestComOrganizacao(" 20 ");

        var response =
                new MockHttpServletResponse();

        filter.doFilter(
                request,
                response,
                filterChain
        );

        verify(contextoOrganizacaoService)
                .definir(20L);

        verify(autoridadesOrganizacaoService)
                .buscar(
                        ID_USUARIO,
                        20L
                );

        verify(filterChain).doFilter(
                request,
                response
        );
    }

    @Test
    @DisplayName(
            "Deve retornar 400 para header vazio"
    )
    void deveRetornar400ParaHeaderVazio()
            throws Exception {
        autenticarUsuario();

        var request =
                criarRequestComOrganizacao("");

        var response =
                new MockHttpServletResponse();

        filter.doFilter(
                request,
                response,
                filterChain
        );

        assertThat(response.getStatus())
                .isEqualTo(400);

        assertThat(response.getContentType())
                .contains(
                        MediaType.APPLICATION_JSON_VALUE
                );

        assertThat(response.getContentAsString())
                .contains("\"status\":400")
                .contains(
                        "\"erro\":\"REGRA_DE_NEGOCIO\""
                )
                .contains(
                        "\"mensagem\":\"Organizacao invalida.\""
                );

        verifyNoInteractions(
                contextoOrganizacaoService,
                autoridadesOrganizacaoService,
                acessoNegadoHandler
        );

        verify(
                filterChain,
                never()
        ).doFilter(
                request,
                response
        );
    }

    @Test
    @DisplayName(
            "Deve retornar 400 para header não numérico"
    )
    void deveRetornar400ParaHeaderNaoNumerico()
            throws Exception {
        autenticarUsuario();

        var request =
                criarRequestComOrganizacao("abc");

        var response =
                new MockHttpServletResponse();

        filter.doFilter(
                request,
                response,
                filterChain
        );

        assertThat(response.getStatus())
                .isEqualTo(400);

        assertThat(response.getContentAsString())
                .contains(
                        "\"mensagem\":\"Organizacao invalida.\""
                );

        verifyNoInteractions(
                contextoOrganizacaoService,
                autoridadesOrganizacaoService,
                acessoNegadoHandler
        );

        verify(
                filterChain,
                never()
        ).doFilter(
                request,
                response
        );
    }

    @Test
    @DisplayName(
            "Deve retornar 400 para organização inválida"
    )
    void deveRetornar400ParaOrganizacaoInvalida()
            throws Exception {
        autenticarUsuario();

        var request =
                criarRequestComOrganizacao("0");

        var response =
                new MockHttpServletResponse();

        var exception =
                new ValidacaoException(
                        "Organizacao invalida."
                );

        org.mockito.Mockito
                .doThrow(exception)
                .when(contextoOrganizacaoService)
                .definir(0L);

        filter.doFilter(
                request,
                response,
                filterChain
        );

        assertThat(response.getStatus())
                .isEqualTo(400);

        assertThat(response.getContentAsString())
                .contains(
                        "\"mensagem\":\"Organizacao invalida.\""
                );

        verifyNoInteractions(
                autoridadesOrganizacaoService,
                acessoNegadoHandler
        );

        verify(
                filterChain,
                never()
        ).doFilter(
                request,
                response
        );
    }

    @Test
    @DisplayName(
            "Deve delegar acesso negado ao handler"
    )
    void deveDelegarAcessoNegadoAoHandler()
            throws Exception {
        autenticarUsuario();

        var request =
                criarRequestComOrganizacao("20");

        var response =
                new MockHttpServletResponse();

        var exception =
                new AccessDeniedException(
                        "Acesso negado."
                );

        org.mockito.Mockito
                .doThrow(exception)
                .when(contextoOrganizacaoService)
                .definir(20L);

        filter.doFilter(
                request,
                response,
                filterChain
        );

        verify(acessoNegadoHandler).handle(
                request,
                response,
                exception
        );

        verifyNoInteractions(
                autoridadesOrganizacaoService
        );

        verify(
                filterChain,
                never()
        ).doFilter(
                request,
                response
        );
    }

    @Test
    @DisplayName(
            "Deve propagar erro lançado depois "
                    + "da validação organizacional"
    )
    void devePropagarErroLancadoDepoisDaValidacaoOrganizacional()
            throws Exception {
        autenticarUsuario();

        var request =
                criarRequestComOrganizacao("20");

        var response =
                new MockHttpServletResponse();

        org.mockito.Mockito
                .doThrow(
                        new ValidacaoException(
                                "Erro do controller."
                        )
                )
                .when(filterChain)
                .doFilter(
                        request,
                        response
                );

        assertThatThrownBy(() ->
                filter.doFilter(
                        request,
                        response,
                        filterChain
                )
        )
                .isInstanceOf(ValidacaoException.class)
                .hasMessage("Erro do controller.");

        verify(contextoOrganizacaoService)
                .definir(20L);

        verify(autoridadesOrganizacaoService)
                .buscar(
                        ID_USUARIO,
                        20L
                );
    }

    private MockHttpServletRequest
            criarRequestComOrganizacao(
                    String id
            ) {
        var request =
                new MockHttpServletRequest();

        request.addHeader(
                ContextoOrganizacaoFilter
                        .HEADER_ORGANIZACAO,
                id
        );

        return request;
    }

    private void autenticarUsuario() {
        var usuario =
                new UsuarioModel();

        ReflectionTestUtils.setField(
                usuario,
                "id",
                ID_USUARIO
        );

        var usuarioAutenticado =
                new UsuarioAutenticado(
                        usuario,
                        List.of()
                );

        var authentication =
                new UsernamePasswordAuthenticationToken(
                        usuarioAutenticado,
                        null,
                        List.of()
                );

        SecurityContextHolder
                .getContext()
                .setAuthentication(
                        authentication
                );
    }
}