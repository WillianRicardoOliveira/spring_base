package com.empresa.erp.core.tenant.conexao;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.List;

import javax.net.ssl.SNIHostName;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

@EnabledIfEnvironmentVariable(named = "DPT_IT_INGRESSO_CADDY_ISOLADO", matches = "true")
@org.junit.jupiter.api.Tag("integracao-externa")
class IngressoOnboardingIsoladoIntegrationTest {

    private static final String PLATAFORMA = "plataforma.dpt.test";
    private static final String TENANT = "a.clientes.dpt.test";
    private static final int PORTA = 8443;

    @org.junit.jupiter.api.BeforeAll
    static void exigirIsolamento() {
        org.junit.jupiter.api.Assumptions.abort("Integração externa desabilitada até a validação do isolamento.");
    }

    @Test
    void recusaHostDiferenteDoSniMesmoComOutroHostAutorizado() throws Exception {
        assertEquals(421, status("GET", TENANT, "/", ""));
    }

    @Test
    void recusaPreflightDeOrigemNaoPermitidaEFormularioDeCredenciais() throws Exception {
        assertEquals(403, status("OPTIONS", PLATAFORMA, "/api/login",
                "Origin: https://nao-autorizada.invalid\r\n"
                        + "Access-Control-Request-Method: POST\r\n"
                        + "Access-Control-Request-Headers: content-type\r\n"));
        assertEquals(403, status("POST", PLATAFORMA, "/api/login",
                "Content-Type: application/x-www-form-urlencoded\r\nContent-Length: 0\r\n"));
    }

    @Test
    void permitePreflightDaOrigemExplicitamenteAutorizada() throws Exception {
        String origem = "https://b.clientes.dpt.test:8443";
        var resposta = resposta("OPTIONS", PLATAFORMA, "/api/login",
                "Origin: " + origem + "\r\nAccess-Control-Request-Method: POST\r\n"
                        + "Access-Control-Request-Headers: content-type\r\n");
        assertEquals(200, resposta.status());
        assertEquals(origem, resposta.origemCors());
    }

    private record Resposta(int status, String origemCors) {
    }

    private static int status(String metodo, String host, String caminho, String cabecalhos) throws Exception {
        return resposta(metodo, host, caminho, cabecalhos).status();
    }

    private static Resposta resposta(String metodo, String host, String caminho, String cabecalhos) throws Exception {
        try (var transporte = new Socket()) {
            transporte.connect(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), PORTA), 3000);
            transporte.setSoTimeout(5000);
            var fabrica = (SSLSocketFactory) SSLSocketFactory.getDefault();
            try (var tls = (SSLSocket) fabrica.createSocket(transporte, PLATAFORMA, PORTA, true)) {
                var parametros = tls.getSSLParameters();
                parametros.setServerNames(List.of(new SNIHostName(PLATAFORMA)));
                parametros.setEndpointIdentificationAlgorithm("HTTPS");
                tls.setSSLParameters(parametros);
                tls.startHandshake();
                String mensagem = metodo + " " + caminho + " HTTP/1.1\r\nHost: " + host + ":" + PORTA
                        + "\r\nConnection: close\r\n" + cabecalhos + "\r\n";
                tls.getOutputStream().write(mensagem.getBytes(StandardCharsets.US_ASCII));
                tls.getOutputStream().flush();
                try (var leitor = new BufferedReader(new InputStreamReader(tls.getInputStream(),
                        StandardCharsets.US_ASCII))) {
                    String linha = leitor.readLine();
                    assertTrue(linha != null && linha.matches("HTTP/1[.]1 [1-5][0-9]{2} .*"),
                            "Resposta HTTP inválida do proxy isolado.");
                    int codigo = Integer.parseInt(linha.substring(9, 12));
                    String cors = null;
                    String campo;
                    while ((campo = leitor.readLine()) != null && !campo.isEmpty()) {
                        int separador = campo.indexOf(':');
                        if (separador > 0 && campo.substring(0, separador).equalsIgnoreCase("Access-Control-Allow-Origin")) {
                            assertTrue(cors == null, "Cabeçalho CORS duplicado.");
                            cors = campo.substring(separador + 1).strip();
                        }
                    }
                    return new Resposta(codigo, cors);
                }
            }
        }
    }
}
