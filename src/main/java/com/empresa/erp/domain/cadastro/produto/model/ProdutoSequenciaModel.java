package com.empresa.erp.domain.cadastro.produto.model;

import com.empresa.erp.core.exception.ValidacaoException;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity(name = "ProdutoSequenciaModel")
@Table(name = "produto_sequencia")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ProdutoSequenciaModel {

    @Id
    @Column(name = "id_organizacao")
    private Long idOrganizacao;

    @Column(name = "ultimo_codigo", nullable = false)
    private Long ultimoCodigo;

    public Long proximoCodigo() {
        if (ultimoCodigo == null || ultimoCodigo < 0 || ultimoCodigo == Long.MAX_VALUE) {
            throw new ValidacaoException("A sequencia de produtos nao permite gerar um novo codigo.");
        }
        ultimoCodigo++;
        return ultimoCodigo;
    }
}
