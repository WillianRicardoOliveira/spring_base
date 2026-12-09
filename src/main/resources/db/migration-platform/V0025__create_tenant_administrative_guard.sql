ALTER TABLE tenant_provisionamento_operacao
    ADD CONSTRAINT uk_tpo_tenant_id UNIQUE (tenant_id, id);

ALTER TABLE tenant_encerramento
    ADD CONSTRAINT uk_te_tenant_id UNIQUE (tenant_id, id);

CREATE TABLE tenant_ativacao_intencao (
    tenant_id BIGINT NOT NULL,
    operacao_id BIGINT NOT NULL,
    revisao_tenant BIGINT NOT NULL,
    solicitado_por BIGINT NOT NULL,
    solicitado_em DATETIME(6) NOT NULL DEFAULT (UTC_TIMESTAMP(6)),
    PRIMARY KEY (tenant_id, operacao_id),
    KEY ix_tai_ator (solicitado_por),
    CONSTRAINT fk_tai_operacao FOREIGN KEY (tenant_id, operacao_id)
        REFERENCES tenant_provisionamento_operacao (tenant_id, id) ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_tai_ator FOREIGN KEY (solicitado_por)
        REFERENCES usuario (id) ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT ck_tai_revisao CHECK (revisao_tenant > 0)
) ENGINE=InnoDB;

CREATE TABLE tenant_guarda_operacao_administrativa (
    tenant_id BIGINT NOT NULL,
    provisionamento_id BIGINT NULL,
    manutencao_id BIGINT NULL,
    ativacao_operacao_id BIGINT NULL,
    reativacao_revisao BIGINT NULL,
    encerramento_id BIGINT NULL,
    adquirida_em DATETIME(6) NOT NULL DEFAULT (UTC_TIMESTAMP(6)),
    PRIMARY KEY (tenant_id),
    KEY ix_tgo_provisionamento (tenant_id, provisionamento_id),
    KEY ix_tgo_ativacao (tenant_id, ativacao_operacao_id),
    KEY ix_tgo_manutencao (tenant_id, manutencao_id),
    KEY ix_tgo_reativacao (tenant_id, reativacao_revisao),
    KEY ix_tgo_encerramento (tenant_id, encerramento_id),
    CONSTRAINT fk_tgo_tenant FOREIGN KEY (tenant_id) REFERENCES tenant (id)
        ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_tgo_provisionamento FOREIGN KEY (tenant_id, provisionamento_id)
        REFERENCES tenant_provisionamento_operacao (tenant_id, id) ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_tgo_ativacao FOREIGN KEY (tenant_id, ativacao_operacao_id)
        REFERENCES tenant_ativacao_intencao (tenant_id, operacao_id) ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_tgo_manutencao FOREIGN KEY (tenant_id, manutencao_id)
        REFERENCES tenant_manutencao_operacao (tenant_id, id) ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_tgo_reativacao FOREIGN KEY (tenant_id, reativacao_revisao)
        REFERENCES tenant_reativacao (tenant_id, revisao_suspensao) ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_tgo_encerramento FOREIGN KEY (tenant_id, encerramento_id)
        REFERENCES tenant_encerramento (tenant_id, id) ON DELETE RESTRICT ON UPDATE RESTRICT
) ENGINE=InnoDB;
DELIMITER $$
CREATE TRIGGER trg_tgo_titular_bi BEFORE INSERT ON tenant_guarda_operacao_administrativa FOR EACH ROW
BEGIN
    IF (NEW.provisionamento_id IS NOT NULL) + (NEW.manutencao_id IS NOT NULL)
       + (NEW.ativacao_operacao_id IS NOT NULL) + (NEW.reativacao_revisao IS NOT NULL)
       + (NEW.encerramento_id IS NOT NULL) <> 1 THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Guarda exige exatamente um titular';
    END IF;
END$$

CREATE TRIGGER trg_tgo_titular_bu BEFORE UPDATE ON tenant_guarda_operacao_administrativa FOR EACH ROW
BEGIN
    IF (NEW.provisionamento_id IS NOT NULL) + (NEW.manutencao_id IS NOT NULL)
       + (NEW.ativacao_operacao_id IS NOT NULL) + (NEW.reativacao_revisao IS NOT NULL)
       + (NEW.encerramento_id IS NOT NULL) <> 1 THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Guarda exige exatamente um titular';
    END IF;
END$$
DELIMITER ;
