package com.empresa.erp.core.security.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.SimpleTransactionStatus;

import com.empresa.erp.core.exception.SsoAuthenticationException;
import com.empresa.erp.core.security.model.UsuarioAutenticado;
import com.empresa.erp.core.security.record.SsoLoginSecurity;
import com.empresa.erp.core.tenant.contexto.ContextoOrigemPersistencia;
import com.empresa.erp.core.tenant.contexto.ContextoOrigemPersistencia.Origem;
import com.empresa.erp.core.tenant.contexto.ContextoTenant;
import com.empresa.erp.domain.plataforma.usuario.repository.UsuarioPlataformaRepository;
import com.empresa.erp.domain.usuario.model.UsuarioModel;
import com.empresa.erp.domain.usuario.record.UsuarioRecord;
import com.empresa.erp.domain.usuario.repository.UsuarioRepository;

class SsoSecurityTest {

    private ObjectProvider<JwtDecoder>
            jwtDecoderProvider;

    private JwtDecoder jwtDecoder;

    private UsuarioAutenticadoService usuarioAutenticadoService;

    private SsoSecurity service;

    @BeforeEach
    void setUp() {
        jwtDecoderProvider =
                org.mockito.Mockito.mock(
                        ObjectProvider.class
                );

        jwtDecoder =
                org.mockito.Mockito.mock(
                        JwtDecoder.class
                );

        usuarioAutenticadoService =
                org.mockito.Mockito.mock(
                        UsuarioAutenticadoService.class
                );

        service = new SsoSecurity(
                jwtDecoderProvider,
                usuarioAutenticadoService,
                "email",
                "",
                ""
        );
    }

    @Test
    @DisplayName(
            "Deve autenticar com token SSO valido"
    )
    void deveAutenticarComTokenSsoValido() {
        var dados =
                new SsoLoginSecurity("sso-token");

        var jwt = criarJwt(
                Map.of(
                        "email",
                        "usuario@teste.com"
                )
        );

        var usuario = criarUsuario(
                1L,
                "usuario@teste.com"
        );

        when(
                jwtDecoderProvider.getIfAvailable()
        ).thenReturn(jwtDecoder);

        when(
                jwtDecoder.decode("sso-token")
        ).thenReturn(jwt);

        when(
                usuarioAutenticadoService
                        .buscarPorEmail(
                                "usuario@teste.com"
                        )
        ).thenReturn(new UsuarioAutenticado(usuario, List.of()));

        var resultado =
                service.autenticar(dados);

        assertThat(resultado)
                .isSameAs(usuario);

        verify(jwtDecoder)
                .decode("sso-token");

        verify(usuarioAutenticadoService)
                .buscarPorEmail(
                        "usuario@teste.com"
                );
    }

    @Test
    @DisplayName(
            "Deve extrair email de preferred_username quando email nao existir"
    )
    void deveExtrairEmailDePreferredUsernameQuandoEmailNaoExistir() {
        var dados =
                new SsoLoginSecurity("sso-token");

        var jwt = criarJwt(
                Map.of(
                        "preferred_username",
                        "Usuario@Teste.com"
                )
        );

        var usuario = criarUsuario(
                1L,
                "usuario@teste.com"
        );

        when(
                jwtDecoderProvider.getIfAvailable()
        ).thenReturn(jwtDecoder);

        when(
                jwtDecoder.decode("sso-token")
        ).thenReturn(jwt);

        when(
                usuarioAutenticadoService
                        .buscarPorEmail(
                                "usuario@teste.com"
                        )
        ).thenReturn(new UsuarioAutenticado(usuario, List.of()));

        var resultado =
                service.autenticar(dados);

        assertThat(resultado)
                .isSameAs(usuario);

        verify(usuarioAutenticadoService)
                .buscarPorEmail(
                        "usuario@teste.com"
                );
    }

    @Test
    @DisplayName(
            "Deve autenticar quando audience e scope forem validos"
    )
    void deveAutenticarQuandoAudienceEScopeForemValidos() {
        service = new SsoSecurity(
                jwtDecoderProvider,
                usuarioAutenticadoService,
                "email",
                "erp-api",
                "erp.login"
        );

        var dados =
                new SsoLoginSecurity("sso-token");

        var jwt = criarJwt(
                Map.of(
                        "email",
                        "usuario@teste.com",
                        "aud",
                        List.of("erp-api"),
                        "scp",
                        "openid profile erp.login"
                )
        );

        var usuario = criarUsuario(
                1L,
                "usuario@teste.com"
        );

        when(
                jwtDecoderProvider.getIfAvailable()
        ).thenReturn(jwtDecoder);

        when(
                jwtDecoder.decode("sso-token")
        ).thenReturn(jwt);

        when(
                usuarioAutenticadoService
                        .buscarPorEmail(
                                "usuario@teste.com"
                        )
        ).thenReturn(new UsuarioAutenticado(usuario, List.of()));

        var resultado =
                service.autenticar(dados);

        assertThat(resultado)
                .isSameAs(usuario);
    }

    @Test
    @DisplayName(
            "Deve bloquear token SSO nao informado"
    )
    void deveBloquearTokenSsoNaoInformado() {
        var dados =
                new SsoLoginSecurity("");

        assertThatThrownBy(
                () -> service.autenticar(dados)
        )
                .isInstanceOf(
                        SsoAuthenticationException.class
                )
                .hasMessage(
                        "Token SSO nao informado"
                );

        verifyNoInteractions(
                jwtDecoderProvider,
                usuarioAutenticadoService
        );
    }

    @Test
    @DisplayName(
            "Deve bloquear quando SSO nao estiver configurado"
    )
    void deveBloquearQuandoSsoNaoEstiverConfigurado() {
        var dados =
                new SsoLoginSecurity("sso-token");

        when(
                jwtDecoderProvider.getIfAvailable()
        ).thenReturn(null);

        assertThatThrownBy(
                () -> service.autenticar(dados)
        )
                .isInstanceOf(
                        SsoAuthenticationException.class
                )
                .hasMessage(
                        "SSO nao configurado"
                );

        verifyNoInteractions(
                usuarioAutenticadoService
        );
    }

    @Test
    @DisplayName(
            "Deve bloquear token SSO invalido ou expirado"
    )
    void deveBloquearTokenSsoInvalidoOuExpirado() {
        var dados =
                new SsoLoginSecurity("sso-token");

        when(
                jwtDecoderProvider.getIfAvailable()
        ).thenReturn(jwtDecoder);

        when(
                jwtDecoder.decode("sso-token")
        ).thenThrow(
                new JwtException(
                        "token invalido"
                )
        );

        assertThatThrownBy(
                () -> service.autenticar(dados)
        )
                .isInstanceOf(
                        SsoAuthenticationException.class
                )
                .hasMessage(
                        "Token SSO invalido ou expirado"
                );

        verifyNoInteractions(
                usuarioAutenticadoService
        );
    }

    @Test
    @DisplayName(
            "Deve bloquear quando email nao existir no token SSO"
    )
    void deveBloquearQuandoEmailNaoExistirNoTokenSso() {
        var dados =
                new SsoLoginSecurity("sso-token");

        var jwt = criarJwt(
                Map.of("sub", "123")
        );

        when(
                jwtDecoderProvider.getIfAvailable()
        ).thenReturn(jwtDecoder);

        when(
                jwtDecoder.decode("sso-token")
        ).thenReturn(jwt);

        assertThatThrownBy(
                () -> service.autenticar(dados)
        )
                .isInstanceOf(
                        SsoAuthenticationException.class
                )
                .hasMessage(
                        "E-mail nao encontrado no token SSO"
                );

        verifyNoInteractions(
                usuarioAutenticadoService
        );
    }

    @Test
    @DisplayName(
            "Deve bloquear usuario nao autorizado para SSO"
    )
    void deveBloquearUsuarioNaoAutorizadoParaSso() {
        var dados =
                new SsoLoginSecurity("sso-token");

        var jwt = criarJwt(
                Map.of(
                        "email",
                        "usuario@teste.com"
                )
        );

        when(
                jwtDecoderProvider.getIfAvailable()
        ).thenReturn(jwtDecoder);

        when(
                jwtDecoder.decode("sso-token")
        ).thenReturn(jwt);

        when(
                usuarioAutenticadoService
                        .buscarPorEmail(
                                "usuario@teste.com"
                        )
        ).thenReturn(null);

        assertThatThrownBy(
                () -> service.autenticar(dados)
        )
                .isInstanceOf(
                        SsoAuthenticationException.class
                )
                .hasMessage(
                        "Usuario nao autorizado para SSO"
                );
    }

    @Test
    @DisplayName(
            "Deve bloquear token SSO com audience invalida"
    )
    void deveBloquearTokenSsoComAudienceInvalida() {
        service = new SsoSecurity(
                jwtDecoderProvider,
                usuarioAutenticadoService,
                "email",
                "erp-api",
                ""
        );

        var dados =
                new SsoLoginSecurity("sso-token");

        var jwt = criarJwt(
                Map.of(
                        "email",
                        "usuario@teste.com",
                        "aud",
                        List.of("outra-api")
                )
        );

        when(
                jwtDecoderProvider.getIfAvailable()
        ).thenReturn(jwtDecoder);

        when(
                jwtDecoder.decode("sso-token")
        ).thenReturn(jwt);

        assertThatThrownBy(
                () -> service.autenticar(dados)
        )
                .isInstanceOf(
                        SsoAuthenticationException.class
                )
                .hasMessage(
                        "Token SSO nao pertence a esta aplicacao"
                );

        verifyNoInteractions(
                usuarioAutenticadoService
        );
    }

    @Test
    @DisplayName(
            "Deve bloquear token SSO sem scope autorizado"
    )
    void deveBloquearTokenSsoSemScopeAutorizado() {
        service = new SsoSecurity(
                jwtDecoderProvider,
                usuarioAutenticadoService,
                "email",
                "",
                "erp.login"
        );

        var dados =
                new SsoLoginSecurity("sso-token");

        var jwt = criarJwt(
                Map.of(
                        "email",
                        "usuario@teste.com",
                        "scp",
                        "openid profile"
                )
        );

        when(
                jwtDecoderProvider.getIfAvailable()
        ).thenReturn(jwtDecoder);

        when(
                jwtDecoder.decode("sso-token")
        ).thenReturn(jwt);

        assertThatThrownBy(
                () -> service.autenticar(dados)
        )
                .isInstanceOf(
                        SsoAuthenticationException.class
                )
                .hasMessage(
                        "Token SSO sem permissao para login"
                );

        verifyNoInteractions(
                usuarioAutenticadoService
        );
    }

    @ParameterizedTest
    @EnumSource(Origem.class)
    void resolveSomenteAIdentidadeDaOrigemMesmoComEmailEIdIguais(Origem origem) {
        var central = criarUsuario(7L, "usuario@teste.com");
        var empresarial = criarUsuario(7L, "usuario@teste.com");
        var unidade = prepararOrigem(origem);
        var esperaCentral = origem == Origem.PLATAFORMA;

        when(unidade.central().findByEmailIgnoreCase("usuario@teste.com"))
                .thenReturn(Optional.of(central));
        when(unidade.empresarial().findByEmailIgnoreCase("usuario@teste.com"))
                .thenReturn(empresarial);

        assertThat(autenticarJwt()).isSameAs(esperaCentral ? central : empresarial);
        if (esperaCentral) {
            verify(unidade.central()).findByEmailIgnoreCase("usuario@teste.com");
            verifyNoInteractions(unidade.empresarial());
        } else {
            verify(unidade.empresarial()).findByEmailIgnoreCase("usuario@teste.com");
            verifyNoInteractions(unidade.central());
        }
    }

    @ParameterizedTest
    @EnumSource(Origem.class)
    void naoConsultaOutraUnidadeQuandoUsuarioNaoExisteNaOrigem(Origem origem) {
        var unidade = prepararOrigem(origem);

        assertThatThrownBy(this::autenticarJwt)
                .isInstanceOf(SsoAuthenticationException.class)
                .hasMessage("Usuario nao autorizado para SSO");

        if (origem == Origem.PLATAFORMA) {
            verify(unidade.central()).findByEmailIgnoreCase("usuario@teste.com");
            verifyNoInteractions(unidade.empresarial());
        } else {
            verify(unidade.empresarial()).findByEmailIgnoreCase("usuario@teste.com");
            verifyNoInteractions(unidade.central());
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void negaContextoAusenteOuInconsistenteAntesDeConsultarIdentidade(boolean inconsistente) {
        var tenant = new ContextoTenant();
        var contexto = new ContextoOrigemPersistencia(tenant);
        if (inconsistente) {
            contexto.definirPlataforma();
            tenant.definir(9L);
        }

        var unidade = configurarLookup(contexto);
        assertThatThrownBy(this::autenticarJwt)
                .isInstanceOf(SsoAuthenticationException.class)
                .hasMessage("Usuario nao autorizado para SSO")
                .hasNoCause();
        verifyNoInteractions(unidade.central(), unidade.empresarial(),
                unidade.transacaoCentral(), unidade.transacaoEmpresarial());
    }

    private UsuarioModel autenticarJwt() {
        when(jwtDecoderProvider.getIfAvailable()).thenReturn(jwtDecoder);
        when(jwtDecoder.decode("sso-token")).thenReturn(criarJwt(Map.of("email", "usuario@teste.com")));
        return service.autenticar(new SsoLoginSecurity("sso-token"));
    }

    private Unidades prepararOrigem(Origem origem) {
        var tenant = new ContextoTenant();
        var contexto = new ContextoOrigemPersistencia(tenant);
        if (origem == Origem.PLATAFORMA) {
            contexto.definirPlataforma();
        } else {
            tenant.definir(9L);
            contexto.definirTenant();
        }
        return configurarLookup(contexto);
    }

    private Unidades configurarLookup(ContextoOrigemPersistencia contexto) {
        var central = mock(UsuarioPlataformaRepository.class);
        var empresarial = mock(UsuarioRepository.class);
        var transacaoCentral = mock(PlatformTransactionManager.class);
        var transacaoEmpresarial = mock(PlatformTransactionManager.class);
        when(transacaoCentral.getTransaction(any(TransactionDefinition.class)))
                .thenAnswer(invocacao -> new SimpleTransactionStatus());
        when(transacaoEmpresarial.getTransaction(any(TransactionDefinition.class)))
                .thenAnswer(invocacao -> new SimpleTransactionStatus());

        var lookup = new UsuarioAutenticadoService(
                contexto, central, empresarial, transacaoCentral, transacaoEmpresarial
        );
        service = new SsoSecurity(jwtDecoderProvider, lookup, "email", "", "");
        return new Unidades(central, empresarial, transacaoCentral, transacaoEmpresarial);
    }

    private record Unidades(
            UsuarioPlataformaRepository central,
            UsuarioRepository empresarial,
            PlatformTransactionManager transacaoCentral,
            PlatformTransactionManager transacaoEmpresarial
    ) {
    }

    private Jwt criarJwt(
            Map<String, Object> claims
    ) {
        return new Jwt(
                "sso-token",
                Instant.now(),
                Instant.now().plusSeconds(3600),
                Map.of("alg", "none"),
                claims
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
                                "123456"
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
}