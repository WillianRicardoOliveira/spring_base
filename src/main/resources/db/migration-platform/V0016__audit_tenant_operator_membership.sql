CREATE TABLE tenant_associacao_operador (
    usuario_id BIGINT NOT NULL,
    perfil_id BIGINT NOT NULL,
    autorizado_por BIGINT NOT NULL,
    associado_em DATETIME(6) NOT NULL DEFAULT (UTC_TIMESTAMP(6)),
    PRIMARY KEY (usuario_id, perfil_id),
    KEY ix_tao_perfil (perfil_id),
    KEY ix_tao_ator (autorizado_por),
    CONSTRAINT ck_tao_autorizacao CHECK (usuario_id <> autorizado_por),
    FOREIGN KEY (usuario_id) REFERENCES usuario (id) ON DELETE RESTRICT ON UPDATE RESTRICT,
    FOREIGN KEY (perfil_id) REFERENCES perfil_plataforma (id) ON DELETE RESTRICT ON UPDATE RESTRICT,
    FOREIGN KEY (autorizado_por) REFERENCES usuario (id) ON DELETE RESTRICT ON UPDATE RESTRICT
) ENGINE=InnoDB;
