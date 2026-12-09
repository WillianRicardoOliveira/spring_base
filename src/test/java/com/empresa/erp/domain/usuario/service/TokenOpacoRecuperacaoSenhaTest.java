package com.empresa.erp.domain.usuario.service;

import static org.junit.jupiter.api.Assertions.*;

import java.net.URI;
import java.util.Arrays;
import org.junit.jupiter.api.Test;

class TokenOpacoRecuperacaoSenhaTest {
    @Test
    void segregaTokensEntreTenantsEGeracoes() {
        var token = TokenOpacoRecuperacaoSenha.gerar();
        var digest = TokenOpacoRecuperacaoSenha.digest(token, 12, 41);
        assertEquals(32, digest.length);
        assertArrayEquals(digest, TokenOpacoRecuperacaoSenha.digest(token, 12, 41));
        assertFalse(Arrays.equals(digest, TokenOpacoRecuperacaoSenha.digest(token, 13, 41)));
        assertFalse(Arrays.equals(digest, TokenOpacoRecuperacaoSenha.digest(token, 12, 42)));
        assertThrows(IllegalArgumentException.class,
                () -> TokenOpacoRecuperacaoSenha.digest(token + "=", 12, 41));
    }

    @Test
    void colocaTokenSomenteNoFragmentoDoDestinoHttps() {
        var token = TokenOpacoRecuperacaoSenha.gerar();
        var link = TokenOpacoRecuperacaoSenha.link(URI.create("https://erp.example/reset"), token);
        assertEquals("/reset", link.getRawPath());
        assertNull(link.getRawQuery());
        assertEquals("token=" + token, link.getRawFragment());
        assertThrows(IllegalArgumentException.class,
                () -> TokenOpacoRecuperacaoSenha.link(URI.create("http://erp.example/reset"), token));
        assertThrows(IllegalArgumentException.class,
                () -> TokenOpacoRecuperacaoSenha.link(URI.create("https://erp.example/reset?next=x"), token));
        assertThrows(IllegalArgumentException.class,
                () -> TokenOpacoRecuperacaoSenha.link(URI.create("https://user@erp.example/reset"), token));
    }
}
