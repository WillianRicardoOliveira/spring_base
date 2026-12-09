-- Evidência empresarial append-only. Operação e geração pertencem ao catálogo central.
ALTER TABLE convite_organizacao
    ADD CONSTRAINT uk_convite_id_operacao UNIQUE (id, provisionamento_operacao_id);

CREATE TABLE convite_provisionamento_admin (
    operacao_id BIGINT NOT NULL,
    convite_id BIGINT NOT NULL,
    organizacao_id BIGINT NOT NULL,
    usuario_id BIGINT NOT NULL,
    geracao_execucao BIGINT NOT NULL,
    chave_intencao BINARY(16) NOT NULL,
    criado_em DATETIME(6) NOT NULL DEFAULT (UTC_TIMESTAMP(6)),
    PRIMARY KEY (operacao_id),
    CONSTRAINT uk_cpa_convite UNIQUE (convite_id),
    CONSTRAINT uk_cpa_organizacao UNIQUE (organizacao_id),
    CONSTRAINT uk_cpa_usuario UNIQUE (usuario_id),
    KEY ix_cpa_convite_operacao (convite_id, operacao_id),
    CONSTRAINT fk_cpa_convite_operacao FOREIGN KEY (convite_id, operacao_id)
        REFERENCES convite_organizacao (id, provisionamento_operacao_id) ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_cpa_vinculo FOREIGN KEY (usuario_id, organizacao_id)
        REFERENCES usuario_organizacao (id_usuario, id_organizacao) ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT ck_cpa_identidade CHECK (operacao_id > 0 AND geracao_execucao > 0)
) ENGINE = InnoDB;
