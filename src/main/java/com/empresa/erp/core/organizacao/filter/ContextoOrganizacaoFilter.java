package com.empresa.erp.core.organizacao.filter;

import com.empresa.erp.core.contrato.IdentificadorJson;

import java.io.IOException;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Set;

import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.web.filter.OncePerRequestFilter;

import com.empresa.erp.core.exception.ValidacaoException;
import com.empresa.erp.core.organizacao.service.ContextoOrganizacaoService;
import com.empresa.erp.core.security.model.UsuarioAutenticado;
import com.empresa.erp.core.security.service.AutoridadesOrganizacaoService;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import tools.jackson.databind.ObjectMapper;

public class ContextoOrganizacaoFilter
        extends OncePerRequestFilter {

    public static final String HEADER_ORGANIZACAO =
            "X-Organizacao-Id";

    private final ContextoOrganizacaoService
            contextoOrganizacaoService;

    private final AutoridadesOrganizacaoService
            autoridadesOrganizacaoService;

    private final AccessDeniedHandler
            acessoNegadoHandler;

    private final ObjectMapper objectMapper;

    public ContextoOrganizacaoFilter(
            ContextoOrganizacaoService contextoOrganizacaoService,
            AutoridadesOrganizacaoService
                    autoridadesOrganizacaoService,
            AccessDeniedHandler acessoNegadoHandler,
            ObjectMapper objectMapper
    ) {
        this.contextoOrganizacaoService =
                contextoOrganizacaoService;

        this.autoridadesOrganizacaoService =
                autoridadesOrganizacaoService;

        this.acessoNegadoHandler =
                acessoNegadoHandler;

        this.objectMapper =
                objectMapper;
    }

    @Override
    protected boolean shouldNotFilter(
            HttpServletRequest request
    ) {
        String caminho =
                request.getServletPath();

        if (caminho == null || caminho.isBlank()) {
            caminho =
                    request.getRequestURI();
        }

        String contextPath =
                request.getContextPath();

        if (contextPath != null
                && !contextPath.isBlank()
                && caminho.startsWith(contextPath)) {
            caminho =
                    caminho.substring(
                            contextPath.length()
                    );
        }

        return caminho.equals("/plataforma")
                || caminho.startsWith("/plataforma/");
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

        UsuarioAutenticado usuarioAutenticado =
                (UsuarioAutenticado)
                        authentication.getPrincipal();

        String headerOrganizacao =
                request.getHeader(
                        HEADER_ORGANIZACAO
                );

        if (headerOrganizacao == null) {
            filterChain.doFilter(
                    request,
                    response
            );

            return;
        }

        try {
            var valores = request.getHeaders(HEADER_ORGANIZACAO);
            if (!valores.hasMoreElements() || !headerOrganizacao.equals(valores.nextElement())
                    || valores.hasMoreElements()) {
                throw organizacaoInvalida();
            }
            Long idOrganizacao = converterId(headerOrganizacao,
                    "2".equals(request.getHeader(IdentificadorJson.CABECALHO)));

            contextoOrganizacaoService.definir(
                    idOrganizacao
            );

            Collection<? extends GrantedAuthority>
                    autoridadesOrganizacao =
                    autoridadesOrganizacaoService.buscar(
                            usuarioAutenticado.getId(),
                            idOrganizacao
                    );

            Collection<? extends GrantedAuthority>
                    autoridadesCombinadas =
                    combinarAutoridades(
                            authentication.getAuthorities(),
                            autoridadesOrganizacao
                    );

            substituirAutoridades(
                    authentication,
                    usuarioAutenticado,
                    autoridadesCombinadas
            );
        } catch (AccessDeniedException exception) {
            acessoNegadoHandler.handle(
                    request,
                    response,
                    exception
            );

            return;
        } catch (ValidacaoException exception) {
            escreverErro400(
                    response,
                    exception.getMessage()
            );

            return;
        }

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
                            autoridadesOrganizacao
            ) {
        Set<GrantedAuthority> autoridades =
                new LinkedHashSet<>(
                        autoridadesAtuais
                );

        autoridades.addAll(
                autoridadesOrganizacao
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

    private Long converterId(
            String valor, boolean textual
    ) {
        if (valor.isBlank()) {
            throw organizacaoInvalida();
        }

        try {
            if (textual) {
                return IdentificadorJson.Formato.ler(valor);
            }
            long id = Long.parseLong(valor.trim());
            if (id > IdentificadorJson.MAXIMO_EXATO) {
                throw organizacaoInvalida();
            }
            return id;
        } catch (NumberFormatException exception) {
            throw organizacaoInvalida();
        }
    }

    private ValidacaoException organizacaoInvalida() {
        return new ValidacaoException(
                "Organizacao invalida."
        );
    }

    private void escreverErro400(
            HttpServletResponse response,
            String mensagem
    ) throws IOException {
        response.setStatus(
                HttpServletResponse.SC_BAD_REQUEST
        );

        response.setContentType(
                MediaType.APPLICATION_JSON_VALUE
        );

        response.setCharacterEncoding(
                "UTF-8"
        );

        objectMapper.writeValue(
                response.getWriter(),
                new ErroResponse(
                        400,
                        "REGRA_DE_NEGOCIO",
                        mensagem
                )
        );
    }

    private record ErroResponse(
            int status,
            String erro,
            String mensagem
    ) {
    }
}