package com.empresa.erp.core.security.service;

import com.empresa.erp.domain.acesso.usuarioIdentidadeExterna.model.UsuarioIdentidadeExternaModel;

/**
 * Identidade resultante da validação de uma credencial externa.
 * A identidade externa não representa autenticação ou autorização local.
 */
public final class IdentidadeExternaVerificada {

    private final String issuer;
    private final String subject;

    IdentidadeExternaVerificada(String issuer, String subject) {
        UsuarioIdentidadeExternaModel.codificarIssuer(issuer);
        UsuarioIdentidadeExternaModel.codificarSubject(subject);
        this.issuer = issuer;
        this.subject = subject;
    }

    public String issuer() {
        return issuer;
    }

    public String subject() {
        return subject;
    }

    @Override
    public String toString() {
        return "IdentidadeExternaVerificada[identificadores=REDACTED]";
    }
}
