package com.empresa.erp.core.tenant.conexao;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Limita e valida o envelope antes de delegar ao contrato comprovado do binário. */
public final class CoberturaChecksumsMySqlShellTenant implements AdaptadorMySqlShellTenant.Cobertura {
    private static final int LIMITE = 8 * 1024 * 1024;
    private static final JsonMapper JSON = JsonMapper.builder()
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .disable(StreamReadFeature.INCLUDE_SOURCE_IN_LOCATION)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .build();
    private final ContratoVersao contrato;

    public CoberturaChecksumsMySqlShellTenant(String versao, String sha256, ContratoVersao contrato) {
        this.contrato = Objects.requireNonNull(contrato);
        if (versao == null || !versao.matches("[0-9]+\\.[0-9]+\\.[0-9]+")
                || sha256 == null || !sha256.matches("[0-9a-f]{64}")
                || !versao.equals(contrato.versao()) || !sha256.equals(contrato.binarioSha256())) {
            throw new IllegalArgumentException("Contrato nativo sem correspondencia com o binario autorizado.");
        }
    }

    @Override
    public Set<String> ler(Path metadado, String schema, long prazo) throws IOException {
        CompromissoConteudoMySql.exigirPrazo(prazo);
        if (metadado == null || schema == null || !schema.matches("[a-z0-9_]{1,64}")
                || !metadado.isAbsolute() || !metadado.equals(metadado.toRealPath())
                || !"@.checksums.json".equals(metadado.getFileName().toString())
                || !Files.isRegularFile(metadado, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Metadado nativo invalido.");
        }
        try (var entrada = Files.newInputStream(metadado, LinkOption.NOFOLLOW_LINKS)) {
            byte[] bytes = entrada.readNBytes(LIMITE + 1);
            CompromissoConteudoMySql.exigirPrazo(prazo);
            if (bytes.length == 0 || bytes.length > LIMITE) {
                throw new IOException("Tamanho de metadado nativo invalido.");
            }
            JsonNode objeto = JSON.readTree(bytes);
            if (objeto == null || !objeto.isObject()) {
                throw new IOException("Envelope de metadado nativo invalido.");
            }
            var observado = contrato.decodificar(objeto, prazo);
            var esperado = contrato.inventarioAutenticado(metadado.getParent(), schema, prazo);
            CompromissoConteudoMySql.exigirPrazo(prazo);
            if (observado == null || esperado == null || !schema.equals(observado.schema())
                    || !observado.segmentosPorTabela().equals(esperado)) {
                throw new IOException("Cobertura de checksums incompleta ou divergente.");
            }
            return observado.segmentosPorTabela().keySet();
        } catch (RuntimeException falha) {
            throw new IOException("Metadado de checksums invalido.");
        }
    }

    /** Implementação admitida somente após validação com exemplar nativo vinculado ao binário. */
    public interface ContratoVersao {
        String versao();
        String binarioSha256();
        CoberturaNativa decodificar(JsonNode metadado, long prazo) throws IOException;
        /** Inventário independente do arquivo de checksums, vinculado ao dump concluído. */
        Map<String, Set<String>> inventarioAutenticado(Path dump, String schema, long prazo) throws IOException;
    }

    /** Formato nativo observado no binário 8.4.10 autorizado, sem particionamento ou chunking. */
    public static final class Shell8410 implements ContratoVersao {
        private static final String BINARIO = "ae3c4485244c93173210f2148ccaccae59bf6ff7761b1d2ab384ca9287b759ef";

        @Override public String versao() { return "8.4.10"; }
        @Override public String binarioSha256() { return BINARIO; }

        @Override
        public CoberturaNativa decodificar(JsonNode metadado, long prazo) throws IOException {
            exigirCampos(metadado, Set.of("config", "data"));
            JsonNode config = metadado.path("config");
            exigirCampos(config, Set.of("version", "algorithm", "hash"));
            if (!"1.0.0".equals(config.path("version").asText())
                    || !"bit_xor".equals(config.path("algorithm").asText())
                    || !"sha256".equals(config.path("hash").asText())) {
                throw invalido();
            }
            var schemas = metadado.path("data").properties().iterator();
            if (!metadado.path("data").isObject() || !schemas.hasNext()) {
                throw invalido();
            }
            var schema = schemas.next();
            if (schemas.hasNext() || !schema.getValue().isObject()) {
                throw invalido();
            }
            Map<String, Set<String>> tabelas = new java.util.HashMap<>();
            for (var tabela : schema.getValue().properties()) {
                CompromissoConteudoMySql.exigirPrazo(prazo);
                JsonNode item = tabela.getValue();
                exigirCampos(item, Set.of("columns", "indexColumns", "partitions"));
                Set<String> colunas = nomes(item.path("columns"));
                if (!colunas.containsAll(nomes(item.path("indexColumns")))) {
                    throw invalido();
                }
                JsonNode particoes = item.path("partitions");
                exigirCampos(particoes, Set.of(""));
                JsonNode chunks = particoes.path("");
                exigirCampos(chunks, Set.of("-1"));
                JsonNode chunk = chunks.path("-1");
                exigirCampos(chunk, Set.of("checksum", "count"));
                var hash = chunk.path("checksum");
                long linhas = contagem(chunk.path("count"));
                if (!hash.isTextual() || !hash.asText().matches("[0-9A-F]{64}")
                        || (linhas == 0 && !hash.asText().equals("0".repeat(64)))) {
                    throw invalido();
                }
                tabelas.put(tabela.getKey(), Set.of("-1:" + linhas));
            }
            return new CoberturaNativa(schema.getKey(), tabelas);
        }

        @Override
        public Map<String, Set<String>> inventarioAutenticado(Path dump, String schema, long prazo) throws IOException {
            JsonNode cabecalho = lerObjeto(dump.resolve("@.json"), prazo);
            JsonNode opcoes = cabecalho.path("options");
            if (!"2.0.1".equals(cabecalho.path("version").asText())
                    || !"dumpSchemas".equals(cabecalho.path("origin").asText())
                    || !nomes(cabecalho.path("schemas")).equals(Set.of(schema))
                    || !cabecalho.path("consistent").isBoolean() || !cabecalho.path("consistent").asBoolean()
                    || !cabecalho.path("checksum").isBoolean() || !cabecalho.path("checksum").asBoolean()
                    || !opcoes.path("chunking").isBoolean() || opcoes.path("chunking").asBoolean()) {
                throw invalido();
            }
            JsonNode esquema = lerObjeto(dump.resolve(schema + ".json"), prazo);
            if (!schema.equals(esquema.path("schema").asText()) || !esquema.path("includesData").asBoolean(false)) {
                throw invalido();
            }
            Set<String> tabelas = nomes(esquema.path("tables"));
            JsonNode fim = lerObjeto(dump.resolve("@.done.json"), prazo);
            JsonNode linhas = fim.path("tableRows");
            exigirCampos(linhas, Set.of(schema));
            exigirCampos(linhas.path(schema), tabelas);
            Map<String, Set<String>> inventario = new java.util.HashMap<>();
            for (String tabela : tabelas) {
                CompromissoConteudoMySql.exigirPrazo(prazo);
                inventario.put(tabela, Set.of("-1:" + contagem(linhas.path(schema).path(tabela))));
            }
            return inventario;
        }

        private static JsonNode lerObjeto(Path caminho, long prazo) throws IOException {
            if (!Files.isRegularFile(caminho, LinkOption.NOFOLLOW_LINKS)
                    || !caminho.equals(caminho.toRealPath())) {
                throw invalido();
            }
            try (var entrada = Files.newInputStream(caminho, LinkOption.NOFOLLOW_LINKS)) {
                byte[] bytes = entrada.readNBytes(LIMITE + 1);
                CompromissoConteudoMySql.exigirPrazo(prazo);
                if (bytes.length == 0 || bytes.length > LIMITE) {
                    throw invalido();
                }
                JsonNode objeto = JSON.readTree(bytes);
                if (objeto == null || !objeto.isObject()) {
                    throw invalido();
                }
                return objeto;
            }
        }

        private static Set<String> nomes(JsonNode array) throws IOException {
            if (!array.isArray() || array.isEmpty()) {
                throw invalido();
            }
            Set<String> nomes = new java.util.HashSet<>();
            for (JsonNode item : array) {
                if (!item.isTextual() || !item.asText().matches("[a-z0-9_]{1,64}") || !nomes.add(item.asText())) {
                    throw invalido();
                }
            }
            return nomes;
        }

        private static long contagem(JsonNode valor) throws IOException {
            if (!valor.isIntegralNumber() || !valor.canConvertToLong() || valor.longValue() < 0) {
                throw invalido();
            }
            return valor.longValue();
        }

        private static void exigirCampos(JsonNode objeto, Set<String> esperados) throws IOException {
            if (!objeto.isObject() || !objeto.propertyNames().equals(esperados)) {
                throw invalido();
            }
        }

        private static IOException invalido() {
            return new IOException("Formato ou inventario de checksums nao autorizado.");
        }
    }

    public record CoberturaNativa(String schema, Map<String, Set<String>> segmentosPorTabela) {
        public CoberturaNativa {
            if (schema == null || !schema.matches("[a-z0-9_]{1,64}") || segmentosPorTabela.isEmpty()) {
                throw new IllegalArgumentException("Cobertura nativa vazia.");
            }
            var copia = new java.util.HashMap<String, Set<String>>();
            for (var tabela : segmentosPorTabela.entrySet()) {
                var segmentos = Set.copyOf(tabela.getValue());
                if (!tabela.getKey().matches("[a-z0-9_]{1,64}") || segmentos.isEmpty()
                        || segmentos.stream().anyMatch(String::isBlank)) {
                    throw new IllegalArgumentException("Segmento nativo invalido.");
                }
                copia.put(tabela.getKey(), segmentos);
            }
            segmentosPorTabela = Map.copyOf(copia);
        }
    }
}
