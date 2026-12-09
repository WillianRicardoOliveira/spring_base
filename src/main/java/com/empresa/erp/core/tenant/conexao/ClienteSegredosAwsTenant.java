package com.empresa.erp.core.tenant.conexao;

import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Pattern;

import com.empresa.erp.core.tenant.conexao.FonteCredenciaisTenantGerenciadasPort.Escopo;
import com.empresa.erp.core.tenant.conexao.FonteCredenciaisWorkload.Autorizacao;
import com.empresa.erp.core.tenant.conexao.FonteCredenciaisWorkload.Vigente;

import software.amazon.awssdk.services.secretsmanager.SecretsManagerClient;
import software.amazon.awssdk.services.secretsmanager.model.GetSecretValueRequest;
import software.amazon.awssdk.services.secretsmanager.model.GetSecretValueResponse;
import software.amazon.awssdk.services.secretsmanager.model.ResourceNotFoundException;
import software.amazon.awssdk.services.secretsmanager.model.SecretsManagerException;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

/** Resolve apenas vínculos configurados; não armazena versões autorizadas em cache. */
final class ClienteSegredosAwsTenant implements FonteCredenciaisWorkload.Cliente {

    private static final String ETAPA_ATIVA = "AWSCURRENT";
    private static final Pattern ARN = Pattern.compile(
            "arn:(aws|aws-cn|aws-us-gov):secretsmanager:([a-z0-9-]+):[0-9]{12}:secret:[A-Za-z0-9/_+=.@-]+-[A-Za-z0-9]{6}");
    private static final JsonMapper JSON = JsonMapper.builder()
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .disable(StreamReadFeature.INCLUDE_SOURCE_IN_LOCATION)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS).build();

    private final SecretsManagerClient sdk;
    private final Map<Chave, Vinculo> vinculos;

    ClienteSegredosAwsTenant(SecretsManagerClient sdk, String regiao, List<Vinculo> configurados) {
        this.sdk = Objects.requireNonNull(sdk);
        var indice = new HashMap<Chave, Vinculo>();
        var arns = new java.util.HashSet<String>();
        for (Vinculo vinculo : configurados) {
            var arn = ARN.matcher(vinculo.arn());
            if (!arn.matches() || !arn.group(2).equals(regiao) || !arns.add(vinculo.arn())
                    || indice.putIfAbsent(new Chave(vinculo.escopo(), vinculo.referencia()), vinculo) != null) {
                throw configuracaoInvalida();
            }
        }
        if (indice.isEmpty()) {
            throw configuracaoInvalida();
        }
        this.vinculos = Map.copyOf(indice);
    }

    @Override
    public Optional<Vigente> lerVigenteAutorizada(Escopo escopo, String referencia, long limiteNanoTime) {
        Vinculo vinculo = vinculos.get(new Chave(escopo, referencia));
        if (vinculo == null) {
            return Optional.empty();
        }
        return ler(vinculo, limiteNanoTime).map(resposta ->
                new Vigente(escopo, referencia, credencial(resposta.secretString(), vinculo.versao())));
    }

    @Override
    public Autorizacao confirmar(Escopo escopo, String referencia, String versao, long limiteNanoTime) {
        Vinculo vinculo = vinculos.get(new Chave(escopo, referencia));
        boolean permitida = vinculo != null && vinculo.versao().equals(versao) && ler(vinculo, limiteNanoTime).isPresent();
        return new Autorizacao(escopo, referencia, versao, permitida);
    }

    private Optional<GetSecretValueResponse> ler(Vinculo vinculo, long limite) {
        long restante = restante(limite);
        try {
            var resposta = sdk.getSecretValue(GetSecretValueRequest.builder()
                    .secretId(vinculo.arn()).versionId(vinculo.versao()).versionStage(ETAPA_ATIVA)
                    .overrideConfiguration(o -> o.apiCallTimeout(Duration.ofNanos(restante))
                            .apiCallAttemptTimeout(Duration.ofNanos(restante))).build());
            restante(limite);
            if (resposta == null || !vinculo.arn().equals(resposta.arn())
                    || !vinculo.versao().equals(resposta.versionId())) {
                throw indisponivel();
            }
            return resposta.versionStages().contains(ETAPA_ATIVA) ? Optional.of(resposta) : Optional.empty();
        } catch (ResourceNotFoundException ausente) {
            restante(limite);
            return Optional.empty();
        } catch (SecretsManagerException falha) {
            restante(limite);
            if (falha.statusCode() == 403 || (falha.awsErrorDetails() != null
                    && "AccessDeniedException".equals(falha.awsErrorDetails().errorCode()))) {
                return Optional.empty();
            }
            throw indisponivel();
        } catch (RuntimeException falha) {
            throw indisponivel();
        }
    }

    private static CredencialBancoTenant credencial(String json, String versao) {
        if (json == null || json.length() > 4096) {
            throw indisponivel();
        }
        try {
            var dados = JSON.readTree(json);
            if (!dados.isObject() || dados.size() != 2 || !dados.path("username").isString()
                    || !dados.path("password").isString()) {
                throw indisponivel();
            }
            return new CredencialBancoTenant(dados.path("username").asText(), dados.path("password").asText(), versao);
        } catch (RuntimeException falha) {
            throw indisponivel();
        }
    }

    private static long restante(long limite) {
        long nanos = limite - System.nanoTime();
        if (nanos <= 0 || Thread.currentThread().isInterrupted()) {
            throw indisponivel();
        }
        return nanos;
    }

    private static IllegalStateException indisponivel() {
        return new IllegalStateException("Fonte gerenciada de credenciais indisponível.");
    }

    private static IllegalArgumentException configuracaoInvalida() {
        return new IllegalArgumentException("Vínculos da fonte gerenciada inválidos.");
    }

    private record Chave(Escopo escopo, String referencia) {}

    record Vinculo(Escopo escopo, String referencia, String arn, String versao) {
        Vinculo {
            if (escopo == null || referencia == null || !referencia.matches("[A-Za-z0-9._-]{1,255}")
                    || arn == null || arn.length() > 2048 || versao == null || !versao.matches("[A-Za-z0-9_-]{32,64}")) {
                throw configuracaoInvalida();
            }
        }

        @Override
        public String toString() {
            return "Vinculo[conteudo=REDACTED]";
        }
    }
}
