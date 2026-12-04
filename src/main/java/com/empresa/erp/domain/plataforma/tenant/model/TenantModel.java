package com.empresa.erp.domain.plataforma.tenant.model;

import com.empresa.erp.core.exception.ValidacaoException;
import com.empresa.erp.core.tenant.estado.EstadoCicloVidaTenant;
import com.empresa.erp.core.tenant.identificador.SubdominioTenant;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * Representa um cliente SaaS e a localização lógica do seu banco empresarial.
 *
 * <p>O identificador é interno e não comprova autenticação ou autorização.
 * O estado inicial e o controle de acesso são definidos separadamente.</p>
 */
@Table(
        name = "tenant",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_tenant_subdominio",
                columnNames = "subdominio"
        )
)
@Entity(name = "TenantModel")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class TenantModel {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 63)
    private String subdominio;

    @Column(name = "acesso_habilitado", nullable = false)
    private boolean acessoHabilitado;

    @Column(name = "localizacao_banco_tenant_id", nullable = true)
    private Long localizacaoBancoTenantId;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "estado_ciclo_vida", nullable = false, length = 30)
    private EstadoCicloVidaTenant estadoCicloVida;

    /**
     * Cria um tenant no estado inicial aprovado, sem acesso empresarial e ainda sem localização de banco definida.
     *
     * @param subdominio - Subdomínio canônico previamente validado.
     * @throws ValidacaoException Se o subdomínio não for informado.
     */
    public TenantModel(SubdominioTenant subdominio) {
        if (subdominio == null) {
            throw new ValidacaoException(
                    "Subdominio do tenant obrigatorio."
            );
        }

        this.subdominio = subdominio.valor();
        this.acessoHabilitado = false;
        this.localizacaoBancoTenantId = null;
        this.estadoCicloVida = EstadoCicloVidaTenant.EM_PROVISIONAMENTO;
    }
}
