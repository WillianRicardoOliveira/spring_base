ALTER TABLE tenant_provisionamento_operacao
    ADD COLUMN modalidade VARCHAR(7) CHARACTER SET ascii COLLATE ascii_bin NOT NULL DEFAULT 'CRIACAO',
    ADD CONSTRAINT ck_tpo_modalidade CHECK (CAST(modalidade AS BINARY) IN ('CRIACAO', 'ADOCAO'));

DELIMITER $$
CREATE TRIGGER trg_tpo_modalidade_imutavel
BEFORE UPDATE ON tenant_provisionamento_operacao
FOR EACH ROW
BEGIN
    IF NOT (CAST(NEW.modalidade AS BINARY) <=> CAST(OLD.modalidade AS BINARY)) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Modalidade de provisionamento imutavel';
    END IF;
END$$
DELIMITER ;
