package com.empresa.erp.core.persistencia.plataforma.config;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.PublicKey;
import java.security.Signature;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

/** Compara histórico assinado sem conexão com o banco. */
public final class InventarioHistoricoFlywayPiloto {
    public enum Trilha { PLATAFORMA, EMPRESARIAL }
    public enum Resultado { APLICADA, AUSENTE_COMPROVADA, EVIDENCIA_INSUFICIENTE, INCOMPATIVEL }

    public record Alvo(String ambiente, String instancia, String schema, Trilha trilha) {
        public Alvo {
            if (!identificador(ambiente) || !identificador(instancia) || !identificador(schema) || trilha == null) {
                throw invalido();
            }
        }
    }

    public record Esperada(String script, int checksumFlyway, String sha256Arquivo) {
        public Esperada {
            if (!identificador(script) || sha256Arquivo == null || !sha256Arquivo.matches("[0-9a-f]{64}")) {
                throw invalido();
            }
        }
    }

    private record Observada(String script, int checksum, boolean sucesso) {}

    private InventarioHistoricoFlywayPiloto() {}

    public static Map<String, Resultado> conferir(byte[] dados, byte[] assinatura, PublicKey chave, Alvo alvo,
            Map<String, Esperada> manifesto) {
        autenticar(dados, assinatura, chave);
        var linhas = new String(dados, StandardCharsets.US_ASCII).split("\n", -1);
        String prefixo = String.join("|", "dpt-historico-flyway-v1", alvo.ambiente(), alvo.instancia(),
                alvo.schema(), alvo.trilha().name());
        if (linhas.length < 2 || linhas.length > 4098 || !linhas[linhas.length - 1].isEmpty()) {
            throw invalido();
        }
        boolean completo = linhas[0].equals(prefixo + "|COMPLETO");
        if (!completo && !linhas[0].equals(prefixo + "|PARCIAL")) {
            throw invalido();
        }
        Map<String, Observada> observadas = new HashMap<>();
        for (int i = 1; i < linhas.length - 1; i++) {
            String[] campos = linhas[i].split("\\|", -1);
            if (campos.length != 5 || !campos[0].equals(Integer.toString(i))
                    || !campos[1].matches("[0-9]+([._][0-9]+)*") || !identificador(campos[2])
                    || !(campos[4].equals("SUCCESS") || campos[4].equals("FAILED"))) {
                throw invalido();
            }
            int checksum;
            try {
                checksum = Integer.parseInt(campos[3]);
            } catch (NumberFormatException falha) {
                throw invalido();
            }
            if (observadas.putIfAbsent(campos[1],
                    new Observada(campos[2], checksum, campos[4].equals("SUCCESS"))) != null) {
                throw invalido();
            }
        }
        Map<String, Resultado> resultados = new HashMap<>();
        var esperado = Map.copyOf(manifesto);
        for (var entrada : esperado.entrySet()) {
            var observada = observadas.get(entrada.getKey());
            var versao = entrada.getValue();
            if (observada == null) {
                resultados.put(entrada.getKey(), completo ? Resultado.AUSENTE_COMPROVADA : Resultado.EVIDENCIA_INSUFICIENTE);
            } else {
                resultados.put(entrada.getKey(), observada.sucesso() && observada.checksum() == versao.checksumFlyway()
                        && Objects.equals(observada.script(), versao.script()) ? Resultado.APLICADA : Resultado.INCOMPATIVEL);
            }
        }
        observadas.keySet().forEach(versao -> resultados.putIfAbsent(versao, Resultado.INCOMPATIVEL));
        return Map.copyOf(resultados);
    }

    /** Os arquivos devem vir da mesma location selecionada no manifesto aprovado. */
    public static void conferirArtefatos(Map<String, Esperada> manifesto, Map<String, byte[]> arquivosPorScript) {
        var esperadas = Map.copyOf(manifesto);
        if (esperadas.isEmpty() || arquivosPorScript == null || arquivosPorScript.size() != esperadas.size()) {
            throw invalido();
        }
        var scripts = new java.util.HashSet<String>();
        try {
            var sha256 = java.security.MessageDigest.getInstance("SHA-256");
            for (Esperada esperada : esperadas.values()) {
                byte[] arquivo = arquivosPorScript.get(esperada.script());
                if (!scripts.add(esperada.script()) || arquivo == null || arquivo.length == 0
                        || !esperada.sha256Arquivo().equals(java.util.HexFormat.of().formatHex(sha256.digest(arquivo)))) {
                    throw invalido();
                }
            }
        } catch (GeneralSecurityException falha) {
            throw invalido();
        }
    }

    private static void autenticar(byte[] dados, byte[] assinatura, PublicKey chave) {
        if (dados == null || dados.length == 0 || dados.length > 512_000 || assinatura == null
                || assinatura.length != 64 || chave == null) {
            throw invalido();
        }
        try {
            Signature verificador = Signature.getInstance("Ed25519");
            verificador.initVerify(chave);
            verificador.update(dados);
            if (!verificador.verify(assinatura)) {
                throw invalido();
            }
        } catch (GeneralSecurityException falha) {
            throw invalido();
        }
    }

    private static boolean identificador(String valor) {
        return valor != null && valor.matches("[A-Za-z0-9_.-]{1,255}");
    }

    private static IllegalArgumentException invalido() {
        return new IllegalArgumentException("Inventario Flyway invalido ou nao autenticado.");
    }
}
