package com.empresa.erp.domain.cadastro.marca.model;

import com.empresa.erp.domain.base.model.CadastroModel;
import com.empresa.erp.domain.organizacao.model.OrganizacaoModel;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * Representa uma Marca da organização, com situação e auditoria herdadas.
 *
 * <p>As regras de negócio são responsabilidade do serviço.</p>
 */
@Entity(name = "MarcaModel")
@Table(name = "marca")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class MarcaModel extends CadastroModel {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "id_organizacao", nullable = false, updatable = false)
    private OrganizacaoModel organizacao;

    @Column(nullable = false, length = 100)
    private String nome;

    /**
     * Cria uma Marca com situação inicial ATIVO, herdada de CadastroModel.
     *
     * @param organizacao - Organização à qual a Marca pertence.
     * @param nome - Nome da Marca, normalizado e validado pelo Record.
     */
    public MarcaModel(OrganizacaoModel organizacao, String nome) {
        this.organizacao = organizacao;
        this.nome = nome;
    }

    /**
     * Atualiza os dados da Marca, preservando identificador, organização e situação.
     *
     * @param nome - Novo nome da Marca, normalizado e validado pelo Record.
     */
    public void atualizar(String nome) {
        this.nome = nome;
    }

}
