package com.empresa.erp.core.tenant.conexao;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.InetAddress;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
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
        assertTrue(!System.getProperty("jdk.net.hosts.file", "").isBlank(),
                "O destino precisa estar fixado em loopback.");
        String destinos = DestinoJdbcIsolado.destinosTcpAutorizados(InetAddress.getAllByName(host), porta);
        UUID uuid = DestinoJdbcIsolado.validarUuid(ambiente("DPT_IT_ONBOARDING_SERVER_UUID"));
        assertTrue(!p03 || UUID_P03.equals(uuid), "UUID P03 divergente.");
        var propriedades = new Properties();
        String usuario = ambiente(prefixo + "_USUARIO");
        String contaEsperada = ambiente(prefixo + "_CONTA");
        validarConta(usuario, contaEsperada, p03);
        propriedades.setProperty("user", usuario);
        propriedades.setProperty("password", ambiente(prefixo + "_SENHA"));
        propriedades.setProperty("socketFactory", DestinoJdbcIsolado.SocketFactoryIsolada.class.getName());
        propriedades.setProperty(DestinoJdbcIsolado.SocketFactoryIsolada.DESTINOS, destinos);
        propriedades.setProperty("sslMode", "VERIFY_IDENTITY");
        propriedades.setProperty("trustCertificateKeyStoreUrl",
                DestinoJdbcIsolado.validarTruststore(ambiente("DPT_IT_TRUSTSTORE_URI")).toASCIIString());
        propriedades.setProperty("trustCertificateKeyStorePassword", ambiente("DPT_IT_TRUSTSTORE_SENHA"));
        propriedades.setProperty("fallbackToSystemTrustStore", "false");
        propriedades.setProperty("autoReconnect", "false");
        propriedades.setProperty("connectTimeout", "5000");
        propriedades.setProperty("socketTimeout", "5000");
        propriedades.setProperty("trustCertificateKeyStoreType", "PKCS12");
        Connection conexao = DriverManager.getConnection("jdbc:mysql://" + host + ":" + porta + "/" + schema, propriedades);
        return validarOuFecharConexao(conexao, leitura, uuid, schema, porta, contaEsperada);
    }

    static void validarConta(String usuario, String contaEsperada, boolean p03) {
        assertTrue(contaEsperada.startsWith(usuario + "@") && contaEsperada.lastIndexOf('@') == usuario.length()
                && !contaEsperada.substring(usuario.length() + 1).isBlank(), "Conta incompatível com o usuário da fixture.");
        assertTrue(!p03 || (usuario.startsWith("dpt_p03_") && (usuario + "@localhost").equals(contaEsperada)),
                "Conta fora do escopo P03.");
    }

    static Connection validarOuFecharConexao(Connection conexao, boolean leitura, UUID uuid, String schema,
            int porta, String contaEsperada) throws SQLException {
        try {
            conexao.setReadOnly(leitura);
            try (var comando = conexao.createStatement();
                    var linha = comando.executeQuery("SELECT @@server_uuid, DATABASE(), @@port, CURRENT_USER()")) {
                assertTrue(linha.next() && uuid.toString().equalsIgnoreCase(linha.getString(1))
                        && schema.equals(linha.getString(2)) && porta == linha.getInt(3)
                        && contaEsperada.equals(linha.getString(4)) && !linha.next(),
                        "Instância, schema ou conta diverge da fixture.");
            }
            return conexao;
        } catch (SQLException | RuntimeException | Error falha) {
            try {
                conexao.close();
            } catch (SQLException | RuntimeException | Error fechamento) {
                propagarErroFatal(falha);
                propagarErroFatal(fechamento);
                if (fechamento != falha) {
                    falha.addSuppressed(fechamento);
                }
            }
            propagarErroFatal(falha);
            throw falha;
        }
    }

    private static void propagarErroFatal(Throwable falha) {
        if (falha instanceof VirtualMachineError || falha instanceof ThreadDeath) {
            throw (Error) falha;
        }
        // O fechamento automático do resultado ou comando pode suprimir um erro fatal.
        for (var suprimida : falha.getSuppressed()) {
            if (suprimida instanceof VirtualMachineError || suprimida instanceof ThreadDeath) {
                throw (Error) suprimida;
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
        return validarValorObrigatorio(chave, System.getenv(chave));
    }

    static String validarValorObrigatorio(String chave, String valor) {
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
