package com.empresa.erp.core.tenant.conexao;

import java.io.IOException;
import java.sql.Connection;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.locks.ReentrantLock;

import com.empresa.erp.core.exception.ValidacaoException;
import com.empresa.erp.core.persistencia.tenant.config.ValidadorSchemaTenant;
import com.empresa.erp.core.tenant.contexto.ContextoTenant;
import com.empresa.erp.domain.plataforma.localizacaoBancoTenant.repository.LocalizacaoBancoTenantPlataformaRepository;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import com.zaxxer.hikari.HikariPoolMXBean;

/**
 * Mantém a estrutura interna do gerenciamento dos pools empresariais e
 * coordena as gerações locais de cada tenant.
 *
 * <p>As operações externas devem capturar uma geração antes de iniciar
 * consultas ou outro I/O e validá-la novamente antes de publicar resultados.
 * O token coordena somente esta instância do backend; futuras alterações do
 * catálogo devem invocar a invalidação local.</p>
 *
 * <p>Esta classe permanece interna, não expõe operações a consumidores e não
 * é registrada no contexto Spring neste incremento.</p>
 */
final class GerenciadorPoolsTenant {
    GerenciadorPoolsTenant(
            GerenciadorPoolsTenantProperties propriedades,
            ContextoTenant contextoTenant,
            LocalizacaoBancoTenantPlataformaRepository repositorioCentral,
            PoliticaDestinoTenantProperties propriedadesPoliticaDestino,
            ResolvedorCredencialBancoTenantPort resolvedorCredenciais,
            ValidadorSchemaTenant validadorSchema
    ) {
        this.propriedades = Objects.requireNonNull(
                propriedades,
                "As propriedades do gerenciamento de pools são obrigatórias."
        );
        this.contextoTenant = Objects.requireNonNull(contextoTenant);
        this.repositorioCentral = Objects.requireNonNull(repositorioCentral);
        this.politicaDestino = Objects.requireNonNull(
                propriedadesPoliticaDestino
        ).politica();
        this.resolvedorCredenciais = Objects.requireNonNull(
                resolvedorCredenciais
        );
        this.validadorSchema = Objects.requireNonNull(validadorSchema);
        int concorrencia = propriedades.limiteEncerramentosSimultaneos();
        this.executorEncerramento = new ThreadPoolExecutor(
                concorrencia, concorrencia, 0L, TimeUnit.NANOSECONDS,
                new ArrayBlockingQueue<>(propriedades.limiteQuantidadePools()),
                tarefa -> novaThreadDaemon(tarefa, "dpt-encerramento"),
                new ThreadPoolExecutor.AbortPolicy()
        );
        this.executorManutencao = new ScheduledThreadPoolExecutor(
                1, tarefa -> novaThreadDaemon(tarefa, "dpt-manutencao")
        );
        this.executorManutencao.setContinueExistingPeriodicTasksAfterShutdownPolicy(false);
    }

    private final GerenciadorPoolsTenantProperties propriedades;
    private final ContextoTenant contextoTenant;
    private final LocalizacaoBancoTenantPlataformaRepository repositorioCentral;
    private final PoliticaDestinoTenant politicaDestino;
    private final ResolvedorCredencialBancoTenantPort resolvedorCredenciais;
    private final ValidadorSchemaTenant validadorSchema;
    private final ReentrantLock lockEstados = new ReentrantLock();

    /**
     * Contém somente tenants com operações, criações, pools ou reservas
     * pendentes. Todas as leituras e alterações deste mapa são protegidas por
     * {@link #lockEstados}.
     */
    private final Map<Long, EstadoTenant> estadosPorTenant = new HashMap<>();

    private final ContabilidadeCapacidade contabilidadeCapacidade =
            new ContabilidadeCapacidade();

    private final ThreadPoolExecutor executorEncerramento;
    private final ScheduledThreadPoolExecutor executorManutencao;
    private boolean manutencaoIniciada;
    private boolean encerramentoIniciado;
    private long inicioDesligamentoNanos;

    /**
     * Representa o ciclo de vida de uma geração de pool. A geração ativa é a
     * única entrada em estado {@code ATIVO} no conjunto de seu tenant.
     */
    private enum EstadoPool {
        CANDIDATO,
        ATIVO,
        EM_DRENAGEM,
        /** Candidata não publicável cujo encerramento controlado está em curso. */
        ENCERRANDO,
        INVALIDADO,
        PRONTO_PARA_ENCERRAR,
        EM_QUARENTENA,
        ENCERRADO
    }

    /**
     * Distingue a causa de uma transição sem duplicar o estado do pool.
     */
    private enum MotivoTransicao {
        ROTACAO_PLANEJADA,
        CANDIDATA_REJEITADA,
        REVOGACAO,
        SUSPENSAO,
        ALTERACAO_DESTINO,
        INATIVIDADE,
        ENCERRAMENTO,
        AUTORIZACAO_NAO_CONFIRMADA,
        FALHA_DEVOLUCAO
    }

    /**
     * Representa a situação da capacidade reservada por uma geração.
     */
    private enum EstadoReserva {
        RESERVADA,
        EM_QUARENTENA,
        LIBERADA
    }

    /**
     * Mantém o estado transitório de um tenant enquanto houver trabalho ou
     * recursos associados.
     */
    private static final class EstadoTenant {

        private Object tokenGeracao = new Object();

        private final Set<GeracaoPool> geracoes = new HashSet<>();

        private CriacaoPool criacaoAtual;
        private int operacoesEmAndamento;
    }

    /**
     * Representa uma operação que capturou a identidade do estado e o token
     * da geração antes de iniciar consultas externas.
     */
    private static final class OperacaoTenant {

        private final long tenantId;
        private final EstadoTenant estado;
        private final Object tokenGeracao;
        private final GeracaoPool geracaoObservadaInicial;

        private OperacaoTenant(
                long tenantId,
                EstadoTenant estado,
                Object tokenGeracao,
                GeracaoPool geracaoObservadaInicial
        ) {
            this.tenantId = tenantId;
            this.estado = estado;
            this.tokenGeracao = tokenGeracao;
            this.geracaoObservadaInicial = geracaoObservadaInicial;
        }
    }

    /**
     * Registra uma criação concorrente. A candidata e sua reserva permanecem
     * vinculadas ao token capturado no início da operação.
     */
    private static final class CriacaoPool {

        private final long tenantId;
        private final Object tokenGeracao;
        private final GeracaoPool geracaoAnteriorEsperada;
        private final GeracaoPool geracaoAnteriorAutorizada;

        private GeracaoPool candidata;
        private ReservaCapacidade reserva;
        private HikariDataSource dataSourceAlocado;
        private boolean reservaJaCriada;
        private boolean alocacaoIniciada;
        private boolean candidataEncerrada;

        private CriacaoPool(
                long tenantId,
                Object tokenGeracao,
                GeracaoPool geracaoAnteriorEsperada,
                GeracaoPool geracaoAnteriorAutorizada
        ) {
            this.tenantId = tenantId;
            this.tokenGeracao = tokenGeracao;
            this.geracaoAnteriorEsperada = geracaoAnteriorEsperada;
            this.geracaoAnteriorAutorizada = geracaoAnteriorAutorizada;
        }
    }

    /**
     * Mantém os dados internos de uma geração de pool.
     *
     * <p>A referência do segredo e a versão são mantidas apenas para a
     * confirmação interna de autorização durante a rotação. Não devem ser
     * incluídas em logs, mensagens de erro ou respostas externas. A senha não
     * é armazenada neste registro.</p>
     */
    private static final class GeracaoPool {

        private final MetadadosConexaoTenant metadados;
        private final String identificadorVersao;

        private final int capacidadeMaximaConexoes;
        private Object tokenGeracao;

        private HikariDataSource dataSource;
        private ReservaCapacidade reserva;
        private EstadoPool estado = EstadoPool.CANDIDATO;
        private MotivoTransicao motivoTransicao;

        /** Checkouts pendentes; conexões entregues são monitoradas pelo HikariCP. */
        private int aquisicoesEmAndamento;
        private Long ociosidadeDesdeNanos;
        private Object tokenUtilizacao = new Object();
        private RecursosFisicosPool recursosFisicos;
        private Long inicioEncerramentoNanos;
        private boolean tarefaEncerramentoEmAndamento;
        private boolean tarefaHikariTerminou;
        private long drenagemDesdeNanos;
        private boolean schemaValidado;

        private GeracaoPool(
                MetadadosConexaoTenant metadados,
                String identificadorVersao,
                int capacidadeMaximaConexoes,
                Object tokenGeracao) {
            this.metadados = Objects.requireNonNull(metadados);
            this.identificadorVersao = identificadorVersao;
            this.capacidadeMaximaConexoes = capacidadeMaximaConexoes;
            this.tokenGeracao = tokenGeracao;
        }
    }

    /**
     * Vincula uma tentativa de checkout à geração e ao token publicados que
     * foram validados antes da chamada ao HikariCP.
     */
    private static final class AquisicaoPool {

        private final long tenantId;
        private final EstadoTenant estado;
        private final GeracaoPool geracao;
        private final HikariDataSource dataSource;
        private final Object tokenGeracao;

        private AquisicaoPool(
                long tenantId,
                EstadoTenant estado,
                GeracaoPool geracao,
                HikariDataSource dataSource,
                Object tokenGeracao
        ) {
            this.tenantId = tenantId;
            this.estado = estado;
            this.geracao = geracao;
            this.dataSource = dataSource;
            this.tokenGeracao = tokenGeracao;
        }
    }

    /**
     * Registra a capacidade atribuída a uma criação ou geração até a
     * confirmação do encerramento efetivo do respectivo pool.
     */
    private static final class ReservaCapacidade {

        private final long tenantId;
        private final long servidorBancoId;
        private final int quantidadeConexoes;

        private EstadoReserva estado = EstadoReserva.RESERVADA;

        private ReservaCapacidade(
                long tenantId,
                long servidorBancoId,
                int quantidadeConexoes
        ) {
            this.tenantId = tenantId;
            this.servidorBancoId = servidorBancoId;
            this.quantidadeConexoes = quantidadeConexoes;
        }
    }

    /**
     * Contabiliza a capacidade reservada na instância, por servidor e por
     * tenant. Entradas sem capacidade associada deverão ser removidas pela
     * lógica de reserva e liberação.
     */
    private static final class ContabilidadeCapacidade {

        private long conexoesReservadasNaInstancia;
        private int poolsContabilizados;
        private final Set<CriacaoPool> criacoesEmAndamento =
                new HashSet<>();

        private final Map<Long, Long> conexoesPorServidor =
                new HashMap<>();

        private final Map<Long, Long> conexoesPorTenant =
                new HashMap<>();
    }

    /**
     * Adquire o lock compartilhado para registrar a operação e capturar o
     * token antes de qualquer consulta externa. O lock é liberado antes de a
     * operação prosseguir para código que possa bloquear.
     *
     * @param tenantId - Identificador interno positivo do tenant.
     * @return Snapshot local do estado e da geração capturada.
     */
    private OperacaoTenant iniciarOperacao(long tenantId) {
        validarTenantId(tenantId);

        lockEstados.lock();
        try {
            if (encerramentoIniciado) {
                throw new IllegalStateException(
                        "Gerenciador de pools em encerramento."
                );
            }

            iniciarManutencaoSobLock();
            EstadoTenant estado = estadosPorTenant.computeIfAbsent(
                    tenantId,
                    ignorado -> new EstadoTenant()
            );

            GeracaoPool geracaoAtiva = localizarGeracaoAtivaSobLock(estado);
            if (estado.operacoesEmAndamento == Integer.MAX_VALUE) {
                throw new IllegalStateException(
                        "Limite de operacoes do tenant atingido."
                );
            }
            estado.operacoesEmAndamento++;

            return new OperacaoTenant(
                    tenantId,
                    estado,
                    estado.tokenGeracao,
                    geracaoAtiva
            );
        } finally {
            lockEstados.unlock();
        }
    }

    /**
     * Adquire o lock compartilhado para verificar se a operação ainda pertence
     * ao estado atual e não foi invalidada.
     *
     * @param operacao - Snapshot capturado antes do I/O.
     * @return {@code true} se a operação ainda pertence à geração vigente.
     */
    private boolean operacaoAindaAtual(OperacaoTenant operacao) {
        lockEstados.lock();
        try {
            return !encerramentoIniciado
                    && estadosPorTenant.get(operacao.tenantId)
                            == operacao.estado
                    && operacao.estado.tokenGeracao
                            == operacao.tokenGeracao;
        } finally {
            lockEstados.unlock();
        }
    }

    /**
     * Registra uma criação única sem aguardar outra criação concorrente. Se
     * uma geração estiver ativa, sua preservação exige confirmação positiva
     * da autorização de sua versão antes da chamada a este método.
     *
     * @param operacao - Snapshot obtido antes das consultas externas.
     * @param confirmacaoGeracaoAnterior - Confirmação explícita da autorização
     *        da versão anterior, obtida fora do lock.
     * @return Criação vinculada ao token capturado.
     * @throws IllegalStateException Se houver criação concorrente ou operação
     *         invalidada.
     */
    private CriacaoPool iniciarCriacao(
            OperacaoTenant operacao,
            GeracaoPool geracaoAnteriorEsperada,
            GeracaoPool geracaoAnteriorAutorizada
    ) {
        lockEstados.lock();
        try {
            EstadoTenant estado = operacao.estado;

            validarOperacaoAtualSobLock(operacao);

            if (estado.criacaoAtual != null) {
                throw new IllegalStateException(
                        "Criacao de pool do tenant ja em andamento."
                );
            }

            GeracaoPool geracaoAtiva = localizarGeracaoAtivaSobLock(estado);
            if (geracaoAtiva != geracaoAnteriorEsperada
                    || operacao.geracaoObservadaInicial
                            != geracaoAnteriorEsperada
                    || (geracaoAnteriorEsperada != null
                            && geracaoAnteriorAutorizada
                                    != geracaoAnteriorEsperada)) {
                throw new IllegalStateException(
                        "Geracao anterior mudou durante a criacao."
                );
            }

            int limiteCriacoes = Objects.requireNonNull(
                    propriedades.limiteCriacoesSimultaneas()
            );
            if (limiteCriacoes <= 0
                    || contabilidadeCapacidade.criacoesEmAndamento.size()
                            >= limiteCriacoes) {
                throw new IllegalStateException(
                        "Limite de criacoes simultaneas atingido."
                );
            }

            CriacaoPool criacao = new CriacaoPool(
                    operacao.tenantId,
                    operacao.tokenGeracao,
                    geracaoAnteriorEsperada,
                    geracaoAnteriorAutorizada
            );

            if (!contabilidadeCapacidade.criacoesEmAndamento.add(criacao)) {
                throw new IllegalStateException(
                        "A tentativa de criacao ja esta contabilizada."
                );
            }

            estado.criacaoAtual = criacao;
            return criacao;
        } finally {
            lockEstados.unlock();
        }
    }

    /**
     * Reserva a capacidade máxima do pool após validar o destino e antes de
     * recuperar credenciais. Todas as alterações são feitas sob lock.
     */
    private ReservaCapacidade reservarCapacidade(
            OperacaoTenant operacao,
            CriacaoPool criacao,
            MetadadosConexaoTenant metadados
    ) {
        lockEstados.lock();
        try {
            validarOperacaoAtualSobLock(operacao);

            EstadoTenant estado = operacao.estado;
            if (estadosPorTenant.get(operacao.tenantId) != estado
                    || estado.criacaoAtual != criacao
                    || criacao.tenantId != operacao.tenantId
                    || criacao.tokenGeracao != operacao.tokenGeracao
                    || !contabilidadeCapacidade.criacoesEmAndamento
                            .contains(criacao)
                    || criacao.reservaJaCriada
                    || criacao.reserva != null
                    || criacao.candidata != null
                    || metadados == null
                    || !Long.valueOf(operacao.tenantId)
                            .equals(metadados.tenantId())
                    || metadados.servidorBancoId() == null
                    || metadados.servidorBancoId() <= 0) {
                throw new IllegalStateException(
                        "Estado ou metadados da criacao de pool invalidos."
                );
            }

            if (criacao.geracaoAnteriorEsperada != null
                    && criacao.geracaoAnteriorAutorizada
                            != criacao.geracaoAnteriorEsperada) {
                throw new IllegalStateException(
                        "Autorizacao da geracao anterior nao confirmada."
                );
            }

            int quantidade =
                    propriedades.parametrosPool().tamanhoMaximoPool();
            long servidorId = metadados.servidorBancoId();

            long limiteInstancia = Objects.requireNonNull(
                    propriedades.limiteConexoesInstancia()
            );
            long limiteServidor = Objects.requireNonNull(
                    propriedades.limiteConexoesServidor()
            );
            long limiteTenant = Objects.requireNonNull(
                    propriedades.limiteConexoesPorTenant()
            );
            int limitePools = Objects.requireNonNull(
                    propriedades.limiteQuantidadePools()
            );

            long servidorAtual =
                    contabilidadeCapacidade.conexoesPorServidor
                            .getOrDefault(servidorId, 0L);
            long tenantAtual =
                    contabilidadeCapacidade.conexoesPorTenant
                            .getOrDefault(operacao.tenantId, 0L);

            long instanciaNova = somarDentroDoLimite(
                    contabilidadeCapacidade.conexoesReservadasNaInstancia,
                    quantidade,
                    limiteInstancia
            );
            long servidorNovo = somarDentroDoLimite(
                    servidorAtual,
                    quantidade,
                    limiteServidor
            );
            long tenantNovo = somarDentroDoLimite(
                    tenantAtual,
                    quantidade,
                    limiteTenant
            );

            int poolsAtuais = contabilidadeCapacidade.poolsContabilizados;
            if (poolsAtuais < 0 || poolsAtuais >= limitePools) {
                throw new IllegalStateException(
                        "Limite de pools atingido."
                );
            }
            int poolsNovos = poolsAtuais + 1;

            ReservaCapacidade reserva = new ReservaCapacidade(
                    operacao.tenantId,
                    servidorId,
                    quantidade
            );

            contabilidadeCapacidade.conexoesReservadasNaInstancia =
                    instanciaNova;
            atualizarTotalPorChave(
                    contabilidadeCapacidade.conexoesPorServidor,
                    servidorId,
                    servidorNovo
            );
            atualizarTotalPorChave(
                    contabilidadeCapacidade.conexoesPorTenant,
                    operacao.tenantId,
                    tenantNovo
            );
            contabilidadeCapacidade.poolsContabilizados = poolsNovos;
            criacao.reserva = reserva;
            criacao.reservaJaCriada = true;

            return reserva;
        } finally {
            lockEstados.unlock();
        }
    }

    private static long somarDentroDoLimite(
            long atual,
            long incremento,
            long limite
    ) {
        if (atual < 0
                || incremento <= 0
                || limite <= 0
                || atual > limite
                || incremento > limite - atual) {
            throw new IllegalStateException(
                    "Limite de capacidade de pools excedido."
            );
        }
        return atual + incremento;
    }

    /**
     * Deve ser chamado imediatamente antes da operação que possa criar
     * recursos; a marcação é protegida pelo mesmo lock da reserva.
     */
    private void marcarInicioAlocacao(
            OperacaoTenant operacao,
            CriacaoPool criacao,
            RecursosFisicosPool recursosFisicos
    ) {
        lockEstados.lock();
        try {
            validarOperacaoAtualSobLock(operacao);

            if (estadosPorTenant.get(operacao.tenantId) != operacao.estado
                    || operacao.estado.criacaoAtual != criacao
                    || criacao.tenantId != operacao.tenantId
                    || criacao.tokenGeracao != operacao.tokenGeracao
                    || !contabilidadeCapacidade.criacoesEmAndamento
                            .contains(criacao)
                    || criacao.candidata == null
                    || !operacao.estado.geracoes.contains(criacao.candidata)
                    || criacao.candidata.estado != EstadoPool.CANDIDATO
                    || criacao.candidata.tokenGeracao
                            != operacao.tokenGeracao
                    || criacao.candidata.reserva == null
                    || criacao.candidata.reserva.tenantId
                            != operacao.tenantId
                    || criacao.candidata.reserva.servidorBancoId
                            != criacao.candidata.metadados.servidorBancoId()
                    || criacao.candidata.reserva.estado
                            != EstadoReserva.RESERVADA
                    || criacao.candidata.estado != EstadoPool.CANDIDATO
                    || !operacao.estado.geracoes.contains(criacao.candidata)
                    || localizarGeracaoAtivaSobLock(operacao.estado)
                            != criacao.geracaoAnteriorEsperada
                    || criacao.alocacaoIniciada) {
                throw new IllegalStateException(
                        "A criacao nao esta reservada para alocacao."
                );
            }

            criacao.candidata.recursosFisicos = Objects.requireNonNull(recursosFisicos);
            criacao.alocacaoIniciada = true;
        } finally {
            lockEstados.unlock();
        }
    }

    /**
     * Encerra a cota concorrente após o término da tentativa. A reserva de
     * recursos, se existir, permanece vinculada ao seu proprietário.
     */
    private boolean concluirTentativaCriacao(
            OperacaoTenant operacao,
            CriacaoPool criacao
    ) {
        lockEstados.lock();
        try {
            EstadoTenant estado = operacao.estado;
            if (estadosPorTenant.get(operacao.tenantId) != estado
                    || estado.criacaoAtual != criacao
                    || criacao.tenantId != operacao.tenantId
                    || criacao.tokenGeracao != operacao.tokenGeracao) {
                return false;
            }

            if (criacao.candidata == null) {
                if (criacao.alocacaoIniciada
                        && !criacao.candidataEncerrada
                        && (criacao.reserva == null
                                || criacao.reserva.estado
                                        != EstadoReserva.EM_QUARENTENA)) {
                    throw new IllegalStateException(
                            "Alocacao incerta deve permanecer em quarentena."
                    );
                }
                if (!criacao.alocacaoIniciada
                        && criacao.reserva != null) {
                    throw new IllegalStateException(
                            "A reserva precisa ser liberada antes de concluir a criacao."
                    );
                }
            } else {
                GeracaoPool candidata = criacao.candidata;
                ReservaCapacidade reserva = candidata.reserva;
                boolean estadosDeQuarentenaConsistentes = reserva != null
                        && ((candidata.estado == EstadoPool.EM_QUARENTENA)
                                == (reserva.estado
                                        == EstadoReserva.EM_QUARENTENA));

                if (!estado.geracoes.contains(candidata)
                        || !Long.valueOf(operacao.tenantId)
                                .equals(candidata.metadados.tenantId())
                        || candidata.tokenGeracao != criacao.tokenGeracao
                        || criacao.reserva != null
                        || reserva == null
                        || reserva.estado == EstadoReserva.LIBERADA
                        || reserva.tenantId != operacao.tenantId
                        || !Long.valueOf(reserva.servidorBancoId)
                                .equals(candidata.metadados.servidorBancoId())
                        || reserva.quantidadeConexoes
                                != candidata.capacidadeMaximaConexoes
                        || (candidata.estado != EstadoPool.INVALIDADO
                                && candidata.estado != EstadoPool.PRONTO_PARA_ENCERRAR
                                && candidata.estado
                                        != EstadoPool.EM_QUARENTENA
                                && candidata.estado
                                        != EstadoPool.ENCERRADO)
                        || !estadosDeQuarentenaConsistentes) {
                    throw new IllegalStateException(
                            "A candidata precisa estar registrada antes do fim da tentativa."
                    );
                }
            }

            return contabilidadeCapacidade.criacoesEmAndamento
                    .remove(criacao);
        } finally {
            lockEstados.unlock();
        }
    }

    private boolean colocarCriacaoEmQuarentena(
            OperacaoTenant operacao,
            CriacaoPool criacao
    ) {
        lockEstados.lock();
        try {
            if (estadosPorTenant.get(operacao.tenantId) != operacao.estado
                    || operacao.estado.criacaoAtual != criacao
                    || criacao.tenantId != operacao.tenantId
                    || criacao.tokenGeracao != operacao.tokenGeracao
                    || !contabilidadeCapacidade.criacoesEmAndamento
                            .contains(criacao)
                    || !criacao.alocacaoIniciada
                    || criacao.reserva == null
                    || criacao.candidata != null) {
                throw new IllegalStateException(
                        "A criacao nao possui reserva sob sua responsabilidade."
                );
            }

            if (criacao.reserva.estado == EstadoReserva.EM_QUARENTENA) {
                return false;
            }
            if (criacao.reserva.estado != EstadoReserva.RESERVADA) {
                throw new IllegalStateException(
                        "Estado da reserva incompatível com a quarentena."
                );
            }

            criacao.reserva.estado = EstadoReserva.EM_QUARENTENA;
            return true;
        } finally {
            lockEstados.unlock();
        }
    }

    private boolean colocarGeracaoEmQuarentena(
            long tenantId,
            GeracaoPool geracao
    ) {
        lockEstados.lock();
        try {
            EstadoTenant estado = estadosPorTenant.get(tenantId);
            if (estado == null
                    || !estado.geracoes.contains(geracao)
                    || !Long.valueOf(tenantId)
                            .equals(geracao.metadados.tenantId())
                    || geracao.reserva == null) {
                throw new IllegalStateException(
                        "A geracao nao pertence ao estado registrado do tenant."
                );
            }

            boolean reservaEmQuarentena =
                    geracao.reserva.estado == EstadoReserva.EM_QUARENTENA;
            boolean poolEmQuarentena =
                    geracao.estado == EstadoPool.EM_QUARENTENA;

            if (reservaEmQuarentena != poolEmQuarentena) {
                throw new IllegalStateException(
                        "Estados da geracao e da reserva inconsistentes."
                );
            }
            if (reservaEmQuarentena) {
                return false;
            }
            if (geracao.reserva.estado != EstadoReserva.RESERVADA
                    || geracao.estado == EstadoPool.ENCERRADO) {
                throw new IllegalStateException(
                        "A geracao nao pode ser colocada em quarentena."
                );
            }

            geracao.reserva.estado = EstadoReserva.EM_QUARENTENA;
            geracao.estado = EstadoPool.EM_QUARENTENA;
            return true;
        } finally {
            lockEstados.unlock();
        }
    }

    private boolean liberarReservaAntesDaAlocacao(
            OperacaoTenant operacao,
            CriacaoPool criacao
    ) {
        lockEstados.lock();
        try {
            ReservaCapacidade reserva = criacao.reserva;

            if (estadosPorTenant.get(operacao.tenantId) != operacao.estado
                    || operacao.estado.criacaoAtual != criacao
                    || criacao.tenantId != operacao.tenantId
                    || criacao.tokenGeracao != operacao.tokenGeracao
                    || !contabilidadeCapacidade.criacoesEmAndamento
                            .contains(criacao)
                    || reserva == null
                    || reserva.tenantId != operacao.tenantId
                    || criacao.alocacaoIniciada
                    || criacao.candidata != null
                    || reserva.estado != EstadoReserva.RESERVADA) {
                return false;
            }

            if (!baixarContadoresSobLock(
                    operacao.tenantId,
                    operacao.estado,
                    reserva,
                    criacao,
                    null
            )) {
                return false;
            }

            criacao.reserva = null;
            return true;
        } finally {
            lockEstados.unlock();
        }
    }

    /**
     * A baixa após fechamento só será chamada pelo futuro ciclo de vida,
     * depois de a geração ter sido marcada ENCERRADO com confirmação efetiva.
     */
    private boolean liberarReservaAposEncerramentoConfirmado(
            long tenantId,
            GeracaoPool geracao
    ) {
        lockEstados.lock();
        try {
            EstadoTenant estado = estadosPorTenant.get(tenantId);
            if (estado == null
                    || !estado.geracoes.contains(geracao)
                    || !Long.valueOf(tenantId)
                            .equals(geracao.metadados.tenantId())
                    || geracao.estado != EstadoPool.ENCERRADO
                    || geracao.reserva == null
                    || !Long.valueOf(geracao.reserva.servidorBancoId)
                            .equals(geracao.metadados.servidorBancoId())
                    || geracao.reserva.quantidadeConexoes
                            != geracao.capacidadeMaximaConexoes) {
                return false;
            }

            ReservaCapacidade reserva = geracao.reserva;
            if (!baixarContadoresSobLock(
                    tenantId,
                    estado,
                    reserva,
                    null,
                    geracao
            )) {
                return false;
            }

            geracao.reserva = null;
            estado.geracoes.remove(geracao);

            if (estado.criacaoAtual != null
                    && estado.criacaoAtual.candidata == geracao) {
                estado.criacaoAtual.candidata = null;
            }

            removerEstadoSeVazioSobLock(tenantId, estado);
            return true;
        } finally {
            lockEstados.unlock();
        }
    }

    private boolean baixarContadoresSobLock(
            long tenantId,
            EstadoTenant estado,
            ReservaCapacidade reserva,
            CriacaoPool criacao,
            GeracaoPool geracao
    ) {
        if (estadosPorTenant.get(tenantId) != estado
                || reserva.tenantId != tenantId) {
            throw new IllegalStateException(
                    "A reserva nao pertence ao estado registrado do tenant."
            );
        }

        boolean pertenceACriacao = criacao != null
                && estado.criacaoAtual == criacao
                && criacao.reserva == reserva;
        boolean pertenceAGeracao = geracao != null
                && estado.geracoes.contains(geracao)
                && geracao.reserva == reserva;

        if (pertenceACriacao == pertenceAGeracao) {
            throw new IllegalStateException(
                    "A reserva deve possuir exatamente um proprietario."
            );
        }
        if (reserva.estado == EstadoReserva.LIBERADA) {
            return false;
        }
        if (reserva.estado != EstadoReserva.RESERVADA
                && reserva.estado != EstadoReserva.EM_QUARENTENA) {
            throw new IllegalStateException(
                    "Estado contabil da reserva invalido."
            );
        }

        long instanciaAtual =
                contabilidadeCapacidade.conexoesReservadasNaInstancia;
        long servidorAtual =
                contabilidadeCapacidade.conexoesPorServidor
                        .getOrDefault(reserva.servidorBancoId, 0L);
        long tenantAtual =
                contabilidadeCapacidade.conexoesPorTenant
                        .getOrDefault(reserva.tenantId, 0L);
        int poolsAtuais = contabilidadeCapacidade.poolsContabilizados;
        int quantidade = reserva.quantidadeConexoes;

        if (quantidade <= 0
                || instanciaAtual < quantidade
                || servidorAtual < quantidade
                || tenantAtual < quantidade
                || poolsAtuais <= 0) {
            throw new IllegalStateException(
                    "Saldos de capacidade inconsistentes."
            );
        }

        long instanciaNova = instanciaAtual - quantidade;
        long servidorNovo = servidorAtual - quantidade;
        long tenantNovo = tenantAtual - quantidade;
        int poolsNovos = poolsAtuais - 1;

        contabilidadeCapacidade.conexoesReservadasNaInstancia =
                instanciaNova;
        atualizarTotalPorChave(
                contabilidadeCapacidade.conexoesPorServidor,
                reserva.servidorBancoId,
                servidorNovo
        );
        atualizarTotalPorChave(
                contabilidadeCapacidade.conexoesPorTenant,
                reserva.tenantId,
                tenantNovo
        );
        contabilidadeCapacidade.poolsContabilizados = poolsNovos;
        reserva.estado = EstadoReserva.LIBERADA;
        return true;
    }

    private static void atualizarTotalPorChave(
            Map<Long, Long> totais,
            long chave,
            long novoTotal
    ) {
        if (novoTotal < 0) {
            throw new IllegalStateException(
                    "Total de capacidade nao pode ser negativo."
            );
        }
        if (novoTotal == 0) {
            totais.remove(chave);
        } else {
            totais.put(chave, novoTotal);
        }
    }

    /**
     * Transfere a reserva unica da criacao para a candidata e registra a
     * geracao no estado do tenant antes de permitir sua publicacao.
     *
     * @param operacao - Operacao que iniciou a tentativa.
     * @param criacao - Tentativa registrada no estado do tenant.
     * @param candidata - Geracao construida com a mesma capacidade reservada.
     * @return {@code true} se o token ainda estiver vigente.
     */
    private boolean associarCandidata(
            OperacaoTenant operacao,
            CriacaoPool criacao,
            GeracaoPool candidata
    ) {
        lockEstados.lock();
        try {
            EstadoTenant estado = operacao.estado;
            ReservaCapacidade reserva = criacao.reserva;

            if (estadosPorTenant.get(operacao.tenantId) != estado
                    || estado.criacaoAtual != criacao
                    || criacao.tenantId != operacao.tenantId
                    || criacao.tokenGeracao != operacao.tokenGeracao
                    || !contabilidadeCapacidade.criacoesEmAndamento
                            .contains(criacao)
                    || reserva == null
                    || reserva.estado != EstadoReserva.RESERVADA
                    || !criacao.reservaJaCriada
                    || candidata.reserva != null
                    || candidata.tokenGeracao != criacao.tokenGeracao
                    || !Long.valueOf(operacao.tenantId)
                            .equals(candidata.metadados.tenantId())
                    || !Long.valueOf(reserva.servidorBancoId)
                            .equals(candidata.metadados.servidorBancoId())
                    || candidata.capacidadeMaximaConexoes
                            != reserva.quantidadeConexoes
                    || candidata.estado != EstadoPool.CANDIDATO
                    || candidata.dataSource != null
                    || criacao.candidata != null
                    || criacao.alocacaoIniciada
                    || estado.geracoes.contains(candidata)) {
                throw new IllegalStateException(
                        "Vinculo da candidata com a criacao e a reserva invalido."
                );
            }

            boolean geracaoVigente = !encerramentoIniciado
                    && estado.tokenGeracao == operacao.tokenGeracao
                    && criacao.tokenGeracao == estado.tokenGeracao;

            if (!estado.geracoes.add(candidata)) {
                throw new IllegalStateException(
                        "A candidata ja esta registrada no tenant."
                );
            }

            candidata.reserva = reserva;
            criacao.reserva = null;
            criacao.candidata = candidata;

            if (!geracaoVigente) {
                candidata.estado = EstadoPool.INVALIDADO;
            }

            return geracaoVigente;
        } finally {
            lockEstados.unlock();
        }
    }

    /**
     * Publica atomicamente a candidata após as validações externas. A geração
     * anterior só pode coexistir até este ponto se sua autorização tiver sido
     * confirmada; a falha da criação exige nova confirmação antes de preservá-la.
     *
     * @param operacao - Snapshot que iniciou a criação.
     * @param criacao - Criação à qual a candidata está vinculada.
     * @return {@code true} se a candidata foi publicada.
     */
    private boolean publicarCandidata(
            OperacaoTenant operacao,
            CriacaoPool criacao
    ) {
        lockEstados.lock();
        try {
            EstadoTenant estado = operacao.estado;
            GeracaoPool candidata = criacao.candidata;
            ReservaCapacidade reserva =
                    candidata == null ? null : candidata.reserva;

            if (encerramentoIniciado
                    || estadosPorTenant.get(operacao.tenantId) != estado
                    || estado.tokenGeracao != operacao.tokenGeracao
                    || estado.criacaoAtual != criacao
                    || criacao.tenantId != operacao.tenantId
                    || criacao.tokenGeracao != operacao.tokenGeracao
                    || !contabilidadeCapacidade.criacoesEmAndamento
                            .contains(criacao)
                    || candidata == null
                    || !estado.geracoes.contains(candidata)
                    || candidata.tokenGeracao != criacao.tokenGeracao
                    || candidata.estado != EstadoPool.CANDIDATO
                    || candidata.dataSource == null
                    || reserva == null
                    || reserva.estado != EstadoReserva.RESERVADA
                    || reserva.tenantId != operacao.tenantId
                    || !Long.valueOf(reserva.servidorBancoId)
                            .equals(candidata.metadados.servidorBancoId())
                    || reserva.quantidadeConexoes
                            != candidata.capacidadeMaximaConexoes
                    || !Long.valueOf(operacao.tenantId)
                            .equals(candidata.metadados.tenantId())
                    || localizarGeracaoAtivaSobLock(estado)
                            != criacao.geracaoAnteriorEsperada
                    || (criacao.geracaoAnteriorEsperada != null
                            && criacao.geracaoAnteriorAutorizada
                                    != criacao.geracaoAnteriorEsperada)
                    || candidata.dataSource == null
                    || !candidata.schemaValidado) {
                return false;
            }

            Object novoToken = new Object();

            if (!contabilidadeCapacidade.criacoesEmAndamento
                    .remove(criacao)) {
                return false;
            }

            GeracaoPool anterior = criacao.geracaoAnteriorEsperada;
            if (anterior != null) {
                anterior.drenagemDesdeNanos = System.nanoTime();
                anterior.estado = EstadoPool.EM_DRENAGEM;
                anterior.motivoTransicao =
                        MotivoTransicao.ROTACAO_PLANEJADA;
            }

            candidata.estado = EstadoPool.ATIVO;
            criacao.candidata = null;
            estado.criacaoAtual = null;

            removerEstadoSeVazioSobLock(operacao.tenantId, estado);
            candidata.tokenGeracao = novoToken;
            estado.tokenGeracao = novoToken;
            return true;
        } finally {
            lockEstados.unlock();
        }
    }

    /**
     * Prepara uma geração apenas para o tenant já definido pelo contexto
     * confiável da requisição. A publicação ocorre somente depois da política
     * de destino, credencial, histórico Flyway e estrutura JPA terem sido
     * revalidados. Este método permanece privado até a conclusão da camada de
     * aquisição de conexões.
     *
     * @param tenantId - Identificador interno confiável do tenant.
     * @param rotacaoSolicitada - Indica solicitação interna explícita de nova
     *        geração; não pode ser derivada de parâmetro da requisição.
     */
    private GeracaoPool prepararPoolTenantAtual(
            long tenantId,
            boolean rotacaoSolicitada
    ) {
        validarTenantId(tenantId);
        OperacaoTenant operacao = iniciarOperacao(tenantId);
        CriacaoPool criacao = null;
        GeracaoPool geracaoAnterior = operacao.geracaoObservadaInicial;
        GeracaoPool candidata = null;
        MetadadosConexaoTenant metadadosIniciais = null;
        HikariDataSource dataSourceLocal = null;
        boolean preservacaoAnteriorProibida = false;
        boolean destinoIncompativel = false;
        boolean candidataPublicada = false;
        boolean poolReutilizado = false;
        boolean autorizacaoAnteriorConfirmada = false;
        Throwable falhaPrincipal = null;
        GeracaoPool geracaoPreparada = null;

        try {
            PREPARACAO: {
            metadadosIniciais = obterMetadadosElegiveis(operacao.tenantId);
            if (metadadosIniciais == null) {
                preservacaoAnteriorProibida = true;
                invalidarGeracaoObservada(
                        operacao,
                        geracaoAnterior,
                        MotivoTransicao.INATIVIDADE
                );
                throw tenantIndisponivel();
            }

            validarTenantDosMetadados(operacao, metadadosIniciais);
            exigirOperacaoComGeracaoAtual(operacao, geracaoAnterior);

            Properties politicaInicial;
            try {
                politicaInicial = politicaDestino.paraConexao(
                        metadadosIniciais.servidorBancoId(),
                        metadadosIniciais.hostname().valor(),
                        metadadosIniciais.porta()
                );
            } catch (Throwable falhaDestino) {
                destinoIncompativel = true;
                throw falhaDestino;
            }
            exigirOperacaoComGeracaoAtual(operacao, geracaoAnterior);

            if (geracaoAnterior != null) {
                if (!mesmosMetadados(
                        geracaoAnterior.metadados,
                        metadadosIniciais
                )) {
                    preservacaoAnteriorProibida = true;
                    invalidarGeracaoObservada(
                            operacao,
                            geracaoAnterior,
                            MotivoTransicao.ALTERACAO_DESTINO
                    );
                    throw tenantIndisponivel();
                }

                autorizacaoAnteriorConfirmada = confirmarGeracaoAnterior(
                        operacao,
                        geracaoAnterior
                );
                exigirOperacaoComGeracaoAtual(operacao, geracaoAnterior);

                if (!autorizacaoAnteriorConfirmada) {
                    invalidarGeracaoObservada(
                            operacao,
                            geracaoAnterior,
                            MotivoTransicao.AUTORIZACAO_NAO_CONFIRMADA
                    );
                    throw tenantIndisponivel();
                }

                if (!rotacaoSolicitada) {
                    poolReutilizado = true;
                    geracaoPreparada = geracaoAnterior;
                    break PREPARACAO;
                }
            }

            criacao = iniciarCriacao(
                    operacao,
                    geracaoAnterior,
                    autorizacaoAnteriorConfirmada
                            ? geracaoAnterior
                            : null
            );
            ReservaCapacidade reserva = reservarCapacidade(
                    operacao,
                    criacao,
                    metadadosIniciais
            );

            Optional<CredencialBancoTenant> credencialResolvida =
                    resolvedorCredenciais.resolver(
                            metadadosIniciais.referenciaSegredo()
                    );
            exigirOperacaoComGeracaoAtual(operacao, geracaoAnterior);

            CredencialBancoTenant credencial = credencialResolvida
                    .orElseThrow(this::tenantIndisponivel);

            if (geracaoAnterior != null
                    && geracaoAnterior.identificadorVersao.equals(
                            credencial.identificadorVersao()
                    )) {
                if (!confirmarGeracaoAnterior(operacao, geracaoAnterior)) {
                    preservacaoAnteriorProibida = true;
                    invalidarGeracaoObservada(
                            operacao,
                            geracaoAnterior,
                            MotivoTransicao.AUTORIZACAO_NAO_CONFIRMADA
                    );
                    throw tenantIndisponivel();
                }
                exigirOperacaoComGeracaoAtual(operacao, geracaoAnterior);
                if (!liberarReservaAntesDaAlocacao(operacao, criacao)
                        || !concluirTentativaCriacao(operacao, criacao)
                        || !concluirCriacao(operacao, criacao)) {
                    throw new IllegalStateException(
                            "Nao foi possivel concluir a verificacao da geracao."
                    );
                }
                criacao = null;
                poolReutilizado = true;
                geracaoPreparada = geracaoAnterior;
                break PREPARACAO;
            }

            HikariConfig configuracao = ConfiguradorPoolTenant.configurar(
                    metadadosIniciais,
                    politicaInicial,
                    credencial,
                    propriedades.parametrosPool()
            );

            try {
                validarDestinoAtual(
                        operacao,
                        geracaoAnterior,
                        metadadosIniciais
                );
            } catch (Throwable falhaDestino) {
                destinoIncompativel = true;
                throw falhaDestino;
            }
            exigirOperacaoComGeracaoAtual(operacao, geracaoAnterior);

            candidata = new GeracaoPool(
                    metadadosIniciais,
                    credencial.identificadorVersao(),
                    reserva.quantidadeConexoes,
                    operacao.tokenGeracao
            );
            if (!associarCandidata(operacao, criacao, candidata)) {
                liberarCandidataSemAlocacao(operacao, criacao, candidata);
                throw new IllegalStateException(
                        "A criacao do pool foi invalidada."
                );
            }

            ConfiguradorPoolTenant.validarPoliticaLogging();
            marcarInicioAlocacao(
                    operacao, criacao,
                    ConfiguradorPoolTenant.recursosFisicos(configuracao)
            );

            dataSourceLocal = new HikariDataSource(configuracao);
            registrarDataSourceCandidata(
                    operacao,
                    criacao,
                    candidata,
                    dataSourceLocal
            );
            dataSourceLocal = null;
            exigirOperacaoComGeracaoAtual(operacao, geracaoAnterior);

            validadorSchema.validar(
                    candidata.dataSource,
                    metadadosIniciais.nomeBanco().valor(),
                    metadadosIniciais.versaoSchemaEsperada()
            );
            if (!marcarSchemaValidado(operacao, candidata)) {
                throw new IllegalStateException(
                        "A candidata foi invalidada durante a validacao."
                );
            }

            try {
                validarDestinoAtual(
                        operacao,
                        geracaoAnterior,
                        metadadosIniciais
                );
            } catch (Throwable falhaDestino) {
                destinoIncompativel = true;
                throw falhaDestino;
            }
            MetadadosConexaoTenant metadadosVigentes =
                    obterMetadadosElegiveis(operacao.tenantId);
            if (!mesmosMetadados(metadadosIniciais, metadadosVigentes)) {
                preservacaoAnteriorProibida = true;
                invalidarGeracaoObservada(
                        operacao,
                        geracaoAnterior,
                        MotivoTransicao.ALTERACAO_DESTINO
                );
                throw tenantIndisponivel();
            }
            exigirOperacaoComGeracaoAtual(operacao, geracaoAnterior);

            if (geracaoAnterior != null) {
                autorizacaoAnteriorConfirmada = confirmarGeracaoAnterior(
                        operacao,
                        geracaoAnterior
                );
                exigirOperacaoComGeracaoAtual(operacao, geracaoAnterior);
                if (!autorizacaoAnteriorConfirmada) {
                    invalidarGeracaoObservada(
                            operacao,
                            geracaoAnterior,
                            MotivoTransicao.AUTORIZACAO_NAO_CONFIRMADA
                    );
                    throw tenantIndisponivel();
                }
            }

            if (!resolvedorCredenciais.confirmarAutorizacao(
                    candidata.metadados.referenciaSegredo(),
                    candidata.identificadorVersao
            )) {
                throw tenantIndisponivel();
            }

            candidataPublicada = publicarCandidata(operacao, criacao);
            if (!candidataPublicada) {
                throw new IllegalStateException(
                        "A candidata deixou de ser elegivel para publicacao."
                );
            }
            geracaoPreparada = candidata;
            }
        } catch (Throwable excecao) {
            falhaPrincipal = excecao;
            preservarInterrupcao(excecao);
        } finally {
            try {
                if (!candidataPublicada && !poolReutilizado) {
                    finalizarFalhaDeCriacao(
                            operacao,
                            criacao,
                            dataSourceLocal,
                            metadadosIniciais,
                            geracaoAnterior,
                            preservacaoAnteriorProibida || destinoIncompativel
                    );
                }
            } catch (Throwable falhaFinalizacao) {
                falhaPrincipal = preservarFalhaPrincipal(
                        falhaPrincipal,
                        falhaFinalizacao
                );
            } finally {
                try {
                    if (criacao != null
                            && !candidataPublicada
                            && !poolReutilizado) {
                        concluirEstruturasDaCriacao(operacao, criacao);
                    }
                } catch (Throwable falhaConclusaoCriacao) {
                    falhaPrincipal = preservarFalhaPrincipal(
                            falhaPrincipal,
                            falhaConclusaoCriacao
                    );
                } finally {
                    try {
                        concluirOperacao(operacao);
                    } catch (Throwable falhaConclusaoOperacao) {
                        falhaPrincipal = preservarFalhaPrincipal(
                                falhaPrincipal,
                                falhaConclusaoOperacao
                        );
                    }
                }
            }
        }

        if (falhaPrincipal != null) {
            if (falhaPrincipal instanceof Error erro) {
                throw erro;
            }
            if (falhaPrincipal instanceof ValidacaoException validacao) {
                throw validacao;
            }
            throw tenantIndisponivel();
        }

        if (geracaoPreparada == null) {
            throw tenantIndisponivel();
        }
        return geracaoPreparada;
    }

    /**
     * Obtém uma conexão usando somente o tenant definido no contexto confiável.
     * A geração retornada pela preparação é a mesma geração validada durante
     * sua criação ou reutilização.
     *
     * @return Conexão JDBC nativa do HikariCP.
     */
    Connection obterConexao() {
        long tenantId = contextoTenant.getIdTenant();
        validarTenantId(tenantId);
        GeracaoPool geracao = prepararPoolTenantAtual(tenantId, false);
        return adquirirConexao(tenantId, geracao);
    }

    /**
     * Solicita a rotação planejada da credencial do tenant em contexto.
     * A chamada cabe ao fluxo interno que já autorizou a operação.
     */
    void rotacionarCredencialTenantAtual() {
        prepararPoolTenantAtual(contextoTenant.getIdTenant(), true);
    }

    private Connection adquirirConexao(
            long tenantId,
            GeracaoPool geracaoEsperada
    ) {
        AquisicaoPool aquisicao = iniciarAquisicao(
                tenantId,
                geracaoEsperada
        );
        Connection conexao = null;
        Throwable falhaPrincipal = null;
        boolean geracaoVigente = false;

        try {
            conexao = aquisicao.dataSource.getConnection();
        } catch (Throwable falhaCheckout) {
            falhaPrincipal = falhaCheckout;
            preservarInterrupcao(falhaCheckout);
        } finally {
            try {
                geracaoVigente = concluirAquisicao(aquisicao);
            } catch (Throwable falhaConclusao) {
                falhaPrincipal = preservarFalhaPrincipal(
                        falhaPrincipal,
                        falhaConclusao
                );
                preservarInterrupcao(falhaConclusao);
            }
        }

        if (falhaPrincipal == null && !geracaoVigente) {
            falhaPrincipal = tenantIndisponivel();
        }
        if (falhaPrincipal == null && conexao == null) {
            falhaPrincipal = tenantIndisponivel();
        }

        if (falhaPrincipal != null) {
            if (conexao != null) {
                Throwable falhaDevolucao = descartarConexaoNaoEntregue(
                        aquisicao,
                        conexao
                );
                if (falhaDevolucao != null) {
                    falhaPrincipal = preservarFalhaPrincipal(
                            falhaPrincipal,
                            falhaDevolucao
                    );
                }
            }
            propagarFalhaAquisicao(falhaPrincipal);
        }

        return conexao;
    }

    /**
     * Reserva sob lock a contagem de checkout em andamento e zera a marca de
     * ociosidade antes de qualquer espera no HikariCP.
     */
    private AquisicaoPool iniciarAquisicao(
            long tenantId,
            GeracaoPool geracaoEsperada
    ) {
        lockEstados.lock();
        try {
            EstadoTenant estado = estadosPorTenant.get(tenantId);
            if (encerramentoIniciado
                    || estado == null
                    || geracaoEsperada == null
                    || !estado.geracoes.contains(geracaoEsperada)
                    || localizarGeracaoAtivaSobLock(estado)
                            != geracaoEsperada
                    || estado.tokenGeracao != geracaoEsperada.tokenGeracao
                    || geracaoEsperada.estado != EstadoPool.ATIVO
                    || geracaoEsperada.dataSource == null
                    || !geracaoEsperada.schemaValidado
                    || geracaoEsperada.reserva == null
                    || geracaoEsperada.reserva.estado
                            != EstadoReserva.RESERVADA
                    || geracaoEsperada.reserva.tenantId != tenantId
                    || geracaoEsperada.reserva.quantidadeConexoes
                            != geracaoEsperada.capacidadeMaximaConexoes
                    || !Long.valueOf(geracaoEsperada.reserva.servidorBancoId)
                            .equals(geracaoEsperada.metadados.servidorBancoId())
                    || !Long.valueOf(tenantId)
                            .equals(geracaoEsperada.metadados.tenantId())) {
                throw tenantIndisponivel();
            }
            if (geracaoEsperada.aquisicoesEmAndamento == Integer.MAX_VALUE) {
                throw tenantIndisponivel();
            }

            AquisicaoPool aquisicao = new AquisicaoPool(
                    tenantId,
                    estado,
                    geracaoEsperada,
                    geracaoEsperada.dataSource,
                    geracaoEsperada.tokenGeracao
            );
            geracaoEsperada.tokenUtilizacao = new Object();
            geracaoEsperada.ociosidadeDesdeNanos = null;
            geracaoEsperada.aquisicoesEmAndamento++;
            return aquisicao;
        } finally {
            lockEstados.unlock();
        }
    }

    /**
     * Revalida a geração e conclui o checkout atomicamente. Uma geração que
     * tenha sido substituída ainda tem sua própria contagem decrementada, mas
     * nunca invalida nem altera a geração mais recente.
     */
    private boolean concluirAquisicao(AquisicaoPool aquisicao) {
        lockEstados.lock();
        try {
            EstadoTenant estado = aquisicao.estado;
            GeracaoPool geracao = aquisicao.geracao;
            if (estadosPorTenant.get(aquisicao.tenantId) != estado
                    || !estado.geracoes.contains(geracao)
                    || geracao.tokenGeracao != aquisicao.tokenGeracao
                    || geracao.dataSource != aquisicao.dataSource
                    || geracao.aquisicoesEmAndamento <= 0) {
                throw new IllegalStateException(
                        "Contagem de aquisicoes do pool inconsistente."
                );
            }

            boolean vigente;
            try {
                vigente = !encerramentoIniciado
                        && estado.tokenGeracao == aquisicao.tokenGeracao
                        && geracao.estado == EstadoPool.ATIVO
                        && localizarGeracaoAtivaSobLock(estado) == geracao
                        && geracao.schemaValidado
                        && geracao.reserva != null
                        && geracao.reserva.estado == EstadoReserva.RESERVADA
                        && geracao.reserva.tenantId == aquisicao.tenantId
                        && geracao.reserva.quantidadeConexoes
                                == geracao.capacidadeMaximaConexoes
                        && Long.valueOf(geracao.reserva.servidorBancoId)
                                .equals(geracao.metadados.servidorBancoId());
            } catch (Throwable falhaValidacao) {
                geracao.aquisicoesEmAndamento--;
                throw falhaValidacao;
            }

            geracao.aquisicoesEmAndamento--;
            return vigente;
        } finally {
            lockEstados.unlock();
        }
    }

    private Throwable descartarConexaoNaoEntregue(
            AquisicaoPool aquisicao,
            Connection conexao
    ) {
        try {
            conexao.close();
            return null;
        } catch (Throwable falhaDevolucao) {
            preservarInterrupcao(falhaDevolucao);
            try {
                invalidarGeracaoAposFalhaDeDevolucao(aquisicao);
            } catch (Throwable falhaInvalidacao) {
                preservarInterrupcao(falhaInvalidacao);
            }
            return falhaDevolucao;
        }
    }

    /**
     * Invalida a geração de origem e avança o token se ela ainda for ativa.
     *
     * @param aquisicao - Aquisição vinculada à conexão descartada.
     */
    private void invalidarGeracaoAposFalhaDeDevolucao(
            AquisicaoPool aquisicao
    ) {
        lockEstados.lock();
        try {
            EstadoTenant estado = estadosPorTenant.get(aquisicao.tenantId);
            GeracaoPool geracao = aquisicao.geracao;
            if (estado != aquisicao.estado
                    || !estado.geracoes.contains(geracao)
                    || geracao.tokenGeracao != aquisicao.tokenGeracao
                    || geracao.dataSource != aquisicao.dataSource) {
                return;
            }
            switch (geracao.estado) {
                case ATIVO -> {
                    if (estado.tokenGeracao == aquisicao.tokenGeracao) {
                        estado.tokenGeracao = new Object();
                    }
                    geracao.drenagemDesdeNanos = System.nanoTime();
                }
                case EM_DRENAGEM, INVALIDADO, PRONTO_PARA_ENCERRAR -> {
                    // Mantém o prazo da geração afetada.
                }
                default -> {
                    return;
                }
            }
            geracao.estado = EstadoPool.INVALIDADO;
            if (geracao.motivoTransicao == null
                    || geracao.motivoTransicao == MotivoTransicao.ROTACAO_PLANEJADA) {
                geracao.motivoTransicao = MotivoTransicao.FALHA_DEVOLUCAO;
            }
        } finally {
            lockEstados.unlock();
        }
    }

    private void propagarFalhaAquisicao(Throwable falha) {
        if (falha instanceof Error erro) {
            throw erro;
        }
        if (falha instanceof ValidacaoException validacao) {
            throw validacao;
        }
        throw tenantIndisponivel();
    }

    private MetadadosConexaoTenant obterMetadadosElegiveis(long tenantId) {
        return repositorioCentral.findConnectionMetadataByTenantId(tenantId)
                .orElse(null);
    }

    private void validarTenantDosMetadados(
            OperacaoTenant operacao,
            MetadadosConexaoTenant metadados
    ) {
        if (metadados == null
                || !Long.valueOf(operacao.tenantId)
                        .equals(metadados.tenantId())) {
            throw tenantIndisponivel();
        }
    }

    private static boolean mesmosMetadados(
            MetadadosConexaoTenant primeiro,
            MetadadosConexaoTenant segundo
    ) {
        return primeiro != null
                && segundo != null
                && Objects.equals(primeiro.tenantId(), segundo.tenantId())
                && Objects.equals(primeiro.localizacaoId(), segundo.localizacaoId())
                && Objects.equals(primeiro.servidorBancoId(), segundo.servidorBancoId())
                && Objects.equals(
                        primeiro.hostname().valor(),
                        segundo.hostname().valor()
                )
                && Objects.equals(primeiro.porta(), segundo.porta())
                && Objects.equals(
                        primeiro.nomeBanco().valor(),
                        segundo.nomeBanco().valor()
                )
                && Objects.equals(
                        primeiro.referenciaSegredo(),
                        segundo.referenciaSegredo()
                )
                && Objects.equals(
                        primeiro.versaoSchemaEsperada(),
                        segundo.versaoSchemaEsperada()
                );
    }

    private void validarDestinoAtual(
            OperacaoTenant operacao,
            GeracaoPool geracaoAnterior,
            MetadadosConexaoTenant metadados
    ) {
        politicaDestino.paraConexao(
                metadados.servidorBancoId(),
                metadados.hostname().valor(),
                metadados.porta()
        );
        exigirOperacaoComGeracaoAtual(operacao, geracaoAnterior);
    }

    private boolean confirmarGeracaoAnterior(
            OperacaoTenant operacao,
            GeracaoPool geracaoAnterior
    ) {
        return resolvedorCredenciais.confirmarAutorizacao(
                geracaoAnterior.metadados.referenciaSegredo(),
                geracaoAnterior.identificadorVersao
        );
    }

    private void exigirOperacaoComGeracaoAtual(
            OperacaoTenant operacao,
            GeracaoPool geracaoEsperada
    ) {
        lockEstados.lock();
        try {
            validarOperacaoAtualSobLock(operacao);
            if (localizarGeracaoAtivaSobLock(operacao.estado)
                    != geracaoEsperada) {
                throw new IllegalStateException(
                        "A geracao observada do tenant foi alterada."
                );
            }
        } finally {
            lockEstados.unlock();
        }
    }

    private void invalidarGeracaoObservada(
            OperacaoTenant operacao,
            GeracaoPool geracaoEsperada,
            MotivoTransicao motivo
    ) {
        lockEstados.lock();
        try {
            if (estadosPorTenant.get(operacao.tenantId) == operacao.estado
                    && operacao.estado.tokenGeracao == operacao.tokenGeracao
                    && localizarGeracaoAtivaSobLock(operacao.estado)
                            == geracaoEsperada) {
                invalidarGeracaoSobLock(operacao.estado, motivo);
            }
        } finally {
            lockEstados.unlock();
        }
    }

    private void registrarDataSourceCandidata(
            OperacaoTenant operacao,
            CriacaoPool criacao,
            GeracaoPool candidata,
            HikariDataSource dataSource
    ) {
        lockEstados.lock();
        try {
            if (estadosPorTenant.get(operacao.tenantId) != operacao.estado
                    || operacao.estado.criacaoAtual != criacao
                    || !operacao.estado.geracoes.contains(candidata)
                    || criacao.candidata != candidata
                    || criacao.dataSourceAlocado != null
                    || candidata.dataSource != null
                    || candidata.reserva == null
                    || candidata.reserva.estado == EstadoReserva.LIBERADA
                    || !criacao.alocacaoIniciada
                    || (candidata.estado != EstadoPool.CANDIDATO
                            && candidata.estado != EstadoPool.INVALIDADO)
                    || dataSource == null) {
                throw new IllegalStateException(
                        "Registro do recurso candidato inconsistente."
                );
            }

            criacao.dataSourceAlocado = dataSource;
            candidata.dataSource = criacao.dataSourceAlocado;
            criacao.dataSourceAlocado = null;
        } finally {
            lockEstados.unlock();
        }
    }

    private boolean marcarSchemaValidado(
            OperacaoTenant operacao,
            GeracaoPool candidata
    ) {
        lockEstados.lock();
        try {
            if (estadosPorTenant.get(operacao.tenantId) != operacao.estado
                    || operacao.estado.tokenGeracao != operacao.tokenGeracao
                    || !operacao.estado.geracoes.contains(candidata)
                    || candidata.tokenGeracao != operacao.tokenGeracao
                    || candidata.estado != EstadoPool.CANDIDATO
                    || candidata.dataSource == null
                    || candidata.reserva == null
                    || candidata.reserva.estado != EstadoReserva.RESERVADA
                    || candidata.reserva.tenantId != operacao.tenantId
                    || !Long.valueOf(candidata.reserva.servidorBancoId)
                            .equals(candidata.metadados.servidorBancoId())) {
                return false;
            }
            candidata.schemaValidado = true;
            return true;
        } finally {
            lockEstados.unlock();
        }
    }

    private boolean liberarCandidataSemAlocacao(
            OperacaoTenant operacao,
            CriacaoPool criacao,
            GeracaoPool candidata
    ) {
        lockEstados.lock();
        try {
            if (estadosPorTenant.get(operacao.tenantId) != operacao.estado
                    || operacao.estado.criacaoAtual != criacao
                    || criacao.candidata != candidata
                    || criacao.alocacaoIniciada
                    || candidata.dataSource != null
                    || candidata.reserva == null
                    || candidata.reserva.estado != EstadoReserva.RESERVADA
                    || !operacao.estado.geracoes.contains(candidata)) {
                return false;
            }

            ReservaCapacidade reserva = candidata.reserva;
            if (!baixarContadoresSobLock(
                    operacao.tenantId,
                    operacao.estado,
                    reserva,
                    null,
                    candidata
            )) {
                return false;
            }
            candidata.reserva = null;
            candidata.estado = EstadoPool.ENCERRADO;
            criacao.candidata = null;
            criacao.candidataEncerrada = true;
            operacao.estado.geracoes.remove(candidata);
            return true;
        } finally {
            lockEstados.unlock();
        }
    }

    private void finalizarFalhaDeCriacao(
            OperacaoTenant operacao,
            CriacaoPool criacao,
            HikariDataSource dataSourceLocal,
            MetadadosConexaoTenant metadadosIniciais,
            GeracaoPool geracaoAnterior,
            boolean metadadosIncompativeis
    ) {
        try {
            if (criacao != null) {
                GeracaoPool candidataRegistrada =
                        obterCandidataRegistrada(operacao, criacao);
                if (candidataRegistrada != null) {
                    transferirCandidataRejeitada(
                            operacao, criacao, candidataRegistrada, dataSourceLocal
                    );
                } else if (dataSourceLocal != null) {
                    throw new IllegalStateException(
                            "DataSource alocado sem candidata registrada."
                    );
                }

                boolean reservaNaCriacao;
                boolean alocacaoIniciada;
                lockEstados.lock();
                try {
                    reservaNaCriacao = criacao.reserva != null;
                    alocacaoIniciada = criacao.alocacaoIniciada;
                } finally {
                    lockEstados.unlock();
                }

                if (reservaNaCriacao) {
                    if (!alocacaoIniciada) {
                        liberarReservaAntesDaAlocacao(operacao, criacao);
                    } else if (obterCandidataRegistrada(operacao, criacao)
                            == null) {
                        colocarCriacaoEmQuarentena(operacao, criacao);
                    }
                }
            }
        } finally {
            preservarOuInvalidarGeracaoAnterior(
                    operacao,
                    metadadosIniciais,
                    geracaoAnterior,
                    metadadosIncompativeis
            );
        }
    }

    private GeracaoPool obterCandidataRegistrada(
            OperacaoTenant operacao,
            CriacaoPool criacao
    ) {
        lockEstados.lock();
        try {
            if (estadosPorTenant.get(operacao.tenantId) != operacao.estado
                    || operacao.estado.criacaoAtual != criacao) {
                return null;
            }
            return criacao.candidata;
        } finally {
            lockEstados.unlock();
        }
    }

    private void transferirCandidataRejeitada(
            OperacaoTenant operacao,
            CriacaoPool criacao,
            GeracaoPool candidata,
            HikariDataSource dataSourceLocal
    ) {
        lockEstados.lock();
        try {
            if (estadosPorTenant.get(operacao.tenantId) != operacao.estado
                    || operacao.estado.criacaoAtual != criacao
                    || criacao.candidata != candidata
                    || !operacao.estado.geracoes.contains(candidata)
                    || candidata.reserva == null
                    || candidata.reserva.estado != EstadoReserva.RESERVADA
                    || (candidata.estado != EstadoPool.CANDIDATO
                            && candidata.estado != EstadoPool.INVALIDADO)
                    || (dataSourceLocal != null && candidata.dataSource != null
                            && candidata.dataSource != dataSourceLocal)) {
                throw new IllegalStateException("Transferência de candidata inconsistente.");
            }

            if (!criacao.alocacaoIniciada) {
                if (dataSourceLocal != null
                        || !liberarCandidataSemAlocacao(operacao, criacao, candidata)) {
                    throw new IllegalStateException("Reserva da candidata não liberada.");
                }
                return;
            }

            if (candidata.recursosFisicos == null) {
                throw new IllegalStateException("Controle físico da candidata ausente.");
            }
            if (candidata.dataSource == null) {
                candidata.dataSource = dataSourceLocal;
            }
            candidata.recursosFisicos.selarAdmissao();
            candidata.motivoTransicao = MotivoTransicao.CANDIDATA_REJEITADA;
            candidata.estado = EstadoPool.PRONTO_PARA_ENCERRAR;
        } finally {
            lockEstados.unlock();
        }
    }

    private void preservarOuInvalidarGeracaoAnterior(
            OperacaoTenant operacao,
            MetadadosConexaoTenant metadadosIniciais,
            GeracaoPool geracaoAnterior,
            boolean metadadosIncompativeis
    ) {
        if (geracaoAnterior == null) {
            return;
        }

        boolean autorizacaoAtual = false;
        if (!metadadosIncompativeis && metadadosIniciais != null) {
            try {
                MetadadosConexaoTenant atuais = obterMetadadosElegiveis(
                        operacao.tenantId
                );
                if (mesmosMetadados(metadadosIniciais, atuais)
                        && mesmosMetadados(
                                geracaoAnterior.metadados,
                                atuais
                        )
                        && operacaoAindaAtual(operacao)) {
                    autorizacaoAtual = confirmarGeracaoAnterior(
                            operacao,
                            geracaoAnterior
                    ) && operacaoAindaComGeracaoAtiva(
                            operacao,
                            geracaoAnterior
                    );
                }
            } catch (Throwable falhaConfirmacao) {
                preservarInterrupcao(falhaConfirmacao);
            }
        }

        if (!autorizacaoAtual) {
            invalidarGeracaoObservada(
                    operacao,
                    geracaoAnterior,
                    metadadosIncompativeis
                            ? MotivoTransicao.ALTERACAO_DESTINO
                            : MotivoTransicao.AUTORIZACAO_NAO_CONFIRMADA
            );
        }
    }

    private void concluirEstruturasDaCriacao(
            OperacaoTenant operacao,
            CriacaoPool criacao
    ) {
        boolean concluida = concluirTentativaCriacao(operacao, criacao);
        if (!concluida
                && criacaoContabilizada(criacao)) {
            throw new IllegalStateException(
                    "Tentativa de criacao nao pôde ser concluida."
            );
        }
        if (!concluirCriacao(operacao, criacao)) {
            throw new IllegalStateException("A criação não pôde transferir seus recursos.");
        }
    }

    private boolean criacaoContabilizada(CriacaoPool criacao) {
        lockEstados.lock();
        try {
            return contabilidadeCapacidade.criacoesEmAndamento
                    .contains(criacao);
        } finally {
            lockEstados.unlock();
        }
    }

    private boolean operacaoAindaComGeracaoAtiva(
            OperacaoTenant operacao,
            GeracaoPool geracaoEsperada
    ) {
        lockEstados.lock();
        try {
            return !encerramentoIniciado
                    && estadosPorTenant.get(operacao.tenantId)
                            == operacao.estado
                    && operacao.estado.tokenGeracao == operacao.tokenGeracao
                    && localizarGeracaoAtivaSobLock(operacao.estado)
                            == geracaoEsperada;
        } finally {
            lockEstados.unlock();
        }
    }

    private static Throwable preservarFalhaPrincipal(
            Throwable principal,
            Throwable secundaria
    ) {
        if (principal != null) {
            return principal;
        }
        if (secundaria instanceof Error) {
            return secundaria;
        }
        return new IllegalStateException(
                "Falha ao finalizar a operacao de conexao do tenant."
        );
    }

    private static void preservarInterrupcao(Throwable falha) {
        for (Throwable causa = falha; causa != null; causa = causa.getCause()) {
            if (causa instanceof InterruptedException) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }

    private ValidacaoException tenantIndisponivel() {
        return new ValidacaoException(
                "Banco empresarial indisponivel ou incompativel."
        );
    }

    /**
     * Invalida a geração local. Consultas e criações anteriores conservarão o
     * token antigo e não poderão publicar resultados depois desta transição.
     *
     * @param tenantId - Identificador interno do tenant.
     */
    void suspenderTenantLocal(long tenantId, long revisaoSuspensao) {
        if (revisaoSuspensao > 0) {
            reconciliarSuspensaoLocal(tenantId, revisaoSuspensao);
        }
    }

    /** Observação local pontual. Não confirma drenagem das demais instâncias. */
    boolean drenagemLocalConcluida(long tenantId, long revisaoSuspensao) {
        if (tenantId <= 0 || revisaoSuspensao <= 0
                || repositorioCentral.revisaoDaSuspensao(tenantId) != revisaoSuspensao) {
            return false;
        }
        boolean semRecursos;
        lockEstados.lock();
        try {
            var estado = estadosPorTenant.get(tenantId);
            semRecursos = (estado == null || (estado.operacoesEmAndamento == 0
                    && estado.criacaoAtual == null && estado.geracoes.isEmpty()))
                    && contabilidadeCapacidade.conexoesPorTenant.getOrDefault(tenantId, 0L) == 0
                    && contabilidadeCapacidade.criacoesEmAndamento.stream()
                            .noneMatch(criacao -> criacao.tenantId == tenantId);
        } finally {
            lockEstados.unlock();
        }
        return semRecursos && repositorioCentral.revisaoDaSuspensao(tenantId) == revisaoSuspensao;
    }

    private void reconciliarSuspensaoLocal(long tenantId, Long revisaoEsperada) {
        Object tokenObservado;
        lockEstados.lock();
        try {
            EstadoTenant estado = estadosPorTenant.get(tenantId);
            if (encerramentoIniciado || estado == null || estado.geracoes.stream().noneMatch(geracao ->
                    geracao.estado == EstadoPool.ATIVO || geracao.estado == EstadoPool.CANDIDATO)) {
                return;
            }
            tokenObservado = estado.tokenGeracao;
        } finally {
            lockEstados.unlock();
        }
        boolean suspenso = revisaoEsperada == null ? repositorioCentral.tenantSuspenso(tenantId)
                : repositorioCentral.revisaoDaSuspensao(tenantId) == revisaoEsperada;
        if (!suspenso) {
            return;
        }
        lockEstados.lock();
        try {
            EstadoTenant estado = estadosPorTenant.get(tenantId);
            if (estado != null && estado.tokenGeracao == tokenObservado) {
                invalidarGeracaoSobLock(estado, MotivoTransicao.SUSPENSAO);
            }
        } finally {
            lockEstados.unlock();
        }
    }

    /**
     * Conclui a criação somente depois que candidata e reserva tiverem sido
     * transferidas ou liberadas pelo fluxo de encerramento.
     *
     * @param operacao - Snapshot que iniciou a criação.
     * @param criacao - Criação a concluir.
     * @return {@code true} se a criação pôde ser removida do estado.
     */
    private boolean concluirCriacao(
            OperacaoTenant operacao,
            CriacaoPool criacao
    ) {
        lockEstados.lock();
        try {
            EstadoTenant estado = operacao.estado;
            GeracaoPool candidataTransferida = criacao.candidata;
            ReservaCapacidade reservaTransferida = candidataTransferida == null
                    ? null
                    : candidataTransferida.reserva;
            boolean recursoTransferidoParaGeracao = candidataTransferida != null
                    && estado.geracoes.contains(candidataTransferida)
                    && Long.valueOf(operacao.tenantId)
                            .equals(candidataTransferida.metadados.tenantId())
                    && candidataTransferida.tokenGeracao
                            == criacao.tokenGeracao
                    && reservaTransferida != null
                    && reservaTransferida.tenantId == operacao.tenantId
                    && reservaTransferida.estado != EstadoReserva.LIBERADA
                    && Long.valueOf(reservaTransferida.servidorBancoId)
                            .equals(candidataTransferida.metadados.servidorBancoId())
                    && reservaTransferida.quantidadeConexoes
                            == candidataTransferida.capacidadeMaximaConexoes
                    && (candidataTransferida.estado
                                    == EstadoPool.INVALIDADO
                            || candidataTransferida.estado == EstadoPool.PRONTO_PARA_ENCERRAR
                            || candidataTransferida.estado
                                    == EstadoPool.EM_QUARENTENA
                            || candidataTransferida.estado
                                    == EstadoPool.ENCERRADO)
                    && ((candidataTransferida.estado
                                    == EstadoPool.EM_QUARENTENA)
                            == (reservaTransferida.estado
                                    == EstadoReserva.EM_QUARENTENA));

            if (estadosPorTenant.get(operacao.tenantId) != estado
                    || estado.criacaoAtual != criacao
                    || criacao.tenantId != operacao.tenantId
                    || criacao.tokenGeracao != operacao.tokenGeracao
                    || contabilidadeCapacidade.criacoesEmAndamento
                            .contains(criacao)
                    || criacao.reserva != null
                    || criacao.dataSourceAlocado != null
                    || (candidataTransferida != null
                            && !recursoTransferidoParaGeracao)) {
                return false;
            }

            criacao.candidata = null;
            estado.criacaoAtual = null;
            removerEstadoSeVazioSobLock(operacao.tenantId, estado);
            return true;
        } finally {
            lockEstados.unlock();
        }
    }

    /**
     * Libera a referência da operação capturada capturada e remove o slot somente quando
     * não houver consultas/criações em andamento, gerações ou reservas. As
     * reservas pertencem a uma criação ou geração registrada no próprio slot.
     *
     * @param operacao - Snapshot cuja operação foi concluída.
     */
    private void concluirOperacao(OperacaoTenant operacao) {
        lockEstados.lock();
        try {
            EstadoTenant estado = operacao.estado;
            if (estadosPorTenant.get(operacao.tenantId) != estado) {
                throw new IllegalStateException(
                        "Estado do tenant removido com operacao em andamento."
                );
            }

            if (estado.operacoesEmAndamento <= 0) {
                throw new IllegalStateException(
                        "Contagem de operacoes do tenant invalida."
                );
            }

            estado.operacoesEmAndamento--;
            removerEstadoSeVazioSobLock(operacao.tenantId, estado);
        } finally {
            lockEstados.unlock();
        }
    }

    /**
     * Localiza a única geração ativa pelo estado, que é a fonte de verdade.
     *
     * @param estado - Estado local do tenant.
     * @return Geração ativa ou {@code null}.
     * @throws IllegalStateException Se houver mais de uma geração ativa.
     */
    private static GeracaoPool localizarGeracaoAtivaSobLock(
            EstadoTenant estado
    ) {
        GeracaoPool ativa = null;

        for (GeracaoPool geracao : estado.geracoes) {
            if (geracao.estado != EstadoPool.ATIVO) {
                continue;
            }

            if (ativa != null) {
                throw new IllegalStateException(
                        "Mais de uma geracao ativa para o tenant."
                );
            }

            ativa = geracao;
        }

        return ativa;
    }

    private void validarOperacaoAtualSobLock(OperacaoTenant operacao) {
        if (encerramentoIniciado
                || estadosPorTenant.get(operacao.tenantId) != operacao.estado
                || operacao.estado.tokenGeracao != operacao.tokenGeracao) {
            throw new IllegalStateException(
                    "Operacao do tenant invalidada."
            );
        }
    }

    private void invalidarGeracaoSobLock(
            EstadoTenant estado,
            MotivoTransicao motivo
    ) {
        estado.tokenGeracao = new Object();
        long agora = System.nanoTime();

        for (GeracaoPool geracao : estado.geracoes) {
            switch (geracao.estado) {
                case ATIVO, CANDIDATO -> {
                    geracao.drenagemDesdeNanos = agora;
                    geracao.estado = EstadoPool.INVALIDADO;
                    geracao.motivoTransicao = motivo;
                }
                case EM_DRENAGEM, INVALIDADO -> {
                    geracao.estado = EstadoPool.INVALIDADO;
                    geracao.motivoTransicao = motivo;
                }
                case PRONTO_PARA_ENCERRAR -> geracao.motivoTransicao = motivo;
                default -> {
                    // Preserva os estados de encerramento e quarentena.
                }
            }
        }
    }

    /**
     * Avalia a drenagem sem executar o encerramento físico.
     *
     * @param tenantId - Identificador interno do tenant.
     * @param geracao - Geração retirada de circulação.
     * @return {@code true} se esta chamada registrou a transição.
     */
    private boolean processarDrenagem(long tenantId, GeracaoPool geracao) {
        long prazoNanos = propriedades.prazoDrenagem().toNanos();
        EstadoTenant estado;
        EstadoPool estadoObservado;
        MotivoTransicao motivoObservado;
        HikariDataSource dataSource;
        ReservaCapacidade reserva;
        long inicioDrenagem;

        lockEstados.lock();
        try {
            estado = estadosPorTenant.get(tenantId);
            if (!podeAvaliarDrenagemSobLock(estado, geracao)) {
                return false;
            }
            estadoObservado = geracao.estado;
            motivoObservado = geracao.motivoTransicao;
            dataSource = geracao.dataSource;
            reserva = geracao.reserva;
            inicioDrenagem = geracao.drenagemDesdeNanos;
        } finally {
            lockEstados.unlock();
        }

        boolean semConexoesAtivas = false;
        if (System.nanoTime() - inicioDrenagem < prazoNanos) {
            try {
                HikariPoolMXBean indicadores = dataSource.getHikariPoolMXBean();
                semConexoesAtivas = indicadores != null
                        && indicadores.getActiveConnections() == 0;
            } catch (RuntimeException falhaConsulta) {
                preservarInterrupcao(falhaConsulta);
                return false;
            }
        }

        lockEstados.lock();
        try {
            if (estadosPorTenant.get(tenantId) != estado
                    || !podeAvaliarDrenagemSobLock(estado, geracao)
                    || geracao.estado != estadoObservado
                    || geracao.motivoTransicao != motivoObservado
                    || geracao.dataSource != dataSource
                    || geracao.reserva != reserva
                    || geracao.drenagemDesdeNanos != inicioDrenagem) {
                return false;
            }

            boolean prazoEsgotado =
                    System.nanoTime() - inicioDrenagem >= prazoNanos;
            if (!semConexoesAtivas && !prazoEsgotado) {
                return false;
            }
            geracao.estado = EstadoPool.PRONTO_PARA_ENCERRAR;
            return true;
        } finally {
            lockEstados.unlock();
        }
    }

    /**
     * Verifica a elegibilidade para avaliação. Requer o lock dos estados.
     *
     * @param estado - Estado registrado do tenant.
     * @param geracao - Geração avaliada.
     * @return {@code true} se a avaliação puder prosseguir.
     */
    private boolean podeAvaliarDrenagemSobLock(
            EstadoTenant estado,
            GeracaoPool geracao
    ) {
        return estado != null
                && estado.geracoes.contains(geracao)
                && (geracao.estado == EstadoPool.EM_DRENAGEM
                        || geracao.estado == EstadoPool.INVALIDADO)
                && geracao.aquisicoesEmAndamento == 0
                && geracao.dataSource != null
                && geracao.reserva != null
                && geracao.reserva.estado == EstadoReserva.RESERVADA
                && (estado.criacaoAtual == null
                        || estado.criacaoAtual.candidata != geracao);
    }

    /**
     * Remove o estado vazio sob o lock. Uma reserva não pode existir fora de
     * uma criação ou geração registrada; ambas mantêm o slot presente.
     *
     * @param tenantId - Identificador interno do tenant.
     * @param estado - Estado cuja remoção está sendo avaliada.
     */
    private void removerEstadoSeVazioSobLock(
            long tenantId,
            EstadoTenant estado
    ) {
        long conexoesDoTenant =
                contabilidadeCapacidade.conexoesPorTenant
                        .getOrDefault(tenantId, 0L);
        boolean criacaoEmAndamento =
                contabilidadeCapacidade.criacoesEmAndamento.stream()
                        .anyMatch(criacao -> criacao.tenantId == tenantId);

        if (estado.operacoesEmAndamento == 0
                && estado.criacaoAtual == null
                && estado.geracoes.isEmpty()
                && !criacaoEmAndamento
                && conexoesDoTenant == 0) {
            estadosPorTenant.remove(tenantId, estado);
        }
    }

    private static final int CONSULTAS_SUSPENSAO_POR_CICLO = 8;
    private long cursorSuspensao;

    private record AlvoManutencao(long tenantId, GeracaoPool geracao) {
    }

    private static Thread novaThreadDaemon(Runnable tarefa, String nome) {
        Thread thread = new Thread(tarefa, nome);
        thread.setDaemon(true);
        return thread;
    }

    private void iniciarManutencaoSobLock() {
        if (!manutencaoIniciada) {
            executorManutencao.scheduleWithFixedDelay(
                    this::executarManutencao, 0L,
                    propriedades.intervaloVerificacaoPoolsOciosos().toNanos(),
                    TimeUnit.NANOSECONDS
            );
            manutencaoIniciada = true;
        }
    }

    private void executarManutencao() {
        List<AlvoManutencao> alvos = new ArrayList<>();
        lockEstados.lock();
        try {
            if (encerramentoIniciado && estadosPorTenant.isEmpty()
                    && contabilidadeCapacidade.criacoesEmAndamento.isEmpty()
                    && contabilidadeCapacidade.poolsContabilizados == 0) {
                executorEncerramento.shutdown();
                executorManutencao.shutdown();
                return;
            }
            estadosPorTenant.forEach((tenantId, estado) ->
                    estado.geracoes.forEach(geracao ->
                            alvos.add(new AlvoManutencao(tenantId, geracao))));
        } finally {
            lockEstados.unlock();
        }

        consultarSuspensoes(alvos);
        for (AlvoManutencao alvo : alvos) {
            try {
                avaliarOciosidade(alvo.tenantId(), alvo.geracao());
                processarDrenagem(alvo.tenantId(), alvo.geracao());
                reconciliarEncerramento(alvo.tenantId(), alvo.geracao(), false);
                solicitarEncerramento(alvo.tenantId(), alvo.geracao());
            } catch (RuntimeException falha) {
                preservarInterrupcao(falha);
            }
        }
    }

    private void consultarSuspensoes(List<AlvoManutencao> alvos) {
        if (alvos.isEmpty()) {
            cursorSuspensao = 0;
            return;
        }
        var ids = alvos.stream().map(AlvoManutencao::tenantId).distinct().sorted().toList();
        var lote = ids.stream().filter(id -> id > cursorSuspensao).limit(CONSULTAS_SUSPENSAO_POR_CICLO).toList();
        for (long id : lote) {
            cursorSuspensao = id;
            try {
                reconciliarSuspensaoLocal(id, null);
            } catch (RuntimeException falha) {
                // A manutenção pode reconsultar o catálogo no próximo ciclo.
                preservarInterrupcao(falha);
                break;
            }
        }
        if (cursorSuspensao >= ids.get(ids.size() - 1)) {
            cursorSuspensao = 0;
        }
    }

    private void avaliarOciosidade(long tenantId, GeracaoPool geracao) {
        EstadoTenant estado;
        Object utilizacaoObservada;
        HikariDataSource dataSource;
        lockEstados.lock();
        try {
            estado = estadosPorTenant.get(tenantId);
            if (!podeAvaliarOciosidadeSobLock(estado, geracao)) {
                return;
            }
            utilizacaoObservada = geracao.tokenUtilizacao;
            dataSource = geracao.dataSource;
        } finally {
            lockEstados.unlock();
        }

        boolean ocioso = false;
        try {
            HikariPoolMXBean indicadores = dataSource.getHikariPoolMXBean();
            ocioso = indicadores != null && indicadores.getActiveConnections() == 0;
        } catch (RuntimeException falhaConsulta) {
            preservarInterrupcao(falhaConsulta);
        }

        lockEstados.lock();
        try {
            if (estadosPorTenant.get(tenantId) != estado
                    || !podeAvaliarOciosidadeSobLock(estado, geracao)
                    || geracao.tokenUtilizacao != utilizacaoObservada
                    || geracao.dataSource != dataSource) {
                return;
            }
            if (!ocioso) {
                geracao.ociosidadeDesdeNanos = null;
                return;
            }
            long agora = System.nanoTime();
            if (geracao.ociosidadeDesdeNanos == null) {
                geracao.ociosidadeDesdeNanos = agora;
            }
            if (agora - geracao.ociosidadeDesdeNanos
                    >= propriedades.retencaoPoolOcioso().toNanos()) {
                estado.tokenGeracao = new Object();
                geracao.drenagemDesdeNanos = agora;
                geracao.estado = EstadoPool.EM_DRENAGEM;
                geracao.motivoTransicao = MotivoTransicao.INATIVIDADE;
            }
        } finally {
            lockEstados.unlock();
        }
    }

    private boolean podeAvaliarOciosidadeSobLock(EstadoTenant estado, GeracaoPool geracao) {
        return !encerramentoIniciado
                && estado != null
                && estado.geracoes.contains(geracao)
                && geracao.estado == EstadoPool.ATIVO
                && estado.tokenGeracao == geracao.tokenGeracao
                && geracao.aquisicoesEmAndamento == 0
                && geracao.dataSource != null;
    }

    private void solicitarEncerramento(long tenantId, GeracaoPool geracao) {
        boolean executarFechamentoHikari;
        lockEstados.lock();
        try {
            EstadoTenant estado = estadosPorTenant.get(tenantId);
            if (estado == null
                    || !estado.geracoes.contains(geracao)
                    || geracao.aquisicoesEmAndamento != 0
                    || geracao.tarefaEncerramentoEmAndamento
                    || geracao.recursosFisicos == null
                    || geracao.reserva == null
                    || (estado.criacaoAtual != null && estado.criacaoAtual.candidata == geracao)) {
                return;
            }

            boolean primeiro = geracao.estado == EstadoPool.PRONTO_PARA_ENCERRAR;
            boolean reconciliacao = geracao.estado == EstadoPool.EM_QUARENTENA
                    && geracao.tarefaHikariTerminou;
            if (!primeiro && !reconciliacao) {
                return;
            }

            geracao.recursosFisicos.selarAdmissao();
            if (geracao.inicioEncerramentoNanos == null) {
                geracao.inicioEncerramentoNanos = System.nanoTime();
            }
            executarFechamentoHikari = !geracao.tarefaHikariTerminou;
            geracao.tarefaEncerramentoEmAndamento = true;
            if (primeiro) {
                geracao.estado = EstadoPool.ENCERRANDO;
            }
        } finally {
            lockEstados.unlock();
        }

        try {
            executorEncerramento.execute(() ->
                    executarEncerramento(tenantId, geracao, executarFechamentoHikari));
        } catch (RejectedExecutionException rejeicao) {
            lockEstados.lock();
            try {
                geracao.tarefaEncerramentoEmAndamento = false;
                if (!geracao.tarefaHikariTerminou) {
                    geracao.estado = EstadoPool.PRONTO_PARA_ENCERRAR;
                    geracao.reserva.estado = EstadoReserva.RESERVADA;
                }
            } finally {
                lockEstados.unlock();
            }
        }
    }

    private void executarEncerramento(
            long tenantId, GeracaoPool geracao, boolean executarFechamentoHikari
    ) {
        try {
            if (executarFechamentoHikari && geracao.dataSource != null) {
                geracao.dataSource.close();
            }
        } catch (RuntimeException falhaHikari) {
            preservarInterrupcao(falhaHikari);
        } finally {
            try {
                geracao.recursosFisicos.tentarFecharTransportesRemanescentes();
            } catch (IOException | RuntimeException falhaTransportes) {
                preservarInterrupcao(falhaTransportes);
            } finally {
                reconciliarEncerramento(tenantId, geracao, true);
            }
        }
    }

    private void reconciliarEncerramento(
            long tenantId, GeracaoPool geracao, boolean tarefaTerminou
    ) {
        lockEstados.lock();
        try {
            EstadoTenant estado = estadosPorTenant.get(tenantId);
            if (estado == null
                    || !estado.geracoes.contains(geracao)
                    || geracao.reserva == null
                    || geracao.recursosFisicos == null
                    || (geracao.estado != EstadoPool.ENCERRANDO
                            && geracao.estado != EstadoPool.EM_QUARENTENA)) {
                return;
            }

            if (tarefaTerminou) {
                geracao.tarefaEncerramentoEmAndamento = false;
                geracao.tarefaHikariTerminou = true;
            }

            if (geracao.tarefaHikariTerminou
                    && !geracao.tarefaEncerramentoEmAndamento
                    && geracao.aquisicoesEmAndamento == 0
                    && geracao.recursosFisicos.encerramentoConfirmado()) {
                geracao.estado = EstadoPool.ENCERRADO;
                geracao.reserva.estado = EstadoReserva.RESERVADA;
                if (liberarReservaAposEncerramentoConfirmado(tenantId, geracao)) {
                    geracao.dataSource = null;
                    geracao.recursosFisicos = null;
                    return;
                }
            } else if (!geracao.tarefaHikariTerminou
                    && System.nanoTime() - geracao.inicioEncerramentoNanos
                            < propriedades.prazoEncerramento().toNanos()) {
                return;
            }

            geracao.estado = EstadoPool.EM_QUARENTENA;
            geracao.reserva.estado = EstadoReserva.EM_QUARENTENA;
        } finally {
            lockEstados.unlock();
        }
    }

    /**
     * Bloqueia novas operações e aguarda o prazo de desligamento configurado.
     * A limpeza continua após o prazo enquanto houver trabalho registrado.
     *
     * @return {@code true} se os dois executores tiverem terminado.
     */
    boolean encerrar() {
        long inicio;
        lockEstados.lock();
        try {
            if (!encerramentoIniciado) {
                iniciarManutencaoSobLock();
                encerramentoIniciado = true;
                inicioDesligamentoNanos = System.nanoTime();
                for (EstadoTenant estado : estadosPorTenant.values()) {
                    invalidarGeracaoSobLock(estado, MotivoTransicao.ENCERRAMENTO);
                }
            }
            inicio = inicioDesligamentoNanos;
        } finally {
            lockEstados.unlock();
        }

        long prazo = propriedades.prazoEncerramento().toNanos();
        try {
            long restante = Math.max(0L, prazo - (System.nanoTime() - inicio));
            if (!executorManutencao.awaitTermination(restante, TimeUnit.NANOSECONDS)) {
                return false;
            }
            restante = Math.max(0L, prazo - (System.nanoTime() - inicio));
            return executorEncerramento.awaitTermination(restante, TimeUnit.NANOSECONDS);
        } catch (InterruptedException interrupcao) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    private static void validarTenantId(long tenantId) {
        if (tenantId <= 0) {
            throw new ValidacaoException("Tenant invalido.");
        }
    }
}
