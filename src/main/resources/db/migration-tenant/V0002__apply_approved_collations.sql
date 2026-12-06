-- Alteração exclusiva de charset/collation sobre a baseline empresarial V0001.
-- Verificar colisões de unicidade, valores ASCII e integridade antes da aplicação.
-- A conexão Flyway precisa ter selecionado o schema empresarial de destino.

ALTER TABLE pais_tipo_documento_fiscal
    DROP FOREIGN KEY fk_pais_tipo_documento_fiscal_pais,
    DROP FOREIGN KEY fk_pais_tipo_documento_fiscal_tipo;

ALTER TABLE empresa
    DROP FOREIGN KEY fk_empresa_pais,
    DROP FOREIGN KEY fk_empresa_tipo_documento_fiscal,
    DROP FOREIGN KEY fk_empresa_pais_tipo_documento_fiscal;

ALTER TABLE estabelecimento
    DROP FOREIGN KEY fk_estabelecimento_pais,
    DROP FOREIGN KEY fk_estabelecimento_tipo_documento_fiscal,
    DROP FOREIGN KEY fk_estabelecimento_pais_tipo_documento_fiscal;

ALTER TABLE usuario
    DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci,
    MODIFY COLUMN email VARCHAR(100)
        CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_as_ci NOT NULL,
    MODIFY COLUMN senha VARCHAR(255)
        CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin NOT NULL;

ALTER TABLE organizacao
    DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci,
    MODIFY COLUMN nome VARCHAR(100)
        CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL;

ALTER TABLE convite_organizacao
    DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci,
    MODIFY COLUMN nome_organizacao VARCHAR(100)
        CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL,
    MODIFY COLUMN email_administrador VARCHAR(100)
        CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_as_ci NOT NULL,
    MODIFY COLUMN email_pendente VARCHAR(100)
        CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_as_ci NULL,
    MODIFY COLUMN token_hash VARCHAR(64)
        CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin NOT NULL,
    MODIFY COLUMN status VARCHAR(30)
        CHARACTER SET ascii COLLATE ascii_bin NOT NULL;

ALTER TABLE permissao
    DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci,
    MODIFY COLUMN nome VARCHAR(100)
        CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL,
    MODIFY COLUMN chave VARCHAR(100)
        CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin NOT NULL,
    MODIFY COLUMN descricao VARCHAR(255)
        CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NULL,
    MODIFY COLUMN escopo VARCHAR(30)
        CHARACTER SET ascii COLLATE ascii_bin NOT NULL;

ALTER TABLE pais
    DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci,
    MODIFY COLUMN codigo CHAR(2)
        CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin NOT NULL,
    MODIFY COLUMN nome VARCHAR(100)
        CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL;

ALTER TABLE tipo_documento_fiscal
    DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci,
    MODIFY COLUMN codigo VARCHAR(30)
        CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin NOT NULL,
    MODIFY COLUMN nome VARCHAR(100)
        CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL;

ALTER TABLE usuario_sessao
    DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci,
    MODIFY COLUMN refresh_token_hash VARCHAR(64)
        CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin NOT NULL,
    MODIFY COLUMN access_token_jti VARCHAR(100)
        CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin NULL,
    MODIFY COLUMN motivo_revogacao VARCHAR(100)
        CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NULL,
    MODIFY COLUMN ip VARCHAR(45)
        CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NULL,
    MODIFY COLUMN user_agent VARCHAR(255)
        CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NULL;

ALTER TABLE usuario_login_tentativa
    DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci,
    MODIFY COLUMN email VARCHAR(100)
        CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_as_ci NOT NULL;

ALTER TABLE perfil
    DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci,
    MODIFY COLUMN nome VARCHAR(100)
        CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL,
    MODIFY COLUMN descricao VARCHAR(255)
        CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NULL,
    MODIFY COLUMN tipo_sistema VARCHAR(50)
        CHARACTER SET ascii COLLATE ascii_bin NULL;

ALTER TABLE permissao_abrangencia
    DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;

ALTER TABLE pais_tipo_documento_fiscal
    DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci,
    MODIFY COLUMN pais CHAR(2)
        CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin NOT NULL,
    MODIFY COLUMN tipo_documento_fiscal VARCHAR(30)
        CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin NOT NULL;

ALTER TABLE usuario_perfil
    DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;

ALTER TABLE empresa
    DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci,
    MODIFY COLUMN nome VARCHAR(100)
        CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL,
    MODIFY COLUMN razao_social VARCHAR(150)
        CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL,
    MODIFY COLUMN pais CHAR(2)
        CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin NOT NULL,
    MODIFY COLUMN tipo_documento_fiscal VARCHAR(30)
        CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin NOT NULL,
    MODIFY COLUMN documento_fiscal VARCHAR(30)
        CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin NOT NULL,
    MODIFY COLUMN inscricao_estadual VARCHAR(30)
        CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin NULL,
    MODIFY COLUMN inscricao_municipal VARCHAR(30)
        CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin NULL;

ALTER TABLE estabelecimento
    DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci,
    MODIFY COLUMN nome VARCHAR(100)
        CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL,
    MODIFY COLUMN tipo VARCHAR(30)
        CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    MODIFY COLUMN pais CHAR(2)
        CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin NOT NULL,
    MODIFY COLUMN tipo_documento_fiscal VARCHAR(30)
        CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin NULL,
    MODIFY COLUMN documento_fiscal VARCHAR(30)
        CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin NULL,
    MODIFY COLUMN inscricao_estadual VARCHAR(30)
        CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin NULL,
    MODIFY COLUMN inscricao_municipal VARCHAR(30)
        CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin NULL;

ALTER TABLE unidade_medida
    DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci,
    MODIFY COLUMN codigo VARCHAR(20)
        CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin NOT NULL,
    MODIFY COLUMN descricao VARCHAR(100)
        CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL;

ALTER TABLE marca
    DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci,
    MODIFY COLUMN nome VARCHAR(100)
        CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL;

ALTER TABLE produto
    DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci,
    MODIFY COLUMN nome VARCHAR(100)
        CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL,
    MODIFY COLUMN descricao VARCHAR(250)
        CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NULL;

ALTER TABLE pais_tipo_documento_fiscal
    ADD CONSTRAINT fk_pais_tipo_documento_fiscal_pais
        FOREIGN KEY (pais)
        REFERENCES pais (codigo),
    ADD CONSTRAINT fk_pais_tipo_documento_fiscal_tipo
        FOREIGN KEY (tipo_documento_fiscal)
        REFERENCES tipo_documento_fiscal (codigo);

ALTER TABLE empresa
    ADD CONSTRAINT fk_empresa_pais
        FOREIGN KEY (pais)
        REFERENCES pais (codigo),
    ADD CONSTRAINT fk_empresa_tipo_documento_fiscal
        FOREIGN KEY (tipo_documento_fiscal)
        REFERENCES tipo_documento_fiscal (codigo),
    ADD CONSTRAINT fk_empresa_pais_tipo_documento_fiscal
        FOREIGN KEY (pais, tipo_documento_fiscal)
        REFERENCES pais_tipo_documento_fiscal (pais, tipo_documento_fiscal);

ALTER TABLE estabelecimento
    ADD CONSTRAINT fk_estabelecimento_pais
        FOREIGN KEY (pais)
        REFERENCES pais (codigo),
    ADD CONSTRAINT fk_estabelecimento_tipo_documento_fiscal
        FOREIGN KEY (tipo_documento_fiscal)
        REFERENCES tipo_documento_fiscal (codigo),
    ADD CONSTRAINT fk_estabelecimento_pais_tipo_documento_fiscal
        FOREIGN KEY (pais, tipo_documento_fiscal)
        REFERENCES pais_tipo_documento_fiscal (pais, tipo_documento_fiscal);