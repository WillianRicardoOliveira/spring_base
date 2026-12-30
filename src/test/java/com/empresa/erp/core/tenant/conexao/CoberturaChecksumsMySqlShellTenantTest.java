package com.empresa.erp.core.tenant.conexao;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.empresa.erp.core.tenant.conexao.CoberturaChecksumsMySqlShellTenant.ContratoVersao;
import com.empresa.erp.core.tenant.conexao.CoberturaChecksumsMySqlShellTenant.CoberturaNativa;
import tools.jackson.databind.JsonNode;

class CoberturaChecksumsMySqlShellTenantTest {
    private static final String BINARIO = "a".repeat(64);
    private static final String VERSAO = "8.4.0";
    private static final String SCHEMA = "erp_sintetico";
    private static final Map<String, Set<String>> INVENTARIO = Map.of("produto", Set.of("p1", "p2"),
            "tabela_vazia", Set.of("vazio_confirmado"));

    @TempDir
    Path pasta;

    @Test
    void aceitaSomenteCoberturaIntegralDoContratoInjetado() throws IOException {
        var leitor = leitor(new CoberturaNativa(SCHEMA, INVENTARIO));
        assertEquals(INVENTARIO.keySet(), leitor.ler(escrever("{}"), SCHEMA, prazo()));
    }

    @Test
    void recusaSchemaTabelaESegmentoDivergentes() throws IOException {
        Path arquivo = escrever("{}");
        for (var observado : Set.of(new CoberturaNativa("outro_schema", INVENTARIO),
                new CoberturaNativa(SCHEMA, Map.of("produto", Set.of("p1", "p2"))),
                new CoberturaNativa(SCHEMA, Map.of("produto", Set.of("p1"), "tabela_vazia", Set.of("vazio_confirmado"))))) {
            assertThrows(IOException.class, () -> leitor(observado).ler(arquivo, SCHEMA, prazo()));
        }
    }

    @Test
    void recusaJsonComDuplicidadeOuConteudoAposOEnvelope() throws IOException {
        var leitor = leitor(new CoberturaNativa(SCHEMA, INVENTARIO));
        assertThrows(IOException.class, () -> leitor.ler(escrever("{\"x\":1,\"x\":2}"), SCHEMA, prazo()));
        assertThrows(IOException.class, () -> leitor.ler(escrever("{} {}"), SCHEMA, prazo()));
    }

    @Test
    void recusaContratoDeOutroBinarioOuVersao() {
        var contrato = contrato(new CoberturaNativa(SCHEMA, INVENTARIO));
        assertThrows(IllegalArgumentException.class,
                () -> new CoberturaChecksumsMySqlShellTenant(VERSAO, "b".repeat(64), contrato));
        assertThrows(IllegalArgumentException.class,
                () -> new CoberturaChecksumsMySqlShellTenant("8.4.1", BINARIO, contrato));
    }

    @Test
    void aFonteDeOrigemNaoSubstituiLeitorDoCandidato() throws IOException {
        var fontes = new FontesMySqlShellTenant((id, prazo) -> fail("fallback para exportacao"),
                (alvo, prazo) -> fail("alvo nao autorizado consultado"));
        assertNull(fontes.verificacao(null, prazo()));
        var alvo = new com.empresa.erp.domain.plataforma.tenant.service.PosseManutencaoTenantRepository.DestinoObservacaoRestauracao(
                new com.empresa.erp.domain.plataforma.tenant.service.PosseManutencaoTenantRepository.IntencaoObservada(
                        new com.empresa.erp.domain.plataforma.tenant.service.PosseManutencaoTenantRepository.Chave(1, 1, 1),
                        UUID.randomUUID(), 1, 1, "APLICACAO", "a".repeat(64), "b".repeat(64)),
                1, 1, "localhost", 3306, SCHEMA, 1, 1);
        assertNull(fontes.verificacao(alvo, prazo()));
    }

    @org.junit.jupiter.api.Tag("integracao-interna")
    @Test
    void decodificaExemplarNativoERecusaContagemDivergente() throws IOException {
        Path metadado = pasta.resolve("@.checksums.json");
        try (var nativo = getClass().getResourceAsStream("/it03/mysql-shell-8.4.10/@.checksums.json")) {
            assertNotNull(nativo);
            Files.copy(nativo, metadado);
        }
        Files.writeString(pasta.resolve("@.json"),
                "{\"version\":\"2.0.1\",\"origin\":\"dumpSchemas\",\"consistent\":true,\"checksum\":true,"
                + "\"schemas\":[\"dptit03fixture\"],\"options\":{\"chunking\":false}}");
        Files.writeString(pasta.resolve("dptit03fixture.json"),
                "{\"schema\":\"dptit03fixture\",\"includesData\":true,\"tables\":[\"preenchida\",\"vazia\"]}");
        Path concluido = pasta.resolve("@.done.json");
        Files.writeString(concluido, "{\"tableRows\":{\"dptit03fixture\":{\"preenchida\":1,\"vazia\":0}}}");
        var contrato = new CoberturaChecksumsMySqlShellTenant.Shell8410();
        var leitor = new CoberturaChecksumsMySqlShellTenant(contrato.versao(), contrato.binarioSha256(), contrato);
        assertEquals(Set.of("preenchida", "vazia"), leitor.ler(metadado.toRealPath(), "dptit03fixture", prazo()));

        Files.writeString(concluido, "{\"tableRows\":{\"dptit03fixture\":{\"preenchida\":2,\"vazia\":0}}}");
        assertThrows(IOException.class, () -> leitor.ler(metadado.toRealPath(), "dptit03fixture", prazo()));
    }

    private Path escrever(String json) throws IOException {
        return Files.writeString(pasta.resolve("@.checksums.json"), json).toRealPath();
    }

    private static long prazo() {
        return System.nanoTime() + 5_000_000_000L;
    }

    private static CoberturaChecksumsMySqlShellTenant leitor(CoberturaNativa observado) {
        return new CoberturaChecksumsMySqlShellTenant(VERSAO, BINARIO, contrato(observado));
    }

    // Contrato simulado para testar os gates. O JSON deste teste não representa o formato nativo.
    private static ContratoVersao contrato(CoberturaNativa observado) {
        return new ContratoVersao() {
            @Override public String versao() { return VERSAO; }
            @Override public String binarioSha256() { return BINARIO; }
            @Override public CoberturaNativa decodificar(JsonNode metadado, long prazo) { return observado; }
            @Override public Map<String, Set<String>> inventarioAutenticado(Path dump, String schema, long prazo) {
                return INVENTARIO;
            }
        };
    }
}
