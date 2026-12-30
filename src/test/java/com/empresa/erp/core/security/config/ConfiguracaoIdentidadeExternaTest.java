package com.empresa.erp.core.security.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.RETURNS_SELF;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.FilterType;
import org.springframework.context.annotation.Import;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;

import com.empresa.erp.core.security.service.ValidadorCredencialExterna;
import com.empresa.erp.core.tenant.contexto.ContextoOrigemPersistencia;
import com.empresa.erp.core.tenant.contexto.ContextoTenant;

@org.junit.jupiter.api.Tag("integracao-interna")
class ConfiguracaoIdentidadeExternaTest {

    private static final String PREFIXO = "app.security.identidade-externa.";
    private static final String AUD_PLATAFORMA = "00000000-0000-0000-0000-000000000001";
    private static final String AUD_TENANT = "00000000-0000-0000-0000-000000000002";

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withBean(ContextoTenant.class, ContextoTenant::new)
            .withBean(ContextoOrigemPersistencia.class,
                    () -> new ContextoOrigemPersistencia(new ContextoTenant()));

    @Test
    void escaneamentoNaoRegistraConfiguracaoOuValidador() {
        runner.withUserConfiguration(EscaneamentoIsolado.class).run(contexto -> {
            assertThat(contexto).hasNotFailed();
            assertThat(contexto).doesNotHaveBean(ConfiguracaoIdentidadeExterna.class);
            assertThat(contexto).doesNotHaveBean(PoliticaIdentidadeExternaProperties.class);
            assertThat(contexto).doesNotHaveBean(ValidadorCredencialExterna.class);
        });
    }

    @ParameterizedTest
    @CsvSource({"true,false", "false,true", "true,true", "false,false"})
    void registraPorImportacaoSemConsultarChavesNaInicializacao(boolean plataforma, boolean tenant) {
        List<String> propriedades = new ArrayList<>();
        if (plataforma) {
            propriedades.addAll(politica("plataforma", AUD_PLATAFORMA));
        }
        if (tenant) {
            propriedades.addAll(politica("tenants[9]", AUD_TENANT));
        }

        var builder = mock(NimbusJwtDecoder.JwkSetUriJwtDecoderBuilder.class, RETURNS_SELF);
        var decoder = mock(NimbusJwtDecoder.class);
        when(builder.build()).thenReturn(decoder);

        try (var decodificadores = mockStatic(NimbusJwtDecoder.class)) {
            decodificadores.when(() -> NimbusJwtDecoder.withJwkSetUri(org.mockito.ArgumentMatchers.anyString()))
                    .thenReturn(builder);

            runner.withUserConfiguration(ImportacaoExplicita.class)
                    .withPropertyValues(propriedades.toArray(String[]::new))
                    .run(contexto -> {
                        assertThat(contexto).hasNotFailed().hasSingleBean(ValidadorCredencialExterna.class);
                        var config = contexto.getBean(PoliticaIdentidadeExternaProperties.class);
                        assertThat(config.plataforma() != null).isEqualTo(plataforma);
                        assertThat(config.tenants().containsKey(9L)).isEqualTo(tenant);

                        if (!plataforma && !tenant) {
                            var encoder = new BCryptPasswordEncoder(4);
                            var usuario = User.withUsername("usuario")
                                    .password(encoder.encode("senha-sintetica")).roles("USUARIO").build();
                            var autenticacao = new DaoAuthenticationProvider(nome -> usuario);
                            autenticacao.setPasswordEncoder(encoder);
                            assertThat(autenticacao.authenticate(
                                    UsernamePasswordAuthenticationToken.unauthenticated("usuario", "senha-sintetica")
                            ).isAuthenticated()).isTrue();
                        }
                    });
            verify(builder, org.mockito.Mockito.times((plataforma ? 1 : 0) + (tenant ? 1 : 0))).build();
            verify(decoder, never()).decode(org.mockito.ArgumentMatchers.anyString());
        }
    }

    @Test
    void rejeitaPoliticaIncompleta() {
        runner.withUserConfiguration(ImportacaoExplicita.class)
                .withPropertyValues(PREFIXO + "plataforma.audiencia=" + AUD_PLATAFORMA)
                .run(contexto -> assertThat(contexto).hasFailed());
    }

    @Test
    void rejeitaAudienciaCompartilhadaEntreOrigens() {
        List<String> dados = new ArrayList<>(politica("plataforma", AUD_PLATAFORMA));
        dados.addAll(politica("tenants[9]", AUD_PLATAFORMA));
        runner.withUserConfiguration(ImportacaoExplicita.class)
                .withPropertyValues(dados.toArray(String[]::new))
                .run(contexto -> {
                    assertThat(contexto).hasFailed();
                    assertThat(contexto.getStartupFailure())
                            .hasRootCauseInstanceOf(IllegalArgumentException.class);
                });
    }

    private static List<String> politica(String origem, String audiencia) {
        String prefixo = PREFIXO + origem + ".";
        return List.of(
                prefixo + "diretorio=00000000-0000-0000-0000-000000000003",
                prefixo + "audiencia=" + audiencia,
                prefixo + "clientes[0]=00000000-0000-0000-0000-000000000004",
                prefixo + "escopo=erp.login"
        );
    }

    @ComponentScan(basePackageClasses = ConfiguracaoIdentidadeExterna.class, excludeFilters = @ComponentScan.Filter(
            type = FilterType.REGEX, pattern = "^(?!.*\\.ConfiguracaoIdentidadeExterna$).*$"
    ))
    static class EscaneamentoIsolado {
    }

    @Import(ConfiguracaoIdentidadeExterna.class)
    static class ImportacaoExplicita {
    }
}
