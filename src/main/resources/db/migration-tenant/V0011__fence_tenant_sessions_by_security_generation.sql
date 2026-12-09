-- A linha é inicializada com a identidade comprovada do tenant pelo fluxo autorizado.
-- Ausência da linha e geração zero fecham a emissão.
CREATE TABLE tenant_seguranca_sessao (
    id TINYINT NOT NULL,
    tenant_id BIGINT NOT NULL,
    geracao BIGINT NOT NULL DEFAULT 0,
    revisao_suspensao BIGINT NULL,
    emissao_bloqueada BOOLEAN NOT NULL DEFAULT TRUE,
    PRIMARY KEY (id),
    CONSTRAINT ck_tss_linha_unica CHECK (id = 1),
    CONSTRAINT ck_tss_tenant CHECK (tenant_id > 0),
    CONSTRAINT ck_tss_geracao CHECK (geracao >= 0),
    CONSTRAINT ck_tss_revisao CHECK (revisao_suspensao IS NULL OR revisao_suspensao > 0),
    CONSTRAINT ck_tss_bloqueio CHECK (emissao_bloqueada IN (0, 1) AND (geracao > 0 OR emissao_bloqueada = TRUE))
) ENGINE = InnoDB;

ALTER TABLE usuario_sessao
    ADD COLUMN geracao_seguranca BIGINT NULL,
    ADD CONSTRAINT ck_us_geracao_seguranca CHECK (geracao_seguranca IS NULL OR geracao_seguranca > 0),
    ADD KEY ix_us_geracao_status_id (geracao_seguranca, status, id);

DELIMITER $$
CREATE TRIGGER trg_tss_preservar_geracao
BEFORE UPDATE ON tenant_seguranca_sessao FOR EACH ROW
BEGIN
    IF NEW.id <> OLD.id OR NEW.tenant_id <> OLD.tenant_id OR NEW.geracao < OLD.geracao
        OR (OLD.revisao_suspensao IS NOT NULL
            AND (NEW.revisao_suspensao IS NULL OR NEW.revisao_suspensao < OLD.revisao_suspensao))
        OR (NOT (NEW.revisao_suspensao <=> OLD.revisao_suspensao)
            AND (NEW.geracao <= OLD.geracao OR NEW.emissao_bloqueada = FALSE))
        OR (OLD.geracao > 0 AND OLD.emissao_bloqueada = FALSE AND NEW.emissao_bloqueada = TRUE
            AND NEW.geracao <= OLD.geracao) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Transicao de geracao de sessao invalida';
    END IF;
END$$

CREATE TRIGGER trg_tss_preservar_controle
BEFORE DELETE ON tenant_seguranca_sessao FOR EACH ROW
BEGIN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Controle de sessao nao pode ser removido';
END$$
DELIMITER ;
