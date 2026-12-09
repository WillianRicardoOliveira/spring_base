CREATE TABLE tenant_revogacao_suspensao (
    tenant_id BIGINT NOT NULL,
    revisao_catalogo BIGINT NOT NULL,
    registrado_em DATETIME(6) NOT NULL DEFAULT (UTC_TIMESTAMP(6)),
    confirmado_em DATETIME(6) NULL,
    PRIMARY KEY (tenant_id, revisao_catalogo),
    KEY ix_trs_pendencia (confirmado_em, tenant_id, revisao_catalogo),
    CONSTRAINT fk_trs_suspensao FOREIGN KEY (tenant_id, revisao_catalogo)
        REFERENCES tenant_suspensao (tenant_id, revisao_catalogo) ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT ck_trs_confirmacao CHECK (confirmado_em IS NULL OR confirmado_em >= registrado_em)
) ENGINE=InnoDB;

INSERT INTO tenant_revogacao_suspensao (tenant_id, revisao_catalogo)
SELECT suspensao.tenant_id, suspensao.revisao_catalogo
FROM tenant_suspensao suspensao
JOIN tenant ON tenant.id = suspensao.tenant_id AND tenant.revisao_catalogo = suspensao.revisao_catalogo
WHERE tenant.estado_ciclo_vida = 'SUSPENSO' AND tenant.acesso_habilitado = FALSE;
