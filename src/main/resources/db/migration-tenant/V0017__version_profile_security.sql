-- StatusEnum: ATIVO=0, INATIVO=1, REMOVIDO=2.
-- As FKs existentes são restritivas. Os comandos das tabelas filhas escrevem
-- somente a própria tabela, após adquirir o bloqueio do perfil.
ALTER TABLE perfil
    ADD COLUMN revisao_seguranca BIGINT NOT NULL DEFAULT 1,
    ADD CONSTRAINT ck_perfil_revisao_seguranca CHECK (revisao_seguranca > 0);

ALTER TABLE usuario_perfil
    ADD COLUMN revisao_seguranca BIGINT NOT NULL DEFAULT 1,
    ADD CONSTRAINT ck_up_revisao_seguranca CHECK (revisao_seguranca > 0);

ALTER TABLE perfil_permissao
    ADD COLUMN revisao_seguranca BIGINT NOT NULL DEFAULT 1,
    ADD CONSTRAINT ck_pp_revisao_seguranca CHECK (revisao_seguranca > 0);

DELIMITER $$

CREATE TRIGGER trg_perfil_revisao_bi
BEFORE INSERT ON perfil
FOR EACH ROW
SET NEW.revisao_seguranca = 1$$

CREATE TRIGGER trg_perfil_revisao_bu
BEFORE UPDATE ON perfil
FOR EACH ROW
BEGIN
    IF NOT (NEW.id <=> OLD.id)
       OR NOT (NEW.id_organizacao <=> OLD.id_organizacao)
       OR NOT (CAST(NEW.tipo_sistema AS BINARY) <=> CAST(OLD.tipo_sistema AS BINARY)) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Identidade de seguranca imutavel';
    END IF;

    IF OLD.status = 2 AND NOT (NEW.status <=> OLD.status) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Remocao tem estado terminal';
    END IF;

    IF NOT (NEW.status <=> OLD.status)
       OR NOT (NEW.revisao_seguranca <=> OLD.revisao_seguranca) THEN
        IF OLD.revisao_seguranca = 9223372036854775807 THEN
            SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Limite da revisao de seguranca';
        END IF;
        IF NOT (NEW.revisao_seguranca <=> OLD.revisao_seguranca)
           AND NOT (NEW.revisao_seguranca <=> (OLD.revisao_seguranca + 1)) THEN
            SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Avanco de revisao invalido';
        END IF;
        SET NEW.revisao_seguranca = OLD.revisao_seguranca + 1;
    END IF;
END$$

CREATE TRIGGER trg_perfil_proteger_id_bd
BEFORE DELETE ON perfil
FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Exclusao fisica bloqueada'$$

CREATE TRIGGER trg_up_revisao_bi
BEFORE INSERT ON usuario_perfil
FOR EACH ROW
SET NEW.revisao_seguranca = 1$$

CREATE TRIGGER trg_up_revisao_bu
BEFORE UPDATE ON usuario_perfil
FOR EACH ROW
BEGIN
    IF NOT (NEW.id <=> OLD.id)
       OR NOT (NEW.id_usuario_organizacao <=> OLD.id_usuario_organizacao)
       OR NOT (NEW.id_perfil <=> OLD.id_perfil)
       OR NOT (CAST(NEW.tipo_abrangencia AS BINARY) <=> CAST(OLD.tipo_abrangencia AS BINARY))
       OR NOT (NEW.id_alvo_abrangencia <=> OLD.id_alvo_abrangencia) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Identidade de seguranca imutavel';
    END IF;

    IF OLD.status = 2 AND NOT (NEW.status <=> OLD.status) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Remocao tem estado terminal';
    END IF;

    SET NEW.revisao_seguranca = OLD.revisao_seguranca;
    IF NOT (NEW.status <=> OLD.status) THEN
        IF OLD.revisao_seguranca = 9223372036854775807 THEN
            SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Limite da revisao de seguranca';
        END IF;
        SET NEW.revisao_seguranca = OLD.revisao_seguranca + 1;
    END IF;
END$$

CREATE TRIGGER trg_up_proteger_id_bd
BEFORE DELETE ON usuario_perfil
FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Exclusao fisica bloqueada'$$

CREATE TRIGGER trg_pp_revisao_bi
BEFORE INSERT ON perfil_permissao
FOR EACH ROW
SET NEW.revisao_seguranca = 1$$

CREATE TRIGGER trg_pp_revisao_bu
BEFORE UPDATE ON perfil_permissao
FOR EACH ROW
BEGIN
    IF NOT (NEW.id <=> OLD.id)
       OR NOT (NEW.id_perfil <=> OLD.id_perfil)
       OR NOT (NEW.id_permissao <=> OLD.id_permissao) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Identidade de seguranca imutavel';
    END IF;

    SET NEW.revisao_seguranca = OLD.revisao_seguranca;
    IF NOT (NEW.status <=> OLD.status) THEN
        IF OLD.revisao_seguranca = 9223372036854775807 THEN
            SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Limite da revisao de seguranca';
        END IF;
        SET NEW.revisao_seguranca = OLD.revisao_seguranca + 1;
    END IF;
END$$

CREATE TRIGGER trg_pp_proteger_id_bd
BEFORE DELETE ON perfil_permissao
FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Exclusao fisica bloqueada'$$

CREATE TRIGGER trg_up_revisao_perfil_ai
AFTER INSERT ON usuario_perfil
FOR EACH ROW
BEGIN
    IF NEW.status = 0 THEN
        UPDATE perfil SET revisao_seguranca = revisao_seguranca + 1
        WHERE id = NEW.id_perfil;
    END IF;
END$$

CREATE TRIGGER trg_up_revisao_perfil_au
AFTER UPDATE ON usuario_perfil
FOR EACH ROW
BEGIN
    IF (OLD.status = 0) <> (NEW.status = 0) THEN
        UPDATE perfil SET revisao_seguranca = revisao_seguranca + 1
        WHERE id = NEW.id_perfil;
    END IF;
END$$

CREATE TRIGGER trg_pp_revisao_perfil_ai
AFTER INSERT ON perfil_permissao
FOR EACH ROW
BEGIN
    IF NEW.status = 0 THEN
        UPDATE perfil SET revisao_seguranca = revisao_seguranca + 1
        WHERE id = NEW.id_perfil;
    END IF;
END$$

CREATE TRIGGER trg_pp_revisao_perfil_au
AFTER UPDATE ON perfil_permissao
FOR EACH ROW
BEGIN
    IF (OLD.status = 0) <> (NEW.status = 0) THEN
        UPDATE perfil SET revisao_seguranca = revisao_seguranca + 1
        WHERE id = NEW.id_perfil;
    END IF;
END$$

DELIMITER ;
