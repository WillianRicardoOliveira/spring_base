-- Eventos históricos permanecem intactos e sem classificação específica.
ALTER TABLE tenant_provisionamento_evento
    ADD COLUMN observacao_codigo VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NULL,
    ADD CONSTRAINT ck_tpe_observacao_codigo CHECK (
        observacao_codigo IS NULL OR (
            CAST(tipo_evento AS BINARY) = 'EFEITO_OBSERVADO'
            AND CASE CAST(observacao_codigo AS BINARY)
                WHEN 'AUSENTE_CONFIRMADO' THEN resultado = 'CONFIRMADO'
                WHEN 'PROPRIEDADE_CONFIRMADA' THEN resultado = 'CONFIRMADO'
                WHEN 'CONCLUIDO_CONFIRMADO' THEN resultado = 'CONFIRMADO'
                WHEN 'PARCIAL_CONFIRMADO' THEN resultado = 'CONFIRMADO'
                WHEN 'CONFLITO_DE_PROPRIEDADE' THEN resultado = 'RECUSADO' AND codigo_falha = 'CONFLITO'
                WHEN 'INDETERMINADO' THEN resultado = 'INDETERMINADO' AND codigo_falha = 'EFEITO_INDETERMINADO'
                ELSE FALSE
            END
        )
    );
