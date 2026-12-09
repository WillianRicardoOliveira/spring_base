package com.empresa.erp.domain.plataforma.tenant.provisionamento;

import java.time.Duration;
import java.util.Objects;

import com.empresa.erp.domain.plataforma.tenant.model.OperacaoProvisionamentoTenantModel.Etapa;
import com.empresa.erp.domain.plataforma.tenant.model.OperacaoProvisionamentoTenantModel.Posse;

/**
 * Porta interna para observar e executar uma etapa no destino autorizado.
 *
 * <p>O adaptador só usa a localização validada pelo catálogo e pela política
 * de destino. A identidade identifica a etapa entre retomadas e não contém
 * credenciais, endereço fornecido pelo cliente ou dados do convite.
 * A identidade de infraestrutura usada para provisionar fica restrita ao
 * adaptador e separada das credenciais de runtime do tenant.</p>
 *
 * <p>As chamadas ocorrem fora das transações centrais, com prazo total finito.
 * Nenhuma implementação pode excluir, recriar ou reparar automaticamente um
 * recurso de estado ou propriedade desconhecidos.</p>
 */
public interface EfeitosExternosProvisionamentoTenantPort {

    /**
     * Observação sem mutações, permitida para reconciliar uma posse expirada.
     * Nome coincidente ou mera existência de uma credencial não comprova
     * propriedade. A evidência deve vincular o recurso à identidade persistida.
     */
    EstadoEfeito observar(Identidade identidade, Duration prazo);

    /**
     * Observação do executor vinculada à sua posse, inclusive para auditoria.
     */
    default EstadoEfeito observar(Comando comando) {
        return observar(comando.identidade(), comando.prazo());
    }

    /**
     * Executa a etapa de forma idempotente para a identidade persistida.
     *
     * <p>O chamador revalida a posse imediatamente antes do despacho. O
     * adaptador revalida o destino e o estado dos recursos antes da mutação.
     * Só pode agir diante de ausência confirmada ou de efeito atribuído à
     * operação que possa continuar com segurança. Se o destino não permitir
     * impedir um conflito com uma execução anterior ainda em andamento,
     * devolve INDETERMINADO e não repete o efeito.</p>
     *
     * <p>A resposta descreve o efeito externo. O checkpoint central ainda
     * precisa de atualização condicional pela posse vigente.</p>
     */
    EstadoEfeito executar(Comando comando);

    record Identidade(long operacaoId, long tenantId, long localizacaoId, Etapa etapa) {
        public Identidade {
            if (operacaoId <= 0 || tenantId <= 0 || localizacaoId <= 0
                    || etapa == null || etapa == Etapa.AGUARDAR_ACEITE) {
                throw new IllegalArgumentException("Identidade do efeito de provisionamento invalida.");
            }
        }
    }

    record Comando(Identidade identidade, Posse posse, Duration prazo) {
        public Comando {
            Objects.requireNonNull(identidade, "Identidade do efeito obrigatoria.");
            Objects.requireNonNull(posse, "Posse da execucao obrigatoria.");
            if (posse.operacaoId() != identidade.operacaoId() || posse.etapa() != identidade.etapa()
                    || posse.executorId() == null || posse.geracao() <= 0
                    || prazo == null || prazo.isZero() || prazo.isNegative()) {
                throw new IllegalArgumentException("Comando de efeito de provisionamento invalido.");
            }
        }
    }

    enum EstadoEfeito {
        AUSENTE_CONFIRMADO,
        PROPRIEDADE_CONFIRMADA,
        PARCIAL_CONFIRMADO,
        CONCLUIDO_CONFIRMADO,
        CONFLITO_DE_PROPRIEDADE,
        INDETERMINADO
    }
}
