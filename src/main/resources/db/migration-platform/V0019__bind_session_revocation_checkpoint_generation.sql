ALTER TABLE tenant_revogacao_suspensao
    ADD COLUMN geracao_empresarial BIGINT NULL,
    ADD CONSTRAINT ck_trs_geracao_confirmada CHECK (
        (confirmado_em IS NULL AND geracao_empresarial IS NULL)
        OR (confirmado_em IS NOT NULL AND geracao_empresarial IS NOT NULL AND geracao_empresarial > 0)
    );
