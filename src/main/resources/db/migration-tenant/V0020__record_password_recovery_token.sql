CREATE TABLE usuario_recuperacao_credencial (
    digest_token BINARY(32) NOT NULL,
    usuario_id BIGINT NOT NULL,
    revisao_emissao BIGINT NOT NULL,
    finalidade VARCHAR(24) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    emitido_em DATETIME(6) NOT NULL,
    expira_em DATETIME(6) NOT NULL,
    consumido_em DATETIME(6) NULL,
    PRIMARY KEY (digest_token),
    KEY ix_urc_usuario (usuario_id),
    KEY ix_urc_expira (expira_em),
    CONSTRAINT fk_urc_usuario FOREIGN KEY (usuario_id)
        REFERENCES usuario (id) ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT ck_urc_finalidade CHECK (CAST(finalidade AS BINARY) = 'RESET_SENHA'),
    CONSTRAINT ck_urc_validade CHECK (
        revisao_emissao > 0 AND expira_em > emitido_em
        AND (consumido_em IS NULL OR (consumido_em >= emitido_em AND consumido_em < expira_em))
    )
) ENGINE=InnoDB;
