package com.empresa.erp.domain.acesso.perfil.record;

import com.empresa.erp.core.contrato.IdentificadorJson;

import com.empresa.erp.domain.acesso.perfil.model.PerfilModel;
import com.empresa.erp.domain.base.model.StatusEnum;

public record ListaPerfilRecord(
    @IdentificadorJson Long id,
    String nome,
    String descricao,
    StatusEnum status
) {

    public ListaPerfilRecord(PerfilModel dados) {
        this(
            dados.getId(),
            dados.getNome(),
            dados.getDescricao(),
            dados.getStatus()
        );
    }
}