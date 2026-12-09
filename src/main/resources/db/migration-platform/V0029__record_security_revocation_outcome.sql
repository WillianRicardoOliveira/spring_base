CREATE TABLE tenant_revogacao_desfecho (
    tenant_id BIGINT NOT NULL,
    sequencia BIGINT NOT NULL,
    desfecho VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    ator_id BIGINT NOT NULL,
    localizacao_id BIGINT NOT NULL,
    instancia_uuid BINARY(16) NOT NULL,
    revisao_catalogo BIGINT NOT NULL,
    revisao_observada BIGINT NOT NULL,
    bloqueio_sha256 BINARY(32) NOT NULL,
    evidencia_sha256 BINARY(32) NOT NULL,
    encerrado_em DATETIME(6) NOT NULL DEFAULT (UTC_TIMESTAMP(6)),
    PRIMARY KEY (tenant_id, sequencia),
    KEY ix_trd_ator (ator_id),
    KEY ix_trd_localizacao (tenant_id, localizacao_id),
    CONSTRAINT fk_trd_intencao FOREIGN KEY (tenant_id, sequencia)
        REFERENCES tenant_revogacao_seguranca (tenant_id, sequencia)
        ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_trd_ator FOREIGN KEY (ator_id)
        REFERENCES usuario (id)
        ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_trd_localizacao FOREIGN KEY (tenant_id, localizacao_id)
        REFERENCES localizacao_banco_tenant (tenant_id, id)
        ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT ck_trd_desfecho CHECK (
        CAST(desfecho AS BINARY) = 'NAO_EXECUTADA'
        AND revisao_catalogo > 0
        AND revisao_observada > 0
    )
) ENGINE=InnoDB;
