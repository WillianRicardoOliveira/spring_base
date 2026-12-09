INSERT INTO permissao (nome, chave, descricao, status, sistema, escopo)
VALUES (
    'Ativar tenants', 'PLATAFORMA_TENANT_ATIVAR',
    'Permite autorizar a ativacao inicial de tenants com provisionamento confirmado',
    0, TRUE, 'PLATAFORMA'
);

ALTER TABLE tenant_provisionamento_operacao
    ADD CONSTRAINT uk_tpo_identidade_ativacao UNIQUE (id, tenant_id, localizacao_id);

CREATE TABLE tenant_ativacao (
    operacao_id BIGINT NOT NULL,
    tenant_id BIGINT NOT NULL,
    localizacao_id BIGINT NOT NULL,
    autorizado_por BIGINT NOT NULL,
    geracao_provisionamento BIGINT NOT NULL,
    revisao_operacao DATETIME(6) NOT NULL,
    revisao_tenant BIGINT NOT NULL,
    revisao_localizacao BIGINT NOT NULL,
    revisao_servidor BIGINT NOT NULL,
    ativado_em DATETIME(6) NOT NULL DEFAULT (UTC_TIMESTAMP(6)),
    PRIMARY KEY (operacao_id),
    CONSTRAINT uk_ta_tenant UNIQUE (tenant_id),
    KEY ix_ta_identidade_operacao (operacao_id, tenant_id, localizacao_id),
    KEY ix_ta_autorizador (autorizado_por),
    CONSTRAINT fk_ta_operacao FOREIGN KEY (operacao_id, tenant_id, localizacao_id)
        REFERENCES tenant_provisionamento_operacao (id, tenant_id, localizacao_id)
        ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT fk_ta_autorizador FOREIGN KEY (autorizado_por)
        REFERENCES usuario (id) ON UPDATE RESTRICT ON DELETE RESTRICT,
    CONSTRAINT ck_ta_revisoes CHECK (
        geracao_provisionamento > 0
        AND revisao_tenant >= 0 AND revisao_localizacao >= 0 AND revisao_servidor >= 0
    )
) ENGINE = InnoDB;
