-- Operações antigas permanecem sem destinatário autorizado.
ALTER TABLE tenant_provisionamento_operacao
    ADD COLUMN convite_nome_organizacao VARCHAR(100) NULL,
    ADD COLUMN convite_email_destinatario VARCHAR(100)
        CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_as_ci NULL,
    ADD CONSTRAINT ck_tpo_dados_convite CHECK (
        (convite_nome_organizacao IS NULL AND convite_email_destinatario IS NULL)
        OR (convite_nome_organizacao IS NOT NULL AND convite_email_destinatario IS NOT NULL
            AND CHAR_LENGTH(TRIM(convite_nome_organizacao)) > 0
            AND CHAR_LENGTH(TRIM(convite_email_destinatario)) > 0)
    );
