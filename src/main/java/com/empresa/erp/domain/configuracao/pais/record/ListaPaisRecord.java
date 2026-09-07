package com.empresa.erp.domain.configuracao.pais.record;

import com.empresa.erp.domain.configuracao.pais.model.PaisModel;

public record ListaPaisRecord(
        String codigo,
        String nome
) {

    public ListaPaisRecord(PaisModel dados) {
        this(
                dados.getCodigo(),
                dados.getNome()
        );
    }
}