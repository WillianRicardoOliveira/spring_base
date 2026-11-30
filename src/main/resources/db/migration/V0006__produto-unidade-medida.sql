-- Depende da V0005__unidade-medida.sql.
ALTER TABLE produto
    ADD COLUMN id_unidade_medida BIGINT NULL;

-- Cria UN somente onde estiver ausente e houver produtos a vincular.
INSERT INTO unidade_medida (
    id_organizacao,
    codigo,
    descricao,
    status,
    criado_em
)
SELECT DISTINCT
    p.id_organizacao,
    'UN',
    'Unidade',
    0,
    CURRENT_TIMESTAMP
FROM produto p
LEFT JOIN unidade_medida um
    ON um.id_organizacao = p.id_organizacao
    AND um.codigo = 'UN'
WHERE um.id IS NULL;

-- Inclui produtos REMOVIDOS e preserva seus demais campos.
UPDATE produto p
INNER JOIN unidade_medida um
    ON um.id_organizacao = p.id_organizacao
    AND um.codigo = 'UN'
SET p.id_unidade_medida = um.id
WHERE p.id_unidade_medida IS NULL;

ALTER TABLE unidade_medida
    ADD CONSTRAINT uk_unidade_medida_organizacao_id
        UNIQUE (id_organizacao, id);

ALTER TABLE produto
    MODIFY COLUMN id_unidade_medida BIGINT NOT NULL,

    ADD INDEX idx_produto_organizacao_unidade_medida (
        id_organizacao,
        id_unidade_medida
    ),

    ADD CONSTRAINT fk_produto_unidade_medida
        FOREIGN KEY (
            id_organizacao,
            id_unidade_medida
        )
        REFERENCES unidade_medida (
            id_organizacao,
            id
        );
