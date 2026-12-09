package com.empresa.erp.domain.plataforma.tenant.service;

import java.util.Objects;

import org.springframework.transaction.support.TransactionSynchronizationManager;

import com.empresa.erp.domain.plataforma.tenant.service.EvidenciaEncerramentoTenantPort.Alvo;
import com.empresa.erp.domain.plataforma.tenant.service.EvidenciaEncerramentoTenantPort.Tipo;

/** Coordena retiradas sem manter a transação central aberta durante a comunicação externa. */
public final class ExecutorRetiradaEncerramentoTenant {

    private final RegistroIntencoes registro;
    private final RetiradaIntegracao integracoes;
    private final RevogacaoAutorizacaoOperacional credenciais;

    public ExecutorRetiradaEncerramentoTenant(RegistroIntencoes registro, RetiradaIntegracao integracoes,
            RevogacaoAutorizacaoOperacional credenciais) {
        this.registro = Objects.requireNonNull(registro);
        this.integracoes = Objects.requireNonNull(integracoes);
        this.credenciais = Objects.requireNonNull(credenciais);
    }

    public Resultado executar(Alvo alvo, Tipo tipo, String referencia) {
        if (TransactionSynchronizationManager.isActualTransactionActive()
                || TransactionSynchronizationManager.isSynchronizationActive()) {
            throw new IllegalStateException("Retirada exige chamada fora de transacao.");
        }
        var recurso = new Recurso(alvo, tipo, referencia);
        Intencao intencao = registro.reservar(recurso);
        if (intencao == null || !recurso.equals(intencao.recurso()) || !registro.vigente(intencao)) {
            return Resultado.INELEGIVEL;
        }
        final Efeito efeito;
        try {
            efeito = Objects.requireNonNull(intencao.autorizaDespacho()
                    ? despachar(intencao) : observar(intencao));
        } catch (RuntimeException falhaExterna) {
            return registrar(intencao, new Efeito(Resultado.INDETERMINADO, null));
        }
        return registrar(intencao, efeito);
    }

    private Resultado registrar(Intencao intencao, Efeito efeito) {
        return registro.confirmar(intencao, efeito) ? efeito.resultado() : Resultado.RECONCILIACAO;
    }

    private Efeito despachar(Intencao intencao) {
        return switch (intencao.recurso().tipo()) {
            case INTEGRACAO -> integracoes.retirar(intencao);
            case CREDENCIAL -> credenciais.revogarAutorizacao(intencao);
        };
    }

    private Efeito observar(Intencao intencao) {
        return switch (intencao.recurso().tipo()) {
            case INTEGRACAO -> integracoes.observar(intencao);
            case CREDENCIAL -> credenciais.observar(intencao);
        };
    }

    public interface RegistroIntencoes {
        /**
         * Autentica o operador, confirma propriedade e decisão de retirada e persiste a intenção auditada.
         * Exatamente uma chamada recebe autorização de despacho. Reinício ou concorrência retornam a
         * mesma chave sem autorização de despacho. Identidades de recuperação e retenção são inelegíveis.
         */
        Intencao reservar(Recurso recurso);

        boolean vigente(Intencao intencao);

        /** Persiste o recibo e a auditoria somente para a corrente revisão e tentativa. */
        boolean confirmar(Intencao intencao, Efeito efeito);
    }

    /** O destino deve condicionar a retirada à chave e à revisão autorizadas, além da checagem central. */
    public interface RetiradaIntegracao {
        Efeito retirar(Intencao intencao);
        Efeito observar(Intencao intencao);
    }

    /**
     * Revoga somente a autorização operacional condicionada à chave e à revisão no destino.
     * A identidade, seus registros e segredos são preservados.
     */
    public interface RevogacaoAutorizacaoOperacional {
        Efeito revogarAutorizacao(Intencao intencao);
        Efeito observar(Intencao intencao);
    }

    public record Recurso(Alvo alvo, Tipo tipo, String referencia) {
        public Recurso {
            if (alvo == null || tipo == null || referencia == null || !referencia.matches("[A-Za-z0-9._:-]{1,128}")) {
                throw new IllegalArgumentException("Recurso de encerramento invalido.");
            }
        }
    }

    public record Intencao(Recurso recurso, java.util.UUID chave, boolean autorizaDespacho) {
        public Intencao {
            Objects.requireNonNull(recurso);
            Objects.requireNonNull(chave);
        }
    }

    public record Efeito(Resultado resultado, String recibo) {
        public Efeito {
            if (resultado == Resultado.CONFIRMADO ? recibo == null || !recibo.matches("[0-9a-f]{64}")
                    : resultado != Resultado.INDETERMINADO || recibo != null) {
                throw new IllegalArgumentException("Resultado de retirada invalido.");
            }
        }
    }

    public enum Resultado { CONFIRMADO, INDETERMINADO, RECONCILIACAO, INELEGIVEL, INDISPONIVEL }
}
