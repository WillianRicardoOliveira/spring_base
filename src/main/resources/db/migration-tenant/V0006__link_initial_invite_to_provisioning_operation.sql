-- A operação reside no catálogo central. O vínculo é local e não cria FK entre bancos.
ALTER TABLE convite_organizacao
    ADD COLUMN provisionamento_operacao_id BIGINT NULL,
    ADD COLUMN provisionamento_geracao BIGINT NULL,
    ADD COLUMN provisionamento_intencao BINARY(16) NULL,
    ADD CONSTRAINT uk_convite_provisionamento_operacao UNIQUE (provisionamento_operacao_id),
    ADD CONSTRAINT ck_convite_provisionamento_origem CHECK (
        (provisionamento_operacao_id IS NULL AND provisionamento_geracao IS NULL
            AND provisionamento_intencao IS NULL)
        OR (provisionamento_operacao_id IS NOT NULL AND provisionamento_operacao_id > 0
            AND provisionamento_geracao IS NOT NULL AND provisionamento_geracao > 0
            AND provisionamento_intencao IS NOT NULL)
    );
