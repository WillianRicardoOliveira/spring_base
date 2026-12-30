package com.empresa.erp.core.security.controller;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.access.AccessDeniedException;

import com.empresa.erp.core.exception.RefreshTokenException;
import com.empresa.erp.core.security.config.CorsSecurity;
import com.empresa.erp.core.security.record.TokenJwtSecurity;
import com.empresa.erp.core.security.service.TokenOpacoService;
import com.empresa.erp.domain.acesso.usuarioSessao.service.UsuarioSessaoService;

import jakarta.servlet.http.Cookie;

class SessaoWebTest {
    private static final String ORIGEM = "https://erp.invalid";
    private static final String REF = "a".repeat(43);
    private static final String SEGREDO = "b".repeat(43);
    private static final String REFRESH = "c".repeat(86);
    private final UsuarioSessaoService sessoes = mock(UsuarioSessaoService.class);
    private final SessaoWeb web = new SessaoWeb(new CorsSecurity(new String[]{ORIGEM}),
            new TokenOpacoService(), sessoes, 1);

    private MockHttpServletRequest pedido() {
        var req = new MockHttpServletRequest();
        req.setSecure(true);
        req.setServerName("erp.invalid");
        req.addHeader("Origin", ORIGEM);
        req.addHeader("X-ERP-Web", "1");
        return req;
    }

    @ParameterizedTest
    @ValueSource(strings = {"http", "origem", "host", "ausente", "duplo", "bearer"})
    void rejeitaCanalInseguroAntesDaAutenticacao(String caso) {
        var req = pedido();
        switch (caso) {
            case "http" -> req.setSecure(false);
            case "origem" -> req.addHeader("Origin", "https://outro.invalid");
            case "host" -> req.setServerName("outro.invalid");
            case "ausente" -> req.removeHeader("X-ERP-Web");
            case "duplo" -> req.addHeader("X-ERP-Web", "1");
            case "bearer" -> req.addHeader("Authorization", "Bearer sintetico");
        }
        assertThrows(AccessDeniedException.class, () -> web.iniciar(req, hash -> fail()));
        verifyNoInteractions(sessoes);
    }

    @Test
    void emiteParProtegidoSomenteAposSucesso() {
        assertThrows(IllegalStateException.class, () -> web.iniciar(pedido(), hash -> {
            throw new IllegalStateException();
        }));
        var resposta = web.iniciar(pedido(), hash -> {
            assertEquals(32, hash.length);
            return new TokenJwtSecurity("jwt", REFRESH);
        });
        assertEquals("jwt", resposta.getBody().token());
        var cookies = resposta.getHeaders().get(HttpHeaders.SET_COOKIE);
        assertEquals(2, cookies.size());
        for (var cookie : cookies) {
            assertTrue(cookie.startsWith("__Host-erp-"));
            assertTrue(cookie.contains(resposta.getBody().referencia() + "="));
            for (String campo : List.of("Secure", "HttpOnly", "SameSite=Strict", "Path=/", "Max-Age=86400")) {
                assertTrue(cookie.contains(campo));
            }
            assertFalse(cookie.contains("Domain="));
        }
    }

    @Test
    void paresIndependentesNaoBloqueiamLoginNemSaoRemovidos() {
        var req = pedido();
        var anteriores = new java.util.ArrayList<Cookie>();
        for (char letra : "abcde".toCharArray()) {
            String ref = String.valueOf(letra).repeat(43);
            anteriores.add(new Cookie("__Host-erp-v-" + ref, SEGREDO));
            anteriores.add(new Cookie("__Host-erp-r-" + ref, REFRESH));
        }
        req.setCookies(anteriores.toArray(Cookie[]::new));
        var resposta = web.iniciar(req, hash -> new TokenJwtSecurity("jwt", REFRESH));
        var emitidos = resposta.getHeaders().get(HttpHeaders.SET_COOKIE);
        assertEquals(2, emitidos.size());
        assertTrue(emitidos.stream().allMatch(c -> c.contains(resposta.getBody().referencia() + "=")));
        assertFalse(emitidos.stream().anyMatch(c -> c.contains("Max-Age=0")));
        verifyNoInteractions(sessoes);
    }

    @Test
    void naoAdmiteNavegadorOuCookieWebNaEmissaoLegada() {
        assertThrows(AccessDeniedException.class, () -> SessaoWeb.exigirClienteSemNavegador(pedido()));
        var req = new MockHttpServletRequest();
        req.setCookies(new Cookie("__Host-erp-v-" + REF, SEGREDO));
        assertThrows(AccessDeniedException.class, () -> SessaoWeb.exigirClienteSemNavegador(req));
    }

    @Test
    void exigeProvaUnicaDaReferencia() {
        var req = pedido();
        var prova = new Cookie("__Host-erp-v-" + REF, SEGREDO);
        req.setCookies(prova, prova);
        assertThrows(RefreshTokenException.class, () -> web.encerrar(req, REF));
        assertThrows(RefreshTokenException.class, () -> web.encerrar(req, "d".repeat(43)));
        verifyNoInteractions(sessoes);
    }

    @Test
    void revogaSemRefreshMesmoAposRotacaoERemoveSomenteOParOriginal() {
        var req = pedido();
        var prova = new Cookie("__Host-erp-v-" + REF, SEGREDO);
        req.setCookies(prova, new Cookie("__Host-erp-r-" + REF, REFRESH));
        when(sessoes.renovarSessao(eq(REFRESH), any(byte[].class)))
                .thenReturn(new TokenJwtSecurity("novo", "d".repeat(86)));
        assertEquals(REF, web.renovar(req, REF).getBody().referencia());
        var hash = org.mockito.ArgumentCaptor.forClass(byte[].class);
        verify(sessoes).renovarSessao(eq(REFRESH), hash.capture());
        req.setCookies(prova, new Cookie("__Host-erp-v-" + "e".repeat(43), SEGREDO));
        var resposta = web.encerrar(req, REF);
        verify(sessoes).revogarSessaoWeb(hash.getValue());
        var remocoes = resposta.getHeaders().get(HttpHeaders.SET_COOKIE);
        assertEquals(2, remocoes.size());
        assertTrue(remocoes.stream().allMatch(c -> c.contains(REF + "=") && c.contains("Max-Age=0")));
    }
}
