package com.empresa.erp.core.tenant.conexao;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.springframework.boot.context.properties.ConfigurationProperties;

import com.empresa.erp.core.exception.ValidacaoException;
import com.empresa.erp.core.tenant.servidor.HostnameServidorBanco;

/**
 * Converte a allowlist externa de infraestrutura em uma política imutável
 * de destinos de banco autorizados.
 *
 * <p>Os valores devem vir exclusivamente da configuração confiável do
 * processo. A classe não consulta o catálogo central, não recebe dados de
 * requisições e não contém credenciais.</p>
 *
 * <p>A anotação não registra nem ativa o tipo. Sua habilitação no contexto
 * Spring deverá ocorrer em incremento próprio, depois de aprovados os valores
 * externos obrigatórios.</p>
 */
@ConfigurationProperties(prefix = "app.tenant.destinos")
public final class PoliticaDestinoTenantProperties {

    private final PoliticaDestinoTenant politica;

    private PoliticaDestinoTenantProperties(PoliticaDestinoTenant politica) {
        this.politica = politica;
    }

    public static PoliticaDestinoTenantProperties somentePlataformaDesenvolvimento() {
        return new PoliticaDestinoTenantProperties(PoliticaDestinoTenant.negarDestinosDesenvolvimento());
    }

    /**
     * Cria a política usando somente os destinos fornecidos pela configuração
     * externa do processo.
     *
     * @param ambiente - Ambiente explicitamente configurado.
     * @param loopbackAutorizado - Autorização explícita de loopback.
     * @param destinosPorServidor - Destinos indexados pelo ID do servidor.
     * @throws ValidacaoException Se a configuração estiver ausente ou inválida.
     */
    public PoliticaDestinoTenantProperties(
            PoliticaDestinoTenant.Ambiente ambiente,
            Boolean loopbackAutorizado,
            Map<Long, DestinoProperties> destinosPorServidor
    ) {
        this(ambiente, loopbackAutorizado, destinosPorServidor, false);
    }

    @org.springframework.boot.context.properties.bind.ConstructorBinding
    public PoliticaDestinoTenantProperties(
            PoliticaDestinoTenant.Ambiente ambiente,
            Boolean loopbackAutorizado,
            Map<Long, DestinoProperties> destinosPorServidor,
            Boolean somentePlataforma
    ) {
        if (Boolean.TRUE.equals(somentePlataforma)) {
            if (ambiente != PoliticaDestinoTenant.Ambiente.DESENVOLVIMENTO
                    || !Boolean.FALSE.equals(loopbackAutorizado)
                    || (destinosPorServidor != null && !destinosPorServidor.isEmpty())) {
                throw new ValidacaoException("Politica de destino invalida.");
            }
            this.politica = PoliticaDestinoTenant.negarDestinosDesenvolvimento();
            return;
        }

        if (ambiente == null
                || loopbackAutorizado == null
                || destinosPorServidor == null) {
            throw new ValidacaoException("Politica de destino invalida.");
        }

        Map<Long, PoliticaDestinoTenant.DestinoPermitido> destinosValidados =
                new HashMap<>();

        destinosPorServidor.forEach((servidorId, destino) -> {
            if (destino == null || destino.porta() == null) {
                throw new ValidacaoException("Politica de destino invalida.");
            }

            HostnameServidorBanco hostname =
                    new HostnameServidorBanco(destino.hostname());

            PoliticaDestinoTenant.DestinoPermitido destinoPermitido =
                    new PoliticaDestinoTenant.DestinoPermitido(
                            hostname,
                            destino.porta(),
                            destino.enderecosAutorizados()
                    );

            destinosValidados.put(servidorId, destinoPermitido);
        });

        this.politica = new PoliticaDestinoTenant(
                ambiente,
                loopbackAutorizado,
                destinosValidados
        );
    }

    /**
     * Disponibiliza a política validada aos componentes internos do pacote.
     *
     * @return Política imutável derivada da configuração confiável.
     */
    PoliticaDestinoTenant politica() {
        return politica;
    }

    /**
     * Evita expor destinos internos em logs ou diagnósticos.
     *
     * @return Representação redigida da configuração.
     */
    @Override
    public String toString() {
        return "PoliticaDestinoTenantProperties[configuracao=REDACTED]";
    }

    /**
     * Representa a configuração externa de um servidor, sem validar regras
     * duplicadas à política de domínio.
     *
     * @param hostname - Hostname DNS canônico autorizado.
     * @param porta - Porta TCP autorizada.
     * @param enderecosAutorizados - Literais IPv4 ou IPv6 autorizados.
     */
    public record DestinoProperties(
            String hostname,
            Integer porta,
            List<String> enderecosAutorizados
    ) {

        /**
         * Copia defensivamente a lista recebida sem incluir seus valores em
         * erros de validação.
         *
         * @throws ValidacaoException Se a lista contiver valor nulo.
         */
        public DestinoProperties {
            if (enderecosAutorizados != null) {
                if (enderecosAutorizados.stream().anyMatch(Objects::isNull)) {
                    throw new ValidacaoException(
                            "Politica de destino invalida."
                    );
                }

                enderecosAutorizados = List.copyOf(enderecosAutorizados);
            }
        }

        /**
         * Evita expor hostname e endereços autorizados em logs.
         *
         * @return Representação redigida do destino.
         */
        @Override
        public String toString() {
            return "DestinoProperties[configuracao=REDACTED]";
        }
    }
}
