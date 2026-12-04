package com.empresa.erp.domain.plataforma.localizacaoBancoTenant.model;

import java.util.regex.Pattern;

import com.empresa.erp.core.exception.ValidacaoException;
import com.empresa.erp.core.tenant.estado.EstadoLocalizacaoTenant;
import com.empresa.erp.core.tenant.localizacao.NomeBancoTenant;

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
 * Representa a localização lógica do banco empresarial de um tenant.
 *
 * <p>A referência de segredo identifica uma credencial gerenciada pela
 * plataforma; não armazena a credencial. O estado PRONTA, isoladamente,
 * não autoriza acesso empresarial.</p>
 */
@Table(
        name = "localizacao_banco_tenant",
        uniqueConstraints = {
                @UniqueConstraint(
                        name = "uk_localizacao_tenant_id",
                        columnNames = {"tenant_id", "id"}
                ),
                @UniqueConstraint(
                        name = "uk_localizacao_servidor_banco",
                        columnNames = {"servidor_banco_id", "nome_banco"}
                )
        }
)
@Entity(name = "LocalizacaoBancoTenantModel")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class LocalizacaoBancoTenantModel {

    private static final int TAMANHO_MAXIMO_REFERENCIA_SEGREDO = 255;
    private static final int TAMANHO_MAXIMO_VERSAO_SCHEMA = 50;

    private static final Pattern PADRAO_VERSAO_SCHEMA = Pattern.compile("[0-9]+([._][0-9]+)*");

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "tenant_id", nullable = false)
    private Long tenantId;

    @Column(name = "servidor_banco_id", nullable = false)
    private Long servidorBancoId;

    @Column(name = "nome_banco", nullable = false, length = 64)
    private String nomeBanco;

    @Getter(AccessLevel.NONE)
    @Column(name = "referencia_segredo", nullable = false, length = 255)
    private String referenciaSegredo;

    @Column(name = "versao_schema_esperada", nullable = false, length = 50)
    private String versaoSchemaEsperada;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "estado_localizacao", nullable = false, length = 20)
    private EstadoLocalizacaoTenant estadoLocalizacao;

    /**
     * Cria uma localização no estado inicial PREPARANDO.
     *
     * @param tenantId - Identificador positivo do tenant proprietário.
     * @param servidorBancoId - Identificador positivo do servidor cadastrado.
     * @param nomeBanco - Nome do banco previamente normalizado e validado.
     * @param referenciaSegredo - Referência opaca gerenciada pela plataforma.
     * @param versaoSchemaEsperada - Versão esperada do schema do tenant.
     * @throws ValidacaoException Se algum dado obrigatório for inválido.
     */
    public LocalizacaoBancoTenantModel(
            Long tenantId,
            Long servidorBancoId,
            NomeBancoTenant nomeBanco,
            String referenciaSegredo,
            String versaoSchemaEsperada
    ) {
        if (tenantId == null || tenantId <= 0) {
            throw new ValidacaoException(
                    "Tenant da localizacao obrigatorio."
            );
        }

        if (servidorBancoId == null || servidorBancoId <= 0) {
            throw new ValidacaoException(
                    "Servidor da localizacao obrigatorio."
            );
        }

        if (nomeBanco == null) {
            throw new ValidacaoException(
                    "Nome do banco da localizacao obrigatorio."
            );
        }

        this.tenantId = tenantId;
        this.servidorBancoId = servidorBancoId;
        this.nomeBanco = nomeBanco.valor();
        this.referenciaSegredo = validarReferenciaSegredo(referenciaSegredo);
        this.versaoSchemaEsperada = validarVersaoSchema(versaoSchemaEsperada);
        this.estadoLocalizacao = EstadoLocalizacaoTenant.PREPARANDO;
    }

    private static String validarReferenciaSegredo(String referencia) {
        if (referencia == null
                || referencia.isBlank()
                || referencia.length() > TAMANHO_MAXIMO_REFERENCIA_SEGREDO
                || referencia.chars().anyMatch(
                        caractere -> caractere < 0x20 || caractere > 0x7E
                )) {
            throw new ValidacaoException("Referencia de segredo da localizacao invalida.");
        }

        return referencia;
    }

    private static String validarVersaoSchema(String versao) {
        if (versao == null
                || versao.length() > TAMANHO_MAXIMO_VERSAO_SCHEMA
                || !PADRAO_VERSAO_SCHEMA.matcher(versao).matches()) {
            throw new ValidacaoException(
                    "Versao de schema esperada invalida."
            );
        }

        return versao;
    }
}