package com.empresa.erp.core.security.controller;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.AccountStatusException;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.AuthenticationServiceException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.empresa.erp.core.exception.SsoAuthenticationException;
import com.empresa.erp.core.security.jwt.TokenSecurity;
import com.empresa.erp.core.security.model.UsuarioAutenticado;
import com.empresa.erp.core.security.record.LoginSecurity;
import com.empresa.erp.core.security.record.PermissoesUsuarioSecurity;
import com.empresa.erp.core.security.record.RefreshTokenSecurity;
import com.empresa.erp.core.security.record.SsoLoginSecurity;
import com.empresa.erp.core.security.record.TokenJwtSecurity;
import com.empresa.erp.core.security.service.AutenticacaoExternaService;
import com.empresa.erp.domain.acesso.usuarioLoginTentativa.service.UsuarioLoginTentativaService;
import com.empresa.erp.domain.acesso.usuarioSessao.service.UsuarioSessaoService;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/login")
@RequiredArgsConstructor
public class AutenticacaoController {

    @org.springframework.beans.factory.annotation.Autowired
    private SessaoWeb web;

    private final AuthenticationManager manager;

    private final TokenSecurity tokenService;

    private final ObjectProvider<AutenticacaoExternaService> autenticacaoExterna;

    private final UsuarioSessaoService
            usuarioSessaoService;

    private final UsuarioLoginTentativaService
            usuarioLoginTentativaService;

    @PostMapping
    public ResponseEntity<TokenJwtSecurity>
            efetuarLogin(
                    @RequestBody
                    @Valid
                    LoginSecurity dados,
                    HttpServletRequest request,
                    @RequestHeader(
                            value = "User-Agent",
                            required = false
                    )
                    String userAgent
            ) {
        SessaoWeb.exigirClienteSemNavegador(request);
        return ResponseEntity.ok(autenticarSenha(dados, request, userAgent, null));
    }

    private TokenJwtSecurity autenticarSenha(LoginSecurity dados, HttpServletRequest request,
            String userAgent, byte[] revogacao) {
        var geracao = usuarioSessaoService.capturarGeracaoDeAutenticacao();
        var reserva = usuarioLoginTentativaService.reservar(dados.email());
        UsuarioAutenticado usuarioAutenticado;
        boolean finalizada = false;
        try {
            Authentication authentication;
            try {
                authentication = manager.authenticate(
                        UsernamePasswordAuthenticationToken.unauthenticated(dados.email(), dados.senha()));
            } catch (BadCredentialsException | UsernameNotFoundException | AccountStatusException falha) {
                usuarioLoginTentativaService.registrarCredencialInvalida(reserva);
                finalizada = true;
                throw new BadCredentialsException("Credenciais invalidas");
            }

            if (authentication == null || !authentication.isAuthenticated()
                    || !(authentication.getPrincipal() instanceof UsuarioAutenticado principal)) {
                throw new AuthenticationServiceException("Autenticacao temporariamente indisponivel.");
            }
            usuarioAutenticado = principal;
            // O consumo confirma a credencial. A sessão só é devolvida após seu próprio commit.
            usuarioLoginTentativaService.confirmarSucesso(reserva);
            finalizada = true;
        } finally {
            if (!finalizada) {
                usuarioLoginTentativaService.liberarReserva(reserva);
            }
        }

        var usuario = usuarioAutenticado.getUsuario();
        var tokenGerado = tokenService.gerarTokenComJti(usuario);
        var refreshToken = revogacao != null
                ? usuarioSessaoService.criarSessao(usuario, tokenGerado.jti(), recuperarIp(request), userAgent,
                        geracao, revogacao)
                : geracao == null
                ? usuarioSessaoService.criarSessao(usuario, tokenGerado.jti(), recuperarIp(request), userAgent)
                : usuarioSessaoService.criarSessao(usuario, tokenGerado.jti(), recuperarIp(request), userAgent, geracao);

        return new TokenJwtSecurity(tokenGerado.token(), refreshToken);
    }

    @PostMapping("/refresh")
    public ResponseEntity<TokenJwtSecurity>
            renovarToken(
                    @RequestBody
                    @Valid
                    RefreshTokenSecurity dados
            ) {
        return ResponseEntity.ok(
                usuarioSessaoService
                        .renovarSessao(
                                dados.refreshToken()
                        )
        );
    }

    @PostMapping("/logout")
    public ResponseEntity<Void> logout(
            @RequestBody
            @Valid
            RefreshTokenSecurity dados
    ) {
        usuarioSessaoService
                .revogarSessao(
                        dados.refreshToken()
                );

        return ResponseEntity
                .noContent()
                .build();
    }

    @PostMapping("/sso")
    public ResponseEntity<TokenJwtSecurity>
            efetuarLoginSso(
                    @RequestBody
                    @Valid
                    SsoLoginSecurity dados,
                    HttpServletRequest request,
                    @RequestHeader(
                            value = "User-Agent",
                            required = false
                    )
                    String userAgent
            ) {
        SessaoWeb.exigirClienteSemNavegador(request);
        return ResponseEntity.ok(autenticarSso(dados, request, userAgent, null));
    }

    private TokenJwtSecurity autenticarSso(SsoLoginSecurity dados, HttpServletRequest request,
            String userAgent, byte[] revogacao) {
        var autenticacao = autenticacaoExterna.getIfAvailable();
        if (autenticacao == null) {
            throw new SsoAuthenticationException("Autenticacao externa indisponivel.");
        }

        return revogacao == null ? autenticacao.autenticar(dados.token(), recuperarIp(request), userAgent)
                : autenticacao.autenticar(dados.token(), recuperarIp(request), userAgent, revogacao);
    }

    @PostMapping(value = "/web", consumes = "application/json")
    public ResponseEntity<SessaoWeb.Resposta> loginWeb(@Valid @RequestBody LoginSecurity dados,
            HttpServletRequest request, @RequestHeader(value = "X-ERP-Web", required = false) String canal) {
        return web.iniciar(request, hash -> autenticarSenha(dados, request, request.getHeader("User-Agent"), hash));
    }

    @PostMapping(value = "/web/sso", consumes = "application/json")
    public ResponseEntity<SessaoWeb.Resposta> ssoWeb(@Valid @RequestBody SsoLoginSecurity dados,
            HttpServletRequest request, @RequestHeader(value = "X-ERP-Web", required = false) String canal) {
        return web.iniciar(request, hash -> autenticarSso(dados, request, request.getHeader("User-Agent"), hash));
    }

    @PostMapping(value = "/web/refresh", consumes = "application/json")
    public ResponseEntity<SessaoWeb.Resposta> renovarWeb(@Valid @RequestBody SessaoWeb.Referencia dados,
            HttpServletRequest request, @RequestHeader(value = "X-ERP-Web", required = false) String canal) {
        return web.renovar(request, dados.referencia());
    }

    @PostMapping(value = "/web/logout", consumes = "application/json")
    public ResponseEntity<Void> logoutWeb(@Valid @RequestBody SessaoWeb.Referencia dados,
            HttpServletRequest request, @RequestHeader(value = "X-ERP-Web", required = false) String canal) {
        return web.encerrar(request, dados.referencia());
    }

    @GetMapping("/permissoes")
    public ResponseEntity<PermissoesUsuarioSecurity> consultarPermissoes(
            Authentication authentication
    ) {
        var permissoes = authentication
                .getAuthorities()
                .stream()
                .map(authority -> authority.getAuthority())
                .sorted()
                .toList();

        return ResponseEntity.ok(
                new PermissoesUsuarioSecurity(permissoes)
        );
    }

    private String recuperarIp(
            HttpServletRequest request
    ) {
        return request.getRemoteAddr();
    }
}