package com.empresa.erp.core.persistencia.plataforma.config;

import static org.junit.jupiter.api.Assertions.*;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import javax.sql.DataSource;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.jdbc.datasource.AbstractDataSource;

import com.empresa.erp.core.tenant.conexao.OnboardingMySqlIsoladoFixture;

@EnabledIfEnvironmentVariable(named = "DPT_IT_PILOTO_BOOTSTRAP_CHECKSUM", matches = "true")
@org.junit.jupiter.api.Tag("integracao-externa")
class BootstrapFlywayChecksumMySqlIntegrationTest {
    @Test
    void checksumDivergenteBloqueiaJpaSemAlterarHistorico() throws Exception {
        org.junit.jupiter.api.Assumptions.abort("Integração externa desabilitada até a validação do isolamento.");

        var fonte = new AbstractDataSource() {
            @Override
            public Connection getConnection() throws SQLException {
                try {
                    return OnboardingMySqlIsoladoFixture.conectar("DPT_IT_PILOTO_CHECKSUM",
                            "erpdptpilotofixture[a-z0-9_]{1,30}", true);
                } catch (Exception falha) {
                    throw new SQLException("Fixture de checksum indisponível.");
                }
            }

            @Override
            public Connection getConnection(String usuario, String senha) throws SQLException {
                throw new SQLException("Credenciais alternativas não são aceitas.");
            }
        };
        var antes = historico(fonte);
        assertFalse(antes.isEmpty());
        var iniciouJpa = new AtomicBoolean();
        try (var contexto = new AnnotationConfigApplicationContext()) {
            contexto.registerBean("plataformaDataSource", DataSource.class, () -> fonte);
            contexto.registerBean("plataformaEntityManagerFactory", Object.class, () -> {
                iniciouJpa.set(true);
                return new Object();
            });
            contexto.register(ConfiguracaoFlywayPlataforma.class);
            var falha = assertThrows(RuntimeException.class, contexto::refresh);
            assertTrue(java.util.stream.Stream.iterate((Throwable) falha, java.util.Objects::nonNull, Throwable::getCause)
                    .anyMatch(causa -> causa instanceof org.flywaydb.core.api.exception.FlywayValidateException
                            && causa.getMessage() != null && causa.getMessage().contains("Migration checksum mismatch")));
        }
        assertFalse(iniciouJpa.get());
        assertEquals(antes, historico(fonte));
    }

    private static List<Linha> historico(DataSource fonte) throws SQLException {
        try (var conexao = fonte.getConnection(); var comando = conexao.createStatement()) {
            comando.setQueryTimeout(5);
            try (var linhas = comando.executeQuery("""
                    SELECT installed_rank, version, script, checksum, success
                    FROM flyway_schema_history ORDER BY installed_rank
                    """)) {
                var historico = new ArrayList<Linha>();
                while (linhas.next()) {
                    historico.add(new Linha(linhas.getInt(1), linhas.getString(2), linhas.getString(3),
                            linhas.getObject(4, Integer.class), linhas.getBoolean(5)));
                }
                return List.copyOf(historico);
            }
        }
    }

    private record Linha(int ordem, String versao, String script, Integer checksum, boolean sucesso) {}
}
