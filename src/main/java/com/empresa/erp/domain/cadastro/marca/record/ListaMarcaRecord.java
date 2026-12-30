package com.empresa.erp.domain.cadastro.marca.record;

import com.empresa.erp.core.contrato.IdentificadorJson;

import com.empresa.erp.domain.base.model.StatusEnum;
import com.empresa.erp.domain.cadastro.marca.model.MarcaModel;

/**
 * Dados de saída de uma Marca nas consultas de listagem e opções.
 *
 * @param id - Identificador da Marca.
 * @param nome - Nome da Marca.
 * @param status - Situação da Marca.
 */
public record ListaMarcaRecord(@IdentificadorJson Long id, String nome, StatusEnum status) {

    /**
     * Cria a representação de listagem a partir dos dados da Marca.
     *
     * @param marca - Marca utilizada para obter os dados de listagem.
     */
    public ListaMarcaRecord(MarcaModel marca) {
        this(
                marca.getId(),
                marca.getNome(),
                marca.getStatus()
        );
    }
    
}
