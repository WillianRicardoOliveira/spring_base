package com.empresa.erp.core.tenant.conexao;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.concurrent.Semaphore;
import java.util.function.BooleanSupplier;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.FlywayException;
import org.flywaydb.core.api.MigrationState;
import org.flywaydb.core.api.MigrationVersion;
import org.flywaydb.core.api.callback.Callback;
import org.flywaydb.core.api.callback.Context;
import org.flywaydb.core.api.callback.Event;
import org.springframework.jdbc.datasource.AbstractDataSource;

import com.empresa.erp.core.persistencia.tenant.config.ValidadorSchemaTenant;
import com.empresa.erp.core.tenant.conexao.RegistroObservacaoProvisionamento.Evidencia;
import com.empresa.erp.domain.plataforma.tenant.provisionamento.EfeitosExternosProvisionamentoTenantPort.EstadoEfeito;
import com.mysql.cj.jdbc.MysqlDataSource;

/** Flyway empresarial explícito, com limite físico próprio, fora do bootstrap. */
final class MigradorProvisionamentoTenantMySql {

    private static final int CONEXOES_FLYWAY = 2;
    private final PoliticaDestinoTenant politica;
    private final ConfiguradorPoolTenant.Parametros parametros;
    private final ResolvedorCredencialBancoTenantPort segredos;
    private final Semaphore vagas;

    MigradorProvisionamentoTenantMySql(PoliticaDestinoTenant politica,
            ConfiguradorPoolTenant.Parametros parametros, ResolvedorCredencialBancoTenantPort segredos,
            int concorrencia) {
        this.politica = politica;
        this.parametros = parametros;
        this.segredos = segredos;
        this.vagas = new Semaphore(concorrencia);
    }

    EstadoEfeito avaliar(MetadadosConexaoTenant alvo, Evidencia prova, long expira,
            BooleanSupplier vigente, BooleanSupplier registrarIntencao) {
        return avaliar(alvo, prova, expira, vigente, registrarIntencao, null, null);
    }

    com.empresa.erp.domain.plataforma.tenant.service.AcionadorManutencaoTenant.Evolucao adaptadorEvolucao(
            MetadadosConexaoTenant alvo, Evidencia prova, long expira,
            ValidadorSchemaTenant validador, java.util.function.Function<java.util.UUID, String> reciboConfirmado) {
        java.util.Objects.requireNonNull(validador);
        java.util.Objects.requireNonNull(reciboConfirmado);
        return (plano, despacho, vigente) -> {
            if (!alvo.tenantId().equals(plano.posse().chave().tenant()) || !alvo.nomeBanco().valor().equals(plano.banco())
                    || !alvo.versaoSchemaEsperada().equals(plano.pretendida()) || !vigente.getAsBoolean()) {
                return null;
            }
            var resultado = evoluir(alvo, prova, plano.origem(), expira, vigente, vigente, validador);
            return resultado == EstadoEfeito.CONCLUIDO_CONFIRMADO && vigente.getAsBoolean()
                    ? reciboConfirmado.apply(despacho) : null;
        };
    }

    boolean prevalidarEvolucao(MetadadosConexaoTenant alvo, Evidencia prova, String origem,
            long expira, BooleanSupplier vigente) {
        var versaoOrigem = MigrationVersion.fromVersion(origem);
        return versaoOrigem.compareTo(MigrationVersion.fromVersion(alvo.versaoSchemaEsperada())) < 0
                && avaliar(alvo, prova, expira, vigente, null, versaoOrigem, null)
                    == EstadoEfeito.AUSENTE_CONFIRMADO;
    }

    EstadoEfeito evoluir(MetadadosConexaoTenant alvo, Evidencia prova, String versaoAtualEfetiva,
            long expira, BooleanSupplier vigente, BooleanSupplier despachoPersistido, ValidadorSchemaTenant validador) {
        if (versaoAtualEfetiva == null || despachoPersistido == null
                || !versaoAtualEfetiva.matches("[0-9]+([._][0-9]+)*") || versaoAtualEfetiva.length() > 50
                || MigrationVersion.fromVersion(versaoAtualEfetiva)
                        .compareTo(MigrationVersion.fromVersion(alvo.versaoSchemaEsperada())) >= 0) {
            return EstadoEfeito.INDETERMINADO;
        }
        return avaliar(alvo, prova, expira, vigente, despachoPersistido, MigrationVersion.fromVersion(versaoAtualEfetiva), validador);
    }

    private EstadoEfeito avaliar(MetadadosConexaoTenant alvo, Evidencia prova, long expira,
            BooleanSupplier vigente, BooleanSupplier registrarIntencao, MigrationVersion origemEsperada,
            ValidadorSchemaTenant validador) {
        if (!vigente.getAsBoolean() || !vagas.tryAcquire()) {
            return EstadoEfeito.INDETERMINADO;
        }
        RecursosFisicosPool recursos = null;
        boolean encerrados;
        EstadoEfeito resultado;
        try {
            var conta = prova.contas().migration();
            var config = ConfiguradorPoolTenant.configurar(alvo,
                    politica.paraConexao(alvo.servidorBancoId(), alvo.hostname().valor(), alvo.porta()),
                    CredenciaisProvisionamentoMySql.resolver(segredos, conta),
                    SondaObservacaoProvisionamentoMySql.parametrosLimitados(parametros, expira, CONEXOES_FLYWAY));
            recursos = ConfiguradorPoolTenant.recursosFisicos(config);
            var jdbc = (MysqlDataSource) config.getDataSource();
            jdbc.setQueryTimeoutKillsConnection(true);
            BooleanSupplier autorizado = () -> vigente.getAsBoolean()
                    && segredos.confirmarAutorizacao(conta.referencia(), conta.versao())
                    && vigente.getAsBoolean();
            var fonte = new AbstractDataSource() {
                @Override
                public Connection getConnection() throws SQLException {
                    if (!autorizado.getAsBoolean()) {
                        throw new SQLException("Conexao de migration nao autorizada.");
                    }
                    Connection conexao = jdbc.getConnection();
                    boolean aprovada = false;
                    try {
                        aprovada = SondaObservacaoProvisionamentoMySql.confirmarContaInstancia(conexao,
                                prova.servidorUuid(), conta.identidade(), prova.banco(), expira)
                                && CredenciaisProvisionamentoMySql.conferirPropriedade(conexao, prova, conta, expira)
                                && CredenciaisProvisionamentoMySql.conferirGrants(conexao, prova.banco(),
                                        CredenciaisProvisionamentoMySql.GRANTS_MIGRATION, expira);
                        if (!aprovada) {
                            throw new SQLException("Identidade de migration nao confirmada.");
                        }
                        return conexao;
                    } finally {
                        if (!aprovada) {
                            conexao.close();
                        }
                    }
                }

                @Override
                public Connection getConnection(String usuario, String senha) throws SQLException {
                    throw new SQLException("Credenciais adicionais de migration nao permitidas.");
                }
            };
            resultado = avaliarHistorico(fonte, prova.banco(), alvo.versaoSchemaEsperada(),
                    autorizado, registrarIntencao, origemEsperada);
            if (resultado == EstadoEfeito.CONCLUIDO_CONFIRMADO && validador != null) {
                validador.validar(fonte, prova.banco(), alvo.versaoSchemaEsperada());
                if (!autorizado.getAsBoolean()) {
                    resultado = EstadoEfeito.INDETERMINADO;
                }
            }
        } catch (SQLException | RuntimeException falha) {
            return EstadoEfeito.INDETERMINADO;
        } finally {
            encerrados = recursos == null || SondaObservacaoProvisionamentoMySql.fecharTransportes(recursos);
            if (encerrados) {
                vagas.release();
            }
        }
        return encerrados ? resultado : EstadoEfeito.INDETERMINADO;
    }

    private static EstadoEfeito avaliarHistorico(AbstractDataSource fonte, String banco, String versao,
            BooleanSupplier autorizado, BooleanSupplier registrarIntencao, MigrationVersion origemEsperada) {
        Flyway pre = flyway(fonte, banco, autorizado, "versioned:pending");
        pre.validate();
        var esperada = MigrationVersion.fromVersion(versao);
        if (origemEsperada != null) {
            var atual = pre.info().current();
            if (atual == null || atual.getState() != MigrationState.SUCCESS
                    || !origemEsperada.equals(atual.getVersion())) {
                return EstadoEfeito.INDETERMINADO;
            }
        }
        MigrationVersion ultima = null;
        boolean pendencia = false;
        for (var migration : pre.info().all()) {
            var atual = migration.getVersion();
            if (atual == null || atual.compareTo(esperada) > 0
                    || (migration.getState() != MigrationState.PENDING && migration.getState() != MigrationState.SUCCESS)) {
                return EstadoEfeito.INDETERMINADO;
            }
            if (ultima == null || atual.compareTo(ultima) > 0) {
                ultima = atual;
            }
            pendencia |= migration.getState() == MigrationState.PENDING;
        }
        if (!esperada.equals(ultima)) {
            return EstadoEfeito.INDETERMINADO;
        }
        if (pendencia) {
            if (registrarIntencao == null) {
                return EstadoEfeito.AUSENTE_CONFIRMADO;
            }
            if (!autorizado.getAsBoolean() || !registrarIntencao.getAsBoolean() || !autorizado.getAsBoolean()) {
                return EstadoEfeito.INDETERMINADO;
            }
            pre.migrate();
        }
        Flyway estrito = flyway(fonte, banco, autorizado);
        estrito.validate();
        var atual = estrito.info().current();
        return atual != null && esperada.equals(atual.getVersion()) && estrito.info().pending().length == 0
                && autorizado.getAsBoolean() ? EstadoEfeito.CONCLUIDO_CONFIRMADO : EstadoEfeito.INDETERMINADO;
    }

    private static Flyway flyway(AbstractDataSource fonte, String banco, BooleanSupplier autorizado, String... ignorar) {
        return Flyway.configure().dataSource(fonte).locations("classpath:db/migration-tenant")
                .schemas(banco).defaultSchema(banco).createSchemas(false)
                .failOnMissingLocations(true).validateMigrationNaming(true).placeholderReplacement(false)
                .baselineOnMigrate(false).cleanDisabled(true).outOfOrder(false).validateOnMigrate(true)
                .connectRetries(0).lockRetryCount(0)
                .ignoreMigrationPatterns(ignorar).skipDefaultCallbacks(true)
                .callbacks(new Callback() {
                    @Override
                    public boolean supports(Event evento, Context contexto) {
                        return evento == Event.BEFORE_MIGRATE || evento == Event.BEFORE_EACH_MIGRATE;
                    }

                    @Override
                    public boolean canHandleInTransaction(Event evento, Context contexto) {
                        return true;
                    }

                    @Override
                    public void handle(Event evento, Context contexto) {
                        if (!autorizado.getAsBoolean()) {
                            throw new FlywayException("Posse ou autorizacao de migration encerrada.");
                        }
                    }

                    @Override
                    public String getCallbackName() {
                        return "validar-posse-provisionamento";
                    }
                }).load();
    }
}
