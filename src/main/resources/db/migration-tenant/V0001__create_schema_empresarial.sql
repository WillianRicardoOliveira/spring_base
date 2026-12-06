-- Baseline exclusiva de bancos empresariais novos e vazios.
-- Consolida o estado final do DDL legado V0001–V0008 para as tabelas do tenant.
-- Catálogos locais não compartilham registros com a plataforma.

-- Identidades, organização e catálogos locais.
CREATE TABLE usuario (
    id BIGINT NOT NULL AUTO_INCREMENT,
    email VARCHAR(100) NOT NULL,
    senha VARCHAR(255) NOT NULL,
    status TINYINT NOT NULL DEFAULT 0,
    criado_em DATETIME,
    criado_por BIGINT,
    atualizado_em DATETIME,
    atualizado_por BIGINT,
    removido_em DATETIME,
    removido_por BIGINT,
    PRIMARY KEY (id),
    CONSTRAINT uk_usuario_email
        UNIQUE (email)
) ENGINE = InnoDB;

CREATE TABLE organizacao (
    id BIGINT NOT NULL AUTO_INCREMENT,
    nome VARCHAR(100) NOT NULL,
    status TINYINT NOT NULL DEFAULT 0,
    criado_em DATETIME,
    criado_por BIGINT,
    atualizado_em DATETIME,
    atualizado_por BIGINT,
    removido_em DATETIME,
    removido_por BIGINT,
    PRIMARY KEY (id)
) ENGINE = InnoDB;

CREATE INDEX idx_organizacao_nome_status
ON organizacao (
    nome,
    status
);

CREATE TABLE convite_organizacao (
    id BIGINT NOT NULL AUTO_INCREMENT,
    nome_organizacao VARCHAR(100) NOT NULL,
    email_administrador VARCHAR(100) NOT NULL,
    email_pendente VARCHAR(100),
    token_hash VARCHAR(64) NOT NULL,
    expira_em DATETIME NOT NULL,
    aceito_em DATETIME,
    status VARCHAR(30) NOT NULL,
    criado_em DATETIME,
    criado_por BIGINT,
    atualizado_em DATETIME,
    atualizado_por BIGINT,
    removido_em DATETIME,
    removido_por BIGINT,
    PRIMARY KEY (id),
    CONSTRAINT uk_convite_organizacao_token_hash
        UNIQUE (token_hash),
    CONSTRAINT uk_convite_organizacao_email_pendente
        UNIQUE (email_pendente)
) ENGINE = InnoDB;

CREATE INDEX idx_convite_organizacao_email_status_expiracao
ON convite_organizacao (
    email_administrador,
    status,
    expira_em
);

CREATE TABLE permissao (
    id BIGINT NOT NULL AUTO_INCREMENT,
    nome VARCHAR(100) NOT NULL,
    chave VARCHAR(100) NOT NULL,
    descricao VARCHAR(255),
    status TINYINT NOT NULL DEFAULT 0,
    sistema BOOLEAN NOT NULL DEFAULT FALSE,
    escopo VARCHAR(30) NOT NULL,
    criado_em DATETIME,
    criado_por BIGINT,
    atualizado_em DATETIME,
    atualizado_por BIGINT,
    removido_em DATETIME,
    removido_por BIGINT,
    PRIMARY KEY (id),
    CONSTRAINT uk_permissao_chave
        UNIQUE (chave)
) ENGINE = InnoDB;

CREATE TABLE pais (
    codigo CHAR(2) NOT NULL,
    nome VARCHAR(100) NOT NULL,
    status TINYINT NOT NULL DEFAULT 0,
    criado_em DATETIME,
    criado_por BIGINT,
    atualizado_em DATETIME,
    atualizado_por BIGINT,
    removido_em DATETIME,
    removido_por BIGINT,
    PRIMARY KEY (codigo),
    CONSTRAINT uk_pais_nome
        UNIQUE (nome)
) ENGINE = InnoDB;

CREATE INDEX idx_pais_nome_status
ON pais (
    nome,
    status
);

CREATE TABLE tipo_documento_fiscal (
    codigo VARCHAR(30) NOT NULL,
    nome VARCHAR(100) NOT NULL,
    status TINYINT NOT NULL DEFAULT 0,
    criado_em DATETIME,
    criado_por BIGINT,
    atualizado_em DATETIME,
    atualizado_por BIGINT,
    removido_em DATETIME,
    removido_por BIGINT,
    PRIMARY KEY (codigo),
    CONSTRAINT uk_tipo_documento_fiscal_nome
        UNIQUE (nome)
) ENGINE = InnoDB;

CREATE INDEX idx_tipo_documento_fiscal_nome_status
ON tipo_documento_fiscal (
    nome,
    status
);

-- Sessões, vínculos e abrangências.
CREATE TABLE usuario_sessao (
    id BIGINT NOT NULL AUTO_INCREMENT,
    id_usuario BIGINT NOT NULL,
    refresh_token_hash VARCHAR(64) NOT NULL,
    access_token_jti VARCHAR(100),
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
) ENGINE = InnoDB;

CREATE INDEX idx_usuario_sessao_usuario_status
ON usuario_sessao (
    id_usuario,
    status
);

CREATE INDEX idx_usuario_sessao_expira_em
ON usuario_sessao (
    expira_em
);

CREATE INDEX idx_usuario_sessao_access_token_jti
ON usuario_sessao (
    access_token_jti
);

CREATE TABLE usuario_login_tentativa (
    id BIGINT NOT NULL AUTO_INCREMENT,
    email VARCHAR(100) NOT NULL,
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
    CONSTRAINT uk_usuario_login_tentativa_email
        UNIQUE (email)
) ENGINE = InnoDB;

CREATE TABLE usuario_organizacao (
    id BIGINT NOT NULL AUTO_INCREMENT,
    id_usuario BIGINT NOT NULL,
    id_organizacao BIGINT NOT NULL,
    status TINYINT NOT NULL DEFAULT 0,
    criado_em DATETIME,
    criado_por BIGINT,
    atualizado_em DATETIME,
    atualizado_por BIGINT,
    removido_em DATETIME,
    removido_por BIGINT,
    PRIMARY KEY (id),
    CONSTRAINT uk_usuario_organizacao_usuario_organizacao
        UNIQUE (
            id_usuario,
            id_organizacao
        ),
    CONSTRAINT fk_usuario_organizacao_usuario
        FOREIGN KEY (id_usuario)
        REFERENCES usuario (id),
    CONSTRAINT fk_usuario_organizacao_organizacao
        FOREIGN KEY (id_organizacao)
        REFERENCES organizacao (id)
) ENGINE = InnoDB;

CREATE INDEX idx_usuario_organizacao_usuario_status
ON usuario_organizacao (
    id_usuario,
    status,
    id_organizacao
);

CREATE TABLE perfil (
    id BIGINT NOT NULL AUTO_INCREMENT,
    id_organizacao BIGINT NOT NULL,
    nome VARCHAR(100) NOT NULL,
    descricao VARCHAR(255),
    tipo_sistema VARCHAR(50),
    status TINYINT NOT NULL DEFAULT 0,
    criado_em DATETIME,
    criado_por BIGINT,
    atualizado_em DATETIME,
    atualizado_por BIGINT,
    removido_em DATETIME,
    removido_por BIGINT,
    PRIMARY KEY (id),
    CONSTRAINT uk_perfil_organizacao_tipo_sistema
        UNIQUE (
            id_organizacao,
            tipo_sistema
        ),
    CONSTRAINT fk_perfil_organizacao
        FOREIGN KEY (id_organizacao)
        REFERENCES organizacao (id)
) ENGINE = InnoDB;

CREATE INDEX idx_perfil_organizacao_status_nome
ON perfil (
    id_organizacao,
    status,
    nome
);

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
) ENGINE = InnoDB;

CREATE TABLE pais_tipo_documento_fiscal (
    pais CHAR(2) NOT NULL,
    tipo_documento_fiscal VARCHAR(30) NOT NULL,
    status TINYINT NOT NULL DEFAULT 0,
    criado_em DATETIME,
    criado_por BIGINT,
    atualizado_em DATETIME,
    atualizado_por BIGINT,
    removido_em DATETIME,
    removido_por BIGINT,
    PRIMARY KEY (
        pais,
        tipo_documento_fiscal
    ),
    CONSTRAINT fk_pais_tipo_documento_fiscal_pais
        FOREIGN KEY (pais)
        REFERENCES pais (codigo),
    CONSTRAINT fk_pais_tipo_documento_fiscal_tipo
        FOREIGN KEY (tipo_documento_fiscal)
        REFERENCES tipo_documento_fiscal (codigo)
) ENGINE = InnoDB;

CREATE INDEX idx_pais_tipo_documento_fiscal_tipo_status
ON pais_tipo_documento_fiscal (
    tipo_documento_fiscal,
    status
);

-- Autorização e configuração empresarial.
CREATE TABLE perfil_permissao (
    id BIGINT NOT NULL AUTO_INCREMENT,
    id_perfil BIGINT NOT NULL,
    id_permissao BIGINT NOT NULL,
    status TINYINT NOT NULL DEFAULT 0,
    criado_em DATETIME,
    criado_por BIGINT,
    atualizado_em DATETIME,
    atualizado_por BIGINT,
    removido_em DATETIME,
    removido_por BIGINT,
    PRIMARY KEY (id),
    CONSTRAINT uk_perfil_permissao_perfil_permissao
        UNIQUE (
            id_perfil,
            id_permissao
        ),
    CONSTRAINT fk_perfil_permissao_perfil
        FOREIGN KEY (id_perfil)
        REFERENCES perfil (id),
    CONSTRAINT fk_perfil_permissao_permissao
        FOREIGN KEY (id_permissao)
        REFERENCES permissao (id)
) ENGINE = InnoDB;

CREATE INDEX idx_perfil_permissao_perfil_status_permissao
ON perfil_permissao (
    id_perfil,
    status,
    id_permissao
);

CREATE TABLE usuario_perfil (
    id BIGINT NOT NULL AUTO_INCREMENT,
    id_usuario_organizacao BIGINT NOT NULL,
    id_perfil BIGINT NOT NULL,
    status TINYINT NOT NULL DEFAULT 0,
    criado_em DATETIME,
    criado_por BIGINT,
    atualizado_em DATETIME,
    atualizado_por BIGINT,
    removido_em DATETIME,
    removido_por BIGINT,
    tipo_abrangencia VARCHAR(50) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    id_alvo_abrangencia BIGINT NOT NULL,
    marcador_ativo TINYINT GENERATED ALWAYS AS (
        CASE WHEN status = 0 THEN 1 ELSE NULL END
    ) STORED,
    PRIMARY KEY (id),
    CONSTRAINT fk_usuario_perfil_usuario_organizacao
        FOREIGN KEY (id_usuario_organizacao)
        REFERENCES usuario_organizacao (id),
    CONSTRAINT fk_usuario_perfil_perfil
        FOREIGN KEY (id_perfil)
        REFERENCES perfil (id),
    CONSTRAINT ck_usuario_perfil_alvo_positivo
        CHECK (id_alvo_abrangencia > 0),
    CONSTRAINT ck_usuario_perfil_tipo_nao_vazio
        CHECK (CHAR_LENGTH(TRIM(tipo_abrangencia)) > 0),
    CONSTRAINT uk_usuario_perfil_abrangencia_ativa
        UNIQUE (id_usuario_organizacao, id_perfil, tipo_abrangencia,
                id_alvo_abrangencia, marcador_ativo)
) ENGINE = InnoDB;

CREATE INDEX idx_usuario_perfil_vinculo_status_perfil
ON usuario_perfil (
    id_usuario_organizacao,
    status,
    id_perfil
);

CREATE TABLE empresa (
    id BIGINT NOT NULL AUTO_INCREMENT,
    id_organizacao BIGINT NOT NULL,
    id_empresa_controladora BIGINT,
    nome VARCHAR(100) NOT NULL,
    razao_social VARCHAR(150) NOT NULL,
    pais CHAR(2) NOT NULL,
    tipo_documento_fiscal VARCHAR(30) NOT NULL,
    documento_fiscal VARCHAR(30) NOT NULL,
    inscricao_estadual VARCHAR(30),
    inscricao_municipal VARCHAR(30),
    status TINYINT NOT NULL DEFAULT 0,
    criado_em DATETIME,
    criado_por BIGINT,
    atualizado_em DATETIME,
    atualizado_por BIGINT,
    removido_em DATETIME,
    removido_por BIGINT,
    PRIMARY KEY (id),
    CONSTRAINT uk_empresa_organizacao_id
        UNIQUE (
            id_organizacao,
            id
        ),
    CONSTRAINT uk_empresa_organizacao_documento_fiscal
        UNIQUE (
            id_organizacao,
            pais,
            tipo_documento_fiscal,
            documento_fiscal
        ),
    CONSTRAINT fk_empresa_organizacao
        FOREIGN KEY (id_organizacao)
        REFERENCES organizacao (id),
    CONSTRAINT fk_empresa_pais
        FOREIGN KEY (pais)
        REFERENCES pais (codigo),
    CONSTRAINT fk_empresa_tipo_documento_fiscal
        FOREIGN KEY (tipo_documento_fiscal)
        REFERENCES tipo_documento_fiscal (codigo),
    CONSTRAINT fk_empresa_pais_tipo_documento_fiscal
        FOREIGN KEY (
            pais,
            tipo_documento_fiscal
        )
        REFERENCES pais_tipo_documento_fiscal (
            pais,
            tipo_documento_fiscal
        )
) ENGINE = InnoDB;

CREATE INDEX idx_empresa_organizacao_nome_status
ON empresa (
    id_organizacao,
    nome,
    status
);

CREATE INDEX idx_empresa_controladora_status
ON empresa (
    id_organizacao,
    id_empresa_controladora,
    status
);

ALTER TABLE empresa
ADD CONSTRAINT fk_empresa_controladora
    FOREIGN KEY (
        id_organizacao,
        id_empresa_controladora
    )
    REFERENCES empresa (
        id_organizacao,
        id
    );

CREATE TABLE estabelecimento (
    id BIGINT NOT NULL AUTO_INCREMENT,
    id_empresa BIGINT NOT NULL,
    nome VARCHAR(100) NOT NULL,
    tipo VARCHAR(30) NOT NULL,
    pais CHAR(2) NOT NULL,
    tipo_documento_fiscal VARCHAR(30),
    documento_fiscal VARCHAR(30),
    inscricao_estadual VARCHAR(30),
    inscricao_municipal VARCHAR(30),
    status TINYINT NOT NULL DEFAULT 0,
    criado_em DATETIME,
    criado_por BIGINT,
    atualizado_em DATETIME,
    atualizado_por BIGINT,
    removido_em DATETIME,
    removido_por BIGINT,
    PRIMARY KEY (id),
    CONSTRAINT uk_estabelecimento_empresa_id
        UNIQUE (
            id_empresa,
            id
        ),
    CONSTRAINT uk_estabelecimento_empresa_documento_fiscal
        UNIQUE (
            id_empresa,
            pais,
            tipo_documento_fiscal,
            documento_fiscal
        ),
    CONSTRAINT fk_estabelecimento_empresa
        FOREIGN KEY (id_empresa)
        REFERENCES empresa (id),
    CONSTRAINT fk_estabelecimento_pais
        FOREIGN KEY (pais)
        REFERENCES pais (codigo),
    CONSTRAINT fk_estabelecimento_tipo_documento_fiscal
        FOREIGN KEY (tipo_documento_fiscal)
        REFERENCES tipo_documento_fiscal (codigo),
    CONSTRAINT fk_estabelecimento_pais_tipo_documento_fiscal
        FOREIGN KEY (
            pais,
            tipo_documento_fiscal
        )
        REFERENCES pais_tipo_documento_fiscal (
            pais,
            tipo_documento_fiscal
        )
) ENGINE = InnoDB;

CREATE INDEX idx_estabelecimento_empresa_nome_status
ON estabelecimento (
    id_empresa,
    nome,
    status
);

CREATE INDEX idx_estabelecimento_empresa_tipo_status
ON estabelecimento (
    id_empresa,
    tipo,
    status
);

CREATE INDEX idx_estabelecimento_documento_fiscal
ON estabelecimento (
    pais,
    tipo_documento_fiscal,
    documento_fiscal
);

CREATE TABLE usuario_empresa (
    id BIGINT NOT NULL AUTO_INCREMENT,
    id_usuario_organizacao BIGINT NOT NULL,
    id_empresa BIGINT NOT NULL,
    todos_estabelecimentos BOOLEAN NOT NULL DEFAULT FALSE,
    status TINYINT NOT NULL DEFAULT 0,
    criado_em DATETIME,
    criado_por BIGINT,
    atualizado_em DATETIME,
    atualizado_por BIGINT,
    removido_em DATETIME,
    removido_por BIGINT,
    PRIMARY KEY (id),
    CONSTRAINT fk_usuario_empresa_usuario_organizacao
        FOREIGN KEY (id_usuario_organizacao)
        REFERENCES usuario_organizacao (id),
    CONSTRAINT fk_usuario_empresa_empresa
        FOREIGN KEY (id_empresa)
        REFERENCES empresa (id)
) ENGINE = InnoDB;

CREATE INDEX idx_usuario_empresa_vinculo_status_empresa
ON usuario_empresa (
    id_usuario_organizacao,
    status,
    id_empresa
);

CREATE INDEX idx_usuario_empresa_empresa_status
ON usuario_empresa (
    id_empresa,
    status
);

CREATE TABLE usuario_estabelecimento (
    id BIGINT NOT NULL AUTO_INCREMENT,
    id_usuario_empresa BIGINT NOT NULL,
    id_estabelecimento BIGINT NOT NULL,
    status TINYINT NOT NULL DEFAULT 0,
    criado_em DATETIME,
    criado_por BIGINT,
    atualizado_em DATETIME,
    atualizado_por BIGINT,
    removido_em DATETIME,
    removido_por BIGINT,
    PRIMARY KEY (id),
    CONSTRAINT fk_usuario_estabelecimento_usuario_empresa
        FOREIGN KEY (id_usuario_empresa)
        REFERENCES usuario_empresa (id),
    CONSTRAINT fk_usuario_estabelecimento_estabelecimento
        FOREIGN KEY (id_estabelecimento)
        REFERENCES estabelecimento (id)
) ENGINE = InnoDB;

CREATE INDEX idx_usuario_estabelecimento_usuario_empresa_status
ON usuario_estabelecimento (
    id_usuario_empresa,
    status
);

CREATE INDEX idx_usuario_estabelecimento_estabelecimento_status
ON usuario_estabelecimento (
    id_estabelecimento,
    status
);

CREATE INDEX idx_usuario_estabelecimento_vinculo_status
ON usuario_estabelecimento (
    id_usuario_empresa,
    id_estabelecimento,
    status
);

-- Cadastros empresariais.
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
        CHECK (CHAR_LENGTH(TRIM(descricao)) > 0),
    CONSTRAINT uk_unidade_medida_organizacao_id
        UNIQUE (id_organizacao, id)
) ENGINE = InnoDB;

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

CREATE TABLE produto (
    id BIGINT NOT NULL AUTO_INCREMENT,
    id_organizacao BIGINT NOT NULL,
    codigo BIGINT NOT NULL,
    nome VARCHAR(100) NOT NULL,
    descricao VARCHAR(250),
    status TINYINT NOT NULL DEFAULT 0,
    criado_em DATETIME,
    criado_por BIGINT,
    atualizado_em DATETIME,
    atualizado_por BIGINT,
    removido_em DATETIME,
    removido_por BIGINT,
    id_unidade_medida BIGINT NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_produto_organizacao_codigo
        UNIQUE (id_organizacao, codigo),
    CONSTRAINT fk_produto_organizacao
        FOREIGN KEY (id_organizacao)
        REFERENCES organizacao (id),
    CONSTRAINT ck_produto_codigo_positivo
        CHECK (codigo > 0),
    INDEX idx_produto_organizacao_unidade_medida (id_organizacao, id_unidade_medida),
    CONSTRAINT fk_produto_unidade_medida
        FOREIGN KEY (id_organizacao, id_unidade_medida)
        REFERENCES unidade_medida (id_organizacao, id)
) ENGINE = InnoDB;

CREATE INDEX idx_produto_organizacao_status_id
ON produto (id_organizacao, status, id);

CREATE TABLE produto_sequencia (
    id_organizacao BIGINT NOT NULL,
    ultimo_codigo BIGINT NOT NULL DEFAULT 0,
    PRIMARY KEY (id_organizacao),
    CONSTRAINT fk_produto_sequencia_organizacao
        FOREIGN KEY (id_organizacao)
        REFERENCES organizacao (id),
    CONSTRAINT ck_produto_sequencia_nao_negativa
        CHECK (ultimo_codigo >= 0)
) ENGINE = InnoDB;

-- Catálogos independentes do provisionamento de uma organização.
INSERT INTO pais (
    codigo,
    nome,
    status
) VALUES
(
    'BR',
    'Brasil',
    0
),
(
    'PY',
    'Paraguai',
    0
);

INSERT INTO tipo_documento_fiscal (
    codigo,
    nome,
    status
) VALUES
(
    'CNPJ',
    'CNPJ',
    0
),
(
    'RUC',
    'RUC',
    0
);

INSERT INTO pais_tipo_documento_fiscal (
    pais,
    tipo_documento_fiscal,
    status
) VALUES
(
    'BR',
    'CNPJ',
    0
),
(
    'PY',
    'RUC',
    0
);

INSERT INTO permissao (
    id,
    nome,
    chave,
    descricao,
    status,
    sistema,
    escopo
) VALUES
(
    1,
    'Criar perfis',
    'ACESSO_PERFIL_CRIAR',
    'Permite criar perfis de acesso',
    0,
    TRUE,
    'ORGANIZACAO'
),
(
    2,
    'Listar perfis',
    'ACESSO_PERFIL_LISTAR',
    'Permite listar perfis de acesso',
    0,
    TRUE,
    'ORGANIZACAO'
),
(
    3,
    'Detalhar perfil',
    'ACESSO_PERFIL_DETALHAR',
    'Permite detalhar perfil de acesso',
    0,
    TRUE,
    'ORGANIZACAO'
),
(
    4,
    'Editar perfil',
    'ACESSO_PERFIL_EDITAR',
    'Permite editar perfil de acesso',
    0,
    TRUE,
    'ORGANIZACAO'
),
(
    5,
    'Excluir perfil',
    'ACESSO_PERFIL_EXCLUIR',
    'Permite remover perfil de acesso',
    0,
    TRUE,
    'ORGANIZACAO'
),
(
    7,
    'Listar permissoes',
    'ACESSO_PERMISSAO_LISTAR',
    'Permite listar permissoes',
    0,
    TRUE,
    'ORGANIZACAO'
),
(
    8,
    'Detalhar permissao',
    'ACESSO_PERMISSAO_DETALHAR',
    'Permite detalhar permissao',
    0,
    TRUE,
    'ORGANIZACAO'
),
(
    11,
    'Vincular permissao ao perfil',
    'ACESSO_PERFIL_PERMISSAO_CRIAR',
    'Permite vincular permissao ao perfil',
    0,
    TRUE,
    'ORGANIZACAO'
),
(
    12,
    'Listar permissoes do perfil',
    'ACESSO_PERFIL_PERMISSAO_LISTAR',
    'Permite listar permissoes vinculadas ao perfil',
    0,
    TRUE,
    'ORGANIZACAO'
),
(
    13,
    'Detalhar vinculo perfil permissao',
    'ACESSO_PERFIL_PERMISSAO_DETALHAR',
    'Permite detalhar vinculo entre perfil e permissao',
    0,
    TRUE,
    'ORGANIZACAO'
),
(
    14,
    'Remover permissao do perfil',
    'ACESSO_PERFIL_PERMISSAO_EXCLUIR',
    'Permite remover permissao vinculada ao perfil',
    0,
    TRUE,
    'ORGANIZACAO'
),
(
    15,
    'Vincular perfil ao usuario',
    'ACESSO_USUARIO_PERFIL_CRIAR',
    'Permite vincular perfil ao usuario',
    0,
    TRUE,
    'ORGANIZACAO'
),
(
    16,
    'Listar perfis do usuario',
    'ACESSO_USUARIO_PERFIL_LISTAR',
    'Permite listar perfis vinculados ao usuario',
    0,
    TRUE,
    'ORGANIZACAO'
),
(
    17,
    'Detalhar vinculo usuario perfil',
    'ACESSO_USUARIO_PERFIL_DETALHAR',
    'Permite detalhar vinculo entre usuario e perfil',
    0,
    TRUE,
    'ORGANIZACAO'
),
(
    18,
    'Remover perfil do usuario',
    'ACESSO_USUARIO_PERFIL_EXCLUIR',
    'Permite remover perfil vinculado ao usuario',
    0,
    TRUE,
    'ORGANIZACAO'
),
(
    19,
    'Criar usuarios',
    'ACESSO_USUARIO_CRIAR',
    'Permite criar usuarios na organizacao',
    0,
    TRUE,
    'ORGANIZACAO'
),
(
    20,
    'Listar usuarios',
    'ACESSO_USUARIO_LISTAR',
    'Permite listar usuarios da organizacao',
    0,
    TRUE,
    'ORGANIZACAO'
),
(
    21,
    'Detalhar usuario',
    'ACESSO_USUARIO_DETALHAR',
    'Permite detalhar usuario da organizacao',
    0,
    TRUE,
    'ORGANIZACAO'
),
(
    22,
    'Excluir usuario',
    'ACESSO_USUARIO_EXCLUIR',
    'Permite remover o acesso do usuario a organizacao',
    0,
    TRUE,
    'ORGANIZACAO'
);

INSERT INTO permissao (
    nome,
    chave,
    descricao,
    status,
    sistema,
    escopo
) VALUES
(
    'Criar empresas',
    'CONFIGURACAO_EMPRESA_CRIAR',
    'Permite criar empresas',
    0,
    TRUE,
    'ORGANIZACAO'
),
(
    'Listar empresas',
    'CONFIGURACAO_EMPRESA_LISTAR',
    'Permite listar empresas',
    0,
    TRUE,
    'ORGANIZACAO'
),
(
    'Detalhar empresa',
    'CONFIGURACAO_EMPRESA_DETALHAR',
    'Permite detalhar empresas',
    0,
    TRUE,
    'ORGANIZACAO'
),
(
    'Editar empresas',
    'CONFIGURACAO_EMPRESA_EDITAR',
    'Permite editar empresas',
    0,
    TRUE,
    'ORGANIZACAO'
),
(
    'Excluir empresas',
    'CONFIGURACAO_EMPRESA_EXCLUIR',
    'Permite remover empresas',
    0,
    TRUE,
    'ORGANIZACAO'
),
(
    'Criar estabelecimentos',
    'CONFIGURACAO_ESTABELECIMENTO_CRIAR',
    'Permite criar estabelecimentos',
    0,
    TRUE,
    'ORGANIZACAO'
),
(
    'Listar estabelecimentos',
    'CONFIGURACAO_ESTABELECIMENTO_LISTAR',
    'Permite listar estabelecimentos',
    0,
    TRUE,
    'ORGANIZACAO'
),
(
    'Detalhar estabelecimento',
    'CONFIGURACAO_ESTABELECIMENTO_DETALHAR',
    'Permite detalhar estabelecimentos',
    0,
    TRUE,
    'ORGANIZACAO'
),
(
    'Editar estabelecimentos',
    'CONFIGURACAO_ESTABELECIMENTO_EDITAR',
    'Permite editar estabelecimentos',
    0,
    TRUE,
    'ORGANIZACAO'
),
(
    'Excluir estabelecimentos',
    'CONFIGURACAO_ESTABELECIMENTO_EXCLUIR',
    'Permite remover estabelecimentos',
    0,
    TRUE,
    'ORGANIZACAO'
),
(
    'Vincular usuario a empresa',
    'ACESSO_USUARIO_EMPRESA_CRIAR',
    'Permite vincular usuarios a empresas',
    0,
    TRUE,
    'ORGANIZACAO'
),
(
    'Listar empresas do usuario',
    'ACESSO_USUARIO_EMPRESA_LISTAR',
    'Permite listar os vinculos entre usuarios e empresas',
    0,
    TRUE,
    'ORGANIZACAO'
),
(
    'Detalhar empresa do usuario',
    'ACESSO_USUARIO_EMPRESA_DETALHAR',
    'Permite detalhar o vinculo entre usuario e empresa',
    0,
    TRUE,
    'ORGANIZACAO'
),
(
    'Editar empresa do usuario',
    'ACESSO_USUARIO_EMPRESA_EDITAR',
    'Permite editar o acesso do usuario a empresa',
    0,
    TRUE,
    'ORGANIZACAO'
),
(
    'Remover empresa do usuario',
    'ACESSO_USUARIO_EMPRESA_EXCLUIR',
    'Permite remover o vinculo entre usuario e empresa',
    0,
    TRUE,
    'ORGANIZACAO'
),
(
    'Vincular usuario a estabelecimento',
    'ACESSO_USUARIO_ESTABELECIMENTO_CRIAR',
    'Permite vincular usuarios a estabelecimentos',
    0,
    TRUE,
    'ORGANIZACAO'
),
(
    'Listar estabelecimentos do usuario',
    'ACESSO_USUARIO_ESTABELECIMENTO_LISTAR',
    'Permite listar os vinculos entre usuarios e estabelecimentos',
    0,
    TRUE,
    'ORGANIZACAO'
),
(
    'Detalhar estabelecimento do usuario',
    'ACESSO_USUARIO_ESTABELECIMENTO_DETALHAR',
    'Permite detalhar o vinculo entre usuario e estabelecimento',
    0,
    TRUE,
    'ORGANIZACAO'
),
(
    'Remover estabelecimento do usuario',
    'ACESSO_USUARIO_ESTABELECIMENTO_EXCLUIR',
    'Permite remover o vinculo entre usuario e estabelecimento',
    0,
    TRUE,
    'ORGANIZACAO'
);

INSERT INTO permissao (
    nome,
    chave,
    descricao,
    status,
    sistema,
    escopo
) VALUES
    ('Criar produtos', 'CADASTRO_PRODUTO_CRIAR',
     'Permite cadastrar produtos', 0, TRUE, 'ORGANIZACAO'),
    ('Listar produtos', 'CADASTRO_PRODUTO_LISTAR',
     'Permite listar produtos', 0, TRUE, 'ORGANIZACAO'),
    ('Detalhar produto', 'CADASTRO_PRODUTO_DETALHAR',
     'Permite consultar produto', 0, TRUE, 'ORGANIZACAO'),
    ('Editar produto', 'CADASTRO_PRODUTO_EDITAR',
     'Permite editar produto', 0, TRUE, 'ORGANIZACAO'),
    ('Excluir produto', 'CADASTRO_PRODUTO_EXCLUIR',
     'Permite remover produto', 0, TRUE, 'ORGANIZACAO');

INSERT INTO permissao (
    nome,
    chave,
    descricao,
    status,
    sistema,
    escopo
) VALUES
    ('Criar marcas', 'CADASTRO_MARCA_CRIAR',
     'Permite cadastrar marcas', 0, TRUE, 'ORGANIZACAO'),
    ('Listar marcas', 'CADASTRO_MARCA_LISTAR',
     'Permite listar marcas', 0, TRUE, 'ORGANIZACAO'),
    ('Detalhar marca', 'CADASTRO_MARCA_DETALHAR',
     'Permite consultar marca', 0, TRUE, 'ORGANIZACAO'),
    ('Editar marca', 'CADASTRO_MARCA_EDITAR',
     'Permite editar, inativar e reativar marca', 0, TRUE, 'ORGANIZACAO'),
    ('Excluir marca', 'CADASTRO_MARCA_EXCLUIR',
     'Permite remover marca', 0, TRUE, 'ORGANIZACAO');

INSERT INTO permissao_abrangencia (
    id_permissao,
    tipo_abrangencia
)
SELECT
    id,
    'ORGANIZACAO'
FROM permissao
WHERE escopo = 'ORGANIZACAO';
