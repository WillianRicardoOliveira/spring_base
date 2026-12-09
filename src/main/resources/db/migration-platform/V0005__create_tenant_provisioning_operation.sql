-- Datas DATETIME(6) representam UTC.
-- O prazo automático é obrigatório em PENDENTE e EM_EXECUCAO.
-- Nos estados passivos e terminais ele é NULL e não autoriza execução.
-- Um novo prazo só é definido no início, após aceite confirmado ou após reconciliação.
CREATE TABLE tenant_provisionamento_operacao (
    id BIGINT NOT NULL AUTO_INCREMENT,
    tenant_id BIGINT NOT NULL,
    localizacao_id BIGINT NOT NULL,
    chave_idempotencia BINARY(16) NOT NULL,
    solicitado_por BIGINT NOT NULL,

    estado VARCHAR(24) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    etapa VARCHAR(24) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    tentativas_etapa INT NOT NULL DEFAULT 0,
    geracao_execucao BIGINT NOT NULL DEFAULT 0,
    executor_id BINARY(16) NULL,
    execucao_expira_em DATETIME(6) NULL,
    proxima_tentativa_em DATETIME(6) NULL,
    prazo_automatico_em DATETIME(6) NULL,
    ultima_tentativa_em DATETIME(6) NULL,

    ultima_falha_codigo VARCHAR(24) CHARACTER SET ascii COLLATE ascii_bin NULL,
    ultima_falha_em DATETIME(6) NULL,
    criado_em DATETIME(6) NOT NULL,
    atualizado_em DATETIME(6) NOT NULL,
    encerrado_em DATETIME(6) NULL,

    tenant_operacao_aberta BIGINT GENERATED ALWAYS AS (
        CASE WHEN estado IN ('CONCLUIDA', 'CANCELADA') THEN NULL ELSE tenant_id END
    ) STORED,

    PRIMARY KEY (id),
    CONSTRAINT uk_tpo_idempotencia UNIQUE (tenant_id, chave_idempotencia),
    CONSTRAINT uk_tpo_tenant_aberto UNIQUE (tenant_operacao_aberta),
    KEY ix_tpo_agenda (estado, proxima_tentativa_em, id),
    KEY ix_tpo_execucao_expirada (estado, execucao_expira_em, id),
    KEY ix_tpo_localizacao (tenant_id, localizacao_id),
    KEY ix_tpo_solicitante (solicitado_por),

    CONSTRAINT fk_tpo_tenant FOREIGN KEY (tenant_id)
        REFERENCES tenant (id) ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_tpo_localizacao FOREIGN KEY (tenant_id, localizacao_id)
        REFERENCES localizacao_banco_tenant (tenant_id, id)
        ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_tpo_solicitante FOREIGN KEY (solicitado_por)
        REFERENCES usuario (id) ON DELETE RESTRICT ON UPDATE RESTRICT,

    CONSTRAINT ck_tpo_estado CHECK (CAST(estado AS BINARY) IN (
        'PENDENTE', 'EM_EXECUCAO', 'AGUARDANDO_ACEITE',
        'REQUER_RECONCILIACAO', 'CONCLUIDA', 'CANCELADA'
    )),
    CONSTRAINT ck_tpo_etapa CHECK (CAST(etapa AS BINARY) IN (
        'CRIAR_BANCO', 'PREPARAR_CREDENCIAIS', 'APLICAR_MIGRATIONS',
        'PREPARAR_DADOS', 'VALIDAR_PRE_CONVITE', 'REGISTRAR_CONVITE',
        'ENVIAR_CONVITE', 'AGUARDAR_ACEITE', 'PROVISIONAR_ADMIN', 'VALIDAR_FINAL'
    )),
    CONSTRAINT ck_tpo_aceite CHECK (
        (estado <> 'AGUARDANDO_ACEITE' OR etapa = 'AGUARDAR_ACEITE')
        AND (etapa <> 'AGUARDAR_ACEITE' OR estado IN ('AGUARDANDO_ACEITE', 'CANCELADA'))
    ),
    CONSTRAINT ck_tpo_conclusao CHECK (
        estado <> 'CONCLUIDA' OR etapa = 'VALIDAR_FINAL'
    ),
    CONSTRAINT ck_tpo_tentativas CHECK (
        tentativas_etapa >= 0 AND geracao_execucao >= tentativas_etapa
        AND ((geracao_execucao = 0 AND ultima_tentativa_em IS NULL)
            OR (geracao_execucao > 0 AND ultima_tentativa_em IS NOT NULL))
    ),
    CONSTRAINT ck_tpo_posse CHECK (
        (estado = 'EM_EXECUCAO' AND executor_id IS NOT NULL
            AND execucao_expira_em IS NOT NULL AND tentativas_etapa > 0)
        OR (estado <> 'EM_EXECUCAO' AND executor_id IS NULL
            AND execucao_expira_em IS NULL)
    ),
    CONSTRAINT ck_tpo_agenda CHECK (
        (estado = 'PENDENTE' AND proxima_tentativa_em IS NOT NULL)
        OR (estado <> 'PENDENTE' AND proxima_tentativa_em IS NULL)
    ),
    CONSTRAINT ck_tpo_prazo_automatico CHECK (
        (estado IN ('PENDENTE', 'EM_EXECUCAO') AND prazo_automatico_em IS NOT NULL
            AND prazo_automatico_em > atualizado_em)
        OR (estado NOT IN ('PENDENTE', 'EM_EXECUCAO') AND prazo_automatico_em IS NULL)
    ),
    CONSTRAINT ck_tpo_encerramento CHECK (
        (estado IN ('CONCLUIDA', 'CANCELADA') AND encerrado_em IS NOT NULL)
        OR (estado NOT IN ('CONCLUIDA', 'CANCELADA') AND encerrado_em IS NULL)
    ),
    CONSTRAINT ck_tpo_falha CHECK (
        (ultima_falha_codigo IS NULL AND ultima_falha_em IS NULL)
        OR (ultima_falha_codigo IS NOT NULL AND ultima_falha_em IS NOT NULL
            AND CAST(ultima_falha_codigo AS BINARY) IN (
                'DESTINO', 'CREDENCIAL', 'INFRAESTRUTURA', 'HISTORICO_SCHEMA',
                'CONVITE', 'CONFLITO', 'EFEITO_INDETERMINADO', 'LIMITE_TENTATIVAS',
                'PRAZO_EXPIRADO'
            ))
    ),
    CONSTRAINT ck_tpo_cronologia CHECK (
        atualizado_em >= criado_em
        AND (ultima_tentativa_em IS NULL OR ultima_tentativa_em BETWEEN criado_em AND atualizado_em)
        AND (ultima_falha_em IS NULL OR ultima_falha_em BETWEEN criado_em AND atualizado_em)
        AND (encerrado_em IS NULL OR encerrado_em BETWEEN criado_em AND atualizado_em)
        AND (proxima_tentativa_em IS NULL OR (proxima_tentativa_em >= atualizado_em
            AND proxima_tentativa_em < prazo_automatico_em))
        AND (execucao_expira_em IS NULL OR (execucao_expira_em > atualizado_em
            AND execucao_expira_em <= prazo_automatico_em))
    )
) ENGINE = InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
