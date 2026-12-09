package com.empresa.erp.core.tenant.conexao;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import javax.sql.DataSource;

import org.springframework.jdbc.datasource.AbstractDataSource;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import com.empresa.erp.core.persistencia.tenant.config.ValidadorSchemaTenant;
import com.empresa.erp.domain.plataforma.tenant.service.PosseManutencaoTenantRepository;
import com.empresa.erp.domain.plataforma.tenant.service.PosseManutencaoTenantRepository.DestinoObservacaoEvolucao;
import com.empresa.erp.domain.plataforma.tenant.service.PosseManutencaoTenantRepository.IntencaoObservada;

/** Observa o destino autoritativo com a identidade dedicada de leitura. */
public final class ObservadorHistoricoEvolucaoTenant implements ConfiguracaoEvolucaoTenantIsolado.HistoricoSegregado {

    private final PosseManutencaoTenantRepository catalogo;
    private final ValidadorSchemaTenant validador;
    private final FonteLeitura fonte;

    ObservadorHistoricoEvolucaoTenant(PosseManutencaoTenantRepository catalogo, ValidadorSchemaTenant validador,
            FonteLeitura fonte) {
        this.catalogo = Objects.requireNonNull(catalogo);
        this.validador = Objects.requireNonNull(validador);
        this.fonte = Objects.requireNonNull(fonte);
    }

    @Override
    public String observar(IntencaoObservada intencao) {
        if (intencao == null || TransactionSynchronizationManager.isActualTransactionActive()) {
            return null;
        }
        long limite = System.nanoTime() + TimeUnit.SECONDS.toNanos(15);
        try {
            var destino = catalogo.destinoObservacaoEvolucao(intencao);
            if (destino == null || vencido(limite)) {
                return null;
            }
            var leitura = fonte.resolver(intencao, destino, limite).orElse(null);
            if (leitura == null || !destino.equals(leitura.destino())
                    || !Objects.equals(intencao.atestadoDestino(), leitura.atestado())
                    || vencido(limite) || !destino.equals(catalogo.destinoObservacaoEvolucao(intencao))) {
                return null;
            }
            String digest = validador.observarHistoricoValidado(restringir(leitura, limite),
                    destino.banco(), destino.versaoPretendida());
            return !vencido(limite) && destino.equals(catalogo.destinoObservacaoEvolucao(intencao))
                    && !vencido(limite) ? digest : null;
        } catch (RuntimeException falha) {
            return null;
        }
    }

    private static DataSource restringir(Leitura leitura, long limite) {
        return new AbstractDataSource() {
            @Override
            public Connection getConnection() throws SQLException {
                if (vencido(limite)) {
                    throw indisponivel();
                }
                Connection conexao = leitura.fonteDedicada().getConnection();
                boolean aceita = false;
                try {
                    long restante = limite - System.nanoTime();
                    if (restante <= 0 || !conexao.getAutoCommit()) {
                        throw indisponivel();
                    }
                    int atual = conexao.getNetworkTimeout();
                    int ms = (int) Math.max(1, TimeUnit.NANOSECONDS.toMillis(restante));
                    conexao.setNetworkTimeout(Runnable::run, atual > 0 ? Math.min(atual, ms) : ms);
                    aceita = tlsAtivo(conexao, limite)
                            && SondaObservacaoProvisionamentoMySql.confirmarContaInstancia(conexao,
                                    leitura.instancia(), leitura.conta(), leitura.destino().banco(), limite)
                            && GrantsProvisionamentoTenant.leituraEvolucao(conexao, leitura.destino().banco(),
                                    leitura.tabelasAprovadas(), limite)
                            && !vencido(limite);
                    if (!aceita) {
                        throw indisponivel();
                    }
                    return conexao;
                } finally {
                    if (!aceita) {
                        conexao.close();
                    }
                }
            }

            @Override
            public Connection getConnection(String usuario, String senha) throws SQLException {
                throw indisponivel();
            }
        };
    }

    private static boolean tlsAtivo(Connection conexao, long limite) throws SQLException {
        try (var consulta = conexao.createStatement()) {
            SondaObservacaoProvisionamentoMySql.limitarConsulta(consulta, limite);
            try (var linha = consulta.executeQuery("SHOW SESSION STATUS LIKE 'Ssl_cipher'")) {
                return linha.next() && linha.getString(2) != null && !linha.getString(2).isBlank() && !linha.next();
            }
        }
    }

    private static boolean vencido(long limite) {
        return limite - System.nanoTime() <= 0 || Thread.currentThread().isInterrupted();
    }

    private static SQLException indisponivel() {
        return new SQLException("Leitura segregada da evolução indisponível.");
    }

    @FunctionalInterface
    public interface FonteLeitura {
        /** Entrega fonte dedicada com TLS VERIFY_IDENTITY, política de destino e aquisição limitada ao prazo.
         * O atestado deve ter sido autenticado para a intenção e para o destino exatos informados.
         */
        Optional<Leitura> resolver(IntencaoObservada intencao, DestinoObservacaoEvolucao destino, long limiteNanos);
    }

    public record Leitura(DestinoObservacaoEvolucao destino, String atestado, UUID instancia, String conta,
            DataSource fonteDedicada, Set<String> tabelasAprovadas) {
        public Leitura {
            Objects.requireNonNull(destino);
            Objects.requireNonNull(instancia);
            Objects.requireNonNull(fonteDedicada);
            tabelasAprovadas = Set.copyOf(tabelasAprovadas);
            if (atestado == null || !atestado.matches("[0-9a-f]{64}") || conta == null || conta.isBlank()) {
                throw new IllegalArgumentException("Identidade da leitura de evolução inválida.");
            }
        }

        @Override
        public String toString() {
            return "Leitura[conteudo=REDACTED]";
        }
    }
}
