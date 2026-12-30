package com.empresa.erp.core.tenant.conexao;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.SQLFeatureNotSupportedException;
import java.util.Properties;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

import javax.sql.DataSource;

import org.springframework.core.env.Environment;
import org.springframework.jdbc.datasource.AbstractDataSource;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import com.empresa.erp.core.tenant.conexao.GrantsProvisionamentoTenant.FluxoAuditoria;
import com.zaxxer.hikari.HikariDataSource;

/** Seleção anterior à transação. O Flyway e as fontes empresariais não passam por esta rota. */
public final class IdentidadesPlataforma {

    private static final ThreadLocal<Finalidade> ATUAL = new ThreadLocal<>();
    private static final int LIMITE_MS = 5_000;
    private static final String PREFIXO = "app.datasource.plataforma.";
    private final HikariDataSource runtime;
    private final Environment ambiente;

    public IdentidadesPlataforma(HikariDataSource runtime, Environment ambiente) {
        this.runtime = runtime;
        this.ambiente = ambiente;
    }

    public DataSource fonteJpa() {
        return new AbstractDataSource() {
            @Override
            public Connection getConnection() throws SQLException {
                var finalidade = ATUAL.get();
                if (finalidade == null) {
                    return runtime.getConnection();
                }
                if (finalidade.origem != IdentidadesPlataforma.this) {
                    throw incompatibilidade();
                }
                return finalidade.abrir();
            }

            @Override
            public Connection getConnection(String usuario, String senha) throws SQLException {
                throw new SQLFeatureNotSupportedException("A identidade central é definida pela operação.");
            }
        };
    }

    /** Somente a composição explícita de cada acionador solicita sua credencial. */
    public Finalidade preparar(FluxoAuditoria fluxo) {
        String chave = switch (fluxo) {
            case PROVISIONAMENTO -> "provisionamento.";
            case REVOGACAO -> "revogacao.";
        };
        String outra = fluxo == FluxoAuditoria.PROVISIONAMENTO ? "revogacao." : "provisionamento.";
        String banco = ambiente.getRequiredProperty("app.tenant.auditoria.runtime-schema");
        String contaRuntime = ambiente.getRequiredProperty("app.tenant.auditoria.runtime-conta");
        String conta = ambiente.getRequiredProperty(PREFIXO + chave + "conta");
        String senha = ambiente.getRequiredProperty(PREFIXO + chave + "senha");
        String usuario = conta.split("@", 2)[0];
        String url = runtime.getJdbcUrl();
        var tls = runtime.getDataSourceProperties();
        if (!conta.matches("[A-Za-z0-9_-]{1,32}@[A-Za-z0-9.:%_-]{1,255}") || senha.isBlank()
                || !contaRuntime.startsWith(runtime.getUsername() + "@")
                || usuario.equals(runtime.getUsername())
                || usuario.equals(ambiente.getProperty(PREFIXO + "migracao.usuario"))
                || ambiente.getProperty(PREFIXO + outra + "conta", "").startsWith(usuario + "@")
                || url == null || !url.matches("jdbc:mysql://[^/?#,@\\s]+/[^/?#\\s]+")
                || !"VERIFY_IDENTITY".equals(tls.getProperty("sslMode"))) {
            throw incompatibilidade();
        }
        var fonte = new DriverManagerDataSource(url, usuario, senha);
        var propriedades = new Properties();
        propriedades.putAll(tls);
        limitar(propriedades, "connectTimeout");
        limitar(propriedades, "socketTimeout");
        propriedades.setProperty("queryTimeoutKillsConnection", "true");
        propriedades.setProperty("enableQueryTimeouts", "true");
        propriedades.setProperty("autoReconnect", "false");
        propriedades.setProperty("autoReconnectForPools", "false");
        fonte.setConnectionProperties(propriedades);
        try {
            String servidor;
            try (var central = runtime.getConnection()) {
                int original = central.getNetworkTimeout();
                if (original == 0 || original > LIMITE_MS) {
                    central.setNetworkTimeout(Runnable::run, LIMITE_MS);
                }
                try {
                    servidor = servidor(central, banco, contaRuntime);
                } finally {
                    if (original == 0 || original > LIMITE_MS) {
                        central.setNetworkTimeout(Runnable::run, original);
                    }
                }
            }
            var finalidade = new Finalidade(fonte, fluxo, banco, conta, servidor,
                    Integer.parseInt(tls.getProperty("socketTimeout", "0")));
            try (var validada = finalidade.abrir()) {
                return finalidade;
            }
        } catch (SQLException | RuntimeException falha) {
            throw incompatibilidade();
        }
    }

    private static void limitar(Properties propriedades, String chave) {
        int limite = Integer.parseInt(propriedades.getProperty(chave, "0"));
        if (limite < 0) {
            throw incompatibilidade();
        }
        if (limite == 0 || limite > LIMITE_MS) {
            propriedades.setProperty(chave, Integer.toString(LIMITE_MS));
        }
    }

    private static String servidor(Connection conexao, String banco, String conta) throws SQLException {
        try (var consulta = conexao.createStatement()) {
            try (var linha = consulta.executeQuery("SELECT @@server_uuid, DATABASE(), CURRENT_USER()")) {
                if (!linha.next() || !banco.equals(linha.getString(2)) || !conta.equals(linha.getString(3))) {
                    throw incompatibilidade();
                }
                String uuid = linha.getString(1);
                if (uuid == null || uuid.isBlank() || linha.next()) {
                    throw incompatibilidade();
                }
                return uuid;
            }
        }
    }

    private static IllegalStateException incompatibilidade() {
        return new IllegalStateException("Identidade, destino ou privilégios centrais incompatíveis com a finalidade.");
    }

    static <T> Supplier<T> capturarFinalidade(Supplier<T> trabalho) {
        var finalidade = ATUAL.get();
        return finalidade == null ? trabalho : () -> finalidade.executar(trabalho);
    }

    public final class Finalidade {
        private final IdentidadesPlataforma origem = IdentidadesPlataforma.this;
        private final DataSource fonte;
        private final FluxoAuditoria fluxo;
        private final String banco;
        private final String conta;
        private final String servidor;
        private final int timeoutOriginal;

        Finalidade(DataSource fonte, FluxoAuditoria fluxo, String banco, String conta, String servidor, int timeoutOriginal) {
            this.timeoutOriginal = timeoutOriginal;
            this.fonte = fonte;
            this.fluxo = fluxo;
            this.banco = banco;
            this.conta = conta;
            this.servidor = servidor;
        }

        private Connection abrir() throws SQLException {
            long limite = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(LIMITE_MS);
            var conexao = fonte.getConnection();
            try {
                if (!servidor.equals(servidor(conexao, banco, conta))
                        || !GrantsProvisionamentoTenant.auditoriaEssencial(conexao, banco, conta, fluxo, limite)) {
                    throw incompatibilidade();
                }
                if (timeoutOriginal == 0 || timeoutOriginal > LIMITE_MS) {
                    conexao.setNetworkTimeout(Runnable::run, timeoutOriginal);
                }
                return conexao;
            } catch (SQLException | RuntimeException | Error falha) {
                try {
                    conexao.close();
                } catch (SQLException | RuntimeException fechamento) {
                    if (falha != fechamento) {
                        falha.addSuppressed(fechamento);
                    }
                }
                throw falha;
            }
        }

        public void executar(Runnable trabalho) {
            executar(() -> {
                trabalho.run();
                return null;
            });
        }

        public <T> T executar(Supplier<T> trabalho) {
            if (ATUAL.get() != null || TransactionSynchronizationManager.isActualTransactionActive()
                    || TransactionSynchronizationManager.isSynchronizationActive()) {
                throw incompatibilidade();
            }
            ATUAL.set(this);
            try {
                return trabalho.get();
            } finally {
                ATUAL.remove();
            }
        }
    }
}
