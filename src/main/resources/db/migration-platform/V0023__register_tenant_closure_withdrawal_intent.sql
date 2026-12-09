ALTER TABLE tenant_encerramento_recurso
    ADD COLUMN chave_despacho BINARY(16) NULL,
    ADD COLUMN revisao_despacho BIGINT NULL,
    ADD COLUMN solicitado_por BIGINT NULL,
    ADD COLUMN estado_despacho VARCHAR(16) COLLATE utf8mb4_0900_bin NULL,
    ADD COLUMN intencao_em DATETIME(6) NULL,
    ADD COLUMN despacho_expira_em DATETIME(6) NULL,
    ADD COLUMN resolvido_em DATETIME(6) NULL,
    ADD CONSTRAINT uk_ter_chave_despacho UNIQUE (chave_despacho),
    ADD CONSTRAINT uk_ter_revisao_despacho UNIQUE (operacao_id, revisao_despacho),
    ADD KEY ix_ter_despacho_expirado (estado_despacho, despacho_expira_em, id),
    ADD KEY ix_ter_solicitante (solicitado_por),
    ADD CONSTRAINT fk_ter_solicitante FOREIGN KEY (solicitado_por)
        REFERENCES usuario (id) ON DELETE RESTRICT ON UPDATE RESTRICT,
    ADD CONSTRAINT ck_ter_intencao CHECK (
        (chave_despacho IS NULL AND revisao_despacho IS NULL AND solicitado_por IS NULL
            AND estado_despacho IS NULL AND intencao_em IS NULL AND despacho_expira_em IS NULL
            AND resolvido_em IS NULL)
        OR (chave_despacho IS NOT NULL AND revisao_despacho IS NOT NULL AND revisao_despacho > 0
            AND revisao_despacho <= revisao_operacao AND solicitado_por IS NOT NULL AND estado_despacho IS NOT NULL
            AND intencao_em IS NOT NULL AND despacho_expira_em IS NOT NULL AND despacho_expira_em > intencao_em
            AND (
                (estado_despacho IN ('RESERVADO', 'RECONCILIACAO') AND resolvido_em IS NULL
                    AND estado IN ('PENDENTE', 'INDETERMINADO') AND recibo IS NULL)
                OR (estado_despacho = 'CONFIRMADO' AND resolvido_em IS NOT NULL AND resolvido_em >= intencao_em
                    AND estado = 'RETIRADO' AND recibo IS NOT NULL)
            ))
    );

ALTER TABLE tenant_encerramento_evento
    DROP CHECK ck_tee_tipo,
    ADD CONSTRAINT ck_tee_tipo CHECK (
        (tipo = 'ADMITIDO' AND resultado = 'CONFIRMADO' AND estado = 'EM_ANDAMENTO'
            AND etapa = 'REVOGAR_SESSOES' AND ator_id IS NOT NULL)
        OR (tipo = 'REVOGACAO_CONFIRMADA' AND resultado = 'CONFIRMADO' AND estado = 'EM_ANDAMENTO'
            AND etapa = 'RETIRAR_RECURSOS')
        OR (tipo = 'RETIRADA_RESERVADA' AND resultado = 'CONFIRMADO' AND estado = 'EM_ANDAMENTO'
            AND etapa = 'RETIRAR_RECURSOS' AND ator_id IS NOT NULL)
        OR (tipo = 'RECURSO_OBSERVADO' AND etapa = 'RETIRAR_RECURSOS' AND (
            (resultado = 'INDETERMINADO' AND estado = 'RECONCILIACAO')
            OR (resultado = 'CONFIRMADO' AND estado = 'EM_ANDAMENTO')))
        OR (tipo = 'CONCLUIDO' AND resultado = 'CONFIRMADO' AND estado = 'ENCERRADO'
            AND etapa = 'CONCLUIDO' AND ator_id IS NOT NULL)
    );
