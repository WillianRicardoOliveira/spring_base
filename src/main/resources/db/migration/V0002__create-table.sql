-- Acrescenta os campos inicialmente opcionais
-- para permitir a conversão dos registros existentes.
ALTER TABLE usuario_perfil
    ADD COLUMN tipo_abrangencia VARCHAR(50)
        CHARACTER SET ascii
        COLLATE ascii_bin
        NULL,
    ADD COLUMN id_alvo_abrangencia BIGINT NULL;

-- Preserva todas as atribuições existentes
-- como concessões organizacionais.
UPDATE usuario_perfil AS up
INNER JOIN usuario_organizacao AS uo
    ON uo.id = up.id_usuario_organizacao
SET
    up.tipo_abrangencia = 'ORGANIZACAO',
    up.id_alvo_abrangencia = uo.id_organizacao;

-- Exige abrangência explícita nas novas atribuições.
ALTER TABLE usuario_perfil
    MODIFY COLUMN tipo_abrangencia VARCHAR(50)
        CHARACTER SET ascii
        COLLATE ascii_bin
        NOT NULL,
    MODIFY COLUMN id_alvo_abrangencia BIGINT NOT NULL,
    ADD CONSTRAINT ck_usuario_perfil_alvo_positivo
        CHECK (id_alvo_abrangencia > 0),
    ADD CONSTRAINT ck_usuario_perfil_tipo_nao_vazio
        CHECK (
            CHAR_LENGTH(TRIM(tipo_abrangencia)) > 0
        );

-- Mantém o histórico de atribuições removidas,
-- impedindo duplicidades entre atribuições ativas.
ALTER TABLE usuario_perfil
    ADD COLUMN marcador_ativo TINYINT
        GENERATED ALWAYS AS (
            CASE
                WHEN status = 0 THEN 1
                ELSE NULL
            END
        ) STORED,
    ADD CONSTRAINT uk_usuario_perfil_abrangencia_ativa
        UNIQUE (
            id_usuario_organizacao,
            id_perfil,
            tipo_abrangencia,
            id_alvo_abrangencia,
            marcador_ativo
        );
        
-- Declara as abrangências nas quais uma permissão
-- pode ser concedida por atribuição de perfil.
CREATE TABLE permissao_abrangencia (
    id BIGINT NOT NULL AUTO_INCREMENT,

    id_permissao BIGINT NOT NULL,

    tipo_abrangencia VARCHAR(50)
        CHARACTER SET ascii
        COLLATE ascii_bin
        NOT NULL,

    PRIMARY KEY (id),

    CONSTRAINT fk_permissao_abrangencia_permissao
        FOREIGN KEY (id_permissao)
        REFERENCES permissao (id),

    CONSTRAINT uk_permissao_abrangencia
        UNIQUE (
            id_permissao,
            tipo_abrangencia
        ),

    CONSTRAINT ck_permissao_abrangencia_tipo_nao_vazio
        CHECK (
            CHAR_LENGTH(TRIM(tipo_abrangencia)) > 0
        )
);

-- Preserva a classificação das permissões organizacionais
-- existentes, incluindo as atualmente inativas.
--
-- Esta classificação não ativa permissões nem concede
-- acesso a usuários ou perfis.
INSERT INTO permissao_abrangencia (
    id_permissao,
    tipo_abrangencia
)
SELECT
    id,
    'ORGANIZACAO'
FROM permissao
WHERE escopo = 'ORGANIZACAO';