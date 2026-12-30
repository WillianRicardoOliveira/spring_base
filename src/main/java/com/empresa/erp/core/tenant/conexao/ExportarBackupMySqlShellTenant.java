package com.empresa.erp.core.tenant.conexao;

import java.io.Closeable;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.security.DigestOutputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import com.empresa.erp.core.tenant.conexao.PreflightBackupTenant.Identidade;

/** Empacota o dump nativo completo e associa a prova produzida pela própria exportação. */
public final class ExportarBackupMySqlShellTenant {
    public static final String PERFIL = "mysql_shell_checksum_v1";
    static final Map<String, Boolean> OPCOES_DUMP = Map.of("consistent", true, "checksum", true,
            "ddlOnly", false, "dataOnly", false, "skipConsistencyChecks", false);
    static final Map<String, Object> OPCOES_CONFERENCIA = Map.of("checksum", true, "loadData", false,
            "loadDdl", false, "loadUsers", false, "loadIndexes", false, "updateGtidSet", "off", "analyzeTables", "off",
            "progressFile", "", "skipBinlog", false);
    private static final Set<String> METADADOS = Set.of("@.json", "@.done.json", "@.checksums.json");
    private final Shell shell;
    private final Armazenamento armazenamento;

    public ExportarBackupMySqlShellTenant(Shell shell, Armazenamento armazenamento) {
        this.shell = Objects.requireNonNull(shell);
        this.armazenamento = Objects.requireNonNull(armazenamento);
    }

    public Resultado exportar(Identidade origem, Set<String> tabelas, long limiteBytes, long prazo) throws IOException {
        Objects.requireNonNull(origem);
        tabelas = Set.copyOf(tabelas);
        if (tabelas.isEmpty() || limiteBytes <= 0) {
            throw new IOException("Escopo de exportacao invalido.");
        }
        CompromissoConteudoMySql.exigirPrazo(prazo);
        try (var dump = shell.dumpSchemas(origem, OPCOES_DUMP, prazo)) {
            return publicar(origem, tabelas, limiteBytes, prazo, dump);
        }
    }

    private Resultado publicar(Identidade origem, Set<String> tabelas, long limiteBytes, long prazo, Dump dump)
            throws IOException {
        if (dump == null || !origem.equals(dump.origem()) || !dump.semAvisos()
                || !tabelas.equals(dump.tabelasCobertas())) {
            throw new IOException("Consistencia ou cobertura do dump nao comprovada.");
        }
        var pasta = dump.diretorio();
        if (pasta == null || !pasta.isAbsolute() || !pasta.equals(pasta.toRealPath())
                || !Files.isDirectory(pasta, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Diretorio de dump invalido.");
        }
        var arquivos = inventario(pasta, limiteBytes, prazo);
        String checksums = digestArquivo(arquivos.get("@.checksums.json"), limiteBytes, prazo);
        var pacote = Files.createTempFile(pasta, ".dpt-shell-", ".tmp");
        try {
            var digest = novoDigest();
            long total = 0;
            try (var saida = new ZipOutputStream(new DigestOutputStream(Files.newOutputStream(pacote), digest))) {
                for (var arquivo : arquivos.entrySet()) {
                    saida.putNextEntry(new ZipEntry(arquivo.getKey()));
                    try (var entrada = Files.newInputStream(arquivo.getValue(), LinkOption.NOFOLLOW_LINKS)) {
                        byte[] bloco = new byte[64 * 1024];
                        int lidos;
                        while ((lidos = entrada.read(bloco)) != -1) {
                            CompromissoConteudoMySql.exigirPrazo(prazo);
                            if (lidos > limiteBytes - total) {
                                throw new IOException("Dump excede limite.");
                            }
                            total += lidos;
                            saida.write(bloco, 0, lidos);
                        }
                    }
                    saida.closeEntry();
                }
            }
            long tamanho = Files.size(pacote);
            if (tamanho <= 0 || tamanho > limiteBytes
                    || !checksums.equals(digestArquivo(arquivos.get("@.checksums.json"), limiteBytes, prazo))) {
                throw new IOException("Pacote de dump invalido.");
            }
            String sha256 = HexFormat.of().formatHex(digest.digest());
            CompromissoConteudoMySql.exigirPrazo(prazo);
            String versao = armazenamento.publicar(origem, pacote, tamanho, sha256, prazo);
            CompromissoConteudoMySql.exigirPrazo(prazo);
            if (versao == null || versao.isBlank()) {
                throw new IOException("Versao imutavel nao confirmada.");
            }
            return new Resultado(origem, new GerarCompromissoBackupTenant.Artefato(versao, sha256, tamanho), checksums);
        } finally {
            try {
                Files.deleteIfExists(pacote);
            } catch (IOException | SecurityException falha) {
                System.getLogger(ExportarBackupMySqlShellTenant.class.getName()).log(System.Logger.Level.WARNING,
                        "Limpeza do pacote temporario pendente.");
            }
        }
    }

    private static TreeMap<String, Path> inventario(Path pasta, long limite, long prazo) throws IOException {
        var resultado = new TreeMap<String, Path>();
        long total = 0;
        try (var arquivos = Files.newDirectoryStream(pasta)) {
            for (Path arquivo : arquivos) {
                CompromissoConteudoMySql.exigirPrazo(prazo);
                String nome = arquivo.getFileName().toString();
                if (resultado.size() >= 10000 || !nome.matches("[A-Za-z0-9_@%.+-]{1,255}")
                        || ".".equals(nome) || "..".equals(nome) || !Files.isRegularFile(arquivo, LinkOption.NOFOLLOW_LINKS)) {
                    throw new IOException("Arquivo de dump invalido.");
                }
                long tamanho = Files.size(arquivo);
                if (tamanho > limite - total) {
                    throw new IOException("Dump excede limite.");
                }
                total += tamanho;
                resultado.put(nome, arquivo);
            }
        }
        if (!resultado.keySet().containsAll(METADADOS)) {
            throw new IOException("Metadados de dump incompletos.");
        }
        for (String metadado : METADADOS) {
            if (Files.size(resultado.get(metadado)) == 0) {
                throw new IOException("Metadado de dump vazio.");
            }
        }
        return resultado;
    }

    private static String digestArquivo(Path arquivo, long limite, long prazo) throws IOException {
        var digest = novoDigest();
        try (var entrada = Files.newInputStream(arquivo, LinkOption.NOFOLLOW_LINKS)) {
            byte[] bloco = new byte[8192];
            int lidos;
            long tamanho = 0;
            while ((lidos = entrada.read(bloco)) != -1) {
                CompromissoConteudoMySql.exigirPrazo(prazo);
                if (lidos > limite - tamanho) {
                    throw new IOException("Metadado excede limite.");
                }
                tamanho += lidos;
                digest.update(bloco, 0, lidos);
            }
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    static boolean conferirPacote(java.io.InputStream entrada, String checksumsEsperados, long limite, long prazo)
            throws IOException {
        var nomes = new java.util.HashSet<String>();
        var digest = novoDigest();
        long total = 0;
        try (var pacote = new java.util.zip.ZipInputStream(entrada)) {
            ZipEntry item;
            byte[] bloco = new byte[8192];
            while ((item = pacote.getNextEntry()) != null) {
                String nome = item.getName();
                if (nomes.size() >= 10000 || !nome.matches("[A-Za-z0-9_@%.+-]{1,255}")
                        || ".".equals(nome) || "..".equals(nome) || item.isDirectory() || !nomes.add(nome)) {
                    return false;
                }
                int lidos;
                long tamanho = 0;
                while ((lidos = pacote.read(bloco)) != -1) {
                    CompromissoConteudoMySql.exigirPrazo(prazo);
                    if (lidos > limite - total) {
                        return false;
                    }
                    total += lidos;
                    tamanho += lidos;
                    if ("@.checksums.json".equals(nome)) {
                        digest.update(bloco, 0, lidos);
                    }
                }
                if (METADADOS.contains(nome) && tamanho == 0) {
                    return false;
                }
            }
        }
        CompromissoConteudoMySql.exigirPrazo(prazo);
        return nomes.containsAll(METADADOS) && checksumsEsperados.equals(HexFormat.of().formatHex(digest.digest()));
    }

    private static MessageDigest novoDigest() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException falha) {
            throw new IllegalStateException("SHA-256 indisponivel.");
        }
    }

    @FunctionalInterface
    public interface Shell {
        /** Sessão TLS VERIFY_IDENTITY dedicada; extrai cobertura dos checksums nativos e recusa avisos. */
        Dump dumpSchemas(Identidade origem, Map<String, Boolean> opcoes, long prazo) throws IOException;
    }

    @FunctionalInterface
    public interface Armazenamento {
        /** Publica todos os bytes e confirma a versão imutável com digest e tamanho correspondentes. */
        String publicar(Identidade origem, Path pacote, long tamanho, String sha256, long prazo) throws IOException;
    }

    public record Dump(Identidade origem, Path diretorio, Set<String> tabelasCobertas, boolean semAvisos,
            Closeable limpeza) implements Closeable {
        public Dump(Identidade origem, Path diretorio, Set<String> tabelasCobertas, boolean semAvisos) {
            this(origem, diretorio, tabelasCobertas, semAvisos, () -> {});
        }

        @Override
        public void close() throws IOException {
            limpeza.close();
        }

        public Dump {
            Objects.requireNonNull(limpeza);
            tabelasCobertas = Set.copyOf(new TreeSet<>(tabelasCobertas));
        }
    }

    public record Resultado(Identidade origem, GerarCompromissoBackupTenant.Artefato artefato, String checksumsSha256) {
    }
}
