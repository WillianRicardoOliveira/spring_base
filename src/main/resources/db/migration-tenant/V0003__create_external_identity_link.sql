CREATE TABLE usuario_identidade_externa (
    id BIGINT NOT NULL AUTO_INCREMENT,
    id_usuario BIGINT NOT NULL,
    issuer VARBINARY(512) NOT NULL,
    subject VARBINARY(255) NOT NULL,
    criado_em DATETIME(6) NOT NULL,
    criado_por BIGINT NOT NULL,
    revogado_em DATETIME(6) NULL,
    revogado_por BIGINT NULL,
    motivo_revogacao VARCHAR(100) NULL,

    PRIMARY KEY (id),
    UNIQUE KEY uk_identidade_externa_issuer_subject (issuer, subject),
    UNIQUE KEY uk_identidade_externa_id_usuario (id, id_usuario),
    KEY ix_identidade_externa_usuario (id_usuario),

    CONSTRAINT fk_identidade_externa_usuario
        FOREIGN KEY (id_usuario) REFERENCES usuario (id)
        ON DELETE RESTRICT ON UPDATE RESTRICT,

    CONSTRAINT ck_identidade_externa_identificadores
        CHECK (OCTET_LENGTH(issuer) > 0 AND OCTET_LENGTH(subject) > 0),

    CONSTRAINT ck_identidade_externa_revogacao
        CHECK (
            (revogado_em IS NULL AND revogado_por IS NULL AND motivo_revogacao IS NULL)
            OR
            (revogado_em IS NOT NULL AND revogado_por IS NOT NULL
             AND motivo_revogacao IS NOT NULL AND CHAR_LENGTH(TRIM(motivo_revogacao)) > 0
             AND revogado_em >= criado_em)
        )
) ENGINE = InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
