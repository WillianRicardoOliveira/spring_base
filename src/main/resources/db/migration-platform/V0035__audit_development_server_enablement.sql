CREATE TABLE servidor_banco_habilitacao_dev (
    chave_idempotencia BINARY(16) NOT NULL,
    servidor_banco_id BIGINT NOT NULL,
    autorizado_por BIGINT NOT NULL,
    revisao_anterior BIGINT NOT NULL,
    revisao_resultante BIGINT NOT NULL,
    registrado_em DATETIME(6) NOT NULL DEFAULT (UTC_TIMESTAMP(6)),
    PRIMARY KEY (chave_idempotencia),
    UNIQUE KEY uk_sbhd_servidor_revisao (servidor_banco_id, revisao_resultante),
    KEY ix_sbhd_ator (autorizado_por),
    CONSTRAINT fk_sbhd_servidor FOREIGN KEY (servidor_banco_id)
        REFERENCES servidor_banco (id) ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_sbhd_ator FOREIGN KEY (autorizado_por)
        REFERENCES usuario (id) ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT ck_sbhd_revisao CHECK (
        revisao_anterior >= 0
        AND revisao_resultante > 0
        AND revisao_anterior = revisao_resultante - 1
    )
) ENGINE=InnoDB;
