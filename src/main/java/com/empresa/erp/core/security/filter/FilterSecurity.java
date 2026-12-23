package com.empresa.erp.core.security.filter;

import java.io.IOException;

import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import com.empresa.erp.core.exception.AccessTokenException;
import com.empresa.erp.core.security.jwt.TokenSecurity;
import com.empresa.erp.core.security.service.UsuarioAutenticadoService;
import com.empresa.erp.domain.acesso.usuarioSessao.service.UsuarioSessaoService;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;

@Component
@RequiredArgsConstructor
public class FilterSecurity extends OncePerRequestFilter {

    private final TokenSecurity tokenService;

    private final UsuarioAutenticadoService usuarioAutenticadoService;

    private final UsuarioSessaoService usuarioSessaoService;

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        var tokenJWT = recuperarToken(request);

        if (tokenJWT != null) {
            try {
                autenticar(tokenJWT);
            } catch (AccessTokenException exception) {
                responderTokenInvalido(response);
                return;
            }
        }

        filterChain.doFilter(request, response);
    }

    private void autenticar(String tokenJWT) {
        var accessToken = tokenService.validarAccessToken(tokenJWT);

        if (!usuarioSessaoService.accessTokenEstaAtivo(accessToken.jti())) {
            throw new AccessTokenException("Token JWT revogado");
        }

        var usuarioAutenticado =
                usuarioAutenticadoService.buscarPorEmail(accessToken.subject());

        if (usuarioAutenticado == null || !accessToken.usuarioId().equals(usuarioAutenticado.getId())) {
            throw new AccessTokenException(
                    "Identidade do token JWT invalida"
            );
        }

        var authentication = new UsernamePasswordAuthenticationToken(
                usuarioAutenticado,
                null,
                usuarioAutenticado.getAuthorities()
        );

        var novoContexto =
                SecurityContextHolder.createEmptyContext();

        novoContexto.setAuthentication(authentication);

        SecurityContextHolder.setContext(novoContexto);
    }

    private void responderTokenInvalido(HttpServletResponse response)
            throws IOException {
        SecurityContextHolder.clearContext();

        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding("UTF-8");
        response.getWriter().write("""
                {"status":401,"erro":"TOKEN_INVALIDO","mensagem":"Token invalido ou expirado"}
                """);
    }

    private String recuperarToken(HttpServletRequest request) {
        var authorizationHeader = request.getHeader("Authorization");

        if (authorizationHeader != null
                && authorizationHeader.startsWith("Bearer ")) {
            return authorizationHeader.substring(7).trim();
        }

        return null;
    }
}