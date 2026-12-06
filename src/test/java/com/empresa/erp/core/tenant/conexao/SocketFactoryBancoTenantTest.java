package com.empresa.erp.core.tenant.conexao;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.SocketException;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Properties;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.mysql.cj.conf.DefaultPropertySet;
import com.mysql.cj.conf.PropertyKey;
import com.mysql.cj.conf.PropertySet;

/**
 * Valida a rejeição antecipada de snapshots inválidos pelo socket factory.
 *
 * <p>Os cenários negativos falham antes da resolução DNS e da abertura de
 * sockets, sem depender de infraestrutura externa.</p>
 */
class SocketFactoryBancoTenantTest {

    /**
     * Verifica individualmente a rejeição de cada propriedade obrigatória ausente.
     */
    @Test
    @DisplayName("Rejeita cada propriedade obrigatória ausente antes do DNS")
    void rejeitaCadaPropriedadeObrigatoriaAusenteAntesDoDns() {
        for (String ausente : propriedadesObrigatorias()) {
            PropertySet propriedades = criarPropertySet(ausente, "false");

            assertThatThrownBy(() ->
                    new SocketFactoryBancoTenant().connect(
                            "db.example",
                            3306,
                            propriedades,
                            1_000))
                    .as("Propriedade obrigatória ausente: %s", ausente)
                    .isInstanceOf(SocketException.class)
                    .hasMessage("Destino de banco não autorizado.");
        }
    }

    /**
     * Verifica que um valor inválido da política é rejeitado antes do DNS.
     */
    @Test
    @DisplayName("Rejeita valor de loopback inválido antes do DNS")
    void rejeitaValorDeLoopbackInvalidoAntesDoDns() {
        PropertySet propriedades = criarPropertySet(null, "sim");

        assertThatThrownBy(() ->
                new SocketFactoryBancoTenant().connect(
                        "db.example",
                        3306,
                        propriedades,
                        1_000))
                .isInstanceOf(SocketException.class)
                .hasMessage("Destino de banco não autorizado.");
    }

    private static List<String> propriedadesObrigatorias() {
        return List.of(
                PoliticaDestinoTenant.PROPRIEDADE_AMBIENTE,
                PoliticaDestinoTenant.PROPRIEDADE_LOOPBACK,
                PoliticaDestinoTenant.PROPRIEDADE_HOSTNAME,
                PoliticaDestinoTenant.PROPRIEDADE_PORTA,
                PoliticaDestinoTenant.PROPRIEDADE_ENDERECOS
        );
    }

    private static PropertySet criarPropertySet(
            String propriedadeAusente,
            String loopback
    ) {
        Properties valores = new Properties();
        valores.setProperty(
                PropertyKey.connectTimeout.getKeyName(),
                "1000");
        valores.setProperty(
                PropertyKey.localSocketAddress.getKeyName(),
                "");
        valores.setProperty(
                PropertyKey.socksProxyHost.getKeyName(),
                "");

        Map<String, String> politica = Map.of(
                PoliticaDestinoTenant.PROPRIEDADE_AMBIENTE,
                "DESENVOLVIMENTO",
                PoliticaDestinoTenant.PROPRIEDADE_LOOPBACK,
                loopback,
                PoliticaDestinoTenant.PROPRIEDADE_HOSTNAME,
                "db.example",
                PoliticaDestinoTenant.PROPRIEDADE_PORTA,
                "3306",
                PoliticaDestinoTenant.PROPRIEDADE_ENDERECOS,
                Base64.getUrlEncoder()
                        .withoutPadding()
                        .encodeToString(new byte[] {10, 1, 2, 3})
        );

        politica.forEach((nome, valor) -> {
            if (!nome.equals(propriedadeAusente)) {
                valores.setProperty(nome, valor);
            }
        });

        DefaultPropertySet propriedades = new DefaultPropertySet();
        propriedades.initializeProperties(valores);
        return propriedades;
    }
}
