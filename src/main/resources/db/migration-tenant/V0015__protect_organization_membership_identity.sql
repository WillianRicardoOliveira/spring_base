CREATE TRIGGER trg_uo_impedir_exclusao_fisica_bd
BEFORE DELETE ON usuario_organizacao
FOR EACH ROW
    SIGNAL SQLSTATE '45000'
        SET MESSAGE_TEXT = 'Exclusao fisica de vinculo organizacional proibida';
