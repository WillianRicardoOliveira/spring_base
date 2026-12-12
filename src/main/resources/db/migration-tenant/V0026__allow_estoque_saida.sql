ALTER TABLE movimento_estoque
    DROP CHECK ck_mov_estoque_tipo,
    ADD CONSTRAINT ck_mov_estoque_tipo_com_saida CHECK (
        (tipo IN ('ENTRADA', 'SAIDA') AND id_movimento_original IS NULL
            AND referencia_origem IS NOT NULL AND TRIM(referencia_origem) <> ''
            AND motivo_estorno IS NULL)
        OR
        (tipo = 'ESTORNO' AND id_movimento_original IS NOT NULL
            AND referencia_origem IS NULL
            AND motivo_estorno IS NOT NULL AND TRIM(motivo_estorno) <> '')
    );
