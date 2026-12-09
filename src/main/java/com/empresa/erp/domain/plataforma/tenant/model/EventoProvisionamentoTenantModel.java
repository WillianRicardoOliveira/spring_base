package com.empresa.erp.domain.plataforma.tenant.model;

import java.time.LocalDateTime;
import java.util.UUID;

import org.hibernate.annotations.Generated;
import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.generator.EventType;
import org.hibernate.type.SqlTypes;

import com.empresa.erp.core.exception.ValidacaoException;
import com.empresa.erp.domain.plataforma.tenant.model.OperacaoProvisionamentoTenantModel.CodigoFalha;
import com.empresa.erp.domain.plataforma.tenant.model.OperacaoProvisionamentoTenantModel.Estado;
import com.empresa.erp.domain.plataforma.tenant.model.OperacaoProvisionamentoTenantModel.Etapa;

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
 * Evento de acréscimo da trilha central de provisionamento. O evento de uma
 * transição deve ser persistido dentro da mesma transação que a confirma.
 */
@Entity
@Immutable
@Table(name = "tenant_provisionamento_evento")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class EventoProvisionamentoTenantModel {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "operacao_id", nullable = false, updatable = false)
    private long operacaoId;

    @JdbcTypeCode(SqlTypes.BINARY)
    @Column(name = "chave_evento", nullable = false, updatable = false, length = 16)
    private UUID chaveEvento;

    @JdbcTypeCode(SqlTypes.BINARY)
    @Column(name = "correlacao_id", nullable = false, updatable = false, length = 16)
    private UUID correlacaoId;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "tipo_ator", nullable = false, updatable = false, length = 12)
    private TipoAtor tipoAtor;

    @Column(name = "ator_usuario_id", updatable = false)
    private Long atorUsuarioId;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "ator_servico", updatable = false, length = 32)
    private AtorServico atorServico;

    @JdbcTypeCode(SqlTypes.BINARY)
    @Column(name = "executor_id", updatable = false, length = 16)
    private UUID executorId;

    @Column(name = "geracao_execucao", nullable = false, updatable = false)
    private long geracaoExecucao;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "tipo_evento", nullable = false, updatable = false, length = 32)
    private TipoEvento tipoEvento;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "estado_anterior", updatable = false, length = 24)
    private Estado estadoAnterior;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "etapa_anterior", updatable = false, length = 24)
    private Etapa etapaAnterior;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "estado_posterior", nullable = false, updatable = false, length = 24)
    private Estado estadoPosterior;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "etapa_posterior", nullable = false, updatable = false, length = 24)
    private Etapa etapaPosterior;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(nullable = false, updatable = false, length = 20)
    private Resultado resultado;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "codigo_falha", updatable = false, length = 24)
    private CodigoFalha codigoFalha;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "observacao_codigo", updatable = false, length = 32)
    private ClassificacaoObservacao classificacaoObservacao;

    @Generated(event = EventType.INSERT)
    @Column(name = "ocorrido_em", nullable = false, insertable = false, updatable = false,
            columnDefinition = "DATETIME(6)")
    private LocalDateTime ocorridoEm;

    public EventoProvisionamentoTenantModel(long operacaoId, UUID chaveEvento, UUID correlacaoId,
            Ator ator, UUID executorId, long geracaoExecucao, TipoEvento tipoEvento,
            Marco anterior, Marco posterior, Resultado resultado, CodigoFalha codigoFalha) {
        this(operacaoId, chaveEvento, correlacaoId, ator, executorId, geracaoExecucao, tipoEvento,
                anterior, posterior, resultado, codigoFalha, null);
    }

    public EventoProvisionamentoTenantModel(long operacaoId, UUID chaveEvento, UUID correlacaoId,
            Ator ator, UUID executorId, long geracaoExecucao, TipoEvento tipoEvento,
            Marco anterior, Marco posterior, Resultado resultado, CodigoFalha codigoFalha,
            ClassificacaoObservacao classificacaoObservacao) {
        exigir((tipoEvento == TipoEvento.EFEITO_OBSERVADO) == (classificacaoObservacao != null));
        if (classificacaoObservacao != null) {
            exigir(classificacaoObservacao.resultado == resultado);
        }
        this.classificacaoObservacao = classificacaoObservacao;
        exigir(operacaoId > 0 && chaveEvento != null && correlacaoId != null && ator != null
                && geracaoExecucao >= 0 && (executorId == null || geracaoExecucao > 0)
                && tipoEvento != null && posterior != null && resultado != null
                && ((tipoEvento == TipoEvento.ADMITIDA) == (anterior == null)));
        boolean falha = resultado == Resultado.RECUSADO || resultado == Resultado.INDETERMINADO;
        exigir(falha == (codigoFalha != null));

        this.operacaoId = operacaoId;
        this.chaveEvento = chaveEvento;
        this.correlacaoId = correlacaoId;
        this.tipoAtor = ator.tipo();
        this.atorUsuarioId = ator.usuarioId();
        this.atorServico = ator.servico();
        this.executorId = executorId;
        this.geracaoExecucao = geracaoExecucao;
        this.tipoEvento = tipoEvento;
        this.estadoAnterior = anterior == null ? null : anterior.estado();
        this.etapaAnterior = anterior == null ? null : anterior.etapa();
        this.estadoPosterior = posterior.estado();
        this.etapaPosterior = posterior.etapa();
        this.resultado = resultado;
        this.codigoFalha = codigoFalha;
        exigir(transicaoCompativel());
    }

    private boolean transicaoCompativel() {
        boolean executorPresente = executorId != null;
        boolean mesmaEtapa = etapaAnterior == etapaPosterior;
        boolean confirmado = resultado == Resultado.CONFIRMADO;
        return switch (tipoEvento) {
            case ADMITIDA -> tipoAtor == TipoAtor.USUARIO && geracaoExecucao == 0 && !executorPresente
                    && estadoPosterior == Estado.PENDENTE && etapaPosterior == Etapa.CRIAR_BANCO
                    && resultado == Resultado.REGISTRADO;
            case POSSE_ADQUIRIDA -> estadoAnterior == Estado.PENDENTE && estadoPosterior == Estado.EM_EXECUCAO
                    && mesmaEtapa && executorPresente && confirmado;
            case POSSE_RENOVADA -> duranteExecucao(mesmaEtapa) && executorPresente && confirmado;
            case EFEITO_SOLICITADO -> duranteExecucao(mesmaEtapa) && executorPresente
                    && resultado == Resultado.REGISTRADO;
            case EFEITO_OBSERVADO -> (estadoAnterior == Estado.EM_EXECUCAO
                    || estadoAnterior == Estado.REQUER_RECONCILIACAO)
                    && estadoAnterior == estadoPosterior && mesmaEtapa && resultado != Resultado.REGISTRADO;
            case ETAPA_AVANCADA -> estadoAnterior == Estado.EM_EXECUCAO && executorPresente
                    && confirmado && avancoCompativel();
            case FALHA_REGISTRADA -> (estadoAnterior == Estado.PENDENTE || estadoAnterior == Estado.EM_EXECUCAO)
                    && mesmaEtapa && (resultado == Resultado.RECUSADO && estadoPosterior == Estado.PENDENTE
                    || (resultado == Resultado.RECUSADO || resultado == Resultado.INDETERMINADO)
                        && estadoPosterior == Estado.REQUER_RECONCILIACAO);
            case POSSE_EXPIRADA -> estadoAnterior == Estado.EM_EXECUCAO
                    && estadoPosterior == Estado.REQUER_RECONCILIACAO && mesmaEtapa
                    && executorPresente && resultado == Resultado.INDETERMINADO
                    && codigoFalha == CodigoFalha.EFEITO_INDETERMINADO;
            case RETOMADA_AUTORIZADA -> tipoAtor == TipoAtor.USUARIO && estadoAnterior == Estado.REQUER_RECONCILIACAO
                    && estadoPosterior == Estado.PENDENTE && mesmaEtapa && confirmado;
            case ACEITE_CONFIRMADO -> estadoPosterior == Estado.PENDENTE && etapaPosterior == Etapa.PROVISIONAR_ADMIN
                    && confirmado && (estadoAnterior == Estado.AGUARDANDO_ACEITE
                        || etapaAnterior == Etapa.ENVIAR_CONVITE && (estadoAnterior == Estado.PENDENTE
                            || estadoAnterior == Estado.EM_EXECUCAO || estadoAnterior == Estado.REQUER_RECONCILIACAO));
            case CONCLUIDA -> estadoAnterior == Estado.EM_EXECUCAO && estadoPosterior == Estado.CONCLUIDA
                    && mesmaEtapa && executorPresente && confirmado;
            case CANCELADA -> tipoAtor == TipoAtor.USUARIO && estadoPosterior == Estado.CANCELADA
                    && mesmaEtapa && confirmado && (estadoAnterior == Estado.PENDENTE
                        || estadoAnterior == Estado.AGUARDANDO_ACEITE || estadoAnterior == Estado.REQUER_RECONCILIACAO);
        };
    }

    private boolean duranteExecucao(boolean mesmaEtapa) {
        return estadoAnterior == Estado.EM_EXECUCAO && estadoPosterior == Estado.EM_EXECUCAO && mesmaEtapa;
    }

    private boolean avancoCompativel() {
        if (etapaAnterior == Etapa.ENVIAR_CONVITE) {
            return estadoPosterior == Estado.AGUARDANDO_ACEITE && etapaPosterior == Etapa.AGUARDAR_ACEITE;
        }
        if (estadoPosterior != Estado.PENDENTE) {
            return false;
        }
        return switch (etapaAnterior) {
            case CRIAR_BANCO -> etapaPosterior == Etapa.PREPARAR_CREDENCIAIS;
            case PREPARAR_CREDENCIAIS -> etapaPosterior == Etapa.APLICAR_MIGRATIONS;
            case APLICAR_MIGRATIONS -> etapaPosterior == Etapa.PREPARAR_DADOS;
            case PREPARAR_DADOS -> etapaPosterior == Etapa.VALIDAR_PRE_CONVITE;
            case VALIDAR_PRE_CONVITE -> etapaPosterior == Etapa.REGISTRAR_CONVITE;
            case REGISTRAR_CONVITE -> etapaPosterior == Etapa.ENVIAR_CONVITE;
            case PROVISIONAR_ADMIN -> etapaPosterior == Etapa.VALIDAR_FINAL;
            case ENVIAR_CONVITE, AGUARDAR_ACEITE, VALIDAR_FINAL -> false;
        };
    }

    private static void exigir(boolean condicao) {
        if (!condicao) {
            throw new ValidacaoException("Evento de provisionamento invalido.");
        }
    }

    public record Ator(TipoAtor tipo, Long usuarioId, AtorServico servico) {
        public Ator {
            exigir((tipo == TipoAtor.USUARIO && usuarioId != null && usuarioId > 0 && servico == null)
                    || (tipo == TipoAtor.SERVICO && usuarioId == null && servico != null));
        }
    }

    public record Marco(Estado estado, Etapa etapa) {
        public Marco {
            exigir(estado != null && etapa != null
                    && (estado != Estado.AGUARDANDO_ACEITE || etapa == Etapa.AGUARDAR_ACEITE)
                    && (etapa != Etapa.AGUARDAR_ACEITE
                        || estado == Estado.AGUARDANDO_ACEITE || estado == Estado.CANCELADA)
                    && (estado != Estado.CONCLUIDA || etapa == Etapa.VALIDAR_FINAL));
        }
    }

    public enum TipoAtor {
        USUARIO, SERVICO
    }

    public enum AtorServico {
        COORDENADOR, RECUPERADOR, ONBOARDING
    }

    public enum ClassificacaoObservacao {
        AUSENTE_CONFIRMADO(Resultado.CONFIRMADO),
        PROPRIEDADE_CONFIRMADA(Resultado.CONFIRMADO),
        CONCLUIDO_CONFIRMADO(Resultado.CONFIRMADO),
        PARCIAL_CONFIRMADO(Resultado.CONFIRMADO),
        CONFLITO_DE_PROPRIEDADE(Resultado.RECUSADO),
        INDETERMINADO(Resultado.INDETERMINADO);

        private final Resultado resultado;

        ClassificacaoObservacao(Resultado resultado) {
            this.resultado = resultado;
        }
    }

    public enum TipoEvento {
        ADMITIDA, POSSE_ADQUIRIDA, POSSE_RENOVADA, EFEITO_SOLICITADO, EFEITO_OBSERVADO,
        ETAPA_AVANCADA, FALHA_REGISTRADA, POSSE_EXPIRADA, RETOMADA_AUTORIZADA, ACEITE_CONFIRMADO,
        CONCLUIDA, CANCELADA
    }

    public enum Resultado {
        REGISTRADO, CONFIRMADO, RECUSADO, INDETERMINADO
    }
}
