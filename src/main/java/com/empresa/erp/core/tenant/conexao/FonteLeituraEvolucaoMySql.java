package com.empresa.erp.core.tenant.conexao;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.springframework.jdbc.datasource.AbstractDataSource;

import com.empresa.erp.domain.plataforma.tenant.service.PosseManutencaoTenantRepository.DestinoObservacaoEvolucao;
import com.empresa.erp.domain.plataforma.tenant.service.PosseManutencaoTenantRepository.IntencaoObservada;
import com.mysql.cj.jdbc.MysqlDataSource;

/** Abre apenas a conexão de leitura vinculada ao atestado do despacho. */
public final class FonteLeituraEvolucaoMySql implements ObservadorHistoricoEvolucaoTenant.FonteLeitura {
    private final PoliticaDestinoTenant politica;
    private final ConfiguradorPoolTenant.Parametros parametros;
    private final ResolvedorCredencialBancoTenantPort credenciais;
    private final VinculosAutorizados vinculos;

    FonteLeituraEvolucaoMySql(PoliticaDestinoTenant politica, ConfiguradorPoolTenant.Parametros parametros,
            ResolvedorCredencialBancoTenantPort credenciais, VinculosAutorizados vinculos) {
        this.politica = Objects.requireNonNull(politica);
        this.parametros = Objects.requireNonNull(parametros);
        this.credenciais = Objects.requireNonNull(credenciais);
        this.vinculos = Objects.requireNonNull(vinculos);
    }

    @Override
    public Optional<ObservadorHistoricoEvolucaoTenant.Leitura> resolver(IntencaoObservada intencao,
            DestinoObservacaoEvolucao destino, long limite) {
        if (intencao == null || destino == null || !vigente(limite)) {
            return Optional.empty();
        }
        return vinculos.resolver(intencao, destino, limite)
                .filter(vinculo -> vigente(limite) && destino.equals(vinculo.destino())
                        && Objects.equals(intencao.atestadoDestino(), vinculo.atestado()))
                .map(vinculo -> {
                    var conta = new RegistroObservacaoProvisionamento.Conta(
                            vinculo.referencia(), vinculo.versao(), vinculo.conta());
                    var alvo = new MetadadosConexaoTenant(intencao.chave().tenant(), destino.localizacao(),
                            destino.servidor(), destino.hostname(), destino.porta(), destino.banco(),
                            conta.referencia(), destino.versaoPretendida());
                    return new ObservadorHistoricoEvolucaoTenant.Leitura(destino, vinculo.atestado(),
                            vinculo.instancia(), conta.identidade(), new AbstractDataSource() {
                                @Override
                                public Connection getConnection() throws SQLException {
                                    return abrir(alvo, conta, limite);
                                }

                                @Override
                                public Connection getConnection(String usuario, String senha) throws SQLException {
                                    throw indisponivel();
                                }
                            }, vinculo.tabelasAprovadas());
                });
    }

    private Connection abrir(MetadadosConexaoTenant alvo, RegistroObservacaoProvisionamento.Conta conta, long limite)
            throws SQLException {
        if (!autorizada(conta, limite)) {
            throw indisponivel();
        }
        var configuracao = ConfiguradorPoolTenant.configurar(alvo,
                politica.paraConexao(alvo.servidorBancoId(), alvo.hostname().valor(), alvo.porta()),
                CredenciaisProvisionamentoMySql.resolver(credenciais, conta),
                SondaObservacaoProvisionamentoMySql.parametrosLimitados(parametros, limite, 2));
        var recursos = ConfiguradorPoolTenant.recursosFisicos(configuracao);
        Connection conexao = null;
        boolean entregue = false;
        try {
            var jdbc = (MysqlDataSource) configuracao.getDataSource();
            jdbc.setQueryTimeoutKillsConnection(true);
            conexao = jdbc.getConnection();
            if (!autorizada(conta, limite)) {
                throw indisponivel();
            }
            Connection controlada = comFechamento(conexao, recursos);
            entregue = true;
            return controlada;
        } finally {
            if (!entregue) {
                fechar(conexao, recursos);
            }
        }
    }

    private boolean autorizada(RegistroObservacaoProvisionamento.Conta conta, long limite) {
        return vigente(limite) && credenciais.confirmarAutorizacao(conta.referencia(), conta.versao()) && vigente(limite);
    }

    private static Connection comFechamento(Connection conexao, RecursosFisicosPool recursos) {
        return (Connection) Proxy.newProxyInstance(Connection.class.getClassLoader(), new Class<?>[]{Connection.class},
                (proxy, metodo, parametros) -> {
                    if ("close".equals(metodo.getName())) {
                        fechar(conexao, recursos);
                        return null;
                    }
                    try {
                        return metodo.invoke(conexao, parametros);
                    } catch (InvocationTargetException falha) {
                        throw falha.getCause();
                    }
                });
    }

    private static void fechar(Connection conexao, RecursosFisicosPool recursos) throws SQLException {
        try {
            if (conexao != null) {
                conexao.close();
            }
        } finally {
            if (!SondaObservacaoProvisionamentoMySql.fecharTransportes(recursos)) {
                throw indisponivel();
            }
        }
    }

    private static boolean vigente(long limite) {
        return limite - System.nanoTime() > 0 && !Thread.currentThread().isInterrupted();
    }

    private static SQLException indisponivel() {
        return new SQLException("Conexão de leitura da evolução não autorizada.");
    }

    @FunctionalInterface
    public interface VinculosAutorizados {
        /** Fornece evidência autenticada e a credencial de observação exclusiva, sem reutilizar runtime ou migration. */
        Optional<Vinculo> resolver(IntencaoObservada intencao, DestinoObservacaoEvolucao destino, long limite);
    }

    public record Vinculo(DestinoObservacaoEvolucao destino, String atestado, UUID instancia,
            String referencia, String versao, String conta, Set<String> tabelasAprovadas) {
        public Vinculo {
            tabelasAprovadas = Set.copyOf(tabelasAprovadas);
        }

        @Override
        public String toString() {
            return "Vinculo[conteudo=REDACTED]";
        }
    }
}
