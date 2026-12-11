package com.empresa.erp.core.tenant.conexao;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.X509EncodedKeySpec;
import java.time.Instant;
import java.util.Base64;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import com.empresa.erp.domain.plataforma.tenant.provisionamento.EfeitosExternosProvisionamentoTenantPort.Identidade;
import com.empresa.erp.domain.plataforma.tenant.provisionamento.EfeitosExternosProvisionamentoTenantPort.EstadoEfeito;

import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Evidência publicada atomicamente pelo operador, fora do repositório, em
 * diretório administrado pelo sistema operacional. O registro não contém senhas.
 * O operador deve revogar a evidência antes de substituir qualquer recurso.
 */
public interface RegistroObservacaoProvisionamento {

    Optional<Evidencia> consultar(Identidade identidade);

    enum Comprovacao {
        INTENCAO, CRIACAO_CONFIRMADA, ADOCAO_CONFIRMADA
    }

    record Evidencia(long operacaoId, long tenantId, long localizacaoId, long servidorId,
            UUID servidorUuid, String banco, String referenciaObservador, String contaObservador,
            Comprovacao comprovacao, UUID recursoId, UUID chaveIntencao, long geracaoDespacho,
            Instant atestadoEm, Instant validoAte, Contas contas, Observacao observacao) {

        public Evidencia(long operacaoId, long tenantId, long localizacaoId, long servidorId,
                UUID servidorUuid, String banco, String referenciaObservador, String contaObservador,
                Comprovacao comprovacao, UUID recursoId, UUID chaveIntencao, long geracaoDespacho,
                Instant atestadoEm, Instant validoAte, Contas contas) {
            this(operacaoId, tenantId, localizacaoId, servidorId, servidorUuid, banco, referenciaObservador,
                    contaObservador, comprovacao, recursoId, chaveIntencao, geracaoDespacho, atestadoEm,
                    validoAte, contas, null);
        }

        public Evidencia {
            if (operacaoId <= 0 || tenantId <= 0 || localizacaoId <= 0 || servidorId <= 0
                    || servidorUuid == null || banco == null || !banco.matches("[a-z][a-z0-9_]{0,63}")
                    || referenciaObservador == null || !referenciaObservador.matches("[A-Za-z0-9._-]{1,100}")
                    || contaObservador == null || !contaObservador.matches("[A-Za-z0-9_.-]{1,32}@[A-Za-z0-9_.:%-]{1,255}")
                    || comprovacao == null || ((comprovacao != Comprovacao.INTENCAO) != (recursoId != null))
                    || (comprovacao != Comprovacao.INTENCAO
                        ? chaveIntencao == null || geracaoDespacho <= 0
                        : chaveIntencao != null || geracaoDespacho != 0)
                    || (comprovacao == Comprovacao.ADOCAO_CONFIRMADA
                        && (observacao == null || !"ADOCAO_MYSQL_DEV".equals(observacao.origem())
                            || !observacao.inventarioCompleto()
                            || observacao.resultado() != EstadoEfeito.CONCLUIDO_CONFIRMADO))
                    || atestadoEm == null || validoAte == null || !validoAte.isAfter(atestadoEm)) {
                throw new IllegalArgumentException("Evidencia de provisionamento invalida.");
            }
        }

        boolean corresponde(Identidade identidade, Instant agora) {
            return operacaoId == identidade.operacaoId() && tenantId == identidade.tenantId()
                    && localizacaoId == identidade.localizacaoId() && !agora.isBefore(atestadoEm)
                    && agora.isBefore(validoAte);
        }

        @Override
        public String toString() {
            return "EvidenciaProvisionamento[conteudo=REDACTED]";
        }
    }

    record Observacao(int versao, String origem, boolean inventarioCompleto, EstadoEfeito resultado, String manifestoSha256) {
        public Observacao {
            if (versao != 1 || origem == null || !origem.matches("[A-Za-z0-9._-]{1,100}")
                    || resultado == null || resultado == EstadoEfeito.CONFLITO_DE_PROPRIEDADE
                    || manifestoSha256 == null || !manifestoSha256.matches("[0-9a-f]{64}")) {
                throw new IllegalArgumentException("Observacao assinada invalida.");
            }
        }
    }

    record Conta(String referencia, String versao, String identidade) {
        public Conta {
            if (referencia == null || !referencia.matches("[A-Za-z0-9._:-]{1,100}")
                    || versao == null || !versao.matches("[A-Za-z0-9._-]{1,100}")
                    || identidade == null || !identidade.matches("[a-z][a-z0-9_]{0,31}@[A-Za-z0-9_.:-]{1,255}")) {
                throw new IllegalArgumentException("Conta de provisionamento invalida.");
            }
        }

        String usuario() {
            return identidade.substring(0, identidade.indexOf('@'));
        }

        @Override
        public String toString() {
            return "Conta[conteudo=REDACTED]";
        }
    }

    record Contas(UUID chave, long geracao, Instant atestado, Conta migration, Conta runtime) {
        public Contas {
            if (chave == null || geracao <= 0 || atestado == null || migration == null || runtime == null
                    || migration.usuario().equals(runtime.usuario()) || migration.referencia().equals(runtime.referencia())) {
                throw new IllegalArgumentException("Atestacao de contas invalida.");
            }
        }

        @Override
        public String toString() {
            return "Contas[conteudo=REDACTED]";
        }
    }

    interface ProvaAdocao extends RegistroObservacaoProvisionamento {
        Optional<String> digestFlyway(Identidade identidade);

        default Optional<String> digestFlyway(Identidade identidade, Evidencia esperada) {
            if (consultar(identidade).filter(esperada::equals).isEmpty()) {
                return Optional.empty();
            }
            return digestFlyway(identidade).filter(digest -> consultar(identidade).filter(esperada::equals).isPresent());
        }
    }

    final class ArquivoProtegido implements ProvaAdocao {

        static final int LIMITE_REGISTRO = 8 * 1024;
        private static final Set<String> CAMPOS = Set.of("operacaoId", "tenantId", "localizacaoId",
                "servidorId", "servidorUuid", "banco", "referenciaObservador", "contaObservador",
                "comprovacao", "recursoId", "chaveIntencao", "geracaoDespacho", "atestadoEm", "validoAte");
        static final JsonMapper JSON = JsonMapper.builder()
                .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
                .disable(StreamReadFeature.INCLUDE_SOURCE_IN_LOCATION)
                .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                .build();

        private final Path diretorio;

        private final PublicKey chavePublica;

        ArquivoProtegido(Path diretorio, String chavePublicaBase64) {
            conferirDiretorioExterno(diretorio);
            this.diretorio = diretorio;
            try {
                if (chavePublicaBase64 == null || chavePublicaBase64.length() > 128) {
                    throw indisponivel();
                }
                this.chavePublica = KeyFactory.getInstance("Ed25519").generatePublic(
                        new X509EncodedKeySpec(Base64.getDecoder().decode(chavePublicaBase64)));
            } catch (GeneralSecurityException | IllegalArgumentException falha) {
                throw indisponivel();
            }
        }

        @Override
        public Optional<Evidencia> consultar(Identidade identidade) {
            try {
                verificarDiretorioLeitura(diretorio);

                // O nome deriva apenas do ID numérico persistido.
                Path arquivo = diretorio.resolve(identidade.operacaoId() + ".json");
                byte[] dados = lerProtegido(arquivo, LIMITE_REGISTRO);
                byte[] assinatura = lerProtegido(diretorio.resolve(identidade.operacaoId() + ".sig"), 64);
                return verificar(dados, assinatura, chavePublica, identidade, Instant.now());
            } catch (java.nio.file.NoSuchFileException ausente) {
                return Optional.empty();
            } catch (IOException | GeneralSecurityException | RuntimeException falha) {
                throw indisponivel();
            }
        }

        @Override
        public Optional<String> digestFlyway(Identidade identidade) {
            var prova = consultar(identidade);
            if (prova.isEmpty() || prova.orElseThrow().comprovacao() != Comprovacao.ADOCAO_CONFIRMADA) {
                return Optional.empty();
            }
            return digestFlyway(identidade, prova.orElseThrow());
        }

        @Override
        public Optional<String> digestFlyway(Identidade identidade, Evidencia confirmada) {
            if (confirmada.observacao() == null || consultar(identidade).filter(confirmada::equals).isEmpty()) {
                return Optional.empty();
            }
            try {
                byte[] manifesto = lerProtegido(diretorio.resolve(
                        confirmada.observacao().manifestoSha256() + ".manifesto.json"), 1024 * 1024);
                return digestManifesto(confirmada, manifesto)
                        .filter(digest -> consultar(identidade).filter(confirmada::equals).isPresent());
            } catch (java.nio.file.NoSuchFileException ausente) {
                return Optional.empty();
            } catch (IOException | GeneralSecurityException | RuntimeException falha) {
                throw indisponivel();
            }
        }

        static Optional<String> digestManifesto(Evidencia prova, byte[] manifesto)
                throws GeneralSecurityException, IOException {
            if (prova.comprovacao() != Comprovacao.ADOCAO_CONFIRMADA || prova.observacao() == null
                    || !prova.observacao().inventarioCompleto() || manifesto.length == 0
                    || manifesto.length > 1024 * 1024) {
                return Optional.empty();
            }
            var sha256 = java.security.MessageDigest.getInstance("SHA-256");
            String hash = java.util.HexFormat.of().formatHex(sha256.digest(manifesto));
            if (!hash.equals(prova.observacao().manifestoSha256())) {
                return Optional.empty();
            }

            var inventario = JSON.readTree(manifesto);
            String digest = inventario.path("historicoFlywaySha256").asText("");
            if (!digest.matches("[0-9a-f]{64}")
                    || id(inventario, "operacaoId") != prova.operacaoId()
                    || id(inventario, "tenantId") != prova.tenantId()
                    || id(inventario, "localizacaoId") != prova.localizacaoId()
                    || id(inventario, "servidorId") != prova.servidorId()
                    || id(inventario, "geracaoDespacho") != prova.geracaoDespacho()
                    || !prova.chaveIntencao().toString().equals(texto(inventario, "chaveIntencao"))
                    || !prova.recursoId().toString().equals(texto(inventario, "recursoId"))
                    || !prova.servidorUuid().toString().equals(texto(inventario, "servidorUuid"))
                    || !prova.banco().equals(texto(inventario, "banco"))
                    || !prova.referenciaObservador().equals(texto(inventario, "referenciaObservador"))
                    || !prova.contaObservador().equals(texto(inventario, "contaObservador"))) {
                return Optional.empty();
            }
            return Optional.of(digest);
        }

        static Optional<Evidencia> verificar(byte[] dados, byte[] assinatura, PublicKey chavePublica,
                Identidade identidade, Instant agora) throws GeneralSecurityException, IOException {
            if (dados.length > LIMITE_REGISTRO) {
                throw indisponivel();
            }
            Signature verificador = Signature.getInstance("Ed25519");
            verificador.initVerify(chavePublica);
            verificador.update(dados);
            if (assinatura.length != 64 || !verificador.verify(assinatura)) {
                throw indisponivel();
            }
            JsonNode registro = JSON.readTree(dados);
            if (!registro.isObject() || !camposEsperados(registro)) {
                throw indisponivel();
            }
            var prova = new Evidencia(id(registro, "operacaoId"), id(registro, "tenantId"),
                    id(registro, "localizacaoId"), id(registro, "servidorId"),
                    UUID.fromString(texto(registro, "servidorUuid")), texto(registro, "banco"),
                    texto(registro, "referenciaObservador"), texto(registro, "contaObservador"),
                    Comprovacao.valueOf(texto(registro, "comprovacao")),
                    registro.get("recursoId").isNull() ? null : UUID.fromString(texto(registro, "recursoId")),
                    registro.get("chaveIntencao").isNull() ? null : UUID.fromString(texto(registro, "chaveIntencao")),
                    id(registro, "geracaoDespacho"), Instant.parse(texto(registro, "atestadoEm")), Instant.parse(texto(registro, "validoAte")), lerContas(registro.get("contas")), lerObservacao(registro.get("observacao")));
            return prova.corresponde(identidade, agora) ? Optional.of(prova) : Optional.empty();
        }

        private static boolean camposEsperados(JsonNode registro) {
            Set<String> campos = registro.properties().stream().map(java.util.Map.Entry::getKey)
                    .collect(Collectors.toSet());
            campos.remove("contas");
            campos.remove("observacao");
            return campos.equals(CAMPOS);
        }

        private static Observacao lerObservacao(JsonNode valor) {
            if (valor == null) {
                return null;
            }
            if (!valor.isObject() || valor.size() != 5 || valor.get("inventarioCompleto") == null
                    || !valor.get("inventarioCompleto").isBoolean()) {
                throw indisponivel();
            }
            return new Observacao(Math.toIntExact(id(valor, "versao")), texto(valor, "origem"),
                    valor.get("inventarioCompleto").asBoolean(),
                    EstadoEfeito.valueOf(texto(valor, "resultado")), texto(valor, "manifestoSha256"));
        }

        private static Contas lerContas(JsonNode valor) {
            if (valor == null || valor.isNull()) {
                return null;
            }
            if (!valor.isObject() || valor.size() != 5) {
                throw indisponivel();
            }
            return new Contas(UUID.fromString(texto(valor, "chave")), id(valor, "geracao"),
                    Instant.parse(texto(valor, "atestado")), lerConta(valor.get("migration")),
                    lerConta(valor.get("runtime")));
        }

        private static Conta lerConta(JsonNode valor) {
            if (valor == null || !valor.isObject() || valor.size() != 3) {
                throw indisponivel();
            }
            return new Conta(texto(valor, "referencia"), texto(valor, "versao"), texto(valor, "identidade"));
        }

        static void conferirDiretorioExterno(Path diretorio) {
            if (diretorio == null || !diretorio.isAbsolute() || !diretorio.equals(diretorio.normalize())
                    || diretorio.getParent() == null || diretorio.startsWith(Path.of("").toAbsolutePath())) {
                throw indisponivel();
            }
            try {
                verificarDiretorioLeitura(diretorio);
                for (Path pai = diretorio.getParent(); pai != null; pai = pai.getParent()) {
                    if (Files.isWritable(pai)) {
                        throw indisponivel();
                    }
                }
            } catch (IOException falha) {
                throw indisponivel();
            }
        }

        static void verificarDiretorioLeitura(Path diretorio) throws IOException {
            Path atual = diretorio.getRoot();
            for (Path parte : diretorio) {
                atual = atual.resolve(parte);
                verificarCaminho(atual, true);
            }
            if (Files.isWritable(diretorio)) {
                throw indisponivel();
            }
        }

        static byte[] lerProtegido(Path arquivo, int limite) throws IOException {
            verificarCaminho(arquivo, false);
            if (Files.isWritable(arquivo)) {
                throw indisponivel();
            }
            ByteBuffer buffer = ByteBuffer.allocate(limite + 1);
            try (var canal = Files.newByteChannel(arquivo,
                    Set.of(StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS))) {
                while (buffer.hasRemaining() && canal.read(buffer) >= 0) {
                    // Delimita o registro mesmo se o tamanho mudar durante a leitura.
                }
            }
            if (buffer.position() == 0 || buffer.position() > limite) {
                throw indisponivel();
            }
            return java.util.Arrays.copyOf(buffer.array(), buffer.position());
        }

        static void verificarCaminho(Path caminho, boolean diretorio) throws IOException {
            var atributos = Files.readAttributes(caminho, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
            if ((diretorio ? !atributos.isDirectory() : !atributos.isRegularFile())
                    || atributos.isOther() || atributos.isSymbolicLink() || !caminho.equals(caminho.toRealPath())) {
                throw indisponivel();
            }
        }

        private static long id(JsonNode registro, String campo) {
            JsonNode valor = registro.get(campo);
            if (valor == null || !valor.isIntegralNumber() || !valor.canConvertToLong()) {
                throw indisponivel();
            }
            return valor.longValue();
        }

        private static String texto(JsonNode registro, String campo) {
            JsonNode valor = registro.get(campo);
            if (valor == null || !valor.isString()) {
                throw indisponivel();
            }
            return valor.stringValue();
        }

        private static IllegalStateException indisponivel() {
            return new IllegalStateException("Registro de infraestrutura indisponivel ou invalido.");
        }
    }
}
