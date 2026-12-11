CREATE TABLE movimento_estoque (
    id BIGINT NOT NULL AUTO_INCREMENT,
    id_organizacao BIGINT NOT NULL,
    id_estabelecimento BIGINT NOT NULL,
    id_produto BIGINT NOT NULL,
    id_unidade_medida BIGINT NOT NULL,
    id_usuario BIGINT NOT NULL,
    tipo VARCHAR(7) NOT NULL,
    quantidade DECIMAL(19, 6) NOT NULL,
    chave_idempotencia BINARY(16) NOT NULL,
    referencia_origem VARCHAR(160),
    motivo_estorno VARCHAR(250),
    id_movimento_original BIGINT,
    registrado_em DATETIME(6) NOT NULL DEFAULT (UTC_TIMESTAMP(6)),

    PRIMARY KEY (id),
    UNIQUE KEY uk_mov_estoque_chave (id_organizacao, chave_idempotencia),
    UNIQUE KEY uk_mov_estoque_estorno (id_movimento_original),
    KEY ix_mov_estoque_historico
        (id_organizacao, id_estabelecimento, id_produto, registrado_em, id),

    CONSTRAINT fk_mov_estoque_org
        FOREIGN KEY (id_organizacao) REFERENCES organizacao (id),
    CONSTRAINT fk_mov_estoque_estab
        FOREIGN KEY (id_estabelecimento) REFERENCES estabelecimento (id),
    CONSTRAINT fk_mov_estoque_produto
        FOREIGN KEY (id_produto) REFERENCES produto (id),
    CONSTRAINT fk_mov_estoque_unidade
        FOREIGN KEY (id_organizacao, id_unidade_medida)
        REFERENCES unidade_medida (id_organizacao, id),
    CONSTRAINT fk_mov_estoque_usuario
        FOREIGN KEY (id_usuario) REFERENCES usuario (id),
    CONSTRAINT fk_mov_estoque_original
        FOREIGN KEY (id_movimento_original) REFERENCES movimento_estoque (id),

    CONSTRAINT ck_mov_estoque_quantidade CHECK (quantidade > 0),
    CONSTRAINT ck_mov_estoque_tipo CHECK (
        (tipo = 'ENTRADA' AND id_movimento_original IS NULL
            AND referencia_origem IS NOT NULL AND TRIM(referencia_origem) <> ''
            AND motivo_estorno IS NULL)
        OR
        (tipo = 'ESTORNO' AND id_movimento_original IS NOT NULL
            AND referencia_origem IS NULL
            AND motivo_estorno IS NOT NULL AND TRIM(motivo_estorno) <> '')
    )
) ENGINE = InnoDB;
