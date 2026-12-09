CREATE TABLE tenant_auditoria_preservacao_evento (
    id BINARY(16) NOT NULL,
    tenant_id BIGINT NOT NULL,
    ator_id BIGINT NOT NULL,
    trilha ENUM('PROVISIONAMENTO','CICLO_VIDA','AUTORIDADES','MANUTENCAO','EXPORTACAO','SEGURANCA') NOT NULL,
    acao ENUM('ABERTURA','LIBERACAO') NOT NULL,
    abertura_id BINARY(16) NULL,
    abertura_acao ENUM('ABERTURA','LIBERACAO') NULL,
    motivo ENUM('INVESTIGACAO','INCIDENTE','AUDITORIA','OBRIGACAO','LIBERACAO_AUTORIZADA') NOT NULL,
    referencia_decisao BINARY(16) NOT NULL,
    ocorrido_em DATETIME(6) NOT NULL DEFAULT (UTC_TIMESTAMP(6)),

    PRIMARY KEY (id),
    UNIQUE KEY uk_tape_abertura (abertura_id),
    UNIQUE KEY uk_tape_escopo_acao (id, tenant_id, trilha, acao),
    KEY ix_tape_referencia_abertura (abertura_id, tenant_id, trilha, abertura_acao),
    KEY ix_tape_tenant_trilha_data (tenant_id, trilha, ocorrido_em, id),
    KEY ix_tape_ator_data (ator_id, ocorrido_em, id),
    CONSTRAINT fk_tape_tenant FOREIGN KEY (tenant_id) REFERENCES tenant (id),
    CONSTRAINT fk_tape_ator FOREIGN KEY (ator_id) REFERENCES usuario (id),
    CONSTRAINT fk_tape_abertura FOREIGN KEY (abertura_id, tenant_id, trilha, abertura_acao)
        REFERENCES tenant_auditoria_preservacao_evento (id, tenant_id, trilha, acao),
    CONSTRAINT ck_tape_acao CHECK (
        (acao = 'ABERTURA' AND abertura_id IS NULL AND abertura_acao IS NULL
            AND motivo IN ('INVESTIGACAO','INCIDENTE','AUDITORIA','OBRIGACAO'))
        OR (acao = 'LIBERACAO' AND abertura_id IS NOT NULL AND abertura_acao IS NOT NULL
            AND abertura_acao = 'ABERTURA' AND motivo = 'LIBERACAO_AUTORIZADA')
    )
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_bin;
