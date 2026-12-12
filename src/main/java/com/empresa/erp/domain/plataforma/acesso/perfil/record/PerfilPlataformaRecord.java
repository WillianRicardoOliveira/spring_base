package com.empresa.erp.domain.plataforma.acesso.perfil.record;

import jakarta.validation.constraints.NotBlank;

public record PerfilPlataformaRecord(
    @NotBlank(message = "{perfil.nome.obrigatorio}")
    String nome,
    String descricao
) {}
