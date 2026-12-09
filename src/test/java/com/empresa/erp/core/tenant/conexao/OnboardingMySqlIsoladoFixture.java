package com.empresa.erp.core.tenant.conexao;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.InetAddress;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.Arrays;
import java.util.Properties;
import java.util.UUID;

public final class OnboardingMySqlIsoladoFixture {

    private static final String HOST = "dpt-mysql.test";
    private static final UUID UUID_P03 = UUID.fromString("d6b33b75-f309-11f1-9e36-ecc103c8e41e");

    private OnboardingMySqlIsoladoFixture() {
    }

    public static Connection conectar(String prefixo, String padraoSchema, boolean leitura) throws Exception {
        String schema = ambiente(prefixo + "_SCHEMA");
        boolean p03 = p03();
        String host = p03 ? "dpt-p02.test" : HOST;
        int porta = p03 ? 63267 : 63265;
        assertTrue(schemaAutorizado(schema, padraoSchema),
                "Schema descartável inválido.");
        assertTrue(!System.getProperty("jdk.net.hosts.file", "").isBlank()
                && Arrays.stream(InetAddress.getAllByName(host)).allMatch(InetAddress::isLoopbackAddress),
                "O destino precisa estar fixado em loopback.");
        UUID uuid = UUID.fromString(ambiente("DPT_IT_ONBOARDING_SERVER_UUID"));
        assertTrue(!p03 || UUID_P03.equals(uuid), "UUID P03 divergente.");
        var propriedades = new Properties();
        propriedades.setProperty("user", ambiente(prefixo + "_USUARIO"));
        propriedades.setProperty("password", ambiente(prefixo + "_SENHA"));
        propriedades.setProperty("sslMode", "VERIFY_IDENTITY");
        propriedades.setProperty("trustCertificateKeyStoreUrl", ambiente("DPT_IT_TRUSTSTORE_URI"));
        propriedades.setProperty("trustCertificateKeyStorePassword", ambiente("DPT_IT_TRUSTSTORE_SENHA"));
        propriedades.setProperty("fallbackToSystemTrustStore", "false");
        propriedades.setProperty("connectTimeout", "5000");
        propriedades.setProperty("socketTimeout", "5000");
        propriedades.setProperty("trustCertificateKeyStoreType", "PKCS12");
        String contaEsperada = p03 ? ambiente(prefixo + "_CONTA") : null;
        assertTrue(!p03 || (propriedades.getProperty("user").startsWith("dpt_p03_")
                && (propriedades.getProperty("user") + "@localhost").equals(contaEsperada)),
                "Conta fora do escopo P03.");
        Connection conexao = DriverManager.getConnection("jdbc:mysql://" + host + ":" + porta + "/" + schema, propriedades);
        boolean validada = false;
        try {
            conexao.setReadOnly(leitura);
            try (var comando = conexao.createStatement();
                    var linha = comando.executeQuery("SELECT @@server_uuid, DATABASE(), @@port, CURRENT_USER()")) {
                assertTrue(linha.next() && uuid.toString().equalsIgnoreCase(linha.getString(1))
                        && schema.equals(linha.getString(2)) && porta == linha.getInt(3)
                        && (!p03 || contaEsperada.equals(linha.getString(4))), "Instância ou schema diverge da fixture.");
            }
            validada = true;
            return conexao;
        } finally {
            if (!validada) {
                conexao.close();
            }
        }
    }

    public static void conferirCatalogoDaAplicacao(org.springframework.core.env.Environment ambiente) {
        String schema = ambiente("DPT_IT_ONBOARDING_AUDITORIA_SCHEMA");
        boolean p03 = p03();
        String origem = p03 ? "jdbc:mysql://dpt-p02.test:63267/" : "jdbc:mysql://" + HOST + ":63265/";
        assertTrue((p03 ? "erp_dpt_p03_c".equals(schema) : schema.matches("erpdptcentralfixture[a-z0-9_]{1,37}"))
                && (origem + schema).equals(
                        ambiente.getProperty("app.datasource.plataforma.url")),
                "A aplicação e a conexão de auditoria devem usar o mesmo catálogo descartável.");
    }

    static boolean schemaAutorizado(String schema, String padrao) {
        if (!p03()) {
            return schema.matches(padrao);
        }
        return switch (padrao) {
            case "erpdptcentralfixture[a-z0-9_]{1,37}" -> "erp_dpt_p03_c".equals(schema);
            case "erpdptonboard[a-z0-9_]{1,48}" -> "erp_dpt_p03_a".equals(schema) || "erp_dpt_p03_b".equals(schema);
            default -> false;
        };
    }

    static boolean p03() {
        return "true".equals(System.getenv("DPT_IT_ONBOARDING_P03_63267"));
    }

    public static String ambiente(String chave) {
        String valor = System.getenv(chave);
        assertTrue(valor != null && !valor.isBlank(), "Configuração ausente: " + chave);
        return valor;
    }

    public static com.empresa.erp.domain.plataforma.tenant.service.PosseManutencaoTenantRepository.VerificadorRecibo
            verificadorReciboEvolucao(org.springframework.core.env.Environment ambiente) throws Exception {
        var diretorio = java.nio.file.Path.of(ambiente.getRequiredProperty("app.tenant.evolucao.recibos-diretorio"));
        if (!diretorio.isAbsolute() || !diretorio.equals(diretorio.normalize())
                || diretorio.startsWith(java.nio.file.Path.of("").toAbsolutePath())) {
            throw new IllegalArgumentException("Diretorio isolado de recibos invalido.");
        }
        RegistroObservacaoProvisionamento.ArquivoProtegido.verificarDiretorioLeitura(diretorio);
        var codificada = ambiente.getRequiredProperty("app.tenant.evolucao.recibos-chave-publica");
        var chave = java.security.KeyFactory.getInstance("Ed25519").generatePublic(
                new java.security.spec.X509EncodedKeySpec(java.util.Base64.getDecoder().decode(codificada)));
        return new ReciboEvolucaoAssinado(diretorio, chave);
    }
}
