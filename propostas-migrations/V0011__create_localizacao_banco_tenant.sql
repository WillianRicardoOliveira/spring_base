CREATE TABLE localizacao_banco_tenant (
    id BIGINT NOT NULL AUTO_INCREMENT,
    tenant_id BIGINT NOT NULL,
    servidor_banco_id BIGINT NOT NULL,
    nome_banco VARCHAR(64)
        CHARACTER SET ascii
        COLLATE ascii_bin
        NOT NULL,
    referencia_segredo VARCHAR(255)
        CHARACTER SET ascii
        COLLATE ascii_bin
        NOT NULL,
    versao_schema_esperada VARCHAR(50)
        CHARACTER SET ascii
        COLLATE ascii_bin
        NOT NULL,
    estado_localizacao VARCHAR(20)
        CHARACTER SET ascii
        COLLATE ascii_bin
        NOT NULL,

    PRIMARY KEY (id),

    CONSTRAINT uk_localizacao_tenant_id
        UNIQUE (tenant_id, id),

    CONSTRAINT uk_localizacao_servidor_banco
        UNIQUE (servidor_banco_id, nome_banco),

    CONSTRAINT ck_localizacao_nome_banco_canonico
        CHECK (
            nome_banco = LOWER(nome_banco)
            AND nome_banco REGEXP '^[a-z][a-z0-9_]{0,63}$'
            AND nome_banco NOT IN (
                'mysql',
                'information_schema',
                'performance_schema',
                'sys'
            )
        ),

    CONSTRAINT ck_localizacao_referencia_segredo
        CHECK (CHAR_LENGTH(TRIM(referencia_segredo)) > 0),

    CONSTRAINT ck_localizacao_versao_schema
        CHECK (
            versao_schema_esperada REGEXP '^[0-9]+([._][0-9]+)*$'
        ),

    CONSTRAINT ck_localizacao_estado
        CHECK (
            estado_localizacao IN (
                'PREPARANDO',
                'PRONTA',
                'DESATIVADA'
            )
        ),

    CONSTRAINT fk_localizacao_tenant
        FOREIGN KEY (tenant_id)
        REFERENCES tenant (id)
        ON DELETE RESTRICT
        ON UPDATE RESTRICT,

    CONSTRAINT fk_localizacao_servidor
        FOREIGN KEY (servidor_banco_id)
        REFERENCES servidor_banco (id)
        ON DELETE RESTRICT
        ON UPDATE RESTRICT
) ENGINE = InnoDB;
