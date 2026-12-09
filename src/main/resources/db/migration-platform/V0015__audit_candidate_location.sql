CREATE TABLE tenant_localizacao_registro (
    localizacao_id BIGINT NOT NULL,
    autorizado_por BIGINT NOT NULL,
    registrado_em DATETIME(6) NOT NULL DEFAULT (UTC_TIMESTAMP(6)),
    PRIMARY KEY (localizacao_id),
    KEY ix_tlr_ator (autorizado_por),
    FOREIGN KEY (localizacao_id) REFERENCES localizacao_banco_tenant (id) ON DELETE RESTRICT ON UPDATE RESTRICT,
    FOREIGN KEY (autorizado_por) REFERENCES usuario (id) ON DELETE RESTRICT ON UPDATE RESTRICT
) ENGINE=InnoDB;
