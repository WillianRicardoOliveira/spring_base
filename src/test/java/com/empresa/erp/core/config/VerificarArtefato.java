package com.empresa.erp.core.config;

import java.io.IOException;
import java.io.OutputStream;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Properties;
import java.util.Set;
import java.util.jar.JarFile;
import java.util.regex.Pattern;
import java.util.zip.CRC32;
import java.util.zip.CheckedInputStream;

/** Executar pelo JDK 17 em modo fonte sobre o JAR final, antes de liberar o mesmo digest. */
public final class VerificarArtefato {
    private static final String CLASSES = "BOOT-INF/classes/";
    private static final Pattern PRIVADO = Pattern.compile(
            "ERP_MARCADOR_CONFIDENCIAL_073|-----BEGIN [A-Z0-9 ]*PRIVATE KEY-----");
    private static final Set<String> OPCIONAIS = Set.of(
            "application-dev.properties:spring.datasource.password",
            "application.properties:app.bootstrap.organization-admin-password",
            "application.properties:app.bootstrap.platform-admin-password",
            "application.properties:spring.mail.password");

    private VerificarArtefato() {}

    public static void main(String[] args) {
        try {
            if (args.length != 1) throw new IOException();
            System.out.println("SHA-256 " + verificar(Path.of(args[0])));
        } catch (Exception falha) {
            System.err.println("JAR recusado ou leitura incompleta.");
            System.exit(1);
        }
    }

    static String verificar(Path arquivo) throws Exception {
        if (!Files.isRegularFile(arquivo, LinkOption.NOFOLLOW_LINKS)
                || !arquivo.toString().endsWith(".jar")) throw new IOException();
        String antes = digest(arquivo);
        var nomes = new HashSet<String>();
        try (var jar = new JarFile(arquivo.toFile())) {
            var entradas = jar.entries();
            while (entradas.hasMoreElements()) {
                var item = entradas.nextElement();
                String nome = item.getName();
                if (!nomes.add(nome) || nome.startsWith("/") || nome.contains("\\")
                        || ("/" + nome + "/").contains("/../")) throw new IOException();
                if (item.isDirectory()) continue;
                boolean aplicacao = nome.startsWith(CLASSES);
                if (!aplicacao && !nome.matches("META-INF/(MANIFEST\\.MF|revisoes-acesso-tenant\\.xml|services/java\\.nio\\.file\\.spi\\.FileSystemProvider|maven/com\\.empresa\\.erp/erp/pom\\.(xml|properties))"
                        + "|BOOT-INF/(lib/[^/]+\\.jar|layers\\.idx|classpath\\.idx)"
                        + "|org/springframework/boot/loader/.+\\.class")) throw new IOException();
                var crc = new CRC32();
                try (var entrada = new CheckedInputStream(jar.getInputStream(item), crc)) {
                    // Bibliotecas de terceiros: conferir leitura e CRC, sem inspecionar seu conteúdo interno.
                    if (nome.startsWith("BOOT-INF/lib/")) {
                        if (entrada.transferTo(OutputStream.nullOutputStream()) != item.getSize()) throw new IOException();
                    } else {
                        byte[] dados = entrada.readAllBytes();
                        if (dados.length != item.getSize()) throw new IOException();
                        String conteudo = new String(dados, StandardCharsets.ISO_8859_1);
                        if (PRIVADO.matcher(conteudo).find()) recusar("conteudo privado", nome);
                        if (aplicacao) validarRecurso(nome.substring(CLASSES.length()), dados);
                    }
                }
                if (crc.getValue() != item.getCrc()) throw new IOException();
            }
        }
        if (!nomes.contains("META-INF/MANIFEST.MF") || !nomes.contains(CLASSES + "application.properties")
                || !nomes.contains(CLASSES + "com/empresa/erp/Application.class")
                || !antes.equals(digest(arquivo))) throw new IOException();
        return antes;
    }

    private static void validarRecurso(String nome, byte[] dados) throws IOException {
        if (nome.matches("com/empresa/erp/.+\\.class|db/migration(-catalogo|-platform|-tenant)?/V[0-9]+__[^/]+\\.sql")
                || nome.equals("messages.properties") || nome.equals("META-INF/revisoes-acesso-tenant.xml")) return;
        if (!nome.matches("application(-dev|-local|-prod)?\\.properties")) recusar("recurso inesperado", nome);
        var config = new Properties() {
            @Override
            public synchronized Object put(Object chave, Object valor) {
                if (containsKey(chave)) throw new IllegalArgumentException();
                return super.put(chave, valor);
            }
        };
        config.load(new StringReader(new String(dados, StandardCharsets.UTF_8)));
        for (String chave : config.stringPropertyNames()) {
            String valor = config.getProperty(chave);
            String campo = chave.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
            if (PRIVADO.matcher(valor).find() || valor.matches("(?is).*jdbc:.*[?&;](password|senha)=.+")) {
                recusar("conteudo privado", nome);
            }
            if (campo.endsWith("password") || campo.endsWith("senha") || campo.endsWith("secret")
                    || campo.endsWith("privatekey") || campo.endsWith("accesskey")) {
                boolean opcional = OPCIONAIS.contains(nome + ":" + chave);
                if (!valor.matches("\\$\\{[A-Z_][A-Z_0-9]*" + (opcional ? ":?" : "") + "\\}")) {
                    recusar("segredo sem referencia externa", nome);
                }
            }
        }
        if (nome.equals("application.properties")
                && !"${JWT_SECRET}".equals(config.getProperty("api.security.token.secret"))) {
            recusar("referencia JWT", nome);
        }
    }

    private static void recusar(String regra, String nome) throws IOException {
        // Nunca imprimir valores ou nomes arbitrários de entradas.
        String origem = nome.matches("application(-dev|-local|-prod)?\\.properties") ? nome
                : "entrada " + referencia(nome);
        System.err.println(regra + " / " + origem);
        throw new IOException();
    }

    private static String referencia(String nome) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(nome.getBytes(StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException falha) {
            throw new IllegalStateException();
        }
    }

    private static String digest(Path arquivo) throws Exception {
        var hash = MessageDigest.getInstance("SHA-256");
        try (var entrada = new DigestInputStream(Files.newInputStream(arquivo, LinkOption.NOFOLLOW_LINKS), hash)) {
            entrada.transferTo(OutputStream.nullOutputStream());
        }
        return HexFormat.of().formatHex(hash.digest());
    }
}
