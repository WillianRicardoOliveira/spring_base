-- Catalogo central: identidade e estado do tenant (ADR-DPT-017/018, M02/M20).
CREATE TABLE tenant (
    id BIGINT NOT NULL AUTO_INCREMENT,
    subdominio VARCHAR(63)
        CHARACTER SET ascii
        COLLATE ascii_bin
        NOT NULL,
    estado_tenant VARCHAR(30)
        CHARACTER SET ascii
        COLLATE ascii_bin
        NOT NULL DEFAULT 'EM_PROVISIONAMENTO',

    PRIMARY KEY (id),

    CONSTRAINT uk_tenant_subdominio
        UNIQUE (subdominio),

    CONSTRAINT ck_tenant_subdominio_canonico
        CHECK (
            subdominio = LOWER(subdominio)
            AND subdominio REGEXP '^[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?$'
            AND LEFT(subdominio, 4) <> 'xn--'
        ),

    CONSTRAINT ck_tenant_estado
        CHECK (
            estado_tenant IN (
                'EM_PROVISIONAMENTO',
                'ATIVO',
                'SUSPENSO',
                'EM_REATIVACAO',
                'EM_ENCERRAMENTO',
                'ENCERRADO'
            )
        )
) ENGINE = InnoDB;
