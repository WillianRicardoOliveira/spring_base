package com.empresa.erp.core.security.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.DisabledException;
import org.springframework.security.authentication.InternalAuthenticationServiceException;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import com.empresa.erp.core.exception.TratarErros;
import com.empresa.erp.core.exception.ValidacaoException;
import com.empresa.erp.core.security.jwt.TokenSecurity;
import com.empresa.erp.core.security.model.UsuarioAutenticado;
import com.empresa.erp.core.security.record.LoginSecurity;
import com.empresa.erp.core.security.record.RefreshTokenSecurity;
import com.empresa.erp.core.security.record.SsoLoginSecurity;
import com.empresa.erp.core.security.record.TokenGeradoSecurity;
import com.empresa.erp.core.security.record.TokenJwtSecurity;
import com.empresa.erp.core.security.service.SsoSecurity;
import com.empresa.erp.domain.acesso.usuarioLoginTentativa.service.UsuarioLoginTentativaService;
import com.empresa.erp.domain.acesso.usuarioSessao.service.UsuarioSessaoService;
import com.empresa.erp.domain.usuario.model.UsuarioModel;
import com.empresa.erp.domain.usuario.record.UsuarioRecord;
import com.fasterxml.jackson.databind.ObjectMapper;

class AutenticacaoControllerTest {

    private MockMvc mockMvc;
    private ObjectMapper objectMapper;
    private AuthenticationManager manager;
    private TokenSecurity tokenService;
    private SsoSecurity ssoSecurity;
    private UsuarioSessaoService usuarioSessaoService;
    private UsuarioLoginTentativaService
            usuarioLoginTentativaService;

    @BeforeEach
    void setUp() {
        manager =
                org.mockito.Mockito.mock(
                        AuthenticationManager.class
                );

        tokenService =
                org.mockito.Mockito.mock(
                        TokenSecurity.class
                );

        ssoSecurity =
                org.mockito.Mockito.mock(
                        SsoSecurity.class
                );

        usuarioSessaoService =
                org.mockito.Mockito.mock(
                        UsuarioSessaoService.class
                );

        usuarioLoginTentativaService =
                org.mockito.Mockito.mock(
                        UsuarioLoginTentativaService.class
                );

        objectMapper = new ObjectMapper();

        mockMvc =
                MockMvcBuilders
                        .standaloneSetup(
                                new AutenticacaoController(
                                        manager,
                                        tokenService,
                                        ssoSecurity,
                                        usuarioSessaoService,
                                        usuarioLoginTentativaService
                                )
                        )
                        .setControllerAdvice(
                                new TratarErros()
                        )
                        .build();
    }

    @Test
    @DisplayName(
            "Deve efetuar login e retornar token JWT com refresh token"
    )
    void deveEfetuarLoginERetornarTokenJwtComRefreshToken()
            throws Exception {
        var dados =
                new LoginSecurity(
                        "usuario@teste.com",
                        "123456"
                );

        var usuario =
                criarUsuario(
                        1L,
                        "usuario@teste.com"
                );

        var usuarioAutenticado =
                new UsuarioAutenticado(
                        usuario,
                        List.of()
                );

        var authentication =
                new UsernamePasswordAuthenticationToken(
                        usuarioAutenticado,
                        dados.senha(),
                        List.of()
                );

        when(
                manager.authenticate(
                        any(
                                UsernamePasswordAuthenticationToken.class
                        )
                )
        ).thenReturn(authentication);

        when(
                tokenService
                        .gerarTokenComJti(usuario)
        ).thenReturn(
                new TokenGeradoSecurity(
                        "jwt-token",
                        "jti-token"
                )
        );

        when(
                usuarioSessaoService.criarSessao(
                        usuario,
                        "jti-token",
                        "192.168.0.10",
                        "Postman"
                )
        ).thenReturn("refresh-token");

        mockMvc.perform(
                post("/login")
                        .header(
                                "X-Forwarded-For",
                                "192.168.0.10"
                        )
                        .header(
                                "User-Agent",
                                "Postman"
                        )
                        .contentType(
                                MediaType.APPLICATION_JSON
                        )
                        .content(
                                objectMapper
                                        .writeValueAsString(
                                                dados
                                        )
                        )
        )
                .andExpect(status().isOk())
                .andExpect(
                        jsonPath("$.token")
                                .value("jwt-token")
                )
                .andExpect(
                        jsonPath("$.refreshToken")
                                .value("refresh-token")
                );

        verify(usuarioLoginTentativaService)
                .validarLoginPermitido(
                        "usuario@teste.com"
                );

        verify(manager)
                .authenticate(
                        any(
                                UsernamePasswordAuthenticationToken.class
                        )
                );

        verify(usuarioLoginTentativaService)
                .registrarSucesso(
                        "usuario@teste.com"
                );

        verify(tokenService)
                .gerarTokenComJti(usuario);

        verify(usuarioSessaoService)
                .criarSessao(
                        usuario,
                        "jti-token",
                        "192.168.0.10",
                        "Postman"
                );
    }

    @Test
    @DisplayName(
            "Deve registrar falha quando login tiver credenciais invalidas"
    )
    void deveRegistrarFalhaQuandoLoginTiverCredenciaisInvalidas()
            throws Exception {
        var dados =
                new LoginSecurity(
                        "usuario@teste.com",
                        "senha-errada"
                );

        when(
                manager.authenticate(
                        any(
                                UsernamePasswordAuthenticationToken.class
                        )
                )
        ).thenThrow(
                new BadCredentialsException(
                        "Credenciais invalidas"
                )
        );

        mockMvc.perform(
                post("/login")
                        .contentType(
                                MediaType.APPLICATION_JSON
                        )
                        .content(
                                objectMapper
                                        .writeValueAsString(
                                                dados
                                        )
                        )
        )
                .andExpect(
                        status().isUnauthorized()
                )
                .andExpect(jsonPath("$.erro").value("NAO_AUTENTICADO"))
                .andExpect(jsonPath("$.mensagem").value("Credenciais invalidas")
                );

        verify(usuarioLoginTentativaService)
                .validarLoginPermitido(
                        "usuario@teste.com"
                );

        verify(manager)
                .authenticate(
                        any(
                                UsernamePasswordAuthenticationToken.class
                        )
                );

        verify(usuarioLoginTentativaService)
                .registrarFalha(
                        "usuario@teste.com"
                );

        verifyNoInteractions(
                tokenService,
                usuarioSessaoService,
                ssoSecurity
        );
    }

    @Test
    @DisplayName(
            "Deve bloquear login quando email estiver temporariamente bloqueado"
    )
    void deveBloquearLoginQuandoEmailEstiverTemporariamenteBloqueado()
            throws Exception {
        var dados =
                new LoginSecurity(
                        "usuario@teste.com",
                        "Senha@123"
                );

        doThrow(
                new ValidacaoException(
                        "Login temporariamente bloqueado. " +
                        "Tente novamente mais tarde."
                )
        )
                .when(usuarioLoginTentativaService)
                .validarLoginPermitido(
                        "usuario@teste.com"
                );

        mockMvc.perform(
                post("/login")
                        .contentType(
                                MediaType.APPLICATION_JSON
                        )
                        .content(
                                objectMapper
                                        .writeValueAsString(
                                                dados
                                        )
                        )
        )
                .andExpect(
                        status().isBadRequest()
                )
                .andExpect(
                        jsonPath("$.erro")
                                .value(
                                        "REGRA_DE_NEGOCIO"
                                )
                )
                .andExpect(
                        jsonPath("$.mensagem")
                                .value(
                                        "Login temporariamente bloqueado. " +
                                        "Tente novamente mais tarde."
                                )
                );

        verify(usuarioLoginTentativaService)
                .validarLoginPermitido(
                        "usuario@teste.com"
                );

        verifyNoInteractions(
                manager,
                tokenService,
                usuarioSessaoService,
                ssoSecurity
        );
    }

    @Test
    @DisplayName(
            "Deve renovar token usando refresh token"
    )
    void deveRenovarTokenUsandoRefreshToken()
            throws Exception {
        var dados =
                new RefreshTokenSecurity(
                        "refresh-token"
                );

        when(
                usuarioSessaoService
                        .renovarSessao(
                                "refresh-token"
                        )
        ).thenReturn(
                new TokenJwtSecurity(
                        "novo-jwt-token",
                        "novo-refresh-token"
                )
        );

        mockMvc.perform(
                post("/login/refresh")
                        .contentType(
                                MediaType.APPLICATION_JSON
                        )
                        .content(
                                objectMapper
                                        .writeValueAsString(
                                                dados
                                        )
                        )
        )
                .andExpect(status().isOk())
                .andExpect(
                        jsonPath("$.token")
                                .value(
                                        "novo-jwt-token"
                                )
                )
                .andExpect(
                        jsonPath("$.refreshToken")
                                .value(
                                        "novo-refresh-token"
                                )
                );

        verify(usuarioSessaoService)
                .renovarSessao(
                        "refresh-token"
                );

        verifyNoInteractions(
                manager,
                tokenService,
                ssoSecurity,
                usuarioLoginTentativaService
        );
    }

    @Test
    @DisplayName(
            "Deve realizar logout e revogar sessao"
    )
    void deveRealizarLogoutERevogarSessao()
            throws Exception {
        var dados =
                new RefreshTokenSecurity(
                        "refresh-token"
                );

        mockMvc.perform(
                post("/login/logout")
                        .contentType(
                                MediaType.APPLICATION_JSON
                        )
                        .content(
                                objectMapper
                                        .writeValueAsString(
                                                dados
                                        )
                        )
        )
                .andExpect(
                        status().isNoContent()
                );

        verify(usuarioSessaoService)
                .revogarSessao(
                        "refresh-token"
                );

        verifyNoInteractions(
                manager,
                tokenService,
                ssoSecurity,
                usuarioLoginTentativaService
        );
    }

    @Test
    @DisplayName(
            "Deve retornar 400 ao realizar logout sem refresh token"
    )
    void deveRetornar400AoRealizarLogoutSemRefreshToken()
            throws Exception {
        var dados =
                new RefreshTokenSecurity("");

        mockMvc.perform(
                post("/login/logout")
                        .contentType(
                                MediaType.APPLICATION_JSON
                        )
                        .content(
                                objectMapper
                                        .writeValueAsString(
                                                dados
                                        )
                        )
        )
                .andExpect(
                        status().isBadRequest()
                );

        verifyNoInteractions(
                manager,
                tokenService,
                ssoSecurity,
                usuarioSessaoService,
                usuarioLoginTentativaService
        );
    }

    @Test
    @DisplayName(
            "Deve retornar 400 ao renovar token sem refresh token"
    )
    void deveRetornar400AoRenovarTokenSemRefreshToken()
            throws Exception {
        var dados =
                new RefreshTokenSecurity("");

        mockMvc.perform(
                post("/login/refresh")
                        .contentType(
                                MediaType.APPLICATION_JSON
                        )
                        .content(
                                objectMapper
                                        .writeValueAsString(
                                                dados
                                        )
                        )
        )
                .andExpect(
                        status().isBadRequest()
                );

        verifyNoInteractions(
                manager,
                tokenService,
                ssoSecurity,
                usuarioSessaoService,
                usuarioLoginTentativaService
        );
    }

    @Test
    @DisplayName(
            "Deve retornar 400 ao efetuar login com email em branco"
    )
    void deveRetornar400AoEfetuarLoginComEmailEmBranco()
            throws Exception {
        var dados =
                new LoginSecurity(
                        "",
                        "123456"
                );

        mockMvc.perform(
                post("/login")
                        .contentType(
                                MediaType.APPLICATION_JSON
                        )
                        .content(
                                objectMapper
                                        .writeValueAsString(
                                                dados
                                        )
                        )
        )
                .andExpect(
                        status().isBadRequest()
                );

        verifyNoInteractions(
                manager,
                tokenService,
                ssoSecurity,
                usuarioSessaoService,
                usuarioLoginTentativaService
        );
    }

    @Test
    @DisplayName(
            "Deve retornar 400 ao efetuar login com email invalido"
    )
    void deveRetornar400AoEfetuarLoginComEmailInvalido()
            throws Exception {
        var dados =
                new LoginSecurity(
                        "email-invalido",
                        "123456"
                );

        mockMvc.perform(
                post("/login")
                        .contentType(
                                MediaType.APPLICATION_JSON
                        )
                        .content(
                                objectMapper
                                        .writeValueAsString(
                                                dados
                                        )
                        )
        )
                .andExpect(
                        status().isBadRequest()
                );

        verifyNoInteractions(
                manager,
                tokenService,
                ssoSecurity,
                usuarioSessaoService,
                usuarioLoginTentativaService
        );
    }

    @Test
    @DisplayName(
            "Deve retornar 400 ao efetuar login com senha em branco"
    )
    void deveRetornar400AoEfetuarLoginComSenhaEmBranco()
            throws Exception {
        var dados =
                new LoginSecurity(
                        "usuario@teste.com",
                        ""
                );

        mockMvc.perform(
                post("/login")
                        .contentType(
                                MediaType.APPLICATION_JSON
                        )
                        .content(
                                objectMapper
                                        .writeValueAsString(
                                                dados
                                        )
                        )
        )
                .andExpect(
                        status().isBadRequest()
                );

        verifyNoInteractions(
                manager,
                tokenService,
                ssoSecurity,
                usuarioSessaoService,
                usuarioLoginTentativaService
        );
    }

    @Test
    @DisplayName(
            "Deve efetuar login SSO e retornar token JWT com refresh token"
    )
    void deveEfetuarLoginSsoERetornarTokenJwtComRefreshToken()
            throws Exception {
        var dados =
                new SsoLoginSecurity("sso-token");

        var usuario =
                criarUsuario(
                        1L,
                        "usuario@teste.com"
                );

        when(
                ssoSecurity.autenticar(
                        any(SsoLoginSecurity.class)
                )
        ).thenReturn(usuario);

        when(
                tokenService
                        .gerarTokenComJti(usuario)
        ).thenReturn(
                new TokenGeradoSecurity(
                        "jwt-sso-token",
                        "jti-sso-token"
                )
        );

        when(
                usuarioSessaoService.criarSessao(
                        usuario,
                        "jti-sso-token",
                        "192.168.0.20",
                        "Browser"
                )
        ).thenReturn("refresh-sso-token");

        mockMvc.perform(
                post("/login/sso")
                        .header(
                                "X-Forwarded-For",
                                "192.168.0.20"
                        )
                        .header(
                                "User-Agent",
                                "Browser"
                        )
                        .contentType(
                                MediaType.APPLICATION_JSON
                        )
                        .content(
                                objectMapper
                                        .writeValueAsString(
                                                dados
                                        )
                        )
        )
                .andExpect(status().isOk())
                .andExpect(
                        jsonPath("$.token")
                                .value(
                                        "jwt-sso-token"
                                )
                )
                .andExpect(
                        jsonPath("$.refreshToken")
                                .value(
                                        "refresh-sso-token"
                                )
                );

        verify(ssoSecurity)
                .autenticar(
                        any(SsoLoginSecurity.class)
                );

        verify(tokenService)
                .gerarTokenComJti(usuario);

        verify(usuarioSessaoService)
                .criarSessao(
                        usuario,
                        "jti-sso-token",
                        "192.168.0.20",
                        "Browser"
                );

        verifyNoInteractions(
                manager,
                usuarioLoginTentativaService
        );
    }

    @Test
    @DisplayName(
            "Deve retornar 400 ao efetuar login SSO sem token"
    )
    void deveRetornar400AoEfetuarLoginSsoSemToken()
            throws Exception {
        var dados =
                new SsoLoginSecurity("");

        mockMvc.perform(
                post("/login/sso")
                        .contentType(
                                MediaType.APPLICATION_JSON
                        )
                        .content(
                                objectMapper
                                        .writeValueAsString(
                                                dados
                                        )
                        )
        )
                .andExpect(
                        status().isBadRequest()
                );

        verifyNoInteractions(
                manager,
                tokenService,
                ssoSecurity,
                usuarioSessaoService,
                usuarioLoginTentativaService
        );
    }

    private UsuarioModel criarUsuario(
            Long id,
            String email
    ) {
        var usuario =
                new UsuarioModel(
                        new UsuarioRecord(
                                email,
                                "Senha@123"
                        ),
                        "senha-criptografada"
                );

        ReflectionTestUtils.setField(
                usuario,
                "id",
                id
        );

        return usuario;
    }

    @Test
    void devolveAMesmaRespostaParaUsuarioDesconhecidoOuContaDesabilitada() throws Exception {
        when(manager.authenticate(any(UsernamePasswordAuthenticationToken.class)))
                .thenThrow(new UsernameNotFoundException("diagnostico interno"))
                .thenThrow(new DisabledException("diagnostico interno"));

        for (int tentativa = 0; tentativa < 2; tentativa++) {
            enviarLogin()
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.erro").value("NAO_AUTENTICADO"))
                    .andExpect(jsonPath("$.mensagem").value("Credenciais invalidas"));
        }

        verify(usuarioLoginTentativaService).registrarFalha("usuario@teste.com");
        verifyNoInteractions(tokenService, usuarioSessaoService);
    }

    @ParameterizedTest
    @EnumSource(EtapaOperacional.class)
    void falhaOperacionalNaoContaComoCredencialInvalidaNemRetornaTokens(EtapaOperacional etapa)
            throws Exception {
        var usuario = new UsuarioModel(new UsuarioRecord("usuario@teste.com", "Senha@123"), "hash");
        var principal = new UsuarioAutenticado(usuario, List.of());

        if (etapa == EtapaOperacional.AUTENTICACAO) {
            when(manager.authenticate(any(UsernamePasswordAuthenticationToken.class)))
                    .thenThrow(new InternalAuthenticationServiceException("diagnostico interno"));
        } else {
            when(manager.authenticate(any(UsernamePasswordAuthenticationToken.class)))
                    .thenReturn(new UsernamePasswordAuthenticationToken(principal, null, List.of()));
            if (etapa == EtapaOperacional.EMISSAO) {
                when(tokenService.gerarTokenComJti(usuario))
                        .thenThrow(new IllegalStateException("diagnostico interno"));
            } else {
                when(tokenService.gerarTokenComJti(usuario))
                        .thenReturn(new TokenGeradoSecurity("jwt-sintetico", "jti-sintetico"));
                when(usuarioSessaoService.criarSessao(
                        eq(usuario), eq("jti-sintetico"), nullable(String.class), nullable(String.class)
                )).thenThrow(new IllegalStateException("diagnostico interno"));
            }
        }

        var resultado = enviarLogin()
                .andExpect(jsonPath("$.token").doesNotExist())
                .andExpect(jsonPath("$.refreshToken").doesNotExist());
        if (etapa == EtapaOperacional.AUTENTICACAO) {
            resultado.andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.mensagem").value("Falha na autenticacao"));
        } else {
            resultado.andExpect(status().isInternalServerError())
                    .andExpect(jsonPath("$.mensagem").value("Erro interno do servidor"));
        }

        verify(usuarioLoginTentativaService, never()).registrarFalha(any());
        if (etapa == EtapaOperacional.SESSAO) {
            verify(usuarioSessaoService).criarSessao(
                    eq(usuario), eq("jti-sintetico"), nullable(String.class), nullable(String.class)
            );
        } else {
            verifyNoInteractions(usuarioSessaoService);
        }
    }

    private ResultActions enviarLogin() throws Exception {
        return mockMvc.perform(post("/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(new LoginSecurity("usuario@teste.com", "Senha@123"))));
    }

    private enum EtapaOperacional {
        AUTENTICACAO, EMISSAO, SESSAO
    }
}