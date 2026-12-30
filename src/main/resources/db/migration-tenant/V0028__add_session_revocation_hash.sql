ALTER TABLE usuario_sessao
    ADD COLUMN revogacao_token_hash BINARY(32) NULL,
    ADD CONSTRAINT uk_usuario_sessao_revogacao_hash UNIQUE (revogacao_token_hash);
