package com.empresa.erp.domain.cadastro.unidademedida.record;

import com.empresa.erp.core.contrato.IdentificadorJson;

import com.empresa.erp.domain.cadastro.unidademedida.model.UnidadeMedidaModel;

/**
 * Dados de saída das Unidades de Medida disponíveis para associação.
 *
 * @param id identificador da unidade
 * @param codigo código da unidade
 * @param descricao descrição da unidade
 */
public record ListaUnidadeMedidaRecord(
        @IdentificadorJson Long id,
        String codigo,
        String descricao
) {

    /**
     * Converte a entidade de Unidade de Medida para o contrato de consulta.
     *
     * @param unidadeMedida entidade retornada pelo serviço
     */
    public ListaUnidadeMedidaRecord(UnidadeMedidaModel unidadeMedida) {
        this(unidadeMedida.getId(), unidadeMedida.getCodigo(),
                unidadeMedida.getDescricao());
    }
}
