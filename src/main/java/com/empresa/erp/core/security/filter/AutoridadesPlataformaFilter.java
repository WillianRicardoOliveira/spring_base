package com.empresa.erp.core.security.filter;

import java.io.IOException;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Set;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.web.filter.OncePerRequestFilter;

import com.empresa.erp.core.exception.ValidacaoException;
import com.empresa.erp.core.security.model.UsuarioAutenticado;
import com.empresa.erp.core.security.service.AutoridadesPlataformaService;
import com.empresa.erp.core.tenant.contexto.ContextoOrigemPersistencia;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

public class AutoridadesPlataformaFilter
        extends OncePerRequestFilter {

    private final AutoridadesPlataformaService
            autoridadesPlataformaService;

    private final ContextoOrigemPersistencia contextoOrigem;

    private final AccessDeniedHandler
            acessoNegadoHandler;

    public AutoridadesPlataformaFilter(
            AutoridadesPlataformaService
                    autoridadesPlataformaService,
            ContextoOrigemPersistencia contextoOrigem,
            AccessDeniedHandler acessoNegadoHandler
    ) {
        if (autoridadesPlataformaService == null) {
            throw new IllegalStateException(
                    "Servico de autoridades da plataforma obrigatorio."
            );
        }

        if (contextoOrigem == null) {
            throw new IllegalStateException(
                    "Contexto de origem da persistencia obrigatorio."
            );
        }

        if (acessoNegadoHandler == null) {
            throw new IllegalStateException(
                    "Tratamento de acesso negado obrigatorio."
            );
        }

        this.autoridadesPlataformaService =
                autoridadesPlataformaService;

        this.contextoOrigem = contextoOrigem;

        this.acessoNegadoHandler =
                acessoNegadoHandler;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        Authentication authentication =
                obterAutenticacao();

        if (!possuiUsuarioAutenticado(authentication)) {
            filterChain.doFilter(
                    request,
                    response
            );

            return;
        }

        ContextoOrigemPersistencia.Origem origem;

        try {
            origem = contextoOrigem.getOrigem();
        } catch (ValidacaoException exception) {
            acessoNegadoHandler.handle(
                    request,
                    response,
                    new AccessDeniedException(
                            "Acesso negado.",
                            exception
                    )
            );

            return;
        }

        if (origem != ContextoOrigemPersistencia.Origem.PLATAFORMA) {
            filterChain.doFilter(
                    request,
                    response
            );

            return;
        }

        UsuarioAutenticado usuarioAutenticado =
                (UsuarioAutenticado)
                        authentication.getPrincipal();

        Collection<? extends GrantedAuthority>
                autoridadesPlataforma =
                autoridadesPlataformaService.buscar(
                        usuarioAutenticado.getId()
                );

        Collection<? extends GrantedAuthority>
                autoridadesCombinadas =
                combinarAutoridades(
                        authentication.getAuthorities(),
                        autoridadesPlataforma
                );

        substituirAutoridades(
                authentication,
                usuarioAutenticado,
                autoridadesCombinadas
        );

        filterChain.doFilter(
                request,
                response
        );
    }

    private Authentication obterAutenticacao() {
        return SecurityContextHolder
                .getContext()
                .getAuthentication();
    }

    private boolean possuiUsuarioAutenticado(
            Authentication authentication
    ) {
        return authentication != null
                && authentication.isAuthenticated()
                && authentication.getPrincipal()
                        instanceof UsuarioAutenticado;
    }

    private Collection<? extends GrantedAuthority>
            combinarAutoridades(
                    Collection<? extends GrantedAuthority>
                            autoridadesAtuais,
                    Collection<? extends GrantedAuthority>
                            autoridadesPlataforma
            ) {
        Set<GrantedAuthority> autoridades =
                new LinkedHashSet<>(
                        autoridadesAtuais
                );

        autoridades.addAll(
                autoridadesPlataforma
        );

        return autoridades;
    }

    private void substituirAutoridades(
            Authentication authenticationAtual,
            UsuarioAutenticado usuarioAutenticado,
            Collection<? extends GrantedAuthority> autoridades
    ) {
        var novaAutenticacao =
                new UsernamePasswordAuthenticationToken(
                        usuarioAutenticado,
                        null,
                        autoridades
                );

        novaAutenticacao.setDetails(
                authenticationAtual.getDetails()
        );

        var novoContexto =
                SecurityContextHolder.createEmptyContext();

        novoContexto.setAuthentication(novaAutenticacao);

        SecurityContextHolder.setContext(novoContexto);
    }
}