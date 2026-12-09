ALTER TABLE convite_organizacao
    ADD COLUMN provisionamento_envio_resultado VARCHAR(12) CHARACTER SET ascii COLLATE ascii_bin NULL,
    ADD COLUMN provisionamento_envio_em DATETIME(6) NULL,
    ADD CONSTRAINT ck_convite_provisionamento_envio CHECK (
        (provisionamento_envio_resultado IS NULL AND provisionamento_envio_em IS NULL)
        OR (provisionamento_operacao_id IS NOT NULL AND provisionamento_envio_resultado IS NOT NULL
            AND provisionamento_envio_em IS NOT NULL
            AND CAST(provisionamento_envio_resultado AS BINARY) IN ('CONFIRMADO', 'RECUSADO'))
    );
