INSERT INTO permissao (nome, chave, descricao, status, sistema, escopo)
VALUES
    ('Consultar auditoria de tenants', 'PLATAFORMA_AUDITORIA_CONSULTAR',
     'Autoriza consultar auditoria dentro de concessao vigente', 0, TRUE, 'PLATAFORMA'),
    ('Gerir escopos de auditoria', 'PLATAFORMA_AUDITORIA_GERIR_ESCOPO',
     'Autoriza conceder e revogar escopos de consulta de auditoria', 0, TRUE, 'PLATAFORMA');

CREATE TABLE tenant_auditoria_escopo_evento (
    id BINARY(16) NOT NULL,
    tenant_id BIGINT NOT NULL,
    beneficiario_id BIGINT NOT NULL,
    ator_id BIGINT NOT NULL,
    trilha ENUM('PROVISIONAMENTO','CICLO_VIDA','AUTORIDADES','MANUTENCAO','EXPORTACAO','SEGURANCA') NOT NULL,
    finalidade ENUM('AUDITORIA','INVESTIGACAO','INCIDENTE','OBRIGACAO') NOT NULL,
    acao ENUM('CONCESSAO','REVOGACAO') NOT NULL,
    concessao_id BINARY(16) NULL,
    concessao_acao ENUM('CONCESSAO','REVOGACAO') NULL,
    periodo_inicio_em DATETIME(6) NULL,
    periodo_fim_em DATETIME(6) NULL,
    projecao_mascara SMALLINT UNSIGNED NULL,
    limite_pagina TINYINT UNSIGNED NULL,
    valido_ate DATETIME(6) NULL,
    ocorrido_em DATETIME(6) NOT NULL DEFAULT (UTC_TIMESTAMP(6)),

    PRIMARY KEY (id),
    UNIQUE KEY uk_taee_revogacao (concessao_id),
    UNIQUE KEY uk_taee_identidade_escopo (id, tenant_id, beneficiario_id, trilha, finalidade, acao),
    KEY ix_taee_busca (tenant_id, beneficiario_id, trilha, finalidade, acao, valido_ate),
    KEY ix_taee_origem (concessao_id, tenant_id, beneficiario_id, trilha, finalidade, concessao_acao),
    KEY ix_taee_beneficiario (beneficiario_id),
    KEY ix_taee_ator (ator_id),

    CONSTRAINT fk_taee_tenant FOREIGN KEY (tenant_id) REFERENCES tenant (id),
    CONSTRAINT fk_taee_beneficiario FOREIGN KEY (beneficiario_id) REFERENCES usuario (id),
    CONSTRAINT fk_taee_ator FOREIGN KEY (ator_id) REFERENCES usuario (id),
    CONSTRAINT fk_taee_concessao FOREIGN KEY
        (concessao_id, tenant_id, beneficiario_id, trilha, finalidade, concessao_acao)
        REFERENCES tenant_auditoria_escopo_evento
        (id, tenant_id, beneficiario_id, trilha, finalidade, acao),

    CONSTRAINT ck_taee_segregacao CHECK (ator_id <> beneficiario_id),
    CONSTRAINT ck_taee_acao CHECK (
        (acao = 'CONCESSAO'
            AND concessao_id IS NULL AND concessao_acao IS NULL
            AND periodo_inicio_em IS NOT NULL AND periodo_fim_em IS NOT NULL
            AND periodo_inicio_em < periodo_fim_em
            AND projecao_mascara IS NOT NULL AND projecao_mascara BETWEEN 1 AND 31
            AND limite_pagina IS NOT NULL AND limite_pagina BETWEEN 1 AND 100
            AND valido_ate IS NOT NULL AND valido_ate > ocorrido_em)
        OR
        (acao = 'REVOGACAO'
            AND concessao_id IS NOT NULL AND concessao_acao IS NOT NULL
            AND concessao_acao = 'CONCESSAO'
            AND periodo_inicio_em IS NULL AND periodo_fim_em IS NULL
            AND projecao_mascara IS NULL AND limite_pagina IS NULL
            AND valido_ate IS NULL)
    )
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_bin;

ALTER TABLE tenant_auditoria_consulta_evento
    ADD COLUMN concessao_id BINARY(16) NULL,
    ADD KEY ix_tace_concessao (concessao_id),
    ADD CONSTRAINT fk_tace_concessao FOREIGN KEY (concessao_id)
        REFERENCES tenant_auditoria_escopo_evento (id);
