CREATE TABLE tenant_guarda_adocao (
    id BIGINT NOT NULL AUTO_INCREMENT,
    tenant_id BIGINT NOT NULL,
    tipo VARCHAR(16) NOT NULL,
    titular BIGINT NOT NULL,
    ator_id BIGINT NOT NULL,
    evidencia_sha256 BINARY(32) NOT NULL,
    adotada_em DATETIME(6) NOT NULL DEFAULT (UTC_TIMESTAMP(6)),
    PRIMARY KEY (id),
    UNIQUE KEY uk_tga_operacao (tenant_id, tipo, titular),
    KEY ix_tga_ator (ator_id),
    CONSTRAINT fk_tga_tenant FOREIGN KEY (tenant_id) REFERENCES tenant (id) ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_tga_ator FOREIGN KEY (ator_id) REFERENCES usuario (id) ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT ck_tga_titular CHECK (titular > 0 AND tipo IN
        ('PROVISIONAMENTO', 'MANUTENCAO', 'ATIVACAO', 'REATIVACAO', 'ENCERRAMENTO'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_bin;
