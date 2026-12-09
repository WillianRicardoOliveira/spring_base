CREATE TABLE tenant_retirada_operador (
    usuario_id BIGINT NOT NULL,
    perfil_id BIGINT NOT NULL,
    autorizado_por BIGINT NOT NULL,
    retirado_em DATETIME(6) NOT NULL DEFAULT (UTC_TIMESTAMP(6)),
    PRIMARY KEY (usuario_id, perfil_id),
    KEY ix_tro_ator (autorizado_por),
    CONSTRAINT fk_tro_associacao FOREIGN KEY (usuario_id, perfil_id)
        REFERENCES tenant_associacao_operador (usuario_id, perfil_id) ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_tro_ator FOREIGN KEY (autorizado_por)
        REFERENCES usuario (id) ON DELETE RESTRICT ON UPDATE RESTRICT
) ENGINE=InnoDB;
