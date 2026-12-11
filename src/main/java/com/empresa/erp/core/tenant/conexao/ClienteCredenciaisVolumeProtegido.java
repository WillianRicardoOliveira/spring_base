package com.empresa.erp.core.tenant.conexao;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

import com.empresa.erp.core.tenant.conexao.FonteCredenciaisTenantGerenciadasPort.Escopo;
import com.empresa.erp.core.tenant.conexao.FonteCredenciaisWorkload.Autorizacao;
import com.empresa.erp.core.tenant.conexao.FonteCredenciaisWorkload.Vigente;
import com.empresa.erp.core.tenant.conexao.RegistroObservacaoProvisionamento.ArquivoProtegido;

import tools.jackson.databind.JsonNode;

/** Consome um volume local disponibilizado por uma identidade publicadora, sem escrita ou cache. */
final class ClienteCredenciaisVolumeProtegido implements FonteCredenciaisWorkload.Cliente {
    static final int LIMITE = 8192;
    private static final Set<String> CAMPOS_VERSOES = Set.of("escopo", "referencia", "vigente", "autorizadas");
    private static final Set<String> CAMPOS_CREDENCIAL = Set.of("escopo", "referencia", "versao", "usuario", "senha");

    private final Path diretorio;

    ClienteCredenciaisVolumeProtegido(Path diretorio) {
        ArquivoProtegido.conferirDiretorioExterno(diretorio);
        this.diretorio = diretorio;
    }

    @Override
    public Optional<Vigente> lerVigenteAutorizada(Escopo escopo, String referencia, long limiteNanoTime) {
        var base = localizar(escopo, referencia, limiteNanoTime);
        var metadados = metadados(base, escopo, referencia, limiteNanoTime);
        if (metadados.isEmpty() || metadados.orElseThrow().vigente() == null) {
            return Optional.empty();
        }

        var antes = metadados.orElseThrow();
        String versao = antes.vigente();
        var segredo = ler(base.resolveSibling(base.getFileName() + "." + hash(versao) + ".credencial.json"),
                limiteNanoTime).orElseThrow(ClienteCredenciaisVolumeProtegido::indisponivel);
        conferirVinculo(segredo, CAMPOS_CREDENCIAL, escopo, referencia);
        if (!versao.equals(texto(segredo, "versao"))) {
            throw indisponivel();
        }
        var depois = metadados(base, escopo, referencia, limiteNanoTime);
        if (!metadados.equals(depois)) {
            throw indisponivel();
        }
        return Optional.of(new Vigente(escopo, referencia, new CredencialBancoTenant(
                texto(segredo, "usuario"), texto(segredo, "senha"), versao)));
    }

    @Override
    public Autorizacao confirmar(Escopo escopo, String referencia, String versao, long limiteNanoTime) {
        var base = localizar(escopo, referencia, limiteNanoTime);
        boolean permitida = metadados(base, escopo, referencia, limiteNanoTime)
                .filter(valor -> valor.autorizadas().contains(versao)).isPresent();
        return new Autorizacao(escopo, referencia, versao, permitida);
    }

    private Path localizar(Escopo escopo, String referencia, long limiteNanoTime) {
        exigirPrazo(limiteNanoTime);
        if (escopo == null || referencia == null || referencia.isBlank() || referencia.length() > 255
                || referencia.chars().anyMatch(Character::isISOControl)) {
            throw indisponivel();
        }
        var pasta = diretorio.resolve(escopo.name().toLowerCase(Locale.ROOT));
        ArquivoProtegido.conferirDiretorioExterno(pasta);
        return pasta.resolve(hash(referencia));
    }

    private Optional<Versoes> metadados(Path base, Escopo escopo, String referencia, long limiteNanoTime) {
        return ler(base.resolveSibling(base.getFileName() + ".autorizacao.json"), limiteNanoTime).map(json -> {
            conferirVinculo(json, CAMPOS_VERSOES, escopo, referencia);
            String vigente = json.get("vigente").isNull() ? null : versao(json.get("vigente"));
            var lista = json.get("autorizadas");
            if (!lista.isArray() || lista.size() > 32) {
                throw indisponivel();
            }
            var autorizadas = new HashSet<String>();
            for (var item : lista) {
                if (!autorizadas.add(versao(item))) {
                    throw indisponivel();
                }
            }
            if ((vigente == null && !autorizadas.isEmpty()) || (vigente != null && !autorizadas.contains(vigente))) {
                throw indisponivel();
            }
            return new Versoes(vigente, Set.copyOf(autorizadas));
        });
    }

    private static Optional<JsonNode> ler(Path caminho, long limiteNanoTime) {
        exigirPrazo(limiteNanoTime);
        byte[] bytes;
        try {
            bytes = ArquivoProtegido.lerProtegido(caminho, LIMITE);
        } catch (NoSuchFileException ausente) {
            exigirPrazo(limiteNanoTime);
            return Optional.empty();
        } catch (IOException falha) {
            throw indisponivel();
        }
        try {
            var json = ArquivoProtegido.JSON.readTree(bytes);
            exigirPrazo(limiteNanoTime);
            if (json == null || !json.isObject()) {
                throw indisponivel();
            }
            return Optional.of(json);
        } catch (RuntimeException falha) {
            throw indisponivel();
        } finally {
            Arrays.fill(bytes, (byte) 0);
        }
    }

    private static void conferirVinculo(JsonNode json, Set<String> campos, Escopo escopo, String referencia) {
        if (json.size() != campos.size() || !campos.stream().allMatch(json::has)
                || !escopo.name().equals(texto(json, "escopo")) || !referencia.equals(texto(json, "referencia"))) {
            throw indisponivel();
        }
    }

    private static String texto(JsonNode json, String campo) {
        var no = json.path(campo);
        if (!no.isTextual() || no.asText().isEmpty()) {
            throw indisponivel();
        }
        return no.asText();
    }

    private static String versao(JsonNode no) {
        if (!no.isTextual() || no.asText().isBlank() || no.asText().length() > 255
                || no.asText().chars().anyMatch(Character::isISOControl)) {
            throw indisponivel();
        }
        return no.asText();
    }

    private static String hash(String valor) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(valor.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException falha) {
            throw indisponivel();
        }
    }

    private static void exigirPrazo(long limiteNanoTime) {
        if (limiteNanoTime - System.nanoTime() <= 0 || Thread.currentThread().isInterrupted()) {
            throw indisponivel();
        }
    }

    private static IllegalStateException indisponivel() {
        return new IllegalStateException("Volume protegido de credenciais indisponível ou inválido.");
    }

    private record Versoes(String vigente, Set<String> autorizadas) {
    }
}
