package com.empresa.erp.domain.plataforma.tenant.model;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.UUID;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import com.empresa.erp.core.exception.ValidacaoException;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * Registra o progresso do provisionamento no catálogo central.
 * Os horários representam UTC. As transições em memória precisam de
 * confirmação condicional no repositório usando o relógio do MySQL.
 */
@Entity
@Table(name = "tenant_provisionamento_operacao")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class OperacaoProvisionamentoTenantModel {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "tenant_id", nullable = false, updatable = false)
    private long tenantId;

    @Column(name = "localizacao_id", nullable = false, updatable = false)
    private long localizacaoId;

    @JdbcTypeCode(SqlTypes.BINARY)
    @Column(name = "chave_idempotencia", nullable = false, updatable = false, length = 16)
    private UUID chaveIdempotencia;

    @Column(name = "solicitado_por", nullable = false, updatable = false)
    private long solicitadoPor;

    @Column(name = "convite_nome_organizacao", insertable = false, updatable = false, length = 100)
    private String conviteNomeOrganizacao;

    @Column(name = "convite_email_destinatario", insertable = false, updatable = false, length = 100)
    private String conviteEmailDestinatario;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false, length = 24)
    private Estado estado;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false, length = 24)
    private Etapa etapa;

    @Column(name = "tentativas_etapa", nullable = false)
    private int tentativasEtapa;

    @Column(name = "geracao_execucao", nullable = false)
    private long geracaoExecucao;

    @JdbcTypeCode(SqlTypes.BINARY)
    @Column(name = "executor_id", length = 16)
    private UUID executorId;

    @Column(name = "execucao_expira_em", columnDefinition = "DATETIME(6)")
    private LocalDateTime execucaoExpiraEm;

    @Column(name = "proxima_tentativa_em", columnDefinition = "DATETIME(6)")
    private LocalDateTime proximaTentativaEm;

    @Column(name = "prazo_automatico_em", columnDefinition = "DATETIME(6)")
    private LocalDateTime prazoAutomaticoEm;

    @Column(name = "ultima_tentativa_em", columnDefinition = "DATETIME(6)")
    private LocalDateTime ultimaTentativaEm;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "ultima_falha_codigo", length = 24)
    private CodigoFalha ultimaFalhaCodigo;

    @Column(name = "ultima_falha_em", columnDefinition = "DATETIME(6)")
    private LocalDateTime ultimaFalhaEm;

    @Column(name = "criado_em", nullable = false, updatable = false, columnDefinition = "DATETIME(6)")
    private LocalDateTime criadoEm;

    @Column(name = "atualizado_em", nullable = false, columnDefinition = "DATETIME(6)")
    private LocalDateTime atualizadoEm;

    @Column(name = "encerrado_em", columnDefinition = "DATETIME(6)")
    private LocalDateTime encerradoEm;

    public OperacaoProvisionamentoTenantModel(long tenantId, long localizacaoId, UUID chaveIdempotencia,
            long solicitadoPor, LocalDateTime agoraUtc, LocalDateTime prazoAutomaticoUtc) {
        exigir(tenantId > 0 && localizacaoId > 0 && solicitadoPor > 0 && chaveIdempotencia != null);
        LocalDateTime agora = horario(agoraUtc);
        LocalDateTime prazo = prazoPosterior(prazoAutomaticoUtc, agora);

        this.tenantId = tenantId;
        this.localizacaoId = localizacaoId;
        this.chaveIdempotencia = chaveIdempotencia;
        this.solicitadoPor = solicitadoPor;
        criadoEm = agora;
        etapa = Etapa.CRIAR_BANCO;
        iniciarJanela(agora, prazo);
    }

    public Posse adquirirExecucao(UUID executor, LocalDateTime agoraUtc,
            LocalDateTime expiraEmUtc, int limiteTentativas) {
        LocalDateTime agora = instanteDaTransicao(agoraUtc);
        exigir(id != null && estado == Estado.PENDENTE && executor != null
                && !agora.isBefore(proximaTentativaEm) && agora.isBefore(prazoAutomaticoEm)
                && limiteTentativas > tentativasEtapa && geracaoExecucao < Long.MAX_VALUE);
        LocalDateTime expiracao = validarPrazoExecucao(expiraEmUtc, agora);

        geracaoExecucao++;
        tentativasEtapa++;
        estado = Estado.EM_EXECUCAO;
        executorId = executor;
        execucaoExpiraEm = expiracao;
        proximaTentativaEm = null;
        ultimaTentativaEm = agora;
        atualizadoEm = agora;
        return new Posse(id, executorId, geracaoExecucao, etapa);
    }

    public void renovarExecucao(Posse posse, LocalDateTime agoraUtc, LocalDateTime expiraEmUtc) {
        LocalDateTime agora = validarPosse(posse, agoraUtc);
        LocalDateTime expiracao = validarPrazoExecucao(expiraEmUtc, agora);
        exigir(!expiracao.isBefore(execucaoExpiraEm));
        execucaoExpiraEm = expiracao;
        atualizadoEm = agora;
    }

    /**
     * Confirma um efeito já reconciliado e avança apenas para a próxima etapa.
     * O término da validação final não altera o estado de acesso do tenant.
     */
    public void concluirEtapa(Posse posse, LocalDateTime agoraUtc) {
        LocalDateTime agora = validarPosse(posse, agoraUtc);
        switch (etapa) {
            case ENVIAR_CONVITE -> {
                etapa = Etapa.AGUARDAR_ACEITE;
                sairDaAutomacao(Estado.AGUARDANDO_ACEITE, agora);
            }
            case VALIDAR_FINAL -> encerrar(Estado.CONCLUIDA, agora);
            default -> {
                etapa = etapa.proximaEtapaAutomatica();
                tentativasEtapa = 0;
                agendar(agora, agora);
            }
        }
    }

    /**
     * Agenda a mesma etapa após falha de efeito comprovadamente conhecido.
     * Um efeito incerto deve seguir para reconciliação.
     */
    public void reagendarFalhaConfirmada(Posse posse, CodigoFalha codigo, LocalDateTime agoraUtc,
            LocalDateTime proximaTentativaUtc, int limiteTentativas) {
        LocalDateTime agora = validarPosse(posse, agoraUtc);
        LocalDateTime proxima = horario(proximaTentativaUtc);
        exigir(codigo == CodigoFalha.INFRAESTRUTURA || codigo == CodigoFalha.CONVITE);
        exigir(limiteTentativas > 0 && !proxima.isBefore(agora));

        if (tentativasEtapa >= limiteTentativas) {
            reconciliar(CodigoFalha.LIMITE_TENTATIVAS, agora);
        } else if (!proxima.isBefore(prazoAutomaticoEm)) {
            reconciliar(CodigoFalha.PRAZO_EXPIRADO, agora);
        } else {
            registrarFalha(codigo, agora);
            agendar(agora, proxima);
        }
    }

    public void exigirReconciliacao(Posse posse, CodigoFalha codigo, LocalDateTime agoraUtc) {
        LocalDateTime agora = validarPosse(posse, agoraUtc);
        exigir(codigo != null);
        reconciliar(codigo, agora);
    }

    /**
     * Retira a autoridade expirada sem repetir a etapa nem presumir o resultado
     * de efeitos externos que o executor anterior possa ter iniciado.
     */
    public void recuperarExecucaoExpirada(LocalDateTime agoraUtc) {
        LocalDateTime agora = instanteDaTransicao(agoraUtc);
        exigir(estado == Estado.EM_EXECUCAO && !agora.isBefore(execucaoExpiraEm));
        reconciliar(CodigoFalha.EFEITO_INDETERMINADO, agora);
    }

    public void registrarPrazoPendenteExpirado(LocalDateTime agoraUtc) {
        LocalDateTime agora = instanteDaTransicao(agoraUtc);
        exigir(estado == Estado.PENDENTE && !agora.isBefore(prazoAutomaticoEm));
        reconciliar(CodigoFalha.PRAZO_EXPIRADO, agora);
    }

    /**
     * Abre nova janela finita após decisão autorizada e comprovação de que
     * repetir ou reconciliar a etapa é seguro.
     */
    public void retomarAposReconciliacao(LocalDateTime agoraUtc, LocalDateTime novoPrazoUtc) {
        LocalDateTime agora = instanteDaTransicao(agoraUtc);
        exigir(estado == Estado.REQUER_RECONCILIACAO);
        LocalDateTime prazo = prazoPosterior(novoPrazoUtc, agora);
        iniciarJanela(agora, prazo);
    }

    /**
     * Recebe a confirmação do aceite persistido no fluxo restrito, correlacionado
     * à operação e à localização. Também aceita confirmação durante o envio,
     * quando o convidado já recebeu e consumiu o convite.
     */
    public void registrarAceiteConfirmado(long operacaoDoAceite, long tenantDoAceite, long localizacaoDoAceite,
            LocalDateTime agoraUtc, LocalDateTime novoPrazoUtc) {
        LocalDateTime agora = instanteDaTransicao(agoraUtc);
        boolean duranteEnvio = etapa == Etapa.ENVIAR_CONVITE
                && (estado == Estado.PENDENTE || estado == Estado.EM_EXECUCAO
                    || (estado == Estado.REQUER_RECONCILIACAO
                        && ultimaFalhaCodigo == CodigoFalha.EFEITO_INDETERMINADO));
        exigir(id != null && id == operacaoDoAceite && tenantId == tenantDoAceite
                && localizacaoId == localizacaoDoAceite
                && (estado == Estado.AGUARDANDO_ACEITE || duranteEnvio));
        LocalDateTime prazo = prazoPosterior(novoPrazoUtc, agora);

        etapa = Etapa.PROVISIONAR_ADMIN;
        iniciarJanela(agora, prazo);
    }

    /**
     * O cancelamento autorizado preserva o catálogo, os recursos e o histórico.
     * Uma execução em andamento precisa perder a posse antes do cancelamento.
     */
    public void cancelarAposReconciliacao(LocalDateTime agoraUtc) {
        LocalDateTime agora = instanteDaTransicao(agoraUtc);
        exigir(estado == Estado.PENDENTE || estado == Estado.AGUARDANDO_ACEITE
                || estado == Estado.REQUER_RECONCILIACAO);
        encerrar(Estado.CANCELADA, agora);
    }

    private LocalDateTime validarPosse(Posse posse, LocalDateTime agoraUtc) {
        LocalDateTime agora = instanteDaTransicao(agoraUtc);
        exigir(estado == Estado.EM_EXECUCAO && posse != null && Objects.equals(id, posse.operacaoId())
                && executorId.equals(posse.executorId()) && geracaoExecucao == posse.geracao()
                && etapa == posse.etapa() && agora.isBefore(execucaoExpiraEm));
        return agora;
    }

    private LocalDateTime validarPrazoExecucao(LocalDateTime expiracaoUtc, LocalDateTime agora) {
        LocalDateTime expiracao = prazoPosterior(expiracaoUtc, agora);
        exigir(!expiracao.isAfter(prazoAutomaticoEm));
        return expiracao;
    }

    private LocalDateTime instanteDaTransicao(LocalDateTime agoraUtc) {
        LocalDateTime agora = horario(agoraUtc);
        exigir(!agora.isBefore(atualizadoEm));
        return agora;
    }

    private void iniciarJanela(LocalDateTime agora, LocalDateTime prazo) {
        prazoAutomaticoEm = prazo;
        tentativasEtapa = 0;
        agendar(agora, agora);
    }

    private void agendar(LocalDateTime agora, LocalDateTime proximaTentativa) {
        estado = Estado.PENDENTE;
        proximaTentativaEm = proximaTentativa;
        executorId = null;
        execucaoExpiraEm = null;
        atualizadoEm = agora;
    }

    private void reconciliar(CodigoFalha codigo, LocalDateTime agora) {
        registrarFalha(codigo, agora);
        sairDaAutomacao(Estado.REQUER_RECONCILIACAO, agora);
    }

    private void registrarFalha(CodigoFalha codigo, LocalDateTime agora) {
        ultimaFalhaCodigo = codigo;
        ultimaFalhaEm = agora;
    }

    private void encerrar(Estado destino, LocalDateTime agora) {
        sairDaAutomacao(destino, agora);
        encerradoEm = agora;
    }

    private void sairDaAutomacao(Estado destino, LocalDateTime agora) {
        estado = destino;
        executorId = null;
        execucaoExpiraEm = null;
        proximaTentativaEm = null;
        prazoAutomaticoEm = null;
        atualizadoEm = agora;
    }

    private static LocalDateTime prazoPosterior(LocalDateTime prazoUtc, LocalDateTime agora) {
        LocalDateTime prazo = horario(prazoUtc);
        exigir(prazo.isAfter(agora));
        return prazo;
    }

    private static LocalDateTime horario(LocalDateTime horarioUtc) {
        exigir(horarioUtc != null && horarioUtc.getYear() >= 1000 && horarioUtc.getYear() <= 9999);
        return horarioUtc.truncatedTo(ChronoUnit.MICROS);
    }

    private static void exigir(boolean condicao) {
        if (!condicao) {
            throw new ValidacaoException("Transicao ou dados de provisionamento invalidos.");
        }
    }

    public enum Estado {
        PENDENTE, EM_EXECUCAO, AGUARDANDO_ACEITE, REQUER_RECONCILIACAO, CONCLUIDA, CANCELADA
    }

    public enum Etapa {
        CRIAR_BANCO, PREPARAR_CREDENCIAIS, APLICAR_MIGRATIONS, PREPARAR_DADOS,
        VALIDAR_PRE_CONVITE, REGISTRAR_CONVITE, ENVIAR_CONVITE, AGUARDAR_ACEITE,
        PROVISIONAR_ADMIN, VALIDAR_FINAL;

        private Etapa proximaEtapaAutomatica() {
            return switch (this) {
                case CRIAR_BANCO -> PREPARAR_CREDENCIAIS;
                case PREPARAR_CREDENCIAIS -> APLICAR_MIGRATIONS;
                case APLICAR_MIGRATIONS -> PREPARAR_DADOS;
                case PREPARAR_DADOS -> VALIDAR_PRE_CONVITE;
                case VALIDAR_PRE_CONVITE -> REGISTRAR_CONVITE;
                case REGISTRAR_CONVITE -> ENVIAR_CONVITE;
                case PROVISIONAR_ADMIN -> VALIDAR_FINAL;
                case ENVIAR_CONVITE, AGUARDAR_ACEITE, VALIDAR_FINAL ->
                        throw new ValidacaoException("Etapa sem avanco automatico direto.");
            };
        }
    }

    public enum CodigoFalha {
        DESTINO, CREDENCIAL, INFRAESTRUTURA, HISTORICO_SCHEMA, CONVITE, CONFLITO,
        EFEITO_INDETERMINADO, LIMITE_TENTATIVAS, PRAZO_EXPIRADO
    }

    public record Posse(long operacaoId, UUID executorId, long geracao, Etapa etapa) {
    }
}
