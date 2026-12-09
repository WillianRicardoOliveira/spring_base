CREATE TABLE tenant_manutencao_operacao (
    id BIGINT NOT NULL AUTO_INCREMENT,
    tenant_id BIGINT NOT NULL,
    localizacao_origem_id BIGINT NOT NULL,
    localizacao_destino_id BIGINT NOT NULL,
    tipo VARCHAR(12) NOT NULL,
    chave_idempotencia VARBINARY(128) NOT NULL,
    solicitante_id BIGINT NOT NULL,
    versao_origem_observada VARCHAR(50) NOT NULL,
    versao_backup VARCHAR(50) NOT NULL,
    versao_pretendida VARCHAR(50) NOT NULL,
    manifesto_sha256 BINARY(32) NOT NULL,
    revisao_tenant BIGINT NOT NULL,
    revisao_origem BIGINT NOT NULL,
    revisao_destino BIGINT NOT NULL,
    revisao_servidor_origem BIGINT NOT NULL,
    revisao_servidor_destino BIGINT NOT NULL,
    revisao_operacao BIGINT NOT NULL DEFAULT 1,
    geracao_posse BIGINT NOT NULL DEFAULT 0,
    executor_id BINARY(16) NULL,
    posse_expira_em DATETIME(6) NULL,
    prazo_execucao_em DATETIME(6) NOT NULL,
    estado VARCHAR(16) NOT NULL DEFAULT 'PENDENTE',
    etapa VARCHAR(24) NOT NULL DEFAULT 'PREFLIGHT',
    codigo_falha VARCHAR(32) NULL,
    criado_em DATETIME(6) NOT NULL DEFAULT (UTC_TIMESTAMP(6)),
    atualizado_em DATETIME(6) NOT NULL DEFAULT (UTC_TIMESTAMP(6)),
    encerrado_em DATETIME(6) NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_tmo_idempotencia (tenant_id, tipo, chave_idempotencia),
    UNIQUE KEY uk_tmo_tenant_id (tenant_id, id),
    KEY ix_tmo_origem (tenant_id, localizacao_origem_id),
    KEY ix_tmo_destino (tenant_id, localizacao_destino_id),
    KEY ix_tmo_ator (solicitante_id),
    KEY ix_tmo_posse (estado, posse_expira_em, id),
    KEY ix_tmo_pendencia (estado, prazo_execucao_em, id),
    CONSTRAINT fk_tmo_origem FOREIGN KEY (tenant_id, localizacao_origem_id)
        REFERENCES localizacao_banco_tenant (tenant_id, id) ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_tmo_destino FOREIGN KEY (tenant_id, localizacao_destino_id)
        REFERENCES localizacao_banco_tenant (tenant_id, id) ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_tmo_ator FOREIGN KEY (solicitante_id)
        REFERENCES usuario (id) ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT ck_tmo_tipo CHECK (
        (tipo = 'EVOLUCAO'
            AND etapa IN ('PREFLIGHT', 'DRENAGEM', 'APLICACAO', 'VALIDACAO', 'CHECKPOINT', 'CONCLUIDA'))
        OR (tipo = 'RECUPERACAO'
            AND etapa IN ('PREFLIGHT', 'DRENAGEM', 'RESTAURACAO', 'VALIDACAO',
                          'SEGURANCA', 'CHECKPOINT', 'CONCLUIDA'))
    ),
    CONSTRAINT ck_tmo_identidade CHECK (
        OCTET_LENGTH(chave_idempotencia) > 0
        AND OCTET_LENGTH(versao_origem_observada) > 0 AND OCTET_LENGTH(versao_backup) > 0 AND OCTET_LENGTH(versao_pretendida) > 0
        AND revisao_tenant > 0 AND revisao_origem > 0 AND revisao_destino > 0
        AND revisao_servidor_origem > 0 AND revisao_servidor_destino > 0
        AND revisao_operacao > 0 AND geracao_posse >= 0
    ),
    CONSTRAINT ck_tmo_estado CHECK (
        (estado = 'EM_EXECUCAO' AND executor_id IS NOT NULL
            AND posse_expira_em IS NOT NULL AND geracao_posse > 0
            AND posse_expira_em <= prazo_execucao_em)
        OR (estado IN ('PENDENTE', 'RECONCILIACAO', 'CONCLUIDA', 'CANCELADA')
            AND executor_id IS NULL AND posse_expira_em IS NULL)
    ),
    CONSTRAINT ck_tmo_falha CHECK (
        (estado = 'RECONCILIACAO' AND codigo_falha IS NOT NULL
            AND codigo_falha IN ('EFEITO_INDETERMINADO', 'POSSE_EXPIRADA', 'EVIDENCIA_DIVERGENTE'))
        OR (estado <> 'RECONCILIACAO' AND codigo_falha IS NULL)
    ),
    CONSTRAINT ck_tmo_datas CHECK (
        atualizado_em >= criado_em AND prazo_execucao_em > criado_em
        AND ((estado IN ('CONCLUIDA', 'CANCELADA') AND encerrado_em IS NOT NULL
                AND encerrado_em = atualizado_em)
            OR (estado NOT IN ('CONCLUIDA', 'CANCELADA') AND encerrado_em IS NULL))
        AND ((estado = 'CONCLUIDA' AND etapa = 'CONCLUIDA')
            OR (estado <> 'CONCLUIDA' AND etapa <> 'CONCLUIDA'))
    )
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_bin;

CREATE TABLE tenant_manutencao_evento (
    id BIGINT NOT NULL AUTO_INCREMENT,
    operacao_id BIGINT NOT NULL,
    revisao_operacao BIGINT NOT NULL,
    geracao_posse BIGINT NOT NULL,
    ator_id BIGINT NULL,
    evento VARCHAR(24) NOT NULL,
    etapa VARCHAR(24) NOT NULL,
    evidencia_sha256 BINARY(32) NULL,
    ocorrido_em DATETIME(6) NOT NULL DEFAULT (UTC_TIMESTAMP(6)),
    PRIMARY KEY (id),
    UNIQUE KEY uk_tme_operacao_revisao (operacao_id, revisao_operacao),
    KEY ix_tme_ator (ator_id),
    CONSTRAINT fk_tme_operacao FOREIGN KEY (operacao_id) REFERENCES tenant_manutencao_operacao (id)
        ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_tme_ator FOREIGN KEY (ator_id) REFERENCES usuario (id)
        ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT ck_tme_revisoes CHECK (revisao_operacao > 0 AND geracao_posse >= 0),
    CONSTRAINT ck_tme_etapa CHECK (etapa IN ('PREFLIGHT', 'DRENAGEM', 'APLICACAO', 'RESTAURACAO',
                                            'VALIDACAO', 'SEGURANCA', 'CHECKPOINT', 'CONCLUIDA')),
    CONSTRAINT ck_tme_evento CHECK (
        (evento IN ('ADMITIDA', 'RETOMADA_AUTORIZADA', 'CANCELADA'))
        OR (evento IN ('POSSE_ADQUIRIDA', 'POSSE_RENOVADA', 'INTENCAO_EXTERNA', 'RECONCILIACAO')
            AND geracao_posse > 0)
        OR (evento IN ('CHECKPOINT', 'CONCLUIDA') AND geracao_posse > 0 AND evidencia_sha256 IS NOT NULL)
    )
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_bin;
 
CREATE TABLE tenant_manutencao_intencao (
    id BIGINT NOT NULL AUTO_INCREMENT,
    operacao_id BIGINT NOT NULL,
    etapa VARCHAR(24) NOT NULL,
    chave_despacho BINARY(16) NOT NULL,
    geracao_posse BIGINT NOT NULL,
    revisao_despacho BIGINT NOT NULL,
    executor_id BINARY(16) NOT NULL,
    digest_requisicao BINARY(32) NOT NULL,
    atestado_destino_sha256 BINARY(32) NOT NULL,
    estado VARCHAR(20) NOT NULL,
    intencao_em DATETIME(6) NOT NULL DEFAULT (UTC_TIMESTAMP(6)),
    despacho_expira_em DATETIME(6) NOT NULL,
    confirmado_em DATETIME(6) NULL,
    recibo_sha256 BINARY(32) NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_tmi_chave (chave_despacho),
    UNIQUE KEY uk_tmi_revisao (operacao_id, revisao_despacho),
    KEY ix_tmi_prazo (estado, despacho_expira_em, id),
    CONSTRAINT fk_tmi_operacao FOREIGN KEY (operacao_id)
        REFERENCES tenant_manutencao_operacao (id) ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT ck_tmi_revisao CHECK (geracao_posse > 0 AND revisao_despacho > 0),
    CONSTRAINT ck_tmi_prazo CHECK (despacho_expira_em > intencao_em),
    CONSTRAINT ck_tmi_estado CHECK (
        (estado IN ('INTENCAO', 'INDETERMINADA') AND confirmado_em IS NULL AND recibo_sha256 IS NULL)
        OR (estado = 'CONFIRMADA' AND confirmado_em IS NOT NULL
            AND confirmado_em >= intencao_em AND recibo_sha256 IS NOT NULL)
    )
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_bin;

DELIMITER $$
CREATE TRIGGER trg_tmo_localizacao_bi BEFORE INSERT ON tenant_manutencao_operacao FOR EACH ROW
BEGIN
    IF (NEW.tipo = 'EVOLUCAO' AND NEW.localizacao_origem_id <> NEW.localizacao_destino_id)
       OR (NEW.tipo = 'RECUPERACAO' AND NEW.localizacao_origem_id = NEW.localizacao_destino_id) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Localizacao de manutencao invalida';
    END IF;
END$$

CREATE TRIGGER trg_tmo_localizacao_bu BEFORE UPDATE ON tenant_manutencao_operacao FOR EACH ROW
BEGIN
    IF (NEW.tipo = 'EVOLUCAO' AND NEW.localizacao_origem_id <> NEW.localizacao_destino_id)
       OR (NEW.tipo = 'RECUPERACAO' AND NEW.localizacao_origem_id = NEW.localizacao_destino_id) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Localizacao de manutencao invalida';
    END IF;
END$$
DELIMITER ;

DELIMITER $$
CREATE TRIGGER trg_tme_ator_bi BEFORE INSERT ON tenant_manutencao_evento FOR EACH ROW
BEGIN
    IF NEW.evento IN ('ADMITIDA', 'RETOMADA_AUTORIZADA', 'CANCELADA') AND NEW.ator_id IS NULL THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Ator obrigatorio para o evento';
    END IF;
END$$

CREATE TRIGGER trg_tme_ator_bu BEFORE UPDATE ON tenant_manutencao_evento FOR EACH ROW
BEGIN
    IF NEW.evento IN ('ADMITIDA', 'RETOMADA_AUTORIZADA', 'CANCELADA') AND NEW.ator_id IS NULL THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Ator obrigatorio para o evento';
    END IF;
END$$
DELIMITER ;
