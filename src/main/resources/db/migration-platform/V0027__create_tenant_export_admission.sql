CREATE TABLE tenant_exportacao_admissao (
    pedido_id BINARY(16) NOT NULL,
    tenant_id BIGINT NOT NULL,
    solicitante_id BIGINT NOT NULL,
    aprovador_id BIGINT NULL,
    revisao BIGINT NOT NULL,
    escopo VARCHAR(2624) NOT NULL,
    destinatario_id BINARY(16) NOT NULL,
    destino_id BINARY(16) NOT NULL,
    estado VARCHAR(16) NOT NULL DEFAULT 'SOLICITADA',
    solicitado_em DATETIME(6) NOT NULL DEFAULT (UTC_TIMESTAMP(6)),
    aprovado_em DATETIME(6) NULL,
    PRIMARY KEY (pedido_id),
    KEY ix_tea_tenant_estado (tenant_id, estado, pedido_id),
    KEY ix_tea_solicitante (solicitante_id),
    KEY ix_tea_aprovador (aprovador_id),
    CONSTRAINT fk_tea_tenant FOREIGN KEY (tenant_id) REFERENCES tenant (id) ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_tea_solicitante FOREIGN KEY (solicitante_id) REFERENCES usuario (id) ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_tea_aprovador FOREIGN KEY (aprovador_id) REFERENCES usuario (id) ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT ck_tea_identidade CHECK (revisao > 0 AND OCTET_LENGTH(escopo) > 0),
    CONSTRAINT ck_tea_estado CHECK (
        (estado = 'SOLICITADA' AND aprovado_em IS NULL)
        OR (estado = 'APROVADA' AND aprovado_em IS NOT NULL AND aprovado_em >= solicitado_em)
    )
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_bin;

CREATE TABLE tenant_exportacao_evento (
    pedido_id BINARY(16) NOT NULL,
    tipo VARCHAR(16) NOT NULL,
    ator_id BIGINT NOT NULL,
    ocorrido_em DATETIME(6) NOT NULL DEFAULT (UTC_TIMESTAMP(6)),
    PRIMARY KEY (pedido_id, tipo),
    KEY ix_teea_ator (ator_id),
    CONSTRAINT fk_teea_pedido FOREIGN KEY (pedido_id)
        REFERENCES tenant_exportacao_admissao (pedido_id) ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_teea_ator FOREIGN KEY (ator_id) REFERENCES usuario (id) ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT ck_teea_tipo CHECK (tipo IN ('SOLICITADA', 'APROVADA'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_bin;

DELIMITER $$
CREATE TRIGGER trg_tea_segregacao_bi BEFORE INSERT ON tenant_exportacao_admissao FOR EACH ROW
BEGIN
    IF NEW.estado <> 'SOLICITADA' OR NEW.aprovador_id IS NOT NULL THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Solicitacao de exportacao invalida';
    END IF;
END$$

CREATE TRIGGER trg_tea_segregacao_bu BEFORE UPDATE ON tenant_exportacao_admissao FOR EACH ROW
BEGIN
    IF OLD.estado <> 'SOLICITADA' OR NEW.estado <> 'APROVADA'
       OR NEW.aprovador_id IS NULL OR NEW.aprovador_id = NEW.solicitante_id
       OR NEW.pedido_id <> OLD.pedido_id OR NEW.tenant_id <> OLD.tenant_id OR NEW.solicitante_id <> OLD.solicitante_id
       OR NEW.revisao <> OLD.revisao OR NEW.escopo <> OLD.escopo
       OR NEW.destinatario_id <> OLD.destinatario_id OR NEW.destino_id <> OLD.destino_id
       OR NEW.solicitado_em <> OLD.solicitado_em THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Aprovacao de exportacao invalida';
    END IF;
END$$
DELIMITER ;

INSERT INTO permissao (nome, chave, descricao, status, sistema, escopo)
VALUES ('Solicitar exportacao empresarial', 'PLATAFORMA_TENANT_EXPORTACAO_SOLICITAR',
        'Autoriza solicitar exportacao administrativa sem executa-la', 0, TRUE, 'PLATAFORMA'),
       ('Aprovar exportacao empresarial', 'PLATAFORMA_TENANT_EXPORTACAO_APROVAR',
        'Autoriza aprovar solicitacao de outro operador sem executa-la', 0, TRUE, 'PLATAFORMA');
