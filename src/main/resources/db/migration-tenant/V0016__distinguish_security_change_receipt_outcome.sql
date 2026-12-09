ALTER TABLE tenant_recibo_alteracao_seguranca
    ADD COLUMN resultado VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin
        NOT NULL DEFAULT 'EXECUTADA',
    ADD CONSTRAINT ck_tras_resultado CHECK (
        CAST(resultado AS BINARY) = 'EXECUTADA'
        OR (
            CAST(resultado AS BINARY) = 'NAO_EXECUTADA'
            AND CAST(tipo AS BINARY) = 'VINCULO_ORGANIZACIONAL'
        )
    );
