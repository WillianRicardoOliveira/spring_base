package com.empresa.erp.domain.plataforma.tenant.service;

import java.time.Duration;
import java.time.LocalDateTime;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.empresa.erp.core.exception.ValidacaoException;
import com.empresa.erp.core.security.model.UsuarioAutenticado;
import com.empresa.erp.core.tenant.contexto.ContextoOrigemPersistencia;
import com.empresa.erp.core.tenant.contexto.ContextoOrigemPersistencia.Origem;
import com.empresa.erp.domain.base.model.StatusEnum;
import com.empresa.erp.domain.plataforma.tenant.model.OperacaoProvisionamentoTenantModel.Etapa;
import com.empresa.erp.domain.plataforma.tenant.provisionamento.EfeitosExternosProvisionamentoTenantPort;
import com.empresa.erp.domain.plataforma.tenant.provisionamento.EfeitosExternosProvisionamentoTenantPort.EstadoEfeito;
import com.empresa.erp.domain.plataforma.tenant.provisionamento.EfeitosExternosProvisionamentoTenantPort.Identidade;
import com.empresa.erp.domain.plataforma.tenant.repository.OperacaoProvisionamentoTenantPlataformaRepository;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;

/**
 * Reconciliação manual da plataforma. A inspeção do destino é somente leitura
 * e ocorre entre a leitura central e a transição condicional de retomada.
 */
@Service
public class ReconciliacaoProvisionamentoTenantService {

    public static final String AUTORIDADE_RECONCILIACAO = "PLATAFORMA_TENANT_RECONCILIAR";

    private final ContextoOrigemPersistencia contextoOrigem;
    private final OperacaoProvisionamentoTenantPlataformaRepository operacoes;
    private final ObjectProvider<EfeitosExternosProvisionamentoTenantPort> efeitos;
    private final TransactionTemplate leituraCentral;

    @PersistenceContext(unitName = "plataforma")
    private EntityManager entityManager;

    public ReconciliacaoProvisionamentoTenantService(ContextoOrigemPersistencia contextoOrigem,
            OperacaoProvisionamentoTenantPlataformaRepository operacoes,
            ObjectProvider<EfeitosExternosProvisionamentoTenantPort> efeitos,
            @Qualifier("plataformaTransactionManager") PlatformTransactionManager plataforma) {
        this.contextoOrigem = contextoOrigem;
        this.operacoes = operacoes;
        this.efeitos = efeitos;
        leituraCentral = new TransactionTemplate(plataforma);
        leituraCentral.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        leituraCentral.setReadOnly(true);
    }

    OperacaoProvisionamentoTenantPlataformaRepository.IntencaoEfeito retomarAdocaoDev(
            EntityManager sessao, long operacaoId) {
        if (operacaoId != 1 && operacaoId != 2) {
            throw new ValidacaoException("Operação de adoção de desenvolvimento inválida.");
        }
        long ator = OperadorCatalogoTenant.exigir(contextoOrigem, sessao, AUTORIDADE_RECONCILIACAO);
        return operacoes.retomarEReservarAdocaoDev(sessao, operacaoId, ator);
    }

    public Resultado reconciliarERetomar(long tenantId, long operacaoId, long geracaoEsperada, int prazoObservacaoMillis, int novoPrazoMillis) {
        long interventor = interventorAutorizado();
        if (tenantId <= 0 || operacaoId <= 0 || geracaoEsperada < 0 || prazoObservacaoMillis <= 0 || novoPrazoMillis <= 0) {
            throw new ValidacaoException("Dados de reconciliacao de provisionamento invalidos.");
        }
        if (TransactionSynchronizationManager.isActualTransactionActive()
                || TransactionSynchronizationManager.isSynchronizationActive()) {
            throw new IllegalStateException("A reconciliacao exige uma chamada sem transacao externa.");
        }
        var porta = efeitos.getIfAvailable();
        if (porta == null) {
            throw new IllegalStateException("Fonte de evidencias de provisionamento indisponivel.");
        }

        Revisao revisao = leituraCentral.execute(status -> carregarRevisao(tenantId, operacaoId, interventor));
        if (revisao == null || revisao.geracao() != geracaoEsperada) {
            return Resultado.OPERACAO_INDISPONIVEL;
        }

        var modalidade = operacoes.consultarModalidade(revisao.identidade());
        if (modalidade.isEmpty()) {
            return Resultado.EVIDENCIA_INSUFICIENTE;
        }

        // Antes da primeira reserva, a etapa de adoção apenas observa e não produz efeitos externos.
        if (modalidade.orElseThrow() == OperacaoProvisionamentoTenantPlataformaRepository.Modalidade.ADOCAO
                && revisao.identidade().etapa() == Etapa.CRIAR_BANCO
                && operacoes.consultarIntencaoEfeito(revisao.identidade()).isEmpty()) {
            return operacoes.retomarAposReconciliacaoConfirmada(operacaoId, revisao.identidade().etapa(),
                    revisao.geracao(), revisao.atualizadoUtc(), interventor, novoPrazoMillis)
                    ? Resultado.RETOMADA : Resultado.OPERACAO_INDISPONIVEL;
        }

        EstadoEfeito evidencia;
        try {
            evidencia = porta.observar(revisao.identidade(), Duration.ofMillis(prazoObservacaoMillis));
        } catch (RuntimeException falha) {
            return Resultado.EVIDENCIA_INSUFICIENTE;
        }
        if (evidencia != EstadoEfeito.CONCLUIDO_CONFIRMADO
                && (evidencia != EstadoEfeito.AUSENTE_CONFIRMADO
                    || modalidade.orElseThrow().bloqueiaDespacho(revisao.identidade().etapa()))) {
            return Resultado.EVIDENCIA_INSUFICIENTE;
        }

        // Uma nova execução volta a conferir o destino antes de qualquer efeito.
        return operacoes.retomarAposReconciliacaoConfirmada(operacaoId, revisao.identidade().etapa(),
                revisao.geracao(), revisao.atualizadoUtc(), interventor, novoPrazoMillis)
                ? Resultado.RETOMADA : Resultado.OPERACAO_INDISPONIVEL;
    }

    private Revisao carregarRevisao(long tenantId, long id, long interventor) {
        Object[] linha = (Object[]) entityManager.createNativeQuery("""
                        SELECT operacao.tenant_id, operacao.localizacao_id, operacao.etapa,
                               operacao.geracao_execucao, CAST(operacao.atualizado_em AS CHAR)
                        FROM tenant_provisionamento_operacao operacao
                        JOIN usuario ON usuario.id = :interventor AND usuario.status = :ativo
                        WHERE operacao.id = :id AND operacao.tenant_id = :tenantId AND operacao.estado = 'REQUER_RECONCILIACAO'
                        """)
                .setParameter("id", id)
                .setParameter("tenantId", tenantId)
                .setParameter("interventor", interventor)
                .setParameter("ativo", StatusEnum.ATIVO.ordinal())
                .getSingleResultOrNull();
        if (linha == null) {
            return null;
        }
        var identidade = new Identidade(id, ((Number) linha[0]).longValue(),
                ((Number) linha[1]).longValue(), Etapa.valueOf((String) linha[2]));
        return new Revisao(identidade, ((Number) linha[3]).longValue(),
                LocalDateTime.parse(((String) linha[4]).replace(' ', 'T')));
    }

    private long interventorAutorizado() {
        var autenticacao = SecurityContextHolder.getContext().getAuthentication();
        if (autenticacao == null || !autenticacao.isAuthenticated()
                || !(autenticacao.getPrincipal() instanceof UsuarioAutenticado usuario)
                || usuario.getId() == null || usuario.getId() <= 0 || !usuario.isEnabled()
                || contextoOrigem.getOrigem() != Origem.PLATAFORMA
                || autenticacao.getAuthorities().stream()
                        .noneMatch(autoridade -> AUTORIDADE_RECONCILIACAO.equals(autoridade.getAuthority()))) {
            throw new AccessDeniedException("Interventor nao autorizado para reconciliacao.");
        }
        return usuario.getId();
    }

    private record Revisao(Identidade identidade, long geracao, LocalDateTime atualizadoUtc) {
    }

    public enum Resultado {
        RETOMADA, EVIDENCIA_INSUFICIENTE, OPERACAO_INDISPONIVEL
    }
}
