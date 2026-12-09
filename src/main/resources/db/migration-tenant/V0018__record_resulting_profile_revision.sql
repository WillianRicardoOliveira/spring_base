ALTER TABLE tenant_recibo_alteracao_seguranca
    ADD COLUMN revisao_perfil_resultante BIGINT NULL,
    ADD CONSTRAINT ck_tras_rev_perfil_resultante CHECK (
        revisao_perfil_resultante IS NULL
        OR (
            revisao_perfil_resultante > 0
            AND CAST(tipo AS BINARY) IN ('USUARIO_PERFIL', 'PERFIL_PERMISSAO')
            AND relacionado_id IS NOT NULL
            AND CAST(origem_evento AS BINARY) = 'EMPRESARIAL'
            AND CAST(resultado AS BINARY) = 'EXECUTADA'
        )
    );
