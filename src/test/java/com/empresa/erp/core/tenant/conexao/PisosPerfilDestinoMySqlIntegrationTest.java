package com.empresa.erp.core.tenant.conexao;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.Map;

import javax.sql.DataSource;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.datasource.AbstractDataSource;

import com.empresa.erp.domain.plataforma.tenant.service.ControleReconciliacaoSegurancaTenant.IdentidadePerfil;
import com.empresa.erp.domain.plataforma.tenant.service.DiarioRevogacaoTenant.Tipo;

@EnabledIfEnvironmentVariable(named = "DPT_IT_PISOS_PERFIL_DESTINO", matches = "true")
@org.junit.jupiter.api.Tag("integracao-externa")
class PisosPerfilDestinoMySqlIntegrationTest {
    private static final String PREFIXO = "DPT_IT_PISOS_PERFIL_";

    @Test
    void comparaPisosComRevisoesDoDestinoERejeitaOutroEscopo() {
        org.junit.jupiter.api.Assumptions.abort("Integração externa desabilitada até a validação do isolamento.");

        long organizacao = numero("ORGANIZACAO");
        var perfil = new IdentidadePerfil(Tipo.PERFIL, numero("PERFIL"), organizacao);
        var filho = new IdentidadePerfil(Tipo.valueOf(entrada("TIPO_FILHO")), numero("FILHO"), organizacao);
        assertTrue(filho.tipo() == Tipo.USUARIO_PERFIL || filho.tipo() == Tipo.PERFIL_PERMISSAO);
        var fonte = fonteDescartavel();
        var observadas = Map.of(perfil, numero("REVISAO_PERFIL"), filho, numero("REVISAO_FILHO"));

        assertTrue(ValidadorDestinoRecuperadoTenant.revisoesPerfisConferem(observadas, observadas,
                observadas, fonte, prazo()));
        var incompletas = Map.of(filho, observadas.get(filho));
        assertFalse(ValidadorDestinoRecuperadoTenant.revisoesPerfisConferem(observadas, observadas,
                incompletas, fonte, prazo()));
        var pisoRegressivo = Map.of(perfil, Math.incrementExact(observadas.get(perfil)), filho, observadas.get(filho));
        assertFalse(ValidadorDestinoRecuperadoTenant.revisoesPerfisConferem(pisoRegressivo, pisoRegressivo,
                observadas, fonte, prazo()));

        var outraOrganizacao = new IdentidadePerfil(Tipo.PERFIL, perfil.id(), numero("OUTRA_ORGANIZACAO"));
        assertTrue(outraOrganizacao.organizacao() != organizacao);
        var escopoDivergente = Map.of(outraOrganizacao, observadas.get(perfil), filho, observadas.get(filho));
        assertFalse(ValidadorDestinoRecuperadoTenant.revisoesPerfisConferem(escopoDivergente, escopoDivergente,
                escopoDivergente, fonte, prazo()));
    }

    private static DataSource fonteDescartavel() {
        return new AbstractDataSource() {
            @Override
            public java.sql.Connection getConnection() throws java.sql.SQLException {
                try {
                    return OnboardingMySqlIsoladoFixture.conectar(PREFIXO + "EMPRESA",
                            "erpdpttenant[a-z0-9_]{1,45}", true);
                } catch (java.sql.SQLException falha) {
                    throw falha;
                } catch (Exception falha) {
                    throw new java.sql.SQLException("Fixture de leitura indisponivel.", falha);
                }
            }

            @Override
            public java.sql.Connection getConnection(String usuario, String senha) throws java.sql.SQLException {
                throw new java.sql.SQLException("Credencial avulsa nao permitida.");
            }
        };
    }

    private static long prazo() {
        return System.nanoTime() + Duration.ofSeconds(15).toNanos();
    }

    private static String entrada(String chave) {
        return OnboardingMySqlIsoladoFixture.ambiente(PREFIXO + chave);
    }

    private static long numero(String chave) {
        return Long.parseLong(entrada(chave));
    }
}
