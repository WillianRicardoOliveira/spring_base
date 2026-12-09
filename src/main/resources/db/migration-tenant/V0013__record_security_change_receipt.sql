CREATE TABLE tenant_recibo_alteracao_seguranca (
    evento_id BINARY(16) NOT NULL,
    tenant_id BIGINT NOT NULL,
    tipo VARCHAR(24) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    alvo_id BIGINT NOT NULL,
    relacionado_id BIGINT NULL,
    organizacao_id BIGINT NULL,
    origem_evento VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    autor_central_id BIGINT NULL,
    autor_empresarial_id BIGINT NULL,
    autor_sistema VARCHAR(40) CHARACTER SET ascii COLLATE ascii_bin NULL,
    revisao_produtor BIGINT NOT NULL,
    digest_intencao BINARY(32) NOT NULL,
    recibo_sha256 BINARY(32) NOT NULL,
    registrado_em DATETIME(6) NOT NULL DEFAULT (UTC_TIMESTAMP(6)),
    PRIMARY KEY (evento_id),
    CONSTRAINT ck_tras_identificadores CHECK (
        tenant_id > 0 AND alvo_id > 0 AND revisao_produtor > 0
        AND (relacionado_id IS NULL OR relacionado_id > 0)
        AND (organizacao_id IS NULL OR organizacao_id > 0)
    ),
    -- SESSAO continua exclusivamente em tenant_recibo_revogacao_sessao.
    CONSTRAINT ck_tras_alvo CHECK (
        (CAST(tipo AS BINARY) IN ('USUARIO', 'PERFIL', 'CREDENCIAL_USUARIO', 'IDENTIDADE_EXTERNA')
            AND relacionado_id IS NULL AND organizacao_id IS NULL)
        OR (CAST(tipo AS BINARY) IN ('USUARIO_PERFIL', 'PERFIL_PERMISSAO')
            AND relacionado_id IS NOT NULL AND organizacao_id IS NULL)
        OR (CAST(tipo AS BINARY) = 'VINCULO_ORGANIZACIONAL'
            AND relacionado_id IS NOT NULL AND organizacao_id IS NOT NULL)
    ),
    CONSTRAINT ck_tras_ator CHECK (
        (CAST(origem_evento AS BINARY) = 'PLATAFORMA' AND autor_central_id IS NOT NULL AND autor_central_id > 0
            AND autor_empresarial_id IS NULL AND autor_sistema IS NULL)
        OR (CAST(origem_evento AS BINARY) = 'EMPRESARIAL' AND autor_empresarial_id IS NOT NULL AND autor_empresarial_id > 0
            AND autor_central_id IS NULL AND autor_sistema IS NULL)
        OR (CAST(origem_evento AS BINARY) = 'SISTEMA' AND autor_sistema IS NOT NULL AND autor_sistema REGEXP '^[A-Z0-9_]{1,40}$'
            AND autor_central_id IS NULL AND autor_empresarial_id IS NULL)
    )
) ENGINE=InnoDB;
