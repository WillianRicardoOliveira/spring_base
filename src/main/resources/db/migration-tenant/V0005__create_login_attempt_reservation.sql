-- expira_em representa UTC. A operação de reserva deve calculá-la com
-- UTC_TIMESTAMP(6) e usar a mesma referência ao verificar a validade.
CREATE TABLE usuario_login_tentativa_reserva (
    id BINARY(16) NOT NULL,
    id_tentativa BIGINT NOT NULL,
    expira_em DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    KEY ix_login_reserva_tentativa_expira (id_tentativa, expira_em),
    KEY ix_login_reserva_expira_id (expira_em, id),
    CONSTRAINT fk_login_reserva_tentativa
        FOREIGN KEY (id_tentativa)
        REFERENCES usuario_login_tentativa (id)
        ON DELETE RESTRICT ON UPDATE RESTRICT
) ENGINE = InnoDB;
