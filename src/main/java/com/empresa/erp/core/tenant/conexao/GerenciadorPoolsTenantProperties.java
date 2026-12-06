package com.empresa.erp.core.tenant.conexao;

import java.time.Duration;
import java.time.temporal.ChronoUnit;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.convert.DurationUnit;
import org.springframework.validation.annotation.Validated;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

/**
 * Define limites e prazos externalizados para o gerenciamento dos pools
 * empresariais.
 *
 * <p>O limite por tenant é agregado entre todos os pools do tenant. O tamanho
 * definido em {@link ConfiguradorPoolTenant.Parametros#tamanhoMaximoPool()}
 * limita cada pool individualmente. Durante uma rotação, as capacidades dos
 * pools candidato, ativo e em drenagem permanecem reservadas até o fechamento
 * efetivo.</p>
 *
 * <p>Durações numéricas usam milissegundos como unidade explicitamente
 * declarada; formatos com unidade e ISO-8601 também são aceitos.</p>
 * <p>Nenhum valor operacional possui padrão implícito. A retenção igual a zero
 * torna o pool ocioso elegível para fechamento na próxima verificação.</p>
 *
 * @param limiteConexoesInstancia limite agregado de conexões da instância.
 * @param limiteConexoesServidor limite agregado de conexões por servidor.
 * @param limiteConexoesPorTenant limite agregado de conexões por tenant,
 *        incluindo gerações de pool em coexistência.
 * @param limiteQuantidadePools quantidade máxima de pools candidatos, ativos
 *        e em drenagem.
 * @param limiteCriacoesSimultaneas quantidade máxima de criações concorrentes.
 * @param limiteEncerramentosSimultaneos quantidade máxima de encerramentos
 *        concorrentes, limitada à quantidade máxima de pools.
 * @param intervaloVerificacaoPoolsOciosos intervalo entre as verificações de
 *        retenção.
 * @param retencaoPoolOcioso tempo de retenção de um pool ocioso.
 * @param prazoDrenagem prazo para aguardar a devolução de conexões durante a
 *        drenagem.
 * @param prazoEncerramento prazo máximo configurado para o encerramento
 *        ordenado dos pools.
 * @param parametrosPool parâmetros HikariCP, JDBC e TLS já definidos pelo
 *        configurador de pools.
 */
@ConfigurationProperties(prefix = "app.tenant.pools")
@Validated
public record GerenciadorPoolsTenantProperties(
        @NotNull
        @Positive
        Long limiteConexoesInstancia,

        @NotNull
        @Positive
        Long limiteConexoesServidor,

        @NotNull
        @Positive
        Long limiteConexoesPorTenant,

        @NotNull
        @Positive
        Integer limiteQuantidadePools,

        @NotNull
        @Positive
        Integer limiteCriacoesSimultaneas,

        @NotNull
        @Positive
        Integer limiteEncerramentosSimultaneos,

        @NotNull
        @DurationUnit(ChronoUnit.MILLIS)
        Duration intervaloVerificacaoPoolsOciosos,

        @NotNull
        @DurationUnit(ChronoUnit.MILLIS)
        Duration retencaoPoolOcioso,

        @NotNull
        @DurationUnit(ChronoUnit.MILLIS)
        Duration prazoDrenagem,

        @NotNull
        @DurationUnit(ChronoUnit.MILLIS)
        Duration prazoEncerramento,

        @NotNull
        @Valid
        ConfiguradorPoolTenant.Parametros parametrosPool
) {
    /**
     * Valida relações entre limites e a precisão das durações configuradas.
     *
     * @throws IllegalArgumentException Se os limites forem incompatíveis ou
     *         uma duração não puder ser representada em nanossegundos.
     */
    public GerenciadorPoolsTenantProperties {
        if (limiteEncerramentosSimultaneos == null
                || limiteEncerramentosSimultaneos <= 0) {
            throw new IllegalArgumentException(
                    "O limite de encerramentos simultâneos deve ser positivo."
            );
        }
        if (limiteQuantidadePools != null
                && limiteEncerramentosSimultaneos > limiteQuantidadePools) {
            throw new IllegalArgumentException(
                    "O limite de encerramentos simultâneos excede a quantidade máxima de pools."
            );
        }

        validarDuracao(
                intervaloVerificacaoPoolsOciosos,
                "intervaloVerificacaoPoolsOciosos",
                false
        );
        validarDuracao(
                retencaoPoolOcioso,
                "retencaoPoolOcioso",
                true
        );
        validarDuracao(prazoDrenagem, "prazoDrenagem", false);
        validarDuracao(prazoEncerramento, "prazoEncerramento", false);

        validarRelacoesDosLimites(
                limiteConexoesInstancia,
                limiteConexoesServidor,
                limiteConexoesPorTenant,
                limiteQuantidadePools,
                limiteCriacoesSimultaneas,
                prazoDrenagem,
                prazoEncerramento,
                parametrosPool
        );
    }

    private static void validarDuracao(
            Duration duracao,
            String propriedade,
            boolean zeroPermitido
    ) {
        if (duracao == null) {
            return;
        }

        if (duracao.isNegative()
                || (!zeroPermitido && duracao.isZero())) {
            throw new IllegalArgumentException(
                    "A duração configurada para "
                            + propriedade
                            + " é inválida."
            );
        }

        try {
            duracao.toNanos();
        } catch (ArithmeticException excecao) {
            throw new IllegalArgumentException(
                    "A duração configurada para "
                            + propriedade
                            + " excede a precisão suportada."
            );
        }
    }

    private static void validarRelacoesDosLimites(
            Long limiteConexoesInstancia,
            Long limiteConexoesServidor,
            Long limiteConexoesPorTenant,
            Integer limiteQuantidadePools,
            Integer limiteCriacoesSimultaneas,
            Duration prazoDrenagem,
            Duration prazoEncerramento,
            ConfiguradorPoolTenant.Parametros parametrosPool
    ) {
        if (limiteConexoesServidor != null
                && limiteConexoesInstancia != null
                && limiteConexoesServidor > limiteConexoesInstancia) {
            throw new IllegalArgumentException(
                    "O limite por servidor excede o limite da instância."
            );
        }

        if (limiteConexoesPorTenant != null
                && limiteConexoesServidor != null
                && limiteConexoesPorTenant > limiteConexoesServidor) {
            throw new IllegalArgumentException(
                    "O limite por tenant excede o limite por servidor."
            );
        }

        if (limiteQuantidadePools != null
                && limiteQuantidadePools < 2) {
            throw new IllegalArgumentException(
                    "A quantidade máxima de pools deve permitir "
                            + "a coexistência durante uma rotação."
            );
        }

        if (limiteCriacoesSimultaneas != null
                && limiteQuantidadePools != null
                && limiteCriacoesSimultaneas > limiteQuantidadePools) {
            throw new IllegalArgumentException(
                    "O limite de criações simultâneas excede "
                            + "a quantidade máxima de pools."
            );
        }

        if (parametrosPool != null
                && limiteConexoesPorTenant != null) {
            long capacidadeMinimaParaRotacao =
                    2L * parametrosPool.tamanhoMaximoPool();

            if (limiteConexoesPorTenant
                    < capacidadeMinimaParaRotacao) {
                throw new IllegalArgumentException(
                        "O limite por tenant não comporta a coexistência "
                                + "de dois pools durante a rotação."
                );
            }
        }

        if (prazoDrenagem != null
                && prazoEncerramento != null
                && prazoEncerramento.compareTo(prazoDrenagem) < 0) {
            throw new IllegalArgumentException(
                    "O prazo de encerramento é inferior ao prazo de drenagem."
            );
        }
    }

    /**
     * Retorna uma representação que não expõe configurações operacionais.
     *
     * @return Representação redigida das propriedades.
     */
    @Override
    public String toString() {
        return "GerenciadorPoolsTenantProperties[configuracao=REDACTED]";
    }
}
