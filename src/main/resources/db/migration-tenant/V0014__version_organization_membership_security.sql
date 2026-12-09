ALTER TABLE usuario_organizacao
    ADD COLUMN revisao_seguranca BIGINT NOT NULL DEFAULT 1,
    ADD CONSTRAINT ck_uo_revisao_seguranca CHECK (revisao_seguranca > 0);

DELIMITER $$

CREATE TRIGGER trg_uo_revisao_seguranca_bi
BEFORE INSERT ON usuario_organizacao
FOR EACH ROW
BEGIN
    SET NEW.revisao_seguranca = 1;
END$$

CREATE TRIGGER trg_uo_revisao_seguranca_bu
BEFORE UPDATE ON usuario_organizacao
FOR EACH ROW
BEGIN
    IF NEW.id <> OLD.id
       OR NEW.id_usuario <> OLD.id_usuario
       OR NEW.id_organizacao <> OLD.id_organizacao THEN
        SIGNAL SQLSTATE '45000'
            SET MESSAGE_TEXT = 'Identidade do vinculo organizacional imutavel';
    END IF;

    IF NEW.status <> OLD.status THEN
        IF OLD.revisao_seguranca = 9223372036854775807 THEN
            SIGNAL SQLSTATE '45000'
                SET MESSAGE_TEXT = 'Limite da revisao de seguranca do vinculo';
        END IF;

        SET NEW.revisao_seguranca = OLD.revisao_seguranca + 1;
    ELSE
        SET NEW.revisao_seguranca = OLD.revisao_seguranca;
    END IF;
END$$

DELIMITER ;
