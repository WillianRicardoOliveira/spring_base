ALTER TABLE tenant
    ADD INDEX ix_tenant_id_localizacao
        (id, localizacao_banco_tenant_id),
    ADD CONSTRAINT fk_tenant_localizacao
        FOREIGN KEY (id, localizacao_banco_tenant_id)
        REFERENCES localizacao_banco_tenant (tenant_id, id)
        ON DELETE RESTRICT
        ON UPDATE RESTRICT;
