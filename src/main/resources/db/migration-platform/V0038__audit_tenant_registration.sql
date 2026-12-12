CREATE TABLE tenant_cadastro_evento (
    chave_idempotencia BINARY(16) NOT NULL,
    tenant_id BIGINT NOT NULL,
    autorizado_por BIGINT NOT NULL,
    registrado_em DATETIME(6) NOT NULL DEFAULT (UTC_TIMESTAMP(6)),
    PRIMARY KEY (chave_idempotencia),
    UNIQUE KEY uk_tce_tenant (tenant_id),
    KEY ix_tce_ator (autorizado_por),
    CONSTRAINT fk_tce_tenant
        FOREIGN KEY (tenant_id) REFERENCES tenant (id) ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_tce_ator
        FOREIGN KEY (autorizado_por) REFERENCES usuario (id) ON DELETE RESTRICT ON UPDATE RESTRICT
) ENGINE = InnoDB;
