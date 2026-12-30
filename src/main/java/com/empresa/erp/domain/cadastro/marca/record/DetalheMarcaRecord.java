package com.empresa.erp.domain.cadastro.marca.record;

import com.empresa.erp.core.contrato.IdentificadorJson;

import com.empresa.erp.domain.base.model.StatusEnum;
import com.empresa.erp.domain.base.record.AuditoriaRecord;
import com.empresa.erp.domain.cadastro.marca.model.MarcaModel;

/**
 * Dados de saída do detalhamento de uma Marca, incluindo situação e auditoria.
 *
 * @param id - Identificador da Marca.
 * @param nome - Nome da Marca.
 * @param status - Situação da Marca.
 * @param auditoria - Dados de auditoria da Marca.
 */
public record DetalheMarcaRecord(@IdentificadorJson Long id, String nome, StatusEnum status, AuditoriaRecord auditoria) {

    /**
     * Cria o detalhamento a partir dos dados da Marca.
     *
     * @param marca - Marca utilizada para obter os dados de detalhamento.
     */
    public DetalheMarcaRecord(MarcaModel marca) {
        this(
                marca.getId(),
                marca.getNome(),
                marca.getStatus(),
                new AuditoriaRecord(marca)
        );
    }
    
}
