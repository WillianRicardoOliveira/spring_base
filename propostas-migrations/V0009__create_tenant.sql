CREATE TABLE tenant (
    id BIGINT NOT NULL AUTO_INCREMENT,
    subdominio VARCHAR(63)
        CHARACTER SET ascii
        COLLATE ascii_bin
        NOT NULL,
    acesso_habilitado BOOLEAN NOT NULL DEFAULT FALSE,
    localizacao_banco_tenant_id BIGINT NULL,
    estado_ciclo_vida VARCHAR(30)
        CHARACTER SET ascii
        COLLATE ascii_bin
        NOT NULL,

    PRIMARY KEY (id),

    CONSTRAINT uk_tenant_subdominio
        UNIQUE (subdominio),

    CONSTRAINT ck_tenant_subdominio_canonico
        CHECK (
            subdominio = LOWER(subdominio)
            AND subdominio REGEXP '^[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?$'
            AND LEFT(subdominio, 4) <> 'xn--'
        ),

    CONSTRAINT ck_tenant_acesso_habilitado
        CHECK (acesso_habilitado IN (0, 1)),

    CONSTRAINT ck_tenant_estado_ciclo_vida
        CHECK (
            estado_ciclo_vida IN (
                'EM_PROVISIONAMENTO',
                'ATIVO',
                'SUSPENSO',
                'EM_REATIVACAO',
                'EM_ENCERRAMENTO',
                'ENCERRADO'
            )
        )
) ENGINE = InnoDB;
