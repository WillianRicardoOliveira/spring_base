INSERT INTO permissao (nome, chave, descricao, status, sistema, escopo)
VALUES ('Reativar tenants', 'PLATAFORMA_TENANT_REATIVAR',
        'Autoriza a reativacao de tenant suspenso apos revogacao comprovada', 0, TRUE, 'PLATAFORMA');

CREATE TABLE tenant_reativacao (
    tenant_id BIGINT NOT NULL,
    revisao_suspensao BIGINT NOT NULL,
    localizacao_id BIGINT NOT NULL,
    revisao_localizacao BIGINT NOT NULL,
    revisao_servidor BIGINT NOT NULL,
    geracao_empresarial BIGINT NOT NULL,
    solicitado_por BIGINT NOT NULL,
    solicitado_em DATETIME(6) NOT NULL DEFAULT (UTC_TIMESTAMP(6)),
    confirmado_por BIGINT NULL,
    confirmado_em DATETIME(6) NULL,
    PRIMARY KEY (tenant_id, revisao_suspensao),
    KEY ix_tr_l (tenant_id, localizacao_id),
    KEY ix_tr_solicitante (solicitado_por),
    KEY ix_tr_confirmador (confirmado_por),
    CONSTRAINT ck_tr_geracao CHECK (geracao_empresarial > 0),
    CONSTRAINT ck_tr_confirmacao CHECK (
        (confirmado_por IS NULL AND confirmado_em IS NULL)
        OR (confirmado_por IS NOT NULL AND confirmado_em IS NOT NULL AND confirmado_em >= solicitado_em)),
    CONSTRAINT fk_tr_revogacao FOREIGN KEY (tenant_id, revisao_suspensao)
        REFERENCES tenant_revogacao_suspensao (tenant_id, revisao_catalogo) ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_tr_localizacao FOREIGN KEY (tenant_id, localizacao_id)
        REFERENCES localizacao_banco_tenant (tenant_id, id) ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_tr_solicitante FOREIGN KEY (solicitado_por) REFERENCES usuario (id) ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_tr_confirmador FOREIGN KEY (confirmado_por) REFERENCES usuario (id) ON DELETE RESTRICT ON UPDATE RESTRICT
) ENGINE=InnoDB;
