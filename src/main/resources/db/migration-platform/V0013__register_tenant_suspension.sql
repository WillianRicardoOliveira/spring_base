INSERT INTO permissao (nome, chave, descricao, status, sistema, escopo)
VALUES ('Suspender tenants', 'PLATAFORMA_TENANT_SUSPENDER',
        'Autoriza suspender o acesso empresarial de um tenant ativo', 0, TRUE, 'PLATAFORMA');

CREATE TABLE tenant_suspensao (
    tenant_id BIGINT NOT NULL,
    revisao_catalogo BIGINT NOT NULL,
    autorizado_por BIGINT NOT NULL,
    suspenso_em DATETIME(6) NOT NULL DEFAULT (UTC_TIMESTAMP(6)),
    PRIMARY KEY (tenant_id, revisao_catalogo),
    KEY ix_ts_autorizado_por (autorizado_por),
    CONSTRAINT ck_ts_revisao CHECK (revisao_catalogo > 0),
    CONSTRAINT fk_ts_tenant FOREIGN KEY (tenant_id) REFERENCES tenant (id)
        ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT fk_ts_ator FOREIGN KEY (autorizado_por) REFERENCES usuario (id)
        ON UPDATE RESTRICT ON DELETE RESTRICT
) ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
