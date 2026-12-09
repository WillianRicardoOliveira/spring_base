CREATE TABLE tenant_cadastro_inicial_evento (
    chave_idempotencia BINARY(16) NOT NULL,
    servidor_banco_id BIGINT NOT NULL,
    tenant_a_id BIGINT NOT NULL,
    tenant_b_id BIGINT NOT NULL,
    autorizado_por BIGINT NOT NULL,
    registrado_em DATETIME(6) NOT NULL DEFAULT (UTC_TIMESTAMP(6)),
    PRIMARY KEY (chave_idempotencia),
    UNIQUE KEY uk_tcie_servidor (servidor_banco_id),
    KEY ix_tcie_tenant_a (tenant_a_id),
    KEY ix_tcie_tenant_b (tenant_b_id),
    KEY ix_tcie_ator (autorizado_por),
    FOREIGN KEY (servidor_banco_id) REFERENCES servidor_banco (id) ON DELETE RESTRICT ON UPDATE RESTRICT,
    FOREIGN KEY (tenant_a_id) REFERENCES tenant (id) ON DELETE RESTRICT ON UPDATE RESTRICT,
    FOREIGN KEY (tenant_b_id) REFERENCES tenant (id) ON DELETE RESTRICT ON UPDATE RESTRICT,
    FOREIGN KEY (autorizado_por) REFERENCES usuario (id) ON DELETE RESTRICT ON UPDATE RESTRICT
) ENGINE=InnoDB;
