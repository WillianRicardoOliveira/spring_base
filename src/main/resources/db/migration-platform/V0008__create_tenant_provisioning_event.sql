-- O instante do evento é atribuído pelo MySQL em UTC.
CREATE TABLE tenant_provisionamento_evento (
    id BIGINT NOT NULL AUTO_INCREMENT,
    operacao_id BIGINT NOT NULL,
    chave_evento BINARY(16) NOT NULL,
    correlacao_id BINARY(16) NOT NULL,
    tipo_ator VARCHAR(12) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    ator_usuario_id BIGINT NULL,
    ator_servico VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NULL,
    executor_id BINARY(16) NULL,
    geracao_execucao BIGINT NOT NULL,
    tipo_evento VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    estado_anterior VARCHAR(24) CHARACTER SET ascii COLLATE ascii_bin NULL,
    etapa_anterior VARCHAR(24) CHARACTER SET ascii COLLATE ascii_bin NULL,
    estado_posterior VARCHAR(24) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    etapa_posterior VARCHAR(24) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    resultado VARCHAR(20) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    codigo_falha VARCHAR(24) CHARACTER SET ascii COLLATE ascii_bin NULL,
    ocorrido_em DATETIME(6) NOT NULL DEFAULT (UTC_TIMESTAMP(6)),

    PRIMARY KEY (id),
    CONSTRAINT uk_tpe_operacao_chave UNIQUE (operacao_id, chave_evento),
    KEY ix_tpe_operacao_ocorrido (operacao_id, ocorrido_em, id),
    KEY ix_tpe_correlacao (correlacao_id, id),
    KEY ix_tpe_ator_usuario (ator_usuario_id),
    CONSTRAINT fk_tpe_operacao FOREIGN KEY (operacao_id)
        REFERENCES tenant_provisionamento_operacao (id) ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_tpe_ator_usuario FOREIGN KEY (ator_usuario_id)
        REFERENCES usuario (id) ON DELETE RESTRICT ON UPDATE RESTRICT,

    CONSTRAINT ck_tpe_ator CHECK (
        (CAST(tipo_ator AS BINARY) = 'USUARIO' AND ator_usuario_id IS NOT NULL
            AND ator_usuario_id > 0 AND ator_servico IS NULL)
        OR (CAST(tipo_ator AS BINARY) = 'SERVICO' AND ator_usuario_id IS NULL
            AND ator_servico IS NOT NULL AND CAST(ator_servico AS BINARY) IN
                ('COORDENADOR', 'RECUPERADOR', 'ONBOARDING'))
    ),
    CONSTRAINT ck_tpe_geracao CHECK (
        geracao_execucao >= 0 AND (executor_id IS NULL OR geracao_execucao > 0)
    ),
    CONSTRAINT ck_tpe_marcos CHECK (
        CAST(estado_posterior AS BINARY) IN ('PENDENTE', 'EM_EXECUCAO', 'AGUARDANDO_ACEITE', 'REQUER_RECONCILIACAO', 'CONCLUIDA', 'CANCELADA')
        AND CAST(etapa_posterior AS BINARY) IN (
            'CRIAR_BANCO', 'PREPARAR_CREDENCIAIS', 'APLICAR_MIGRATIONS', 'PREPARAR_DADOS',
            'VALIDAR_PRE_CONVITE', 'REGISTRAR_CONVITE', 'ENVIAR_CONVITE', 'AGUARDAR_ACEITE',
            'PROVISIONAR_ADMIN', 'VALIDAR_FINAL'
        )
        AND (estado_anterior IS NULL OR CAST(estado_anterior AS BINARY) IN ('PENDENTE', 'EM_EXECUCAO', 'AGUARDANDO_ACEITE', 'REQUER_RECONCILIACAO', 'CONCLUIDA', 'CANCELADA'))
        AND (etapa_anterior IS NULL OR CAST(etapa_anterior AS BINARY) IN (
            'CRIAR_BANCO', 'PREPARAR_CREDENCIAIS', 'APLICAR_MIGRATIONS', 'PREPARAR_DADOS',
            'VALIDAR_PRE_CONVITE', 'REGISTRAR_CONVITE', 'ENVIAR_CONVITE', 'AGUARDAR_ACEITE',
            'PROVISIONAR_ADMIN', 'VALIDAR_FINAL'
        ))
        AND ((tipo_evento = 'ADMITIDA' AND estado_anterior IS NULL AND etapa_anterior IS NULL)
            OR (tipo_evento <> 'ADMITIDA' AND estado_anterior IS NOT NULL AND etapa_anterior IS NOT NULL))
        AND (estado_anterior <> 'AGUARDANDO_ACEITE' OR etapa_anterior = 'AGUARDAR_ACEITE')
        AND (etapa_anterior <> 'AGUARDAR_ACEITE' OR estado_anterior IN ('AGUARDANDO_ACEITE', 'CANCELADA'))
        AND (estado_anterior <> 'CONCLUIDA' OR etapa_anterior = 'VALIDAR_FINAL')
        AND (estado_posterior <> 'AGUARDANDO_ACEITE' OR etapa_posterior = 'AGUARDAR_ACEITE')
        AND (etapa_posterior <> 'AGUARDAR_ACEITE' OR estado_posterior IN ('AGUARDANDO_ACEITE', 'CANCELADA'))
        AND (estado_posterior <> 'CONCLUIDA' OR etapa_posterior = 'VALIDAR_FINAL')
    ),
    CONSTRAINT ck_tpe_resultado CHECK (
        (CAST(resultado AS BINARY) IN ('REGISTRADO', 'CONFIRMADO') AND codigo_falha IS NULL)
        OR (CAST(resultado AS BINARY) IN ('RECUSADO', 'INDETERMINADO') AND codigo_falha IS NOT NULL
            AND CAST(codigo_falha AS BINARY) IN (
                'DESTINO', 'CREDENCIAL', 'INFRAESTRUTURA', 'HISTORICO_SCHEMA', 'CONVITE',
                'CONFLITO', 'EFEITO_INDETERMINADO', 'LIMITE_TENTATIVAS', 'PRAZO_EXPIRADO'
            ))
    ),
    CONSTRAINT ck_tpe_transicao CHECK (
        CASE CAST(tipo_evento AS BINARY)
            WHEN 'ADMITIDA' THEN tipo_ator = 'USUARIO' AND geracao_execucao = 0
                AND executor_id IS NULL AND estado_posterior = 'PENDENTE'
                AND etapa_posterior = 'CRIAR_BANCO' AND resultado = 'REGISTRADO'
            WHEN 'POSSE_ADQUIRIDA' THEN estado_anterior = 'PENDENTE'
                AND estado_posterior = 'EM_EXECUCAO' AND etapa_anterior = etapa_posterior
                AND executor_id IS NOT NULL AND resultado = 'CONFIRMADO'
            WHEN 'POSSE_RENOVADA' THEN estado_anterior = 'EM_EXECUCAO'
                AND estado_posterior = 'EM_EXECUCAO' AND etapa_anterior = etapa_posterior
                AND executor_id IS NOT NULL AND resultado = 'CONFIRMADO'
            WHEN 'EFEITO_SOLICITADO' THEN estado_anterior = 'EM_EXECUCAO'
                AND estado_posterior = 'EM_EXECUCAO' AND etapa_anterior = etapa_posterior
                AND executor_id IS NOT NULL AND resultado = 'REGISTRADO'
            WHEN 'EFEITO_OBSERVADO' THEN estado_anterior IN ('EM_EXECUCAO', 'REQUER_RECONCILIACAO')
                AND estado_anterior = estado_posterior AND etapa_anterior = etapa_posterior
                AND resultado IN ('CONFIRMADO', 'RECUSADO', 'INDETERMINADO')
            WHEN 'ETAPA_AVANCADA' THEN estado_anterior = 'EM_EXECUCAO' AND executor_id IS NOT NULL
                AND resultado = 'CONFIRMADO'
                AND (
                    (estado_posterior = 'PENDENTE' AND etapa_posterior = CASE etapa_anterior
                        WHEN 'CRIAR_BANCO' THEN 'PREPARAR_CREDENCIAIS'
                        WHEN 'PREPARAR_CREDENCIAIS' THEN 'APLICAR_MIGRATIONS'
                        WHEN 'APLICAR_MIGRATIONS' THEN 'PREPARAR_DADOS'
                        WHEN 'PREPARAR_DADOS' THEN 'VALIDAR_PRE_CONVITE'
                        WHEN 'VALIDAR_PRE_CONVITE' THEN 'REGISTRAR_CONVITE'
                        WHEN 'REGISTRAR_CONVITE' THEN 'ENVIAR_CONVITE'
                        WHEN 'PROVISIONAR_ADMIN' THEN 'VALIDAR_FINAL'
                        ELSE '' END)
                    OR (estado_posterior = 'AGUARDANDO_ACEITE' AND etapa_anterior = 'ENVIAR_CONVITE')
                )
            WHEN 'FALHA_REGISTRADA' THEN estado_anterior IN ('PENDENTE', 'EM_EXECUCAO')
                AND etapa_anterior = etapa_posterior
                AND ((resultado = 'RECUSADO' AND estado_posterior IN ('PENDENTE', 'REQUER_RECONCILIACAO'))
                    OR (resultado = 'INDETERMINADO' AND estado_posterior = 'REQUER_RECONCILIACAO'))
            WHEN 'POSSE_EXPIRADA' THEN estado_anterior = 'EM_EXECUCAO'
                AND estado_posterior = 'REQUER_RECONCILIACAO' AND etapa_anterior = etapa_posterior
                AND executor_id IS NOT NULL AND resultado = 'INDETERMINADO'
                AND codigo_falha = 'EFEITO_INDETERMINADO'
            WHEN 'RETOMADA_AUTORIZADA' THEN tipo_ator = 'USUARIO'
                AND estado_anterior = 'REQUER_RECONCILIACAO' AND estado_posterior = 'PENDENTE'
                AND etapa_anterior = etapa_posterior AND resultado = 'CONFIRMADO'
            WHEN 'ACEITE_CONFIRMADO' THEN estado_posterior = 'PENDENTE'
                AND etapa_posterior = 'PROVISIONAR_ADMIN' AND resultado = 'CONFIRMADO'
                AND (estado_anterior = 'AGUARDANDO_ACEITE'
                    OR (estado_anterior IN ('PENDENTE', 'EM_EXECUCAO', 'REQUER_RECONCILIACAO')
                        AND etapa_anterior = 'ENVIAR_CONVITE'))
            WHEN 'CONCLUIDA' THEN estado_anterior = 'EM_EXECUCAO' AND estado_posterior = 'CONCLUIDA'
                AND etapa_anterior = etapa_posterior AND executor_id IS NOT NULL AND resultado = 'CONFIRMADO'
            WHEN 'CANCELADA' THEN tipo_ator = 'USUARIO'
                AND estado_anterior IN ('PENDENTE', 'AGUARDANDO_ACEITE', 'REQUER_RECONCILIACAO')
                AND estado_posterior = 'CANCELADA' AND etapa_anterior = etapa_posterior AND resultado = 'CONFIRMADO'
            ELSE FALSE
        END
    )
) ENGINE = InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
