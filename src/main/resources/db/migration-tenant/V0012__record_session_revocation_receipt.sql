CREATE TABLE tenant_recibo_revogacao_sessao (
    evento_id BINARY(16) NOT NULL,
    tenant_id BIGINT NOT NULL,
    sessao_id BIGINT NOT NULL,
    usuario_id BIGINT NOT NULL,
    geracao BIGINT NOT NULL,
    recibo_sha256 BINARY(32) NOT NULL,
    revogado_em DATETIME(6) NOT NULL DEFAULT (UTC_TIMESTAMP(6)),
    PRIMARY KEY (evento_id),
    UNIQUE KEY uk_trrs_sessao (tenant_id, sessao_id, geracao),
    CONSTRAINT ck_trrs_identidade CHECK (tenant_id > 0 AND sessao_id > 0 AND usuario_id > 0 AND geracao > 0)
) ENGINE=InnoDB;
