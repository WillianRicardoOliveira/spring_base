package com.empresa.erp.domain.cadastro.produto.record;

import com.empresa.erp.core.contrato.IdentificadorJson;

import com.empresa.erp.domain.base.model.StatusEnum;
import com.empresa.erp.domain.base.record.AuditoriaRecord;
import com.empresa.erp.domain.cadastro.produto.model.ProdutoModel;

/**
 * Dados de saída do detalhamento de um produto, incluindo a Unidade de Medida
 * vinculada e os registros de auditoria.
 *
 * @param id identificador do produto
 * @param codigo código interno do produto em representação decimal
 * @param nome nome do produto
 * @param descricao descrição complementar
 * @param status situação do produto
 * @param auditoria dados de auditoria do produto
 * @param unidadeMedida identificador da Unidade de Medida
 * @param codigoUnidadeMedida código da Unidade de Medida
 * @param descricaoUnidadeMedida descrição da Unidade de Medida
 * @param estocavel indica se o produto foi habilitado para controle de estoque
 */
public record DetalheProdutoRecord(@IdentificadorJson Long id, String codigo, String nome, String descricao,
        StatusEnum status, AuditoriaRecord auditoria, @IdentificadorJson Long unidadeMedida,
        String codigoUnidadeMedida, String descricaoUnidadeMedida, boolean estocavel) {

    /**
     * Copia os dados do produto e de sua Unidade de Medida vinculada.
     *
     * @param produto produto cuja associação deve estar acessível no contexto de persistência
     */
    public DetalheProdutoRecord(ProdutoModel produto) {
        this(produto.getId(), produto.getCodigo().toString(), produto.getNome(),
                produto.getDescricao(), produto.getStatus(), new AuditoriaRecord(produto),
                produto.getUnidadeMedida().getId(), produto.getUnidadeMedida().getCodigo(),
                produto.getUnidadeMedida().getDescricao(), produto.isEstocavel());
    }
}
