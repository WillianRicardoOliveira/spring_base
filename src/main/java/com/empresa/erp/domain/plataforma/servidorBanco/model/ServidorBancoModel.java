package com.empresa.erp.domain.plataforma.servidorBanco.model;

import com.empresa.erp.core.exception.ValidacaoException;
import com.empresa.erp.core.tenant.estado.EstadoServidorBanco;
import com.empresa.erp.core.tenant.servidor.HostnameServidorBanco;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * Representa um servidor de banco cadastrado e administrado pela plataforma.
 *
 * <p>O estado administrativo não comprova a disponibilidade, a saúde técnica
 * ou a segurança do endpoint.</p>
 */
@Table(
        name = "servidor_banco",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_servidor_banco_hostname_porta",
                columnNames = {"hostname", "porta"}
        )
)
@Entity(name = "ServidorBancoModel")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ServidorBancoModel {

    private static final int PORTA_MINIMA = 1;
    private static final int PORTA_MAXIMA = 65535;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 253)
    private String hostname;

    @Column(name = "porta", nullable = false, columnDefinition = "SMALLINT UNSIGNED")
    private Integer porta;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "estado_servidor", nullable = false, length = 10)
    private EstadoServidorBanco estadoServidor;

    /**
     * Cria um servidor com hostname validado e estado inicial inativo.
     *
     * @param hostname - Hostname previamente normalizado e validado.
     * @param porta - Porta do endpoint, entre 1 e 65535.
     * @throws ValidacaoException Se o hostname ou a porta não forem informados, ou se a porta estiver fora do intervalo permitido.
     */
    public ServidorBancoModel(HostnameServidorBanco hostname, Integer porta) {
        if (hostname == null) {
            throw new ValidacaoException("Hostname do servidor de banco obrigatorio.");
        }

        if (porta == null
                || porta < PORTA_MINIMA
                || porta > PORTA_MAXIMA) {
            throw new ValidacaoException(
                    "Porta do servidor de banco invalida."
            );
        }

        this.hostname = hostname.valor();
        this.porta = porta;
        this.estadoServidor = EstadoServidorBanco.INATIVO;
    }
}