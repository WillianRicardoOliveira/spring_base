package com.empresa.erp.domain.usuario.service;

import java.net.URI;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;

final class TokenOpacoRecuperacaoSenha {
    private static final SecureRandom ALEATORIO = new SecureRandom();
    private static final byte[] DOMINIO = "dpt-reset-senha-v1".getBytes(StandardCharsets.US_ASCII);

    private TokenOpacoRecuperacaoSenha() {}

    static String gerar() {
        byte[] bytes = new byte[32];
        ALEATORIO.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    static byte[] digest(String token, long tenant, long geracao) {
        if (token == null || !token.matches("[A-Za-z0-9_-]{43}") || tenant <= 0 || geracao <= 0) {
            throw new IllegalArgumentException("Token de recuperacao invalido.");
        }
        byte[] bytes = Base64.getUrlDecoder().decode(token);
        if (bytes.length != 32 || !token.equals(Base64.getUrlEncoder().withoutPadding().encodeToString(bytes))) {
            throw new IllegalArgumentException("Token de recuperacao invalido.");
        }
        try {
            var sha = MessageDigest.getInstance("SHA-256");
            sha.update(DOMINIO);
            sha.update(ByteBuffer.allocate(16).putLong(tenant).putLong(geracao).array());
            return sha.digest(bytes);
        } catch (NoSuchAlgorithmException falha) {
            throw new IllegalStateException("Digest de recuperacao indisponivel.", falha);
        }
    }

    static URI link(URI paginaAutorizada, String token) {
        if (paginaAutorizada == null || !"https".equalsIgnoreCase(paginaAutorizada.getScheme())
                || paginaAutorizada.getHost() == null || paginaAutorizada.getRawUserInfo() != null
                || paginaAutorizada.getRawQuery() != null || paginaAutorizada.getRawFragment() != null
                || (paginaAutorizada.getPort() != -1 && paginaAutorizada.getPort() != 443)) {
            throw new IllegalArgumentException("Destino de recuperacao invalido.");
        }
        return URI.create(paginaAutorizada.toASCIIString() + "#token=" + token);
    }
}
