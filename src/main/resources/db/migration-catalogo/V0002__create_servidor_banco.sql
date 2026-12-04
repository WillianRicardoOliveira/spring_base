-- Catalogo central: cadastro do endpoint e estado operacional do servidor de banco.
CREATE TABLE servidor_banco (
    id BIGINT NOT NULL AUTO_INCREMENT,
    hostname VARCHAR(253)
        CHARACTER SET ascii
        COLLATE ascii_bin
        NOT NULL,
    porta SMALLINT UNSIGNED NOT NULL,
    estado_servidor VARCHAR(10)
        CHARACTER SET ascii
        COLLATE ascii_bin
        NOT NULL DEFAULT 'ATIVO',

    PRIMARY KEY (id),

    CONSTRAINT uk_servidor_banco_hostname_porta
        UNIQUE (hostname, porta),

    CONSTRAINT ck_servidor_banco_hostname_canonico
        CHECK (
            hostname = LOWER(hostname)
            AND hostname REGEXP '^[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?(\\.[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?)*$'
            AND RIGHT(hostname, 1) <> '-'
        ),

    CONSTRAINT ck_servidor_banco_porta
        CHECK (porta BETWEEN 1 AND 65535),

    CONSTRAINT ck_servidor_banco_estado
        CHECK (estado_servidor IN ('ATIVO', 'DRENANDO', 'INATIVO'))
) ENGINE = InnoDB;
