package com.empresa.erp.domain.plataforma.tenant.model;

import java.time.LocalDateTime;

import org.hibernate.annotations.Immutable;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Registro central da decisão explícita de ativação inicial, somente leitura no JPA. */
@Immutable
@Entity(name = "TenantAtivacaoModel")
@Table(name = "tenant_ativacao")
public class TenantAtivacaoModel {

    @Id
    @Column(name = "operacao_id")
    private Long operacaoId;

    @Column(name = "tenant_id", nullable = false)
    private Long tenantId;

    @Column(name = "localizacao_id", nullable = false)
    private Long localizacaoId;

    @Column(name = "autorizado_por", nullable = false)
    private Long autorizadoPor;

    @Column(name = "geracao_provisionamento", nullable = false)
    private long geracaoProvisionamento;

    @Column(name = "revisao_operacao", nullable = false, columnDefinition = "DATETIME(6)")
    private LocalDateTime revisaoOperacao;

    @Column(name = "revisao_tenant", nullable = false)
    private long revisaoTenant;

    @Column(name = "revisao_localizacao", nullable = false)
    private long revisaoLocalizacao;

    @Column(name = "revisao_servidor", nullable = false)
    private long revisaoServidor;

    @Column(name = "ativado_em", nullable = false, columnDefinition = "DATETIME(6)")
    private LocalDateTime ativadoEm;

    protected TenantAtivacaoModel() {
    }
}
