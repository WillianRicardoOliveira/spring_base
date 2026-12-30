package com.empresa.erp.core.security.controller;

import java.time.Duration;
import java.util.Base64;
import java.util.Collections;
import java.util.List;
import java.util.function.Function;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;

import com.empresa.erp.core.exception.RefreshTokenException;
import com.empresa.erp.core.security.config.CorsSecurity;
import com.empresa.erp.core.security.record.TokenJwtSecurity;
import com.empresa.erp.core.security.service.TokenOpacoService;
import com.empresa.erp.domain.acesso.usuarioSessao.service.UsuarioSessaoService;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

@Component
public final class SessaoWeb {
    private static final String RENOVAR = "__Host-erp-r-";
    private static final String REVOGAR = "__Host-erp-v-";
    private static final String FORMATO = "[a-zA-Z0-9_-]{43}";
    private final CorsSecurity cors;
    private final TokenOpacoService opacos;
    private final UsuarioSessaoService sessoes;
    private final Duration validade;

    public SessaoWeb(CorsSecurity cors, TokenOpacoService opacos, UsuarioSessaoService sessoes,
            @Value("${api.security.refresh-token.expiration-days}") long dias) {
        this.cors = cors;
        this.opacos = opacos;
        this.sessoes = sessoes;
        this.validade = Duration.ofDays(dias);
    }

    public record Referencia(@NotNull @Pattern(regexp = FORMATO) String referencia) {}

    public record Resposta(String token, String referencia) {
        @Override public String toString() { return "Resposta[protegida]"; }
    }

    private void validar(HttpServletRequest request) {
        var origens = Collections.list(request.getHeaders("Origin"));
        if (!request.isSecure() || origens.size() != 1
                || !cors.permiteWeb(origens.get(0), request.getServerName())
                || !Collections.list(request.getHeaders("X-ERP-Web")).equals(List.of("1"))
                || request.getHeader(HttpHeaders.AUTHORIZATION) != null) {
            throw new AccessDeniedException("Canal web inválido.");
        }
    }

    private List<Cookie> cookiesValidados(HttpServletRequest request) {
        validar(request);
        var cookies = request.getCookies();
        return cookies == null ? List.of() : List.of(cookies);
    }

    static void exigirClienteSemNavegador(HttpServletRequest request) {
        if (request.getHeader("Origin") != null || request.getHeader("Sec-Fetch-Mode") != null
                || request.getHeader("X-ERP-Web") != null
                || (request.getCookies() != null && java.util.Arrays.stream(request.getCookies())
                        .anyMatch(c -> c.getName().startsWith(RENOVAR) || c.getName().startsWith(REVOGAR)))) {
            throw new AccessDeniedException("Use o canal web.");
        }
    }

    ResponseEntity<Resposta> iniciar(HttpServletRequest request, Function<byte[], TokenJwtSecurity> autenticar) {
        validar(request);
        String referencia = opacos.gerar();
        String segredo = opacos.gerar();
        var tokens = autenticar.apply(hash(referencia, segredo));
        return emitir(tokens, referencia, segredo);
    }

    ResponseEntity<Resposta> renovar(HttpServletRequest request, String referencia) {
        var cookies = cookiesValidados(request);
        String segredo = ler(cookies, REVOGAR + referencia, FORMATO);
        String atual = ler(cookies, RENOVAR + referencia, "[a-zA-Z0-9_-]{86}");
        var tokens = sessoes.renovarSessao(atual, hash(referencia, segredo));
        return emitir(tokens, referencia, segredo);
    }

    ResponseEntity<Void> encerrar(HttpServletRequest request, String referencia) {
        var cookies = cookiesValidados(request);
        String segredo = ler(cookies, REVOGAR + referencia, FORMATO);
        sessoes.revogarSessaoWeb(hash(referencia, segredo));
        return ResponseEntity.noContent().header(HttpHeaders.CACHE_CONTROL, "no-store")
                .header(HttpHeaders.SET_COOKIE, cookie(REVOGAR + referencia, "", Duration.ZERO),
                        cookie(RENOVAR + referencia, "", Duration.ZERO)).build();
    }

    private byte[] hash(String referencia, String segredo) {
        return Base64.getUrlDecoder().decode(opacos.gerarHash("logout-v1:" + referencia + ":" + segredo));
    }

    private static String ler(List<Cookie> cookies, String nome, String formato) {
        var valores = cookies.stream().filter(c -> nome.equals(c.getName())).map(Cookie::getValue).toList();
        if (valores.size() != 1 || valores.get(0) == null || !valores.get(0).matches(formato)) {
            throw new RefreshTokenException("Sessão web inválida.");
        }
        return valores.get(0);
    }

    private ResponseEntity<Resposta> emitir(TokenJwtSecurity tokens, String referencia, String segredo) {
        return ResponseEntity.ok().header(HttpHeaders.CACHE_CONTROL, "no-store")
                .header(HttpHeaders.SET_COOKIE, cookie(REVOGAR + referencia, segredo, validade),
                        cookie(RENOVAR + referencia, tokens.refreshToken(), validade))
                .body(new Resposta(tokens.token(), referencia));
    }

    private static String cookie(String nome, String valor, Duration idade) {
        return ResponseCookie.from(nome, valor).secure(true).httpOnly(true).sameSite("Strict")
                .path("/").maxAge(idade).build().toString();
    }
}
