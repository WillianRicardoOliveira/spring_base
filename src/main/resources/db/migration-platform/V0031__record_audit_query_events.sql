CREATE TABLE tenant_auditoria_consulta_evento (
    id BINARY(16) NOT NULL,
    correlacao_id BINARY(16) NOT NULL,
    ator_id BIGINT NULL,
    tenant_id BIGINT NULL,
    trilha ENUM('PROVISIONAMENTO','CICLO_VIDA','AUTORIDADES','MANUTENCAO','EXPORTACAO','SEGURANCA') NULL,
    finalidade ENUM('AUDITORIA','INVESTIGACAO','INCIDENTE','OBRIGACAO') NULL,
    periodo_inicio_em DATETIME(6) NULL,
    periodo_fim_em DATETIME(6) NULL,
    projecao_mascara SMALLINT UNSIGNED NULL,
    limite_pagina TINYINT UNSIGNED NULL,
    fase ENUM('DECISAO','RESPOSTA','ENTREGA') NOT NULL,
    resultado ENUM('AUTORIZADA','NEGADA','RESPOSTA_PREPARADA','ENTREGA_COMPROVADA') NOT NULL,
    evidencia_entrega_sha256 BINARY(32) NULL,
    ocorrido_em DATETIME(6) NOT NULL DEFAULT (UTC_TIMESTAMP(6)),

    PRIMARY KEY (id),
    UNIQUE KEY uk_tace_correlacao_fase (correlacao_id, fase),
    KEY ix_tace_tenant_data (tenant_id, ocorrido_em, id),
    KEY ix_tace_ator_data (ator_id, ocorrido_em, id),
    CONSTRAINT fk_tace_ator FOREIGN KEY (ator_id) REFERENCES usuario (id),
    CONSTRAINT fk_tace_tenant FOREIGN KEY (tenant_id) REFERENCES tenant (id),
    CONSTRAINT ck_tace_fase CHECK (
        (fase = 'DECISAO' AND resultado IN ('AUTORIZADA','NEGADA') AND evidencia_entrega_sha256 IS NULL)
        OR (fase = 'RESPOSTA' AND resultado = 'RESPOSTA_PREPARADA' AND evidencia_entrega_sha256 IS NULL)
        OR (fase = 'ENTREGA' AND resultado = 'ENTREGA_COMPROVADA' AND evidencia_entrega_sha256 IS NOT NULL)
    ),
    CONSTRAINT ck_tace_escopo CHECK (
        (resultado = 'NEGADA' AND tenant_id IS NULL AND trilha IS NULL AND finalidade IS NULL
            AND periodo_inicio_em IS NULL AND periodo_fim_em IS NULL
            AND projecao_mascara IS NULL AND limite_pagina IS NULL)
        OR (resultado IN ('AUTORIZADA','RESPOSTA_PREPARADA','ENTREGA_COMPROVADA')
            AND ator_id IS NOT NULL AND tenant_id IS NOT NULL
            AND trilha IS NOT NULL AND finalidade IS NOT NULL
            AND periodo_inicio_em IS NOT NULL AND periodo_fim_em IS NOT NULL
            AND periodo_inicio_em < periodo_fim_em
            AND projecao_mascara IS NOT NULL AND projecao_mascara BETWEEN 1 AND 31
            AND limite_pagina IS NOT NULL AND limite_pagina BETWEEN 1 AND 100)
    )
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_bin;
