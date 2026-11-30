package com.empresa.erp.domain.acesso.abrangencia.model;

import org.hibernate.annotations.Immutable;

import com.empresa.erp.domain.acesso.permissao.model.PermissaoModel;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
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
 * Define uma abrangência permitida para atribuição
 * de uma permissão.
 *
 * Configuração técnica mantida por migrations.
 */
@Entity(name = "PermissaoAbrangenciaModel")
@Table(
        name = "permissao_abrangencia",
        uniqueConstraints = {
                @UniqueConstraint(
                        name = "uk_permissao_abrangencia",
                        columnNames = {
                                "id_permissao",
                                "tipo_abrangencia"
                        }
                )
        }
)
@Immutable
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@EqualsAndHashCode(of = "id")
public class PermissaoAbrangenciaModel {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(
            fetch = FetchType.LAZY,
            optional = false
    )
    @JoinColumn(
            name = "id_permissao",
            nullable = false
    )
    private PermissaoModel permissao;

    @Column(
            name = "tipo_abrangencia",
            nullable = false,
            length = 50
    )
    private String tipoAbrangencia;
}