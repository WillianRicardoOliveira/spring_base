package com.empresa.erp.domain.configuracao.pais.model;

import com.empresa.erp.domain.base.model.AuditoriaModel;
import com.empresa.erp.domain.base.model.StatusEnum;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Table(name = "pais")
@Entity(name = "PaisModel")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@EqualsAndHashCode(of = "codigo", callSuper = false)
public class PaisModel extends AuditoriaModel {

    @Id
    @Column(nullable = false, length = 2)
    private String codigo;

    @Column(nullable = false, length = 100)
    private String nome;

    @Enumerated(EnumType.ORDINAL)
    @Column(nullable = false)
    private StatusEnum status;

    public PaisModel(
            String codigo,
            String nome
    ) {
        this.codigo = normalizarCodigo(codigo);
        this.nome = normalizarNome(nome);
        this.status = StatusEnum.ATIVO;
    }

    private String normalizarCodigo(
            String codigo
    ) {
        return codigo == null
                ? null
                : codigo.trim().toUpperCase();
    }

    private String normalizarNome(
            String nome
    ) {
        return nome == null
                ? null
                : nome.trim().replaceAll("\\s+", " ");
    }
}