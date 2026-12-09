CREATE TABLE tenant_encerramento (
    id BIGINT NOT NULL AUTO_INCREMENT,
    tenant_id BIGINT NOT NULL,
    localizacao_id BIGINT NOT NULL,
    solicitante_id BIGINT NOT NULL,
    chave_idempotencia VARBINARY(128) NOT NULL,
    revisao_catalogo BIGINT NOT NULL,
    revisao_suspensao BIGINT NOT NULL,
    revisao_operacao BIGINT NOT NULL DEFAULT 1,
    estado VARCHAR(20) COLLATE utf8mb4_0900_bin NOT NULL,
    etapa VARCHAR(24) COLLATE utf8mb4_0900_bin NOT NULL,
    criado_em DATETIME(6) NOT NULL DEFAULT (UTC_TIMESTAMP(6)),
    atualizado_em DATETIME(6) NOT NULL DEFAULT (UTC_TIMESTAMP(6)),
    concluido_em DATETIME(6) NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_te_tenant (tenant_id),
    KEY ix_te_localizacao (tenant_id, localizacao_id),
    KEY ix_te_revogacao (tenant_id, revisao_suspensao),
    KEY ix_te_solicitante (solicitante_id),
    KEY ix_te_retomada (estado, etapa, id),
    CONSTRAINT ck_te_revisoes CHECK (revisao_catalogo > 0 AND revisao_operacao > 0
        AND revisao_suspensao = revisao_catalogo AND OCTET_LENGTH(chave_idempotencia) > 0),
    CONSTRAINT ck_te_estado CHECK (
        (estado IN ('EM_ANDAMENTO', 'RECONCILIACAO') AND etapa IN ('REVOGAR_SESSOES', 'RETIRAR_RECURSOS')
            AND concluido_em IS NULL)
        OR (estado = 'ENCERRADO' AND etapa = 'CONCLUIDO'
            AND concluido_em IS NOT NULL AND concluido_em = atualizado_em)),
    CONSTRAINT ck_te_datas CHECK (atualizado_em >= criado_em),
    CONSTRAINT fk_te_tenant FOREIGN KEY (tenant_id) REFERENCES tenant (id) ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_te_localizacao FOREIGN KEY (tenant_id, localizacao_id)
        REFERENCES localizacao_banco_tenant (tenant_id, id) ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_te_revogacao FOREIGN KEY (tenant_id, revisao_suspensao)
        REFERENCES tenant_revogacao_suspensao (tenant_id, revisao_catalogo) ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_te_solicitante FOREIGN KEY (solicitante_id)
        REFERENCES usuario (id) ON DELETE RESTRICT ON UPDATE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_bin;

CREATE TABLE tenant_encerramento_evento (
    id BIGINT NOT NULL AUTO_INCREMENT,
    operacao_id BIGINT NOT NULL,
    revisao_operacao BIGINT NOT NULL,
    ator_id BIGINT NULL,
    tipo VARCHAR(24) NOT NULL,
    estado VARCHAR(20) NOT NULL,
    etapa VARCHAR(24) NOT NULL,
    resultado VARCHAR(20) NOT NULL,
    codigo_falha VARCHAR(32) NULL,
    ocorrido_em DATETIME(6) NOT NULL DEFAULT (UTC_TIMESTAMP(6)),
    PRIMARY KEY (id),
    UNIQUE KEY uk_tee_evento (operacao_id, revisao_operacao, tipo),
    KEY ix_tee_ator (ator_id),
    CONSTRAINT ck_tee_revisao CHECK (revisao_operacao > 0),
    CONSTRAINT ck_tee_tipo CHECK (
         (tipo = 'ADMITIDO' AND resultado = 'CONFIRMADO' AND estado = 'EM_ANDAMENTO'
            AND etapa = 'REVOGAR_SESSOES' AND ator_id IS NOT NULL)
      OR (tipo = 'REVOGACAO_CONFIRMADA' AND resultado = 'CONFIRMADO' AND estado = 'EM_ANDAMENTO'
            AND etapa = 'RETIRAR_RECURSOS')
      OR (tipo = 'RECURSO_OBSERVADO' AND
            ((resultado = 'INDETERMINADO' AND estado = 'RECONCILIACAO')
              OR (resultado = 'CONFIRMADO' AND estado = 'EM_ANDAMENTO')) AND etapa = 'RETIRAR_RECURSOS')
      OR (tipo = 'CONCLUIDO' AND resultado = 'CONFIRMADO' AND estado = 'ENCERRADO'
            AND etapa = 'CONCLUIDO' AND ator_id IS NOT NULL)),
    CONSTRAINT ck_tee_falha CHECK (
        (resultado = 'CONFIRMADO' AND codigo_falha IS NULL)
        OR (resultado = 'INDETERMINADO' AND codigo_falha IS NOT NULL AND codigo_falha = 'EFEITO_INDETERMINADO')),
    CONSTRAINT fk_tee_operacao FOREIGN KEY (operacao_id)
        REFERENCES tenant_encerramento (id) ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_tee_ator FOREIGN KEY (ator_id) REFERENCES usuario (id) ON DELETE RESTRICT ON UPDATE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_bin;

CREATE TABLE tenant_encerramento_recurso (
    id BIGINT NOT NULL AUTO_INCREMENT,
    operacao_id BIGINT NOT NULL,
    tipo VARCHAR(16) NOT NULL,
    referencia VARBINARY(128) NOT NULL,
    estado VARCHAR(16) NOT NULL,
    revisao_operacao BIGINT NOT NULL,
    recibo BINARY(32) NULL,
    verificado_em DATETIME(6) NOT NULL DEFAULT (UTC_TIMESTAMP(6)),
    PRIMARY KEY (id),
    UNIQUE KEY uk_ter_recurso (operacao_id, tipo, referencia),
    CONSTRAINT ck_ter_tipo CHECK (tipo IN ('INTEGRACAO', 'CREDENCIAL')),
    CONSTRAINT ck_ter_revisao CHECK (revisao_operacao > 0 AND OCTET_LENGTH(referencia) > 0),
    CONSTRAINT ck_ter_estado CHECK (
        (estado IN ('PENDENTE', 'INDETERMINADO') AND recibo IS NULL)
        OR (estado IN ('RETIRADO', 'PRESERVADO') AND recibo IS NOT NULL)),
    CONSTRAINT fk_ter_operacao FOREIGN KEY (operacao_id)
        REFERENCES tenant_encerramento (id) ON DELETE RESTRICT ON UPDATE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_bin;

DELIMITER $$
CREATE TRIGGER trg_tenant_encerrado_terminal BEFORE UPDATE ON tenant FOR EACH ROW
FOLLOWS trg_tenant_revisao_catalogo
BEGIN
    IF (OLD.estado_ciclo_vida = 'ENCERRADO'
            AND (NEW.estado_ciclo_vida <> 'ENCERRADO' OR NEW.acesso_habilitado))
       OR (OLD.estado_ciclo_vida = 'EM_ENCERRAMENTO'
            AND (NEW.estado_ciclo_vida NOT IN ('EM_ENCERRAMENTO', 'ENCERRADO') OR NEW.acesso_habilitado)) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Transicao de encerramento invalida';
    END IF;
END$$
DELIMITER ;
