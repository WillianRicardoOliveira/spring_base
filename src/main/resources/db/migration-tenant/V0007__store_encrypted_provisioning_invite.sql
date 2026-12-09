-- O conteúdo é eliminado após envio confirmado, cancelamento ou expiração.
-- A FK local é restritiva. A confirmação de envio e a limpeza cabem ao fluxo de onboarding.
CREATE TABLE convite_provisionamento_envio (
    convite_id BIGINT NOT NULL,
    formato TINYINT UNSIGNED NOT NULL,
    chave_versao VARCHAR(100) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    nonce BINARY(12) NOT NULL,
    conteudo_cifrado VARBINARY(59) NOT NULL,
    expira_em DATETIME NOT NULL,
    PRIMARY KEY (convite_id),
    CONSTRAINT uk_cpe_chave_nonce UNIQUE (chave_versao, nonce),
    KEY ix_cpe_expiracao (expira_em, convite_id),
    CONSTRAINT fk_cpe_convite FOREIGN KEY (convite_id)
        REFERENCES convite_organizacao (id) ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT ck_cpe_formato CHECK (
        formato = 1 AND OCTET_LENGTH(conteudo_cifrado) = 59
        AND CHAR_LENGTH(chave_versao) > 0
    )
) ENGINE = InnoDB;
