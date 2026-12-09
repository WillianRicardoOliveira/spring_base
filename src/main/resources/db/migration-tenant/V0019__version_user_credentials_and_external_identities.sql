ALTER TABLE usuario
    ADD COLUMN revisao_credencial BIGINT NOT NULL DEFAULT 1,
    ADD CONSTRAINT ck_usuario_revisao_credencial CHECK (revisao_credencial > 0);

ALTER TABLE usuario_identidade_externa
    ADD COLUMN revisao_seguranca BIGINT NOT NULL DEFAULT 1,
    ADD CONSTRAINT ck_uie_revisao_seguranca CHECK (revisao_seguranca > 0);

DELIMITER $$

CREATE TRIGGER bi_usuario_revisao_credencial
BEFORE INSERT ON usuario FOR EACH ROW
SET NEW.revisao_credencial = 1$$

CREATE TRIGGER bu_usuario_revisao_credencial
BEFORE UPDATE ON usuario FOR EACH ROW
BEGIN
    IF NOT (NEW.id <=> OLD.id)
       OR NOT (NEW.revisao_credencial <=> OLD.revisao_credencial) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Identidade ou revisao de credencial invalida';
    END IF;
    IF NOT (CAST(NEW.senha AS BINARY) <=> CAST(OLD.senha AS BINARY)) THEN
        IF OLD.revisao_credencial = 9223372036854775807 THEN
            SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Revisao de credencial esgotada';
        END IF;
        SET NEW.revisao_credencial = OLD.revisao_credencial + 1;
    END IF;
END$$

CREATE TRIGGER bd_usuario_proteger_identidade
BEFORE DELETE ON usuario FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Exclusao fisica de usuario bloqueada'$$

CREATE TRIGGER bi_uie_revisao_seguranca
BEFORE INSERT ON usuario_identidade_externa FOR EACH ROW
SET NEW.revisao_seguranca = 1$$

CREATE TRIGGER bu_uie_revisao_seguranca
BEFORE UPDATE ON usuario_identidade_externa FOR EACH ROW
BEGIN
    IF NOT (NEW.id <=> OLD.id)
       OR NOT (NEW.id_usuario <=> OLD.id_usuario)
       OR NOT (NEW.issuer <=> OLD.issuer)
       OR NOT (NEW.subject <=> OLD.subject)
       OR NOT (NEW.criado_em <=> OLD.criado_em)
       OR NOT (NEW.criado_por <=> OLD.criado_por)
       OR NOT (NEW.revisao_seguranca <=> OLD.revisao_seguranca) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Identidade ou revisao externa invalida';
    END IF;
    IF OLD.revogado_em IS NOT NULL AND (
           NOT (NEW.revogado_em <=> OLD.revogado_em)
           OR NOT (NEW.revogado_por <=> OLD.revogado_por)
           OR NOT (CAST(NEW.motivo_revogacao AS BINARY) <=> CAST(OLD.motivo_revogacao AS BINARY))
       ) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Revogacao externa terminal';
    END IF;
    IF OLD.revogado_em IS NULL AND NEW.revogado_em IS NOT NULL THEN
        IF OLD.revisao_seguranca = 9223372036854775807 THEN
            SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Revisao de identidade esgotada';
        END IF;
        SET NEW.revisao_seguranca = OLD.revisao_seguranca + 1;
    END IF;
END$$

CREATE TRIGGER bd_uie_proteger_identidade
BEFORE DELETE ON usuario_identidade_externa FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Exclusao fisica de identidade externa bloqueada'$$

DELIMITER ;
