CREATE TABLE unidade_medida (
    id BIGINT NOT NULL AUTO_INCREMENT,
    id_organizacao BIGINT NOT NULL,
    codigo VARCHAR(20) NOT NULL,
    descricao VARCHAR(100) NOT NULL,
    status TINYINT NOT NULL DEFAULT 0,
    criado_em DATETIME,
    criado_por BIGINT,
    atualizado_em DATETIME,
    atualizado_por BIGINT,
    removido_em DATETIME,
    removido_por BIGINT,

    PRIMARY KEY (id),

    CONSTRAINT fk_unidade_medida_organizacao
        FOREIGN KEY (id_organizacao)
        REFERENCES organizacao (id),

    CONSTRAINT uk_unidade_medida_organizacao_codigo
        UNIQUE (id_organizacao, codigo),

    CONSTRAINT ck_unidade_medida_codigo_nao_vazio
        CHECK (CHAR_LENGTH(TRIM(codigo)) > 0),

    CONSTRAINT ck_unidade_medida_descricao_nao_vazia
        CHECK (CHAR_LENGTH(TRIM(descricao)) > 0)
) ENGINE = InnoDB;

INSERT INTO unidade_medida (
    id_organizacao,
    codigo,
    descricao,
    status,
    criado_em
)
SELECT
    id,
    'UN',
    'Unidade',
    0,
    CURRENT_TIMESTAMP
FROM organizacao;
