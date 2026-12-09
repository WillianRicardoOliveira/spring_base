package com.empresa.erp.core.security.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.RETURNS_SELF;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.MockedStatic;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;

import com.empresa.erp.core.exception.SsoAuthenticationException;
import com.empresa.erp.core.security.service.ValidadorCredencialExterna.PoliticaEntra;
import com.empresa.erp.core.tenant.contexto.ContextoOrigemPersistencia;
import com.empresa.erp.core.tenant.contexto.ContextoTenant;

class ValidadorCredencialExternaTest {

    private static final String TOKEN = "token-sintetico";
    private static final UUID CLIENTE = uuid(20);
    private static final PoliticaEntra CENTRAL = new PoliticaEntra(uuid(1), uuid(11), Set.of(CLIENTE), "erp.login");
    private static final PoliticaEntra TENANT = new PoliticaEntra(uuid(2), uuid(12), Set.of(CLIENTE), "erp.login");
    private static final PoliticaEntra OUTRO_TENANT = new PoliticaEntra(uuid(3), uuid(13), Set.of(CLIENTE), "erp.login");

    private final ContextoTenant tenant = new ContextoTenant();
    private final ContextoOrigemPersistencia origem = new ContextoOrigemPersistencia(tenant);

    @ParameterizedTest
    @ValueSource(longs = {0, 9, 10})
    void consultaSomenteADecodificacaoDaOrigem(Long idTenant) {
        try (var decodificadores = mockStatic(NimbusJwtDecoder.class)) {
            var central = decoder(decodificadores, CENTRAL);
            var empresarial = decoder(decodificadores, TENANT);
            var outro = decoder(decodificadores, OUTRO_TENANT);
            var validador = new ValidadorCredencialExterna(
                    origem, tenant, CENTRAL, Map.of(9L, TENANT, 10L, OUTRO_TENANT)
            );
            PoliticaEntra politica;
            NimbusJwtDecoder esperado;
            if (idTenant == 0L) {
                origem.definirPlataforma();
                esperado = central;
                politica = CENTRAL;
            } else {
                tenant.definir(idTenant);
                origem.definirTenant();
                esperado = idTenant == 9L ? empresarial : outro;
                politica = idTenant == 9L ? TENANT : OUTRO_TENANT;
            }
            when(esperado.decode(TOKEN)).thenReturn(jwt(politica, claims(politica)));

            assertThat(validador.validar(TOKEN).issuer()).isEqualTo(autoridade(politica) + "/v2.0");

            for (var candidato : List.of(central, empresarial, outro)) {
                if (candidato != esperado) {
                    org.mockito.Mockito.verify(candidato, org.mockito.Mockito.never()).decode(TOKEN);
                }
            }
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"origem-ausente", "tenant-nao-configurado", "origem-inconsistente", "plataforma-sem-politica"})
    void rejeitaContextoSemPoliticaAntesDeDecodificar(String cenario) {
        try (var decodificadores = mockStatic(NimbusJwtDecoder.class)) {
            var empresarial = decoder(decodificadores, TENANT);
            var validador = new ValidadorCredencialExterna(origem, tenant, null, Map.of(9L, TENANT));
            switch (cenario) {
                case "tenant-nao-configurado" -> {
                    tenant.definir(10L);
                    origem.definirTenant();
                }
                case "origem-inconsistente" -> {
                    origem.definirPlataforma();
                    tenant.definir(9L);
                }
                case "plataforma-sem-politica" -> origem.definirPlataforma();
                case "origem-ausente" -> { }
                default -> throw new AssertionError(cenario);
            }

            rejeitar(validador);
            org.mockito.Mockito.verify(empresarial, org.mockito.Mockito.never()).decode(TOKEN);
        }
    }

    @Test
    void rejeitaAudienciasDuplicadasEntreTenants() {
        try (var decodificadores = mockStatic(NimbusJwtDecoder.class)) {
            decoder(decodificadores, TENANT);
            assertThatThrownBy(() -> new ValidadorCredencialExterna(
                    origem, tenant, null, Map.of(9L, TENANT, 10L, TENANT)
            )).isInstanceOf(IllegalArgumentException.class);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"aud", "idtyp", "scp", "azp", "tid", "ver", "sub"})
    void rejeitaClaimsInvalidasSemRecorrerAoDecoderDaPlataforma(String claim) {
        tenant.definir(9L);
        origem.definirTenant();
        try (var decodificadores = mockStatic(NimbusJwtDecoder.class)) {
            var central = decoder(decodificadores, CENTRAL);
            var empresarial = decoder(decodificadores, TENANT);
            var validador = new ValidadorCredencialExterna(origem, tenant, CENTRAL, Map.of(9L, TENANT));
            var dados = claims(TENANT);
            switch (claim) {
                case "aud" -> dados.put("aud", List.of(CENTRAL.audiencia().toString()));
                case "idtyp" -> dados.put("idtyp", "app");
                case "azp" -> dados.put("azp", uuid(21).toString());
                case "tid" -> dados.put("tid", CENTRAL.diretorio().toString());
                case "sub" -> dados.put("sub", "não-ascii");
                default -> dados.remove(claim);
            }
            when(empresarial.decode(TOKEN)).thenReturn(jwt(TENANT, dados));

            rejeitar(validador);
            org.mockito.Mockito.verify(central, org.mockito.Mockito.never()).decode(TOKEN);
        }
    }

    private static NimbusJwtDecoder decoder(MockedStatic<NimbusJwtDecoder> decodificadores, PoliticaEntra politica) {
        var builder = mock(NimbusJwtDecoder.JwkSetUriJwtDecoderBuilder.class, RETURNS_SELF);
        var decoder = mock(NimbusJwtDecoder.class);
        decodificadores.when(() -> NimbusJwtDecoder.withJwkSetUri(autoridade(politica) + "/discovery/v2.0/keys"))
                .thenReturn(builder);
        when(builder.build()).thenReturn(decoder);
        return decoder;
    }

    private static Map<String, Object> claims(PoliticaEntra politica) {
        return new HashMap<>(Map.of(
                "aud", List.of(politica.audiencia().toString()),
                "azp", CLIENTE.toString(), "tid", politica.diretorio().toString(),
                "ver", "2.0", "scp", "erp.login", "sub", "Subject-Exato"
        ));
    }

    private static Jwt jwt(PoliticaEntra politica, Map<String, Object> claims) {
        Instant agora = Instant.now();
        return Jwt.withTokenValue(TOKEN).header("typ", "JWT").issuer(autoridade(politica) + "/v2.0")
                .issuedAt(agora.minusSeconds(10)).notBefore(agora.minusSeconds(10)).expiresAt(agora.plusSeconds(300))
                .claims(valores -> valores.putAll(claims)).build();
    }

    private static void rejeitar(ValidadorCredencialExterna validador) {
        assertThatThrownBy(() -> validador.validar(TOKEN))
                .isInstanceOf(SsoAuthenticationException.class)
                .hasMessage("Credencial externa invalida ou nao autorizada.")
                .hasNoCause();
    }

    private static UUID uuid(long valor) {
        return new UUID(0, valor);
    }

    private static String autoridade(PoliticaEntra politica) {
        return "https://login.microsoftonline.com/" + politica.diretorio();
    }
}
