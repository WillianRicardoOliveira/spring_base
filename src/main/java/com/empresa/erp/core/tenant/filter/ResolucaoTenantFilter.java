package com.empresa.erp.core.tenant.filter;

import java.io.IOException;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.web.filter.OncePerRequestFilter;

import com.empresa.erp.core.exception.ValidacaoException;
import com.empresa.erp.core.tenant.contexto.ContextoOrigemPersistencia;
import com.empresa.erp.core.tenant.identificador.SubdominioTenant;
import com.empresa.erp.core.tenant.service.ResolucaoTenantService;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import tools.jackson.databind.ObjectMapper;

/**
 * Classifica o host da requisição e resolve o tenant antes da autenticação
 * empresarial.
 *
 * <p>Hosts da plataforma processam somente as rotas explicitamente permitidas
 * para esse contexto. Hosts empresariais resolvem o tenant antes de continuar
 * a cadeia, e não podem acessar rotas da plataforma.</p>
 *
 * <p>O fluxo de convite permanece restrito aos hosts autorizados da plataforma
 * e não recebe contexto empresarial por este filtro. A validação do convite e
 * qualquer acesso restrito ao banco preparado são responsabilidades do fluxo
 * próprio de convite.</p>
 *
 * <p>O filtro deve ser registrado exclusivamente na cadeia Spring Security,
 * antes de {@code CorsFilter}. A aplicação deve desabilitar o processamento
 * de cabeçalhos encaminhados antes deste filtro.</p>
 */
public class ResolucaoTenantFilter extends OncePerRequestFilter {

    private static final Logger LOGGER =
            LoggerFactory.getLogger(ResolucaoTenantFilter.class);

    private static final Pattern PADRAO_HOST_DNS =
            Pattern.compile(
                    "[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?"
                            + "(?:\\.[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?)*"
            );

    private static final Pattern PADRAO_HOST_NUMERICO =
            Pattern.compile("[0-9.]+");

    private final ContextoOrigemPersistencia contextoOrigem;
    private final ResolucaoTenantService resolucaoTenantService;
    private final String dominioBase;
    private final Set<String> hostsPlataforma;
    private final RequestMatcher rotasPlataforma;
    private final RequestMatcher rotasPermitidasNaPlataforma;
    private final ObjectMapper objectMapper;

    /**
     * Cria o filtro com os domínios e matchers definidos para o ambiente.
     *
     * @param contextoOrigem - Contexto da origem validada da requisição.
     * @param resolucaoTenantService - Serviço de validação do catálogo central.
     * @param dominioBase - Domínio-base canônico configurado externamente.
     * @param hostsPlataforma - Lista explícita dos hosts da plataforma.
     * @param rotasPlataforma - Matcher para rotas exclusivas da plataforma.
     * @param rotasPermitidasNaPlataforma - Matcher composto pelas rotas que
     *        podem ser atendidas em hosts da plataforma.
     * @param objectMapper - Serializador no formato de erro usado pelo sistema.
     * @throws IllegalStateException Se a configuração de host estiver ausente,
     *         inválida ou duplicada, ou se os matchers não forem fornecidos.
     */
    public ResolucaoTenantFilter(
            ContextoOrigemPersistencia contextoOrigem,
            ResolucaoTenantService resolucaoTenantService,
            String dominioBase,
            List<String> hostsPlataforma,
            RequestMatcher rotasPlataforma,
            RequestMatcher rotasPermitidasNaPlataforma,
            ObjectMapper objectMapper
    ) {
        if (contextoOrigem == null
                || resolucaoTenantService == null
                || rotasPlataforma == null
                || rotasPermitidasNaPlataforma == null
                || objectMapper == null) {
            throw new IllegalStateException(
                    "As dependencias do filtro de tenant sao obrigatorias."
            );
        }

        this.contextoOrigem = contextoOrigem;
        this.resolucaoTenantService = resolucaoTenantService;
        this.dominioBase = validarHostConfigurado(dominioBase);
        this.rotasPlataforma = rotasPlataforma;
        this.rotasPermitidasNaPlataforma =
                rotasPermitidasNaPlataforma;
        this.objectMapper = objectMapper;

        if (hostsPlataforma == null || hostsPlataforma.isEmpty()) {
            throw new IllegalStateException(
                    "A lista de hosts da plataforma e obrigatoria."
            );
        }

        Set<String> hostsNormalizados = new HashSet<>();

        for (String host : hostsPlataforma) {
            if (!hostsNormalizados.add(validarHostConfigurado(host))) {
                throw new IllegalStateException(
                        "A lista de hosts da plataforma contem duplicidade."
                );
            }
        }

        this.hostsPlataforma = Set.copyOf(hostsNormalizados);
    }

    /**
     * Valida e classifica o host antes de continuar a cadeia.
     *
     * @param request - Requisição HTTP recebida.
     * @param response - Resposta HTTP.
     * @param filterChain - Próximo filtro da cadeia.
     * @throws ServletException Se ocorrer falha na cadeia de filtros.
     * @throws IOException Se ocorrer falha de escrita na resposta.
     */
    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        if (possuiHostEncaminhado(request)) {
            rejeitar(response);
            return;
        }

        String host = extrairHostCanonico(request);

        if (host == null) {
            rejeitar(response);
            return;
        }

        if (hostsPlataforma.contains(host)) {
            if (!rotasPermitidasNaPlataforma.matches(request)) {
                rejeitar(response);
                return;
            }

            try {
                contextoOrigem.definirPlataforma();
            } catch (ValidacaoException exception) {
                rejeitar(response);
                return;
            }

            filterChain.doFilter(request, response);
            return;
        }

        String valorSubdominio = extrairSubdominio(host);

        if (valorSubdominio == null) {
            rejeitar(response);
            return;
        }

        SubdominioTenant subdominio;

        try {
            subdominio = new SubdominioTenant(valorSubdominio);
        } catch (ValidacaoException exception) {
            rejeitar(response);
            return;
        }

        if (rotasPlataforma.matches(request)) {
            rejeitar(response);
            return;
        }

        try {
            resolucaoTenantService.resolver(subdominio);
            contextoOrigem.definirTenant();
        } catch (ValidacaoException exception) {
            rejeitar(response);
            return;
        }

        filterChain.doFilter(request, response);
    }

    private boolean possuiHostEncaminhado(
            HttpServletRequest request
    ) {
        return request.getHeader("Forwarded") != null
                || request.getHeader("X-Forwarded-Host") != null
                || request.getHeader("X-Forwarded-Port") != null
                || request.getHeader("X-Forwarded-Proto") != null
                || request.getHeader("X-Forwarded-Prefix") != null;
    }

    private String extrairHostCanonico(
            HttpServletRequest request
    ) {
        Enumeration<String> valoresHost =
                request.getHeaders("Host");

        if (valoresHost == null || !valoresHost.hasMoreElements()) {
            return null;
        }

        String autoridade = valoresHost.nextElement();

        if (valoresHost.hasMoreElements()
                || autoridade == null
                || autoridade.isBlank()
                || autoridade.length() > 259
                || autoridade.chars().anyMatch(caractere -> caractere > 0x7F)) {
            return null;
        }

        String host = autoridade;
        int separadorPorta = autoridade.lastIndexOf(':');

        if (separadorPorta >= 0) {
            if (autoridade.indexOf(':') != separadorPorta
                    || !portaValida(
                            autoridade.substring(separadorPorta + 1)
                    )) {
                return null;
            }

            host = autoridade.substring(0, separadorPorta);
        }

        String hostNormalizado =
                host.toLowerCase(Locale.ROOT);

        if (!hostValido(hostNormalizado)) {
            return null;
        }

        return hostNormalizado;
    }

    private boolean portaValida(
            String valor
    ) {
        if (valor.isEmpty()
                || valor.length() > 5
                || !valor.chars().allMatch(
                        caractere -> caractere >= '0'
                                && caractere <= '9'
                )) {
            return false;
        }

        int porta = Integer.parseInt(valor);
        return porta >= 1 && porta <= 65535;
    }

    private String extrairSubdominio(
            String host
    ) {
        String sufixo = "." + dominioBase;

        if (!host.endsWith(sufixo)) {
            return null;
        }

        String subdominio =
                host.substring(
                        0,
                        host.length() - sufixo.length()
                );

        if (subdominio.isEmpty() || subdominio.contains(".")) {
            return null;
        }

        return subdominio;
    }

    private String validarHostConfigurado(
            String host
    ) {
        if (host == null) {
            throw new IllegalStateException(
                    "A configuracao de host e obrigatoria."
            );
        }

        String normalizado = host.toLowerCase(Locale.ROOT);

        if (!hostValido(normalizado)) {
            throw new IllegalStateException(
                    "A configuracao de host e invalida."
            );
        }

        return normalizado;
    }

    private boolean hostValido(
            String host
    ) {
        return host != null
                && !host.isEmpty()
                && host.length() <= 253
                && !PADRAO_HOST_NUMERICO.matcher(host).matches()
                && PADRAO_HOST_DNS.matcher(host).matches();
    }

    private void rejeitar(
            HttpServletResponse response
    ) throws IOException {
        LOGGER.warn(
                "Requisicao rejeitada pela politica de host do tenant."
        );

        response.setStatus(
                HttpServletResponse.SC_BAD_REQUEST
        );
        response.setContentType(
                MediaType.APPLICATION_JSON_VALUE
        );
        response.setCharacterEncoding("UTF-8");

        objectMapper.writeValue(
                response.getWriter(),
                new ErroResponse(
                        400,
                        "REGRA_DE_NEGOCIO",
                        "Tenant indisponivel."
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
