package com.empresa.erp.domain.usuario.record;

import com.empresa.erp.core.validation.SenhaForte;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;

public record UsuarioRecord(
    @NotBlank(message = "{usuario.email.obrigatorio}")
    @Email(message = "{usuario.email.invalido}")
    String email,

    @NotBlank(message = "{usuario.senha.obrigatorio}")
    @SenhaForte
    String senha
) {

    @Override
    public String toString() {
        return "UsuarioRecord[protegido]";
    }
}