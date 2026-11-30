package com.empresa.erp.domain.cadastro.unidademedida.model;

import com.empresa.erp.domain.base.model.AuditoriaModel;
import com.empresa.erp.domain.base.model.StatusEnum;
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
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * Representa uma Unidade de Medida do catálogo mantido pelo sistema,
 * vinculada a uma organização e com auditoria herdada.
 *
 * <p>Não disponibiliza operações de manutenção. A elegibilidade para novas
 * associações é validada pelo serviço, considerando organização e situação.</p>
 */
@Entity(name = "UnidadeMedidaModel")
@Table(name = "unidade_medida", uniqueConstraints = @UniqueConstraint(
        name = "uk_unidade_medida_organizacao_codigo", columnNames = {"id_organizacao", "codigo"}))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class UnidadeMedidaModel extends AuditoriaModel {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "id_organizacao", nullable = false, updatable = false)
    private OrganizacaoModel organizacao;

    @Column(nullable = false, length = 20)
    private String codigo;

    @Column(nullable = false, length = 100)
    private String descricao;

    // Preserva os valores persistidos: ATIVO = 0, INATIVO = 1 e REMOVIDO = 2.
    @Enumerated(EnumType.ORDINAL)
    @Column(nullable = false)
    private StatusEnum status;
}
