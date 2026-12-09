CREATE TABLE tenant_marco_seguranca (
    tenant_id BIGINT NOT NULL,
    maior_geracao BIGINT NOT NULL DEFAULT 0,
    ancora_id BINARY(16) NULL,
    ancora_versao BIGINT NULL,
    ultima_sequencia BIGINT NOT NULL DEFAULT 0,
    revisao BIGINT NOT NULL DEFAULT 1,
    atualizado_em DATETIME(6) NOT NULL DEFAULT (UTC_TIMESTAMP(6)),
    PRIMARY KEY (tenant_id),
    FOREIGN KEY (tenant_id) REFERENCES tenant (id)
        ON DELETE RESTRICT ON UPDATE RESTRICT,
    CHECK (maior_geracao >= 0 AND ultima_sequencia >= 0 AND revisao > 0),
    CHECK ((ancora_id IS NULL AND ancora_versao IS NULL)
        OR (ancora_id IS NOT NULL AND ancora_versao IS NOT NULL AND ancora_versao > 0))
) ENGINE=InnoDB;

CREATE TABLE tenant_revogacao_seguranca (
    tenant_id BIGINT NOT NULL,
    sequencia BIGINT NOT NULL,
    evento_id BINARY(16) NOT NULL,
    tipo VARCHAR(24) NOT NULL,
    alvo_id BIGINT NOT NULL,
    relacionado_id BIGINT NULL,
    organizacao_id BIGINT NULL,
    autor_central_id BIGINT NULL,
    autor_empresarial_id BIGINT NULL,
    autor_sistema VARCHAR(40) NULL,
    revisao_produtor BIGINT NOT NULL,
    estado VARCHAR(16) NOT NULL DEFAULT 'INTENCAO',
    digest_intencao BINARY(32) NOT NULL,
    recibo_sha256 BINARY(32) NULL,
    confirmado_em DATETIME(6) NULL,
    origem_evento VARCHAR(16) NOT NULL,
    registrado_em DATETIME(6) NOT NULL DEFAULT (UTC_TIMESTAMP(6)),
    PRIMARY KEY (tenant_id, sequencia),
    UNIQUE KEY uk_trse_evento (evento_id),
    KEY ix_trse_ator (autor_central_id),
    FOREIGN KEY (tenant_id) REFERENCES tenant_marco_seguranca (tenant_id)
        ON DELETE RESTRICT ON UPDATE RESTRICT,
    FOREIGN KEY (autor_central_id) REFERENCES usuario (id)
        ON DELETE RESTRICT ON UPDATE RESTRICT,
    CHECK (sequencia > 0 AND alvo_id > 0),
    CHECK (relacionado_id IS NULL OR relacionado_id > 0),
    CHECK (organizacao_id IS NULL OR organizacao_id > 0),
    CHECK (revisao_produtor > 0),
    CHECK ((estado IN ('INTENCAO', 'INDETERMINADA') AND confirmado_em IS NULL AND recibo_sha256 IS NULL)
        OR (estado = 'CONFIRMADA' AND confirmado_em IS NOT NULL AND confirmado_em >= registrado_em AND recibo_sha256 IS NOT NULL)),
    CHECK (
        (tipo IN ('USUARIO', 'PERFIL', 'CREDENCIAL_USUARIO', 'IDENTIDADE_EXTERNA') AND relacionado_id IS NULL AND organizacao_id IS NULL)
        OR (tipo IN ('SESSAO', 'USUARIO_PERFIL', 'PERFIL_PERMISSAO')
            AND relacionado_id IS NOT NULL AND organizacao_id IS NULL)
        OR (tipo = 'VINCULO_ORGANIZACIONAL' AND relacionado_id IS NOT NULL
            AND organizacao_id IS NOT NULL)
    )
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_bin;

CREATE TABLE tenant_recuperacao_ponto_seguranca (
    operacao_id BIGINT NOT NULL,
    tenant_id BIGINT NOT NULL,
    manifesto_sha256 BINARY(32) NOT NULL,
    geracao_no_backup BIGINT NOT NULL,
    sequencia_no_backup BIGINT NOT NULL,
    piso_geracao BIGINT NOT NULL,
    sequencia_aplicada BIGINT NOT NULL,
    geracao_destino BIGINT NULL,
    revisao_operacao BIGINT NOT NULL,
    conferido_em DATETIME(6) NULL,
    PRIMARY KEY (operacao_id),
    KEY ix_trps_tenant_operacao (tenant_id, operacao_id),
    FOREIGN KEY (tenant_id, operacao_id) REFERENCES tenant_manutencao_operacao (tenant_id, id)
        ON DELETE RESTRICT ON UPDATE RESTRICT,
    FOREIGN KEY (tenant_id) REFERENCES tenant_marco_seguranca (tenant_id)
        ON DELETE RESTRICT ON UPDATE RESTRICT,
    CHECK (geracao_no_backup >= 0 AND piso_geracao >= geracao_no_backup),
    CHECK (sequencia_no_backup >= 0 AND sequencia_aplicada >= sequencia_no_backup
        AND revisao_operacao > 0),
    CHECK (
        (geracao_destino IS NULL AND conferido_em IS NULL)
        OR (geracao_destino IS NOT NULL AND geracao_destino > piso_geracao AND conferido_em IS NOT NULL)
    )
) ENGINE=InnoDB;

CREATE TABLE tenant_reserva_geracao_seguranca (
    tenant_id BIGINT NOT NULL,
    operacao_id BIGINT NOT NULL,
    revisao_operacao BIGINT NOT NULL,
    geracao BIGINT NOT NULL,
    ancora_id BINARY(16) NOT NULL,
    ancora_versao BIGINT NOT NULL,
    reservado_em DATETIME(6) NOT NULL DEFAULT (UTC_TIMESTAMP(6)),
    PRIMARY KEY (tenant_id, geracao),
    UNIQUE KEY uk_trgs_operacao_revisao (operacao_id, revisao_operacao),
    KEY ix_trgs_tenant_operacao (tenant_id, operacao_id),
    CONSTRAINT fk_trgs_marco FOREIGN KEY (tenant_id)
        REFERENCES tenant_marco_seguranca (tenant_id) ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_trgs_operacao FOREIGN KEY (tenant_id, operacao_id)
        REFERENCES tenant_manutencao_operacao (tenant_id, id) ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT ck_trgs_valores CHECK (revisao_operacao > 0 AND geracao > 0 AND ancora_versao > 0)
) ENGINE=InnoDB;

DELIMITER $$
CREATE TRIGGER trg_trse_ator_bi BEFORE INSERT ON tenant_revogacao_seguranca FOR EACH ROW
BEGIN
    IF NOT (
        (NEW.origem_evento = 'PLATAFORMA' AND NEW.autor_central_id IS NOT NULL
            AND NEW.autor_empresarial_id IS NULL AND NEW.autor_sistema IS NULL)
        OR (NEW.origem_evento = 'EMPRESARIAL' AND NEW.autor_central_id IS NULL
            AND NEW.autor_empresarial_id IS NOT NULL AND NEW.autor_empresarial_id > 0 AND NEW.autor_sistema IS NULL)
        OR (NEW.origem_evento = 'SISTEMA' AND NEW.autor_central_id IS NULL
            AND NEW.autor_empresarial_id IS NULL AND NEW.autor_sistema IS NOT NULL
            AND CHAR_LENGTH(NEW.autor_sistema) > 0)
    ) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Identidade de produtor invalida';
    END IF;
END$$

CREATE TRIGGER trg_trse_ator_bu BEFORE UPDATE ON tenant_revogacao_seguranca FOR EACH ROW
BEGIN
    IF NOT (
        (NEW.origem_evento = 'PLATAFORMA' AND NEW.autor_central_id IS NOT NULL
            AND NEW.autor_empresarial_id IS NULL AND NEW.autor_sistema IS NULL)
        OR (NEW.origem_evento = 'EMPRESARIAL' AND NEW.autor_central_id IS NULL
            AND NEW.autor_empresarial_id IS NOT NULL AND NEW.autor_empresarial_id > 0 AND NEW.autor_sistema IS NULL)
        OR (NEW.origem_evento = 'SISTEMA' AND NEW.autor_central_id IS NULL
            AND NEW.autor_empresarial_id IS NULL AND NEW.autor_sistema IS NOT NULL
            AND CHAR_LENGTH(NEW.autor_sistema) > 0)
    ) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Identidade de produtor invalida';
    END IF;
END$$
DELIMITER ;
