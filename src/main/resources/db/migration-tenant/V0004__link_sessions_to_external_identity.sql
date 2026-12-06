ALTER TABLE usuario_sessao
    ADD COLUMN id_vinculo_externo BIGINT NULL,
    ADD KEY ix_sessao_vinculo_usuario (id_vinculo_externo, id_usuario),
    ADD CONSTRAINT fk_sessao_vinculo_usuario
        FOREIGN KEY (id_vinculo_externo, id_usuario)
        REFERENCES usuario_identidade_externa (id, id_usuario)
        ON DELETE RESTRICT ON UPDATE RESTRICT;
