package com.empresa.erp.core.tenant.conexao;

import java.util.regex.Pattern;

import com.empresa.erp.core.exception.ValidacaoException;
import com.empresa.erp.core.tenant.localizacao.NomeBancoTenant;
import com.empresa.erp.core.tenant.servidor.HostnameServidorBanco;

/**
 * Representa metadados centrais usados para localizar a conexão de um tenant.
 *
 * <p>Não contém credenciais nem concede autorização. A versão esperada do
 * schema é apenas uma referência para validação posterior.</p>
 */
public final class MetadadosConexaoTenant {

    private static final int PORTA_MINIMA = 1;
    private static final int PORTA_MAXIMA = 65535;
    private static final int TAMANHO_MAXIMO_REFERENCIA_SEGREDO = 255;
    private static final int TAMANHO_MAXIMO_VERSAO_SCHEMA = 50;

    private static final Pattern PADRAO_VERSAO_SCHEMA =
            Pattern.compile("[0-9]+([._][0-9]+)*");

    private final Long tenantId;
    private final Long localizacaoId;
    private final Long servidorBancoId;
    private final HostnameServidorBanco hostname;
    private final Integer porta;
    private final NomeBancoTenant nomeBanco;
    private final String referenciaSegredo;
    private final String versaoSchemaEsperada;

    /**
     * Cria metadados a partir da projeção interna do catálogo central.
     *
     * @param tenantId - Identificador interno do tenant.
     * @param localizacaoId - Identificador da localização selecionada.
     * @param servidorBancoId - Identificador interno do servidor cadastrado.
     * @param hostname - Hostname canônico do servidor.
     * @param porta - Porta do servidor, entre 1 e 65535.
     * @param nomeBanco - Nome canônico do banco da localização.
     * @param referenciaSegredo - Referência opaca da credencial operacional.
     * @param versaoSchemaEsperada - Versão esperada do schema do tenant.
     * @throws IllegalArgumentException Se os metadados estiverem ausentes,
     *         inválidos ou não canônicos.
     * @throws ValidacaoException Se o hostname ou o nome do banco não atender
     *         às regras dos tipos de domínio correspondentes.
     */
    public MetadadosConexaoTenant(
            Long tenantId,
            Long localizacaoId,
            Long servidorBancoId,
            String hostname,
            Integer porta,
            String nomeBanco,
            String referenciaSegredo,
            String versaoSchemaEsperada
    ) {
        if (tenantId == null || tenantId <= 0
                || localizacaoId == null || localizacaoId <= 0
                || servidorBancoId == null || servidorBancoId <= 0
                || hostname == null
                || porta == null
                || porta < PORTA_MINIMA
                || porta > PORTA_MAXIMA
                || nomeBanco == null
                || !referenciaSegredoValida(referenciaSegredo)
                || !versaoSchemaValida(versaoSchemaEsperada)) {
            throw new IllegalArgumentException(
                    "Metadados de conexao do tenant invalidos."
            );
        }

        HostnameServidorBanco hostnameValidado =
                new HostnameServidorBanco(hostname);
        NomeBancoTenant nomeBancoValidado =
                new NomeBancoTenant(nomeBanco);

        if (!hostname.equals(hostnameValidado.valor())
                || !nomeBanco.equals(nomeBancoValidado.valor())) {
            throw new IllegalArgumentException(
                    "Metadados de conexao do tenant invalidos."
            );
        }

        this.tenantId = tenantId;
        this.localizacaoId = localizacaoId;
        this.servidorBancoId = servidorBancoId;
        this.hostname = hostnameValidado;
        this.porta = porta;
        this.nomeBanco = nomeBancoValidado;
        this.referenciaSegredo = referenciaSegredo;
        this.versaoSchemaEsperada = versaoSchemaEsperada;
    }

    private static boolean referenciaSegredoValida(String referencia) {
        return referencia != null
                && !referencia.isBlank()
                && referencia.length() <= TAMANHO_MAXIMO_REFERENCIA_SEGREDO
                && referencia.chars().allMatch(
                        caractere -> caractere >= 0x20 && caractere <= 0x7E
                );
    }

    private static boolean versaoSchemaValida(String versao) {
        return versao != null
                && versao.length() <= TAMANHO_MAXIMO_VERSAO_SCHEMA
                && PADRAO_VERSAO_SCHEMA.matcher(versao).matches();
    }

    /**
     * Consulta o identificador interno do tenant.
     *
     * @return Identificador do tenant.
     */
    Long tenantId() {
        return tenantId;
    }

    /**
     * Consulta o identificador da localização central.
     *
     * @return Identificador da localização.
     */
    Long localizacaoId() {
        return localizacaoId;
    }

    /**
     * Consulta o identificador administrativo do servidor.
     *
     * @return Identificador do servidor cadastrado.
     */
    Long servidorBancoId() {
        return servidorBancoId;
    }

    /**
     * Consulta o hostname canônico do servidor.
     *
     * @return Hostname validado.
     */
    HostnameServidorBanco hostname() {
        return hostname;
    }

    /**
     * Consulta a porta do servidor.
     *
     * @return Porta validada.
     */
    Integer porta() {
        return porta;
    }

    /**
     * Consulta o nome canônico do banco.
     *
     * @return Nome do banco validado.
     */
    NomeBancoTenant nomeBanco() {
        return nomeBanco;
    }

    /**
     * Consulta internamente a referência opaca do segredo.
     *
     * @return Referência do segredo, sem revelar a credencial.
     */
    String referenciaSegredo() {
        return referenciaSegredo;
    }

    /**
     * Consulta a versão esperada do schema, sem comprovar sua aplicação.
     *
     * @return Versão esperada do schema.
     */
    String versaoSchemaEsperada() {
        return versaoSchemaEsperada;
    }

    /**
     * Retorna uma representação sem os metadados da conexão.
     *
     * @return Representação redigida, sem referência ou dados do endpoint.
     */
    @Override
    public String toString() {
        return "MetadadosConexaoTenant[conteudo=REDACTED]";
    }
}