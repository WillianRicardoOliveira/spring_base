package com.empresa.erp.domain.cadastro.produto.model;

import com.empresa.erp.domain.base.model.AuditoriaModel;
import com.empresa.erp.domain.base.model.StatusEnum;
import com.empresa.erp.domain.cadastro.unidademedida.model.UnidadeMedidaModel;
import com.empresa.erp.domain.organizacao.model.OrganizacaoModel;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AccessLevel;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * Representa um produto da organização, com código interno imutável,
 * Unidade de Medida obrigatória e auditoria herdada.
 *
 * <p>A elegibilidade da Unidade de Medida para associação é validada pelo serviço.</p>
 */
@Entity(name = "ProdutoModel")
@Table(name = "produto", uniqueConstraints = @UniqueConstraint(
        name = "uk_produto_organizacao_codigo", columnNames = {"id_organizacao", "codigo"}))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@EqualsAndHashCode(of = "id", callSuper = false)
public class ProdutoModel extends AuditoriaModel {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "id_organizacao", nullable = false, updatable = false)
    private OrganizacaoModel organizacao;

    @Column(nullable = false, updatable = false)
    private Long codigo;

    @Column(nullable = false, length = 100)
    private String nome;

    @Column(length = 250)
    private String descricao;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "id_unidade_medida", nullable = false)
    private UnidadeMedidaModel unidadeMedida;

    @Column(nullable = false)
    private boolean estocavel;

    @Enumerated(EnumType.ORDINAL)
    @Column(nullable = false)
    private StatusEnum status;

    /**
     * Inicializa um produto ATIVO com a Unidade de Medida validada pelo serviço.
     *
     * @param organizacao organização do produto
     * @param codigo código interno gerado para a organização
     * @param nome nome do produto
     * @param descricao descrição complementar opcional
     * @param unidadeMedida unidade ATIVA da mesma organização, previamente validada
     */
    public ProdutoModel(OrganizacaoModel organizacao, Long codigo, String nome,
            String descricao, UnidadeMedidaModel unidadeMedida) {
        this.organizacao = organizacao;
        this.codigo = codigo;
        this.nome = nome;
        this.descricao = descricao;
        this.unidadeMedida = unidadeMedida;
        this.status = StatusEnum.ATIVO;
    }

    public void habilitarEstoque() {
        this.estocavel = true;
    }

    /**
     * Atualiza os dados editáveis, preservando código e organização.
     *
     * @param nome nome do produto
     * @param descricao descrição complementar opcional
     * @param unidadeMedida unidade previamente validada pelo serviço
     */
    public void atualizar(String nome, String descricao, UnidadeMedidaModel unidadeMedida) {
        this.nome = nome;
        this.descricao = descricao;
        this.unidadeMedida = unidadeMedida;
    }

    /**
     * Registra a exclusão lógica sem apagar os dados ou liberar o código interno.
     *
     * @param idUsuario responsável pela remoção
     */
    public void remover(Long idUsuario) {
        this.status = StatusEnum.REMOVIDO;
        registrarRemocao(idUsuario);
    }
}
