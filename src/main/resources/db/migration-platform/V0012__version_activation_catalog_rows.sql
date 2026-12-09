-- Revisão monotônica por linha. Mudanças desfeitas invalidam igualmente uma validação em curso.
ALTER TABLE tenant ADD COLUMN revisao_catalogo BIGINT NOT NULL DEFAULT 0;
ALTER TABLE localizacao_banco_tenant ADD COLUMN revisao_catalogo BIGINT NOT NULL DEFAULT 0;
ALTER TABLE servidor_banco ADD COLUMN revisao_catalogo BIGINT NOT NULL DEFAULT 0;

CREATE TRIGGER trg_tenant_revisao_catalogo BEFORE UPDATE ON tenant FOR EACH ROW
    SET NEW.revisao_catalogo = OLD.revisao_catalogo + 1;
CREATE TRIGGER trg_localizacao_revisao_catalogo BEFORE UPDATE ON localizacao_banco_tenant FOR EACH ROW
    SET NEW.revisao_catalogo = OLD.revisao_catalogo + 1;
CREATE TRIGGER trg_servidor_revisao_catalogo BEFORE UPDATE ON servidor_banco FOR EACH ROW
    SET NEW.revisao_catalogo = OLD.revisao_catalogo + 1;
