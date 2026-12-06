-- Bootstrap exclusivo de um banco central novo e vazio.
-- Esta migration pertence à localização Flyway db/migration-platform.
-- Não declarar nome físico de banco; o destino é selecionado por ambiente.

CREATE TABLE usuario (
    id BIGINT NOT NULL AUTO_INCREMENT,
    email VARCHAR(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_as_ci NOT NULL,
    senha VARCHAR(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin NOT NULL,
    status TINYINT NOT NULL DEFAULT 0,
    criado_em DATETIME,
    criado_por BIGINT,
    atualizado_em DATETIME,
    atualizado_por BIGINT,
    removido_em DATETIME,
    removido_por BIGINT,
    PRIMARY KEY (id),
    CONSTRAINT uk_usuario_email UNIQUE (email)
) ENGINE = InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;

CREATE TABLE permissao (
    id BIGINT NOT NULL AUTO_INCREMENT,
    nome VARCHAR(100) NOT NULL,
    chave VARCHAR(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin NOT NULL,
    descricao VARCHAR(255),
    status TINYINT NOT NULL DEFAULT 0,
    sistema BOOLEAN NOT NULL DEFAULT FALSE,
    escopo VARCHAR(30) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    criado_em DATETIME,
    criado_por BIGINT,
    atualizado_em DATETIME,
    atualizado_por BIGINT,
    removido_em DATETIME,
    removido_por BIGINT,
    PRIMARY KEY (id),
    CONSTRAINT uk_permissao_chave UNIQUE (chave)
) ENGINE = InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;

CREATE TABLE perfil_plataforma (
    id BIGINT NOT NULL AUTO_INCREMENT,
    nome VARCHAR(100) NOT NULL,
    descricao VARCHAR(255),
    tipo_sistema VARCHAR(50) CHARACTER SET ascii COLLATE ascii_bin,
    status TINYINT NOT NULL DEFAULT 0,
    criado_em DATETIME,
    criado_por BIGINT,
    atualizado_em DATETIME,
    atualizado_por BIGINT,
    removido_em DATETIME,
    removido_por BIGINT,
    PRIMARY KEY (id),
    CONSTRAINT uk_perfil_plataforma_tipo_sistema UNIQUE (tipo_sistema)
) ENGINE = InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;

CREATE TABLE perfil_plataforma_permissao (
    id BIGINT NOT NULL AUTO_INCREMENT,
    id_perfil_plataforma BIGINT NOT NULL,
    id_permissao BIGINT NOT NULL,
    status TINYINT NOT NULL DEFAULT 0,
    criado_em DATETIME,
    criado_por BIGINT,
    atualizado_em DATETIME,
    atualizado_por BIGINT,
    removido_em DATETIME,
    removido_por BIGINT,
    PRIMARY KEY (id),
    CONSTRAINT uk_perfil_plataforma_permissao_perfil_permissao
        UNIQUE (id_perfil_plataforma, id_permissao),
    CONSTRAINT fk_perfil_plataforma_permissao_perfil
        FOREIGN KEY (id_perfil_plataforma)
        REFERENCES perfil_plataforma (id),
    CONSTRAINT fk_perfil_plataforma_permissao_permissao
        FOREIGN KEY (id_permissao)
        REFERENCES permissao (id)
) ENGINE = InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;

CREATE INDEX idx_perfil_plataforma_permissao_perfil_status
    ON perfil_plataforma_permissao (
        id_perfil_plataforma,
        status,
        id_permissao
    );

CREATE TABLE usuario_perfil_plataforma (
    id BIGINT NOT NULL AUTO_INCREMENT,
    id_usuario BIGINT NOT NULL,
    id_perfil_plataforma BIGINT NOT NULL,
    status TINYINT NOT NULL DEFAULT 0,
    criado_em DATETIME,
    criado_por BIGINT,
    atualizado_em DATETIME,
    atualizado_por BIGINT,
    removido_em DATETIME,
    removido_por BIGINT,
    PRIMARY KEY (id),
    CONSTRAINT uk_usuario_perfil_plataforma_usuario_perfil
        UNIQUE (id_usuario, id_perfil_plataforma),
    CONSTRAINT fk_usuario_perfil_plataforma_usuario
        FOREIGN KEY (id_usuario)
        REFERENCES usuario (id),
    CONSTRAINT fk_usuario_perfil_plataforma_perfil
        FOREIGN KEY (id_perfil_plataforma)
        REFERENCES perfil_plataforma (id)
) ENGINE = InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;

CREATE INDEX idx_usuario_perfil_plataforma_usuario_status
    ON usuario_perfil_plataforma (
        id_usuario,
        status,
        id_perfil_plataforma
    );

CREATE TABLE usuario_sessao (
    id BIGINT NOT NULL AUTO_INCREMENT,
    id_usuario BIGINT NOT NULL,
    refresh_token_hash VARCHAR(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin NOT NULL,
    access_token_jti VARCHAR(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin,
    status TINYINT NOT NULL DEFAULT 0,
    expira_em DATETIME NOT NULL,
    revogado_em DATETIME,
    revogado_por BIGINT,
    motivo_revogacao VARCHAR(100),
    ip VARCHAR(45),
    user_agent VARCHAR(255),
    criado_em DATETIME,
    criado_por BIGINT,
    atualizado_em DATETIME,
    atualizado_por BIGINT,
    removido_em DATETIME,
    removido_por BIGINT,
    PRIMARY KEY (id),
    CONSTRAINT fk_usuario_sessao_usuario
        FOREIGN KEY (id_usuario)
        REFERENCES usuario (id),
    CONSTRAINT uk_usuario_sessao_refresh_token_hash
        UNIQUE (refresh_token_hash)
) ENGINE = InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;

CREATE INDEX idx_usuario_sessao_usuario_status
    ON usuario_sessao (id_usuario, status);

CREATE INDEX idx_usuario_sessao_expira_em
    ON usuario_sessao (expira_em);

CREATE INDEX idx_usuario_sessao_access_token_jti
    ON usuario_sessao (access_token_jti);

CREATE TABLE usuario_login_tentativa (
    id BIGINT NOT NULL AUTO_INCREMENT,
    email VARCHAR(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_as_ci NOT NULL,
    quantidade_falhas INT NOT NULL DEFAULT 0,
    ultima_falha_em DATETIME,
    bloqueado_ate DATETIME,
    status TINYINT NOT NULL DEFAULT 0,
    criado_em DATETIME,
    criado_por BIGINT,
    atualizado_em DATETIME,
    atualizado_por BIGINT,
    removido_em DATETIME,
    removido_por BIGINT,
    PRIMARY KEY (id),
    CONSTRAINT uk_usuario_login_tentativa_email UNIQUE (email)
) ENGINE = InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;

CREATE TABLE tenant (
    id BIGINT NOT NULL AUTO_INCREMENT,
    subdominio VARCHAR(63) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    acesso_habilitado BOOLEAN NOT NULL DEFAULT FALSE,
    localizacao_banco_tenant_id BIGINT NULL,
    estado_ciclo_vida VARCHAR(30) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_tenant_subdominio UNIQUE (subdominio),
    CONSTRAINT ck_tenant_subdominio_canonico CHECK (
        subdominio = LOWER(subdominio)
        AND subdominio REGEXP '^[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?$'
        AND LEFT(subdominio, 4) <> 'xn--'
    ),
    CONSTRAINT ck_tenant_acesso_habilitado CHECK (acesso_habilitado IN (0, 1)),
    CONSTRAINT ck_tenant_estado_ciclo_vida CHECK (
        estado_ciclo_vida IN (
            'EM_PROVISIONAMENTO',
            'ATIVO',
            'SUSPENSO',
            'EM_REATIVACAO',
            'EM_ENCERRAMENTO',
            'ENCERRADO'
        )
    )
) ENGINE = InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;

CREATE TABLE servidor_banco (
    id BIGINT NOT NULL AUTO_INCREMENT,
    hostname VARCHAR(253) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    porta SMALLINT UNSIGNED NOT NULL,
    estado_servidor VARCHAR(10) CHARACTER SET ascii COLLATE ascii_bin
        NOT NULL DEFAULT 'INATIVO',
    PRIMARY KEY (id),
    CONSTRAINT uk_servidor_banco_hostname_porta UNIQUE (hostname, porta),
    CONSTRAINT ck_servidor_banco_hostname_canonico CHECK (
        hostname = LOWER(hostname)
        AND hostname REGEXP
            '^[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?([.][a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?)*$'
        AND hostname NOT REGEXP '^[0-9.]+$'
    ),
    CONSTRAINT ck_servidor_banco_porta CHECK (porta BETWEEN 1 AND 65535),
    CONSTRAINT ck_servidor_banco_estado CHECK (
        estado_servidor IN ('ATIVO', 'DRENANDO', 'INATIVO')
    )
) ENGINE = InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;

CREATE TABLE localizacao_banco_tenant (
    id BIGINT NOT NULL AUTO_INCREMENT,
    tenant_id BIGINT NOT NULL,
    servidor_banco_id BIGINT NOT NULL,
    nome_banco VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    referencia_segredo VARCHAR(255) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    versao_schema_esperada VARCHAR(50) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    estado_localizacao VARCHAR(20) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_localizacao_tenant_id UNIQUE (tenant_id, id),
    CONSTRAINT uk_localizacao_servidor_banco UNIQUE (servidor_banco_id, nome_banco),
    CONSTRAINT ck_localizacao_nome_banco_canonico CHECK (
        nome_banco = LOWER(nome_banco)
        AND nome_banco REGEXP '^[a-z][a-z0-9_]{0,63}$'
        AND nome_banco NOT IN (
            'mysql',
            'information_schema',
            'performance_schema',
            'sys'
        )
    ),
    CONSTRAINT ck_localizacao_referencia_segredo CHECK (
        CHAR_LENGTH(TRIM(referencia_segredo)) > 0
    ),
    CONSTRAINT ck_localizacao_versao_schema CHECK (
        versao_schema_esperada REGEXP '^[0-9]+([._][0-9]+)*$'
    ),
    CONSTRAINT ck_localizacao_estado CHECK (
        estado_localizacao IN ('PREPARANDO', 'PRONTA', 'DESATIVADA')
    ),
    CONSTRAINT fk_localizacao_tenant
        FOREIGN KEY (tenant_id)
        REFERENCES tenant (id)
        ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_localizacao_servidor
        FOREIGN KEY (servidor_banco_id)
        REFERENCES servidor_banco (id)
        ON DELETE RESTRICT ON UPDATE RESTRICT
) ENGINE = InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;

ALTER TABLE tenant
    ADD INDEX ix_tenant_id_localizacao (
        id,
        localizacao_banco_tenant_id
    ),
    ADD CONSTRAINT fk_tenant_localizacao
        FOREIGN KEY (id, localizacao_banco_tenant_id)
        REFERENCES localizacao_banco_tenant (tenant_id, id)
        ON DELETE RESTRICT ON UPDATE RESTRICT;