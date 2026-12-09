-- Convites já aceitos permanecem sem indicação de credencial.
ALTER TABLE convite_organizacao
    ADD COLUMN provisionamento_credencial_em DATETIME(6) NULL,
    ADD CONSTRAINT ck_convite_credencial_inicial CHECK (
        provisionamento_credencial_em IS NULL
        OR (provisionamento_operacao_id IS NOT NULL AND aceito_em IS NOT NULL)
    );

CREATE TABLE convite_provisionamento_credencial (
    convite_id BIGINT NOT NULL,
    senha_hash VARCHAR(60) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    PRIMARY KEY (convite_id),
    CONSTRAINT fk_cpc_convite FOREIGN KEY (convite_id)
        REFERENCES convite_organizacao (id) ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT ck_cpc_senha_hash CHECK (OCTET_LENGTH(senha_hash) = 60)
) ENGINE = InnoDB;
