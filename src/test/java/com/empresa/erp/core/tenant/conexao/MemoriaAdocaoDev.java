package com.empresa.erp.core.tenant.conexao;

import java.io.IOException;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.PublicKey;
import java.security.spec.X509EncodedKeySpec;
import java.time.Instant;
import java.util.Base64;
import java.util.Optional;

import com.empresa.erp.core.tenant.conexao.RegistroObservacaoProvisionamento.ArquivoProtegido;
import com.empresa.erp.core.tenant.conexao.RegistroObservacaoProvisionamento.Comprovacao;
import com.empresa.erp.core.tenant.conexao.RegistroObservacaoProvisionamento.Evidencia;
import com.empresa.erp.domain.plataforma.tenant.provisionamento.EfeitosExternosProvisionamentoTenantPort.Identidade;

import tools.jackson.databind.JsonNode;

/** Fonte efêmera registrada apenas pela composição local de adoção. Não recebe chaves privadas. */
final class MemoriaAdocaoDev implements RegistroObservacaoProvisionamento.ProvaAdocao {
    private final PublicKey chavePublica;
    private final java.util.concurrent.ConcurrentMap<Long, Verificada> evidencias =
            new java.util.concurrent.ConcurrentHashMap<>();

    public MemoriaAdocaoDev(String chavePublicaBase64) {
        try {
            if (chavePublicaBase64 == null || chavePublicaBase64.length() > 128) {
                throw invalida();
            }
            chavePublica = KeyFactory.getInstance("Ed25519").generatePublic(
                    new X509EncodedKeySpec(Base64.getDecoder().decode(chavePublicaBase64)));
        } catch (GeneralSecurityException | IllegalArgumentException falha) {
            throw invalida();
        }
    }

    public void receber(Identidade identidade, byte[] dados, byte[] assinatura, byte[] manifesto) {
        if (identidade == null || identidade.etapa() != com.empresa.erp.domain.plataforma.tenant.model
                .OperacaoProvisionamentoTenantModel.Etapa.CRIAR_BANCO
                || dados == null || dados.length == 0 || dados.length > ArquivoProtegido.LIMITE_REGISTRO
                || assinatura == null || assinatura.length != 64
                || manifesto == null || manifesto.length == 0 || manifesto.length > 1024 * 1024) {
            throw invalida();
        }
        byte[] documento = dados.clone();
        byte[] inventario = manifesto.clone();
        try {
            var prova = ArquivoProtegido.verificar(documento, assinatura.clone(), chavePublica,
                    identidade, Instant.now()).orElseThrow(MemoriaAdocaoDev::invalida);
            String banco = switch ((int) identidade.operacaoId()) {
                case 1 -> identidade.operacaoId() == 1 && identidade.tenantId() == 1
                        && identidade.localizacaoId() == 1 ? "erp_dpt_dev_a" : "";
                case 2 -> identidade.operacaoId() == 2 && identidade.tenantId() == 2
                        && identidade.localizacaoId() == 3 ? "erp_dpt_dev_b" : "";
                default -> "";
            };
            if (prova.comprovacao() != Comprovacao.ADOCAO_CONFIRMADA
                    || !banco.equals(prova.banco()) || prova.servidorId() != 1
                    || !ObservadorAdocaoBancoTenant.INSTANCIA.equals(prova.servidorUuid())
                    || !java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256")
                            .digest(inventario)).equals(prova.observacao().manifestoSha256())) {
                throw invalida();
            }
            JsonNode manifestoValidado = ArquivoProtegido.JSON.readTree(inventario);
            String digest = manifestoValidado.path("historicoFlywaySha256").asText();
            if (!digest.matches("[a-f0-9]{64}")
                    || manifestoValidado.path("operacaoId").asLong() != prova.operacaoId()
                    || manifestoValidado.path("tenantId").asLong() != prova.tenantId()
                    || manifestoValidado.path("localizacaoId").asLong() != prova.localizacaoId()
                    || manifestoValidado.path("servidorId").asLong() != prova.servidorId()
                    || manifestoValidado.path("geracaoDespacho").asLong() != prova.geracaoDespacho()
                    || !prova.chaveIntencao().toString().equals(manifestoValidado.path("chaveIntencao").asText())
                    || !prova.recursoId().toString().equals(manifestoValidado.path("recursoId").asText())
                    || !prova.servidorUuid().toString().equals(manifestoValidado.path("servidorUuid").asText())
                    || !prova.banco().equals(manifestoValidado.path("banco").asText())
                    || !prova.referenciaObservador().equals(manifestoValidado.path("referenciaObservador").asText())
                    || !prova.contaObservador().equals(manifestoValidado.path("contaObservador").asText())
                    || !"127.0.0.1".equals(manifestoValidado.path("endereco").asText())
                    || manifestoValidado.path("porta").asInt() != 63268) {
                throw invalida();
            }
            var verificada = new Verificada(prova, digest);
            var anterior = evidencias.putIfAbsent(identidade.operacaoId(), verificada);
            if (anterior != null && !anterior.equals(verificada)) {
                throw invalida();
            }
        } catch (GeneralSecurityException | IOException | RuntimeException falha) {
            throw invalida();
        }
    }

    @Override
    public Optional<Evidencia> consultar(Identidade identidade) {
        return consultarVerificada(identidade).map(Verificada::prova);
    }

    @Override
    public Optional<String> digestFlyway(Identidade identidade) {
        return consultarVerificada(identidade).map(Verificada::digestFlyway);
    }

    private Optional<Verificada> consultarVerificada(Identidade identidade) {
        if (identidade == null) {
            return Optional.empty();
        }
        Instant agora = Instant.now();
        return Optional.ofNullable(evidencias.get(identidade.operacaoId()))
                .filter(verificada -> verificada.prova().corresponde(identidade, agora));
    }

    private static IllegalArgumentException invalida() {
        return new IllegalArgumentException("Evidência de adoção em memória inválida.");
    }

    private record Verificada(Evidencia prova, String digestFlyway) {
    }
}

