package com.empresa.erp.domain.cadastro.produto.record;

import com.empresa.erp.core.contrato.IdentificadorJson;

import com.empresa.erp.domain.base.model.StatusEnum;
import com.empresa.erp.domain.cadastro.produto.model.ProdutoModel;

/**
 * Dados de saída de um produto na listagem paginada.
 *
 * @param id identificador do produto
 * @param codigo código interno em representação decimal
 * @param nome nome do produto
 * @param descricao descrição complementar
 * @param status situação do produto
 */
public record ListaProdutoRecord(@IdentificadorJson Long id, String codigo, String nome, String descricao, StatusEnum status) {

    /**
     * Converte os dados do produto, preservando a precisão do código no transporte.
     *
     * @param produto produto consultado
     */
    public ListaProdutoRecord(ProdutoModel produto) {
        this(produto.getId(), produto.getCodigo().toString(), produto.getNome(),
                produto.getDescricao(), produto.getStatus());
    }
}
