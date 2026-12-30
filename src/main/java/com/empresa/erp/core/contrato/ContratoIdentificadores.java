package com.empresa.erp.core.contrato;

import java.util.Map;
import java.util.Set;

import com.empresa.erp.core.exception.ValidacaoException;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.HandlerMapping;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

@Configuration(proxyBeanMethods = false)
public class ContratoIdentificadores implements WebMvcConfigurer, HandlerInterceptor {
    public static final Set<String> PARAMETROS = Set.of("id", "idUsuario", "idEmpresa", "idUsuarioEmpresa", "idPerfil", "idProduto",
            "idEstabelecimento", "tenant", "tenantId", "operacaoId", "perfilId", "usuarioId", "outroId");

    @Override
    public void addInterceptors(InterceptorRegistry registro) {
        registro.addInterceptor(this);
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (!(handler instanceof HandlerMethod metodo)
                || !metodo.getBeanType().getPackageName().startsWith("com.empresa.erp.")) {
            return true;
        }
        response.addHeader("Vary", IdentificadorJson.CABECALHO);
        var versoes = request.getHeaders(IdentificadorJson.CABECALHO);
        String versao = versoes.hasMoreElements() ? versoes.nextElement() : "1";
        if (versoes.hasMoreElements() || !("1".equals(versao) || "2".equals(versao))) {
            throw new ValidacaoException("Versão de contrato inválida.");
        }
        boolean textual = "2".equals(versao);
        var caminho = request.getAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE);
        try {
            for (String nome : PARAMETROS) {
                if (caminho instanceof Map<?, ?> variaveis && variaveis.get(nome) instanceof String valor) {
                    validar(valor, textual);
                }
                String[] valores = request.getParameterValues(nome);
                if (valores != null) {
                    if (valores.length != 1) {
                        throw new ValidacaoException("Identificador repetido.");
                    }
                    validar(valores[0], textual);
                }
            }
            return true;
        } catch (NumberFormatException e) {
            throw new ValidacaoException("Identificador inválido para a versão do contrato.");
        }
    }

    private static void validar(String valor, boolean textual) {
        if (IdentificadorJson.Formato.ler(valor) > IdentificadorJson.MAXIMO_EXATO && !textual) {
            throw new NumberFormatException("Identificador fora da faixa legada.");
        }
    }
}
