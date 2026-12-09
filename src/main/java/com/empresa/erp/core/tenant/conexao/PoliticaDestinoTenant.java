package com.empresa.erp.core.tenant.conexao;

import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.Set;
import java.util.stream.Collectors;

import com.empresa.erp.core.exception.ValidacaoException;
import com.empresa.erp.core.tenant.servidor.HostnameServidorBanco;

/**
 * Define os destinos externos de banco autorizados pela configuração confiável
 * de inicialização da aplicação.
 *
 * <p>A política é independente do catálogo central. O ID do servidor seleciona
 * uma regra; o hostname, a porta e cada IP efetivamente resolvido continuam
 * sujeitos a validação exata.</p>
 *
 * <p>A instância deve ser criada pelo bootstrap do backend a partir de
 * propriedades externas obrigatórias, nunca de uma requisição ou do catálogo.
 * A política é transportada ao socket factory como propriedades específicas
 * do pool, sem estado global compartilhado.</p>
 */
public final class PoliticaDestinoTenant {

    static final String PROPRIEDADE_AMBIENTE = "dptPolicyEnvironment";
    static final String PROPRIEDADE_LOOPBACK = "dptPolicyLoopbackAllowed";
    static final String PROPRIEDADE_HOSTNAME = "dptPolicyHostname";
    static final String PROPRIEDADE_PORTA = "dptPolicyPort";
    static final String PROPRIEDADE_ENDERECOS = "dptPolicyAddresses";
    static final String PROPRIEDADE_SERVIDOR_ID = "dptPolicyServerId";

    private final Ambiente ambiente;
    private final boolean loopbackAutorizado;
    private final Map<Long, DestinoPermitido> destinosPorServidor;

    private PoliticaDestinoTenant() {
        ambiente = Ambiente.DESENVOLVIMENTO;
        loopbackAutorizado = false;
        destinosPorServidor = Map.of();
    }

    static PoliticaDestinoTenant negarDestinosDesenvolvimento() {
        return new PoliticaDestinoTenant();
    }

    /**
     * Cria uma política a partir da configuração confiável de inicialização.
     *
     * @param ambiente - Ambiente explicitamente configurado para o processo.
     * @param loopbackAutorizado - Indica autorização explícita de loopback local.
     * @param destinosPorServidor - Regras externas indexadas pelo ID do servidor.
     * @throws ValidacaoException Se a configuração estiver ausente ou inválida.
     */
    PoliticaDestinoTenant(
            Ambiente ambiente,
            boolean loopbackAutorizado,
            Map<Long, DestinoPermitido> destinosPorServidor) {

        if (ambiente == null
                || destinosPorServidor == null
                || destinosPorServidor.isEmpty()
                || (loopbackAutorizado && ambiente != Ambiente.DESENVOLVIMENTO)) {
            throw new ValidacaoException("Politica de destino invalida.");
        }

        Map<Long, DestinoPermitido> destinosValidados = new HashMap<>();

        destinosPorServidor.forEach((servidorBancoId, destino) -> {
            if (servidorBancoId == null || servidorBancoId <= 0 || destino == null) {
                throw new ValidacaoException("Politica de destino invalida.");
            }

            destino.enderecosAutorizados().forEach(endereco ->
                    validarEndereco(endereco, ambiente, loopbackAutorizado));

            destinosValidados.put(servidorBancoId, destino);
        });

        this.ambiente = ambiente;
        this.loopbackAutorizado = loopbackAutorizado;
        this.destinosPorServidor = Map.copyOf(destinosValidados);
    }

    /**
     * Valida o endpoint e sua resolução antes da recuperação das credenciais,
     * gerando o snapshot interno que será entregue ao socket factory.
     *
     * <p>O socket factory deve repetir a resolução e validar todos os endereços
     * em cada abertura física, conectando diretamente a um deles.</p>
     *
     * @param servidorBancoId - Identificador interno usado para selecionar a regra.
     * @param hostnameRecebido - Hostname do destino selecionado pelo catálogo.
     * @param portaRecebida - Porta do destino selecionado pelo catálogo.
     * @return Propriedades específicas do pool, sem credenciais.
     * @throws ValidacaoException Se o endpoint ou seus endereços não forem autorizados.
     */
    Properties paraConexao(long servidorBancoId, String hostnameRecebido, int portaRecebida) {
        DestinoPermitido destino = validarEndpoint(
                servidorBancoId,
                hostnameRecebido,
                portaRecebida);

        validarResolucaoDns(destino);

        Properties propriedades = new Properties();
        propriedades.setProperty(
                PROPRIEDADE_SERVIDOR_ID,
                Long.toString(servidorBancoId));
        propriedades.setProperty(PROPRIEDADE_AMBIENTE, ambiente.name());
        propriedades.setProperty(
                PROPRIEDADE_LOOPBACK,
                Boolean.toString(loopbackAutorizado));
        propriedades.setProperty(
                PROPRIEDADE_HOSTNAME,
                destino.hostname().valor());
        propriedades.setProperty(
                PROPRIEDADE_PORTA,
                Integer.toString(destino.porta()));
        propriedades.setProperty(
                PROPRIEDADE_ENDERECOS,
                serializarEnderecos(destino.enderecosAutorizados()));

        return propriedades;
    }

    /**
     * Reconstrói a autorização restrita recebida pelo socket factory e valida
     * hostname e porta efetivamente fornecidos pelo Connector/J.
     *
     * @param propriedades - Snapshot produzido por esta política confiável.
     * @param hostnameRecebido - Hostname recebido no método connect do driver.
     * @param portaRecebida - Porta recebida no método connect do driver.
     * @return Autorização limitada ao endpoint e aos IPs aprovados.
     * @throws ValidacaoException Se o snapshot ou o endpoint forem inválidos.
     */
    static AutorizacaoSocket autorizacaoSocket(
            Properties propriedades,
            String hostnameRecebido,
            int portaRecebida) {

        if (propriedades == null) {
            throw new ValidacaoException("Destino de banco nao autorizado.");
        }

        String ambienteConfigurado = propriedades.getProperty(PROPRIEDADE_AMBIENTE);
        if (ambienteConfigurado == null || ambienteConfigurado.isBlank()) {
            throw new ValidacaoException("Destino de banco nao autorizado.");
        }

        try {
            Ambiente ambiente = Ambiente.valueOf(ambienteConfigurado);
            String loopbackConfigurado = propriedades.getProperty(PROPRIEDADE_LOOPBACK);

            if (!"true".equals(loopbackConfigurado)
                    && !"false".equals(loopbackConfigurado)) {
                throw new ValidacaoException("Destino de banco nao autorizado.");
            }

            boolean loopbackPermitido = Boolean.parseBoolean(loopbackConfigurado);
            if (loopbackPermitido && ambiente != Ambiente.DESENVOLVIMENTO) {
                throw new ValidacaoException("Destino de banco nao autorizado.");
            }

            HostnameServidorBanco hostnamePermitido =
                    new HostnameServidorBanco(
                            propriedades.getProperty(PROPRIEDADE_HOSTNAME));
            HostnameServidorBanco hostnameReal =
                    new HostnameServidorBanco(hostnameRecebido);
            validarPorta(portaRecebida);

            String portaConfigurada = propriedades.getProperty(PROPRIEDADE_PORTA);
            if (portaConfigurada == null || portaConfigurada.isBlank()) {
                throw new ValidacaoException("Destino de banco nao autorizado.");
            }

            int portaPermitida = Integer.parseInt(portaConfigurada);
            if (!hostnamePermitido.equals(hostnameReal)
                    || portaPermitida != portaRecebida) {
                throw new ValidacaoException("Destino de banco nao autorizado.");
            }

            Set<InetAddress> enderecosPermitidos = desserializarEnderecos(
                    propriedades.getProperty(PROPRIEDADE_ENDERECOS),
                    ambiente,
                    loopbackPermitido);

            return new AutorizacaoSocket(
                    ambiente,
                    loopbackPermitido,
                    hostnamePermitido,
                    portaPermitida,
                    enderecosPermitidos);
        } catch (IllegalArgumentException excecao) {
            throw new ValidacaoException("Destino de banco nao autorizado.");
        }
    }

    /**
     * Compara endpoint e servidor com a regra externa selecionada.
     *
     * @param servidorBancoId - Identificador interno da regra externa.
     * @param hostnameRecebido - Hostname que será usado na conexão.
     * @param portaRecebida - Porta que será usada na conexão.
     * @return Regra autorizada para o endpoint.
     * @throws ValidacaoException Se não houver correspondência exata.
     */
    private DestinoPermitido validarEndpoint(
            long servidorBancoId,
            String hostnameRecebido,
            int portaRecebida) {

        validarPorta(portaRecebida);
        HostnameServidorBanco hostname = new HostnameServidorBanco(hostnameRecebido);
        DestinoPermitido destino = destinosPorServidor.get(servidorBancoId);

        if (destino == null
                || !destino.hostname().equals(hostname)
                || destino.porta() != portaRecebida) {
            throw new ValidacaoException("Destino de banco nao autorizado.");
        }

        return destino;
    }

    /**
     * Resolve o hostname e verifica a resposta DNS completa antes da recuperação
     * de credenciais. A conexão ainda repetirá a verificação no socket factory.
     *
     * @param destino - Regra externa já vinculada ao hostname e à porta.
     * @throws ValidacaoException Se a resolução falhar ou incluir IP não autorizado.
     */
    private void validarResolucaoDns(DestinoPermitido destino) {
        try {
            InetAddress[] resolvidos = InetAddress.getAllByName(destino.hostname().valor());
            validarEnderecosResolvidos(
                    resolvidos,
                    destino.enderecosAutorizados(),
                    ambiente,
                    loopbackAutorizado);
        } catch (UnknownHostException excecao) {
            throw new ValidacaoException("Destino de banco nao autorizado.");
        }
    }

    /**
     * Serializa os bytes dos IPs em ordem estável para o snapshot do driver.
     *
     * @param enderecos - Endereços IP autorizados.
     * @return Lista codificada sem dependência da ordem original.
     */
    private static String serializarEnderecos(Set<InetAddress> enderecos) {
        return enderecos.stream()
                .map(endereco -> Base64.getUrlEncoder()
                        .withoutPadding()
                        .encodeToString(endereco.getAddress()))
                .sorted()
                .collect(Collectors.joining(","));
    }

    /**
     * Decodifica o snapshot sem resolução de nomes e valida os endereços.
     *
     * @param valor - Lista codificada dos endereços.
     * @param ambiente - Ambiente confiável da aplicação.
     * @param loopbackPermitido - Autorização explícita de loopback.
     * @return Conjunto imutável dos endereços autorizados.
     * @throws ValidacaoException Se a lista estiver ausente ou inválida.
     */
    private static Set<InetAddress> desserializarEnderecos(
            String valor,
            Ambiente ambiente,
            boolean loopbackPermitido) {

        if (valor == null || valor.isBlank()) {
            throw new ValidacaoException("Destino de banco nao autorizado.");
        }

        Set<InetAddress> enderecos = new HashSet<>();

        try {
            for (String item : valor.split(",", -1)) {
                byte[] bytes = Base64.getUrlDecoder().decode(item);
                if (bytes.length != 4 && bytes.length != 16) {
                    throw new ValidacaoException("Destino de banco nao autorizado.");
                }

                InetAddress endereco = InetAddress.getByAddress(bytes);
                validarEndereco(endereco, ambiente, loopbackPermitido);
                if (!enderecos.add(endereco)) {
                    throw new ValidacaoException("Destino de banco nao autorizado.");
                }
            }
        } catch (UnknownHostException | IllegalArgumentException excecao) {
            throw new ValidacaoException("Destino de banco nao autorizado.");
        }

        if (enderecos.isEmpty()) {
            throw new ValidacaoException("Destino de banco nao autorizado.");
        }

        return Set.copyOf(enderecos);
    }

    /**
     * Verifica todos os endereços resolvidos contra a lista externa exata.
     *
     * @param resolvidos - Todos os IPs retornados pelo resolvedor.
     * @param autorizados - Conjunto de IPs autorizados para o servidor.
     * @param ambiente - Ambiente confiável da aplicação.
     * @param loopbackPermitido - Autorização explícita de loopback.
     * @throws ValidacaoException Se a resposta estiver vazia ou contiver IP não autorizado.
     */
    private static void validarEnderecosResolvidos(
            InetAddress[] resolvidos,
            Set<InetAddress> autorizados,
            Ambiente ambiente,
            boolean loopbackPermitido) {

        if (resolvidos == null || resolvidos.length == 0) {
            throw new ValidacaoException("Destino de banco nao autorizado.");
        }

        for (InetAddress endereco : resolvidos) {
            validarEndereco(endereco, ambiente, loopbackPermitido);
            if (!autorizados.contains(endereco)) {
                throw new ValidacaoException("Destino de banco nao autorizado.");
            }
        }
    }

    /**
     * Interpreta somente literais numéricos IPv4 ou IPv6, sem DNS.
     *
     * @param valor - Endereço numérico proveniente da configuração externa.
     * @return Endereço IP construído diretamente de seus bytes.
     * @throws ValidacaoException Se o valor não for literal IPv4 ou IPv6 válido.
     */
    private static InetAddress interpretarEnderecoNumerico(String valor) {
        if (valor == null || valor.isBlank()) {
            throw new ValidacaoException("Politica de destino invalida.");
        }

        try {
            byte[] bytes = valor.indexOf(':') >= 0
                    ? interpretarIpv6Numerico(valor)
                    : interpretarIpv4Numerico(valor);
            return InetAddress.getByAddress(bytes);
        } catch (UnknownHostException excecao) {
            throw new ValidacaoException("Politica de destino invalida.");
        }
    }

    /**
     * Interpreta IPv4 decimal estrito, sem formas abreviadas ou octais.
     *
     * @param valor - Literal IPv4 decimal.
     * @return Quatro bytes do endereço.
     * @throws ValidacaoException Se o formato IPv4 for inválido.
     */
    private static byte[] interpretarIpv4Numerico(String valor) {
        String[] octetos = valor.split("\\.", -1);
        if (octetos.length != 4) {
            throw new ValidacaoException("Politica de destino invalida.");
        }

        byte[] endereco = new byte[4];
        for (int indice = 0; indice < octetos.length; indice++) {
            String octeto = octetos[indice];
            if (octeto.isEmpty()
                    || octeto.length() > 3
                    || octeto.length() > 1 && octeto.charAt(0) == '0'
                    || !somenteDigitosAscii(octeto)) {
                throw new ValidacaoException("Politica de destino invalida.");
            }

            int valorOcteto = Integer.parseInt(octeto);
            if (valorOcteto > 255) {
                throw new ValidacaoException("Politica de destino invalida.");
            }
            endereco[indice] = (byte) valorOcteto;
        }

        return endereco;
    }

    /**
     * Interpreta IPv6 hexadecimal, sem zona e sem componentes hostname.
     *
     * @param valor - Literal IPv6.
     * @return Dezesseis bytes do endereço.
     * @throws ValidacaoException Se o formato IPv6 for inválido.
     */
    private static byte[] interpretarIpv6Numerico(String valor) {
        if (valor.indexOf('%') >= 0) {
            throw new ValidacaoException("Politica de destino invalida.");
        }

        int ponto = valor.indexOf('.');
        if (ponto >= 0) {
            int ultimoSeparador = valor.lastIndexOf(':');
            if (ultimoSeparador < 0) {
                throw new ValidacaoException("Politica de destino invalida.");
            }

            byte[] caudaIpv4 = interpretarIpv4Numerico(
                    valor.substring(ultimoSeparador + 1));
            int grupoAlto = (Byte.toUnsignedInt(caudaIpv4[0]) << 8)
                    | Byte.toUnsignedInt(caudaIpv4[1]);
            int grupoBaixo = (Byte.toUnsignedInt(caudaIpv4[2]) << 8)
                    | Byte.toUnsignedInt(caudaIpv4[3]);
            String gruposHexadecimais = valor.substring(0, ultimoSeparador + 1)
                    + Integer.toHexString(grupoAlto)
                    + ":"
                    + Integer.toHexString(grupoBaixo);
            return interpretarIpv6Numerico(gruposHexadecimais);
        }

        if (!somenteHexadecimalIpv6(valor)) {
            throw new ValidacaoException("Politica de destino invalida.");
        }

        int compressao = valor.indexOf("::");
        List<Integer> grupos = new ArrayList<>(8);

        if (compressao >= 0) {
            if (valor.indexOf("::", compressao + 2) >= 0) {
                throw new ValidacaoException("Politica de destino invalida.");
            }

            String ladoEsquerdo = valor.substring(0, compressao);
            String ladoDireito = valor.substring(compressao + 2);
            List<Integer> esquerda = interpretarGruposIpv6(ladoEsquerdo);
            List<Integer> direita = interpretarGruposIpv6(ladoDireito);
            int gruposAusentes = 8 - esquerda.size() - direita.size();

            if (gruposAusentes < 1) {
                throw new ValidacaoException("Politica de destino invalida.");
            }

            grupos.addAll(esquerda);
            for (int indice = 0; indice < gruposAusentes; indice++) {
                grupos.add(0);
            }
            grupos.addAll(direita);
        } else {
            grupos.addAll(interpretarGruposIpv6(valor));
            if (grupos.size() != 8) {
                throw new ValidacaoException("Politica de destino invalida.");
            }
        }

        if (grupos.size() != 8) {
            throw new ValidacaoException("Politica de destino invalida.");
        }

        byte[] endereco = new byte[16];
        for (int indice = 0; indice < grupos.size(); indice++) {
            int grupo = grupos.get(indice);
            endereco[indice * 2] = (byte) (grupo >>> 8);
            endereco[indice * 2 + 1] = (byte) grupo;
        }

        return endereco;
    }

    /**
     * Interpreta os grupos hexadecimais de uma das partes de um IPv6.
     *
     * @param valor - Parte esquerda, direita ou endereço sem compressão.
     * @return Valores dos grupos em ordem.
     */
    private static List<Integer> interpretarGruposIpv6(String valor) {
        List<Integer> grupos = new ArrayList<>();
        if (valor.isEmpty()) {
            return grupos;
        }

        for (String grupo : valor.split(":", -1)) {
            if (grupo.isEmpty() || grupo.length() > 4) {
                throw new ValidacaoException("Politica de destino invalida.");
            }
            grupos.add(Integer.parseInt(grupo, 16));
        }

        return grupos;
    }

    /**
     * Confirma o alfabeto permitido para os grupos IPv6 numéricos.
     *
     * @param valor - Literal a verificar.
     * @return {@code true} somente para hexadecimais e separadores de grupo.
     */
    private static boolean somenteHexadecimalIpv6(String valor) {
        if (valor.isEmpty()) {
            return false;
        }
        for (int indice = 0; indice < valor.length(); indice++) {
            char caractere = valor.charAt(indice);
            boolean hexadecimal = caractere >= '0' && caractere <= '9'
                    || caractere >= 'a' && caractere <= 'f'
                    || caractere >= 'A' && caractere <= 'F';
            if (!hexadecimal && caractere != ':') {
                return false;
            }
        }
        return true;
    }

    /**
     * Confirma dígitos ASCII decimais.
     *
     * @param valor - Texto a verificar.
     * @return {@code true} quando todos os caracteres forem dígitos ASCII.
     */
    private static boolean somenteDigitosAscii(String valor) {
        for (int indice = 0; indice < valor.length(); indice++) {
            char caractere = valor.charAt(indice);
            if (caractere < '0' || caractere > '9') {
                return false;
            }
        }
        return true;
    }

    /**
     * Rejeita destinos especiais, exceto loopback explicitamente habilitado em
     * desenvolvimento. Endereços privados são aceitos somente por autorização
     * explícita e exata na política.
     *
     * @param endereco - Endereço a validar.
     * @param ambiente - Ambiente confiável da aplicação.
     * @param loopbackPermitido - Autorização explícita de loopback.
     * @throws ValidacaoException Se o endereço não puder ser autorizado.
     */
    private static void validarEndereco(
            InetAddress endereco,
            Ambiente ambiente,
            boolean loopbackPermitido) {

        if (endereco == null) {
            throw new ValidacaoException("Destino de banco nao autorizado.");
        }

        boolean ipv6ComEscopo = endereco instanceof Inet6Address ipv6
                && (ipv6.getScopeId() != 0 || ipv6.getScopedInterface() != null);
        boolean broadcastIpv4 = endereco instanceof Inet4Address
                && endereco.getAddress()[0] == (byte) 255
                && endereco.getAddress()[1] == (byte) 255
                && endereco.getAddress()[2] == (byte) 255
                && endereco.getAddress()[3] == (byte) 255;
        boolean loopbackBloqueado = endereco.isLoopbackAddress()
                && (ambiente != Ambiente.DESENVOLVIMENTO || !loopbackPermitido);

        if (endereco.isAnyLocalAddress()
                || endereco.isMulticastAddress()
                || endereco.isLinkLocalAddress()
                || ipv6ComEscopo
                || broadcastIpv4
                || loopbackBloqueado) {
            throw new ValidacaoException("Destino de banco nao autorizado.");
        }
    }

    /**
     * Valida a faixa de portas TCP.
     *
     * @param porta - Porta a validar.
     * @throws ValidacaoException Se estiver fora do intervalo permitido.
     */
    private static void validarPorta(int porta) {
        if (porta < 1 || porta > 65535) {
            throw new ValidacaoException("Destino de banco nao autorizado.");
        }
    }

    /**
     * Compara a política por conteúdo. A igualdade dos conjuntos de endereços
     * independe da ordem de configuração.
     *
     * @param objeto - Objeto a comparar.
     * @return {@code true} quando ambiente e regras forem iguais.
     */
    @Override
    public boolean equals(Object objeto) {
        if (this == objeto) {
            return true;
        }
        if (!(objeto instanceof PoliticaDestinoTenant outra)) {
            return false;
        }
        return loopbackAutorizado == outra.loopbackAutorizado
                && ambiente == outra.ambiente
                && destinosPorServidor.equals(outra.destinosPorServidor);
    }

    /**
     * Calcula hash compatível com a igualdade por conteúdo.
     *
     * @return Hash da política.
     */
    @Override
    public int hashCode() {
        return Objects.hash(ambiente, loopbackAutorizado, destinosPorServidor);
    }

    /**
     * Evita incluir hosts e IPs internos na representação textual.
     *
     * @return Representação sem os destinos configurados.
     */
    @Override
    public String toString() {
        return "PoliticaDestinoTenant[ambiente=" + ambiente
                + ", quantidadeDestinos=" + destinosPorServidor.size() + "]";
    }

    /**
     * Ambientes permitidos para a configuração confiável do processo.
     */
    enum Ambiente {
        DESENVOLVIMENTO,
        HOMOLOGACAO,
        PRODUCAO
    }

    /**
     * Regra externa de endpoint, com IPs recebidos somente como literais
     * numéricos IPv4 ou IPv6.
     */
    static final class DestinoPermitido {

        private final HostnameServidorBanco hostname;
        private final int porta;
        private final Set<InetAddress> enderecosAutorizados;

        /**
         * Cria uma regra de destino validada.
         *
         * @param hostname - Hostname DNS canônico autorizado.
         * @param porta - Porta TCP autorizada.
         * @param enderecosNumericos - IPs literais da configuração externa.
         * @throws ValidacaoException Se algum valor estiver ausente ou inválido.
         */
        DestinoPermitido(
                HostnameServidorBanco hostname,
                int porta,
                Collection<String> enderecosNumericos) {

            if (hostname == null || enderecosNumericos == null || enderecosNumericos.isEmpty()) {
                throw new ValidacaoException("Politica de destino invalida.");
            }

            validarPorta(porta);
            Set<InetAddress> enderecos = new HashSet<>();
            for (String enderecoNumerico : enderecosNumericos) {
                enderecos.add(interpretarEnderecoNumerico(enderecoNumerico));
            }

            this.hostname = hostname;
            this.porta = porta;
            this.enderecosAutorizados = Set.copyOf(enderecos);
        }

        HostnameServidorBanco hostname() {
            return hostname;
        }

        int porta() {
            return porta;
        }

        Set<InetAddress> enderecosAutorizados() {
            return enderecosAutorizados;
        }

        @Override
        public boolean equals(Object objeto) {
            if (this == objeto) {
                return true;
            }
            if (!(objeto instanceof DestinoPermitido outro)) {
                return false;
            }
            return porta == outro.porta
                    && hostname.equals(outro.hostname)
                    && enderecosAutorizados.equals(outro.enderecosAutorizados);
        }

        @Override
        public int hashCode() {
            return Objects.hash(hostname, porta, enderecosAutorizados);
        }

        @Override
        public String toString() {
            return "DestinoPermitido[restrito]";
        }
    }

    /**
     * Snapshot interno consumido pelo socket factory para uma conexão física.
     */
    static final class AutorizacaoSocket {

        private final Ambiente ambiente;
        private final boolean loopbackPermitido;
        private final HostnameServidorBanco hostname;
        private final int porta;
        private final Set<InetAddress> enderecosAutorizados;

        private AutorizacaoSocket(
                Ambiente ambiente,
                boolean loopbackPermitido,
                HostnameServidorBanco hostname,
                int porta,
                Set<InetAddress> enderecosAutorizados) {
            this.ambiente = ambiente;
            this.loopbackPermitido = loopbackPermitido;
            this.hostname = hostname;
            this.porta = porta;
            this.enderecosAutorizados = enderecosAutorizados;
        }

        /**
         * Valida a lista DNS da tentativa física atual.
         *
         * @param resolvidos - Todos os IPs retornados pelo resolvedor.
         * @throws ValidacaoException Se a resposta contiver qualquer IP não autorizado.
         */
        void validarEnderecosResolvidos(InetAddress[] resolvidos) {
            PoliticaDestinoTenant.validarEnderecosResolvidos(
                    resolvidos,
                    enderecosAutorizados,
                    ambiente,
                    loopbackPermitido);
        }

        HostnameServidorBanco hostname() {
            return hostname;
        }

        int porta() {
            return porta;
        }

        @Override
        public String toString() {
            return "AutorizacaoSocket[restrita]";
        }
    }
}
