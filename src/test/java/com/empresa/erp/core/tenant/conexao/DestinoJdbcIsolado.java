package com.empresa.erp.core.tenant.conexao;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.Socket;
import java.net.SocketAddress;
import java.net.URI;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.UUID;
import java.util.stream.Collectors;

import com.mysql.cj.conf.PropertySet;
import com.mysql.cj.protocol.StandardSocketFactory;

final class DestinoJdbcIsolado {

    private DestinoJdbcIsolado() {
    }

    static void validarHost(String host) {
        assertTrue(host != null && host.matches("[a-zA-Z0-9][a-zA-Z0-9.-]{0,252}")
                && !host.contains("..") && !host.endsWith("."), "Host de teste inválido.");
    }

    static void validarEnderecos(InetAddress[] enderecos) {
        assertTrue(enderecos != null && enderecos.length > 0
                && Arrays.stream(enderecos).allMatch(InetAddress::isLoopbackAddress), "Host de teste inválido.");
    }

    static String destinosTcpAutorizados(InetAddress[] enderecos, int porta) {
        validarEnderecos(enderecos);
        return Arrays.stream(enderecos).map(endereco -> destinoTcp(endereco, porta))
                .collect(Collectors.joining(","));
    }

    private static String destinoTcp(InetAddress endereco, int porta) {
        return endereco.getHostAddress() + "/" + porta;
    }

    static InetSocketAddress validarDestinoTcp(SocketAddress destino, String autorizados) throws IOException {
        if (!(destino instanceof InetSocketAddress tcp) || tcp.isUnresolved()
                || !tcp.getAddress().isLoopbackAddress() || autorizados == null
                || !Arrays.asList(autorizados.split(",")).contains(destinoTcp(tcp.getAddress(), tcp.getPort()))) {
            throw new IOException("Destino TCP do P01 não autorizado.");
        }
        return tcp;
    }

    // O Connector/J instancia a fábrica por reflexão e mantém o host original para o TLS.
    public static final class SocketFactoryIsolada extends StandardSocketFactory {
        static final String DESTINOS = "p01DestinosTcp";

        @Override
        protected Socket createSocket(PropertySet propriedades) {
            var propriedade = propriedades.getStringProperty(DESTINOS);
            String autorizados = propriedade == null ? null : propriedade.getValue();
            return new Socket(Proxy.NO_PROXY) {
                @Override
                public void connect(SocketAddress destino, int timeout) throws IOException {
                    try {
                        super.connect(validarDestinoTcp(destino, autorizados), timeout);
                    } catch (IOException | RuntimeException | Error falha) {
                        try {
                            close();
                        } catch (IOException fechamento) {
                            falha.addSuppressed(fechamento);
                        }
                        throw falha;
                    }
                }
            };
        }
    }

    static int validarPorta(String porta) {
        assertTrue(porta != null && porta.matches("[1-9][0-9]{0,4}"), "Porta de teste inválida.");
        int numero = Integer.parseInt(porta);
        assertTrue(numero <= 65535, "Porta de teste inválida.");
        return numero;
    }

    static UUID validarUuid(String uuid) {
        UUID identidade = UUID.fromString(uuid);
        assertTrue(identidade.toString().equalsIgnoreCase(uuid) && !identidade.equals(new UUID(0, 0)),
                "UUID de teste inválido.");
        return identidade;
    }

    static URI validarTruststore(String valor) throws IOException {
        URI truststore = URI.create(valor);
        assertTrue("file".equalsIgnoreCase(truststore.getScheme()) && truststore.getAuthority() == null
                && truststore.getPath() != null && !truststore.getPath().startsWith("//"),
                "Truststore de teste inválido.");
        Path arquivo = Path.of(truststore);
        assertTrue(arquivo.isAbsolute() && arquivo.getParent() != null && arquivo.equals(arquivo.normalize())
                && !arquivo.getRoot().toString().startsWith("\\\\"), "Caminho do truststore inválido.");
        Path atual = arquivo.getRoot();
        for (Path parte : arquivo.getParent()) {
            atual = atual.resolve(parte);
            RegistroObservacaoProvisionamento.ArquivoProtegido.verificarCaminho(atual, true);
        }
        RegistroObservacaoProvisionamento.ArquivoProtegido.verificarCaminho(arquivo, false);
        return arquivo.toUri();
    }
}
