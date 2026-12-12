CREATE TABLE servidor_banco_cadastro_evento (
    chave_idempotencia BINARY(16) NOT NULL,
    servidor_banco_id BIGINT NOT NULL,
    autorizado_por BIGINT NOT NULL,
    registrado_em DATETIME(6) NOT NULL DEFAULT (UTC_TIMESTAMP(6)),
    PRIMARY KEY (chave_idempotencia),
    UNIQUE KEY uk_sbce_servidor (servidor_banco_id),
    KEY ix_sbce_ator (autorizado_por),
    CONSTRAINT fk_sbce_servidor
        FOREIGN KEY (servidor_banco_id) REFERENCES servidor_banco (id) ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_sbce_ator
        FOREIGN KEY (autorizado_por) REFERENCES usuario (id) ON DELETE RESTRICT ON UPDATE RESTRICT
) ENGINE = InnoDB;
