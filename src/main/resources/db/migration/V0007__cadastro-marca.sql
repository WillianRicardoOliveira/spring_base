-- Cadastro de Marcas: RF-MARCA / ET-MARCA.
CREATE TABLE marca (
    id BIGINT NOT NULL AUTO_INCREMENT,
    id_organizacao BIGINT NOT NULL,
    nome VARCHAR(100) NOT NULL,
    status TINYINT NOT NULL DEFAULT 0,
    criado_em DATETIME,
    criado_por BIGINT,
    atualizado_em DATETIME,
    atualizado_por BIGINT,
    removido_em DATETIME,
    removido_por BIGINT,

    PRIMARY KEY (id),

    CONSTRAINT fk_marca_organizacao
        FOREIGN KEY (id_organizacao)
        REFERENCES organizacao (id),

    CONSTRAINT ck_marca_nome_nao_vazio
        CHECK (CHAR_LENGTH(TRIM(nome)) > 0)
) ENGINE = InnoDB;

CREATE UNIQUE INDEX uk_marca_organizacao_nome
ON marca (
    id_organizacao,
    (
        CAST(
            CASE
                WHEN status IN (0, 1) THEN TRIM(nome)
                ELSE NULL
            END
            AS CHAR(100) CHARACTER SET utf8mb4
        ) COLLATE utf8mb4_0900_ai_ci
    )
);

CREATE INDEX idx_marca_organizacao_status_id
ON marca (id_organizacao, status, id);
