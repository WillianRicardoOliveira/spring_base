INSERT INTO permissao (nome, chave, descricao, status, sistema, escopo)
VALUES ('Atribuir autoridades de operacao de tenants', 'PLATAFORMA_TENANT_ATRIBUIR_AUTORIDADE',
        'Autoriza vincular uma autoridade de operacao a um perfil dedicado sem membros',
        0, TRUE, 'PLATAFORMA');

CREATE TABLE tenant_atribuicao_autoridade (
    perfil_id BIGINT NOT NULL,
    permissao_id BIGINT NOT NULL,
    autorizado_por BIGINT NOT NULL,
    atribuido_em DATETIME(6) NOT NULL DEFAULT (UTC_TIMESTAMP(6)),
    PRIMARY KEY (perfil_id, permissao_id),
    KEY ix_taa_permissao (permissao_id),
    KEY ix_taa_autorizado_por (autorizado_por),
    CONSTRAINT fk_taa_perfil FOREIGN KEY (perfil_id) REFERENCES perfil_plataforma (id)
        ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT fk_taa_permissao FOREIGN KEY (permissao_id) REFERENCES permissao (id)
        ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT fk_taa_ator FOREIGN KEY (autorizado_por) REFERENCES usuario (id)
        ON UPDATE RESTRICT ON DELETE RESTRICT
) ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
