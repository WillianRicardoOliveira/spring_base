package com.empresa.erp.core.tenant.conexao;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.util.Properties;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.HashSet;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import com.empresa.erp.domain.base.model.StatusEnum;

@EnabledIfEnvironmentVariable(named = "DPT_IT_ONBOARDING_PREPARAR_CENTRAL", matches = "true")
@org.junit.jupiter.api.Tag("integracao-externa")
class OnboardingOperadoresIsoladoFixtureTest {

    private static final List<String> FUNCOES = List.of("PROVISIONAR", "RECONCILIAR", "ATIVAR");
    private static final int ATIVO = StatusEnum.ATIVO.ordinal();


    private static final String EMAIL_DEV = "operador-provisionar@dpt-dev.invalid";
    private static final String PERFIL_DEV = "DPT dev PROVISIONAR";
    private static final String AUTORIDADE_DEV = "PLATAFORMA_TENANT_PROVISIONAR";

    public static void main(String[] args) throws Exception {
        org.junit.jupiter.api.Assumptions.abort("Preparação manual de operadores isolados desabilitada.");

        boolean autoridades = args.length == 2 && "--autoridades-dev-63268".equals(args[0]);
        if (args.length != 2 || (!autoridades && !"--operador-dev-63268".equals(args[0]))) {
            throw new IllegalArgumentException("Modo manual de desenvolvimento obrigatório.");
        }
        var in = new BufferedReader(new InputStreamReader(System.in));
        var propriedades = new Properties();
        propriedades.setProperty("user", "dpt_dev_operador_boot");
        propriedades.setProperty("password", in.readLine());
        propriedades.setProperty("sslMode", "VERIFY_IDENTITY");
        propriedades.setProperty("trustCertificateKeyStoreUrl", Path.of(args[1]).toUri().toString());
        propriedades.setProperty("trustCertificateKeyStoreType", "PKCS12");
        propriedades.setProperty("trustCertificateKeyStorePassword", in.readLine());
        propriedades.setProperty("fallbackToSystemTrustStore", "false");
        propriedades.setProperty("connectTimeout", "5000");
        propriedades.setProperty("socketTimeout", "10000");
        String senhaOperador = in.readLine();
        String senhaCandidato = autoridades ? in.readLine() : null;
        if (!credencialValida(senhaOperador)
                || (autoridades && (!credencialValida(senhaCandidato) || senhaOperador.equals(senhaCandidato)))) {
            throw new IllegalArgumentException("Credencial sintética inválida.");
        }

        try (var conexao = DriverManager.getConnection("jdbc:mysql://127.0.0.1:63268/erp_dpt_dev_central",
                propriedades)) {
            conferirAmbienteDev(conexao);
            conexao.setAutoCommit(false);
            try {
                if (autoridades) {
                    var preparados = prepararAutoridadesDev(conexao, senhaOperador, senhaCandidato);
                    conexao.commit();
                    System.out.println("Atribuidor=" + preparados.atribuidor() + ", candidato="
                            + preparados.candidato() + ", perfil reconciliador=" + preparados.perfilReconciliador());
                    return;
                }
                long operador = prepararOperadorDev(conexao, senhaOperador);
                conexao.commit();
                System.out.println("Operador sintético confirmado: id=" + operador + ", autoridade=" + AUTORIDADE_DEV);
            } finally {
                conexao.rollback();
            }
        } catch (SQLException falha) {
            System.err.println("Bootstrap dev recusado: SQLSTATE=" + falha.getSQLState()
                    + ", código=" + falha.getErrorCode());
            System.exit(1);
        }
    }

    private static boolean credencialValida(String senha) {
        return senha != null && senha.matches("[A-F0-9]{48}");
    }

    private record AutoridadesDev(long atribuidor, long candidato, long perfilReconciliador) {}

    private static AutoridadesDev prepararAutoridadesDev(Connection conexao, String senhaAtribuidor,
            String senhaCandidato) throws SQLException {
        // O bloqueio nomeado fica na mesma conexão até commit/rollback e fechamento pela entrada manual.
        exigirDev(idUnico(conexao, "SELECT GET_LOCK('dpt:63268:bootstrap-autoridades', 5)") == 1);
        String autoridade = "PLATAFORMA_TENANT_ATRIBUIR_AUTORIDADE";
        long permissao = idUnico(conexao, """
                SELECT id FROM permissao WHERE chave = ? AND status = 0
                  AND escopo = 'PLATAFORMA' AND sistema = TRUE FOR SHARE
                """, autoridade);
        exigirDev(permissao > 0);
        String emailAtribuidor = "operador-atribuidor@dpt-dev.invalid";
        String emailCandidato = "operador-reconciliar@dpt-dev.invalid";
        String nomePerfilAtribuidor = "DPT dev ATRIBUIR_AUTORIDADE";
        String nomePerfilReconciliador = "DPT dev RECONCILIAR";

        long existenteAtribuidor = idUnico(conexao, "SELECT id FROM usuario WHERE email = ? FOR SHARE", emailAtribuidor);
        long existenteCandidato = idUnico(conexao, "SELECT id FROM usuario WHERE email = ? FOR SHARE", emailCandidato);
        long existentePerfilAtribuidor = idUnico(conexao, "SELECT id FROM perfil_plataforma WHERE nome = ? FOR SHARE",
                nomePerfilAtribuidor);
        long existentePerfilReconciliador = idUnico(conexao, "SELECT id FROM perfil_plataforma WHERE nome = ? FOR SHARE",
                nomePerfilReconciliador);
        boolean inicial = existenteAtribuidor == 0 && existenteCandidato == 0
                && existentePerfilAtribuidor == 0 && existentePerfilReconciliador == 0;
        exigirDev(inicial || (existenteAtribuidor > 0 && existenteCandidato > 0
                && existentePerfilAtribuidor > 0 && existentePerfilReconciliador > 0));

        long atribuidor = usuarioDev(conexao, emailAtribuidor, senhaAtribuidor);
        long candidato = usuarioDev(conexao, emailCandidato, senhaCandidato);
        exigirDev(atribuidor != candidato);
        long perfilAtribuidor = perfilDev(conexao, nomePerfilAtribuidor);
        long perfilReconciliador = perfilDev(conexao, nomePerfilReconciliador);
        exigirDev(perfilAtribuidor != perfilReconciliador);

        long membro = idUnico(conexao, """
                SELECT id_perfil_plataforma FROM usuario_perfil_plataforma WHERE id_usuario = ? FOR SHARE
                """, atribuidor);
        long acesso = idUnico(conexao, """
                SELECT id_permissao FROM perfil_plataforma_permissao WHERE id_perfil_plataforma = ? FOR SHARE
                """, perfilAtribuidor);
        if (inicial) {
            exigirDev(membro == 0 && acesso == 0);
            exigirDev(idUnico(conexao, """
                    SELECT id_usuario FROM usuario_perfil_plataforma WHERE id_perfil_plataforma = ? FOR SHARE
                    """, perfilAtribuidor) == 0);
            inserir(conexao, """
                    INSERT INTO perfil_plataforma_permissao
                      (id_perfil_plataforma, id_permissao, status, criado_em) VALUES (?, ?, ?, UTC_TIMESTAMP())
                    """, perfilAtribuidor, permissao, ATIVO);
            inserir(conexao, """
                    INSERT INTO usuario_perfil_plataforma
                      (id_usuario, id_perfil_plataforma, status, criado_em) VALUES (?, ?, ?, UTC_TIMESTAMP())
                    """, atribuidor, perfilAtribuidor, ATIVO);
        } else {
            exigirDev(membro == perfilAtribuidor && acesso == permissao);
        }
        exigirDev(idUnico(conexao, """
                SELECT u.id FROM usuario u
                JOIN usuario_perfil_plataforma m ON m.id_usuario = u.id AND m.status = 0
                JOIN perfil_plataforma_permissao p ON p.id_perfil_plataforma = m.id_perfil_plataforma AND p.status = 0
                WHERE u.id = ? AND m.id_perfil_plataforma = ? AND p.id_permissao = ? FOR SHARE
                """, atribuidor, perfilAtribuidor, permissao) == atribuidor);
        exigirDev(idUnico(conexao, """
                SELECT id_usuario FROM usuario_perfil_plataforma WHERE id_perfil_plataforma = ? FOR SHARE
                """, perfilAtribuidor) == atribuidor);
        exigirDev(idUnico(conexao, """
                SELECT id_perfil_plataforma FROM usuario_perfil_plataforma WHERE id_usuario = ? FOR SHARE
                """, candidato) == 0);
        exigirDev(idUnico(conexao, """
                SELECT id_usuario FROM usuario_perfil_plataforma WHERE id_perfil_plataforma = ? FOR SHARE
                """, perfilReconciliador) == 0);
        exigirDev(idUnico(conexao, """
                SELECT id_permissao FROM perfil_plataforma_permissao WHERE id_perfil_plataforma = ? FOR SHARE
                """, perfilReconciliador) == 0);
        return new AutoridadesDev(atribuidor, candidato, perfilReconciliador);
    }

    private static long usuarioDev(Connection conexao, String email, String senha) throws SQLException {
        long id = idUnico(conexao, "SELECT id FROM usuario WHERE email = ? FOR SHARE", email);
        if (id == 0) {
            return inserir(conexao, """
                    INSERT INTO usuario (email, senha, status, criado_em) VALUES (?, ?, ?, UTC_TIMESTAMP())
                    """, email, new BCryptPasswordEncoder().encode(senha), ATIVO);
        }
        exigirDev(idUnico(conexao, "SELECT id FROM usuario WHERE id = ? AND status = 0 FOR SHARE", id) == id);
        return id;
    }

    private static long perfilDev(Connection conexao, String nome) throws SQLException {
        long id = idUnico(conexao, "SELECT id FROM perfil_plataforma WHERE nome = ? FOR SHARE", nome);
        if (id == 0) {
            return inserir(conexao, """
                    INSERT INTO perfil_plataforma (nome, status, criado_em) VALUES (?, ?, UTC_TIMESTAMP())
                    """, nome, ATIVO);
        }
        exigirDev(idUnico(conexao, """
                SELECT id FROM perfil_plataforma WHERE id = ? AND status = 0 AND tipo_sistema IS NULL FOR SHARE
                """, id) == id);
        return id;
    }

    private static long idUnico(Connection conexao, String sql, Object... parametros) throws SQLException {
        try (var consulta = conexao.prepareStatement(sql)) {
            for (int i = 0; i < parametros.length; i++) {
                consulta.setObject(i + 1, parametros[i]);
            }
            try (var linhas = consulta.executeQuery()) {
                if (!linhas.next()) {
                    return 0;
                }
                long id = linhas.getLong(1);
                exigirDev(!linhas.next());
                return id;
            }
        }
    }

    private static void conferirAmbienteDev(Connection conexao) throws SQLException {
        try (var comando = conexao.createStatement();
                var dados = comando.executeQuery("""
                        SELECT @@server_uuid, @@port, DATABASE(), CURRENT_USER(), CURRENT_ROLE(),
                               @@mandatory_roles, @@require_secure_transport
                        """)) {
            exigirDev(dados.next() && "9ad6808a-f33d-11f1-bc95-f854f684813e".equals(dados.getString(1))
                    && dados.getInt(2) == 63268 && "erp_dpt_dev_central".equals(dados.getString(3))
                    && "dpt_dev_operador_boot@localhost".equals(dados.getString(4))
                    && "NONE".equals(dados.getString(5)) && dados.getString(6).isEmpty() && dados.getBoolean(7));
        }
        try (var comando = conexao.createStatement();
                var tls = comando.executeQuery("SHOW SESSION STATUS LIKE 'Ssl_cipher'")) {
            exigirDev(tls.next() && !tls.getString(2).isBlank());
        }
    }

    private static long prepararOperadorDev(Connection conexao, String senha) throws SQLException {
        try (var comando = conexao.createStatement();
                var atual = comando.executeQuery("SELECT id FROM usuario ORDER BY id LIMIT 2 FOR SHARE")) {
            if (atual.next()) {
                long operador = atual.getLong(1);
                exigirDev(!atual.next() && operadorDevValido(conexao, operador));
                return operador;
            }
        }

        long permissao;
        try (var comando = conexao.prepareStatement("""
                SELECT id FROM permissao WHERE chave = ? AND status = 0
                  AND escopo = 'PLATAFORMA' AND sistema = TRUE FOR SHARE
                """)) {
            comando.setString(1, AUTORIDADE_DEV);
            try (var dados = comando.executeQuery()) {
                exigirDev(dados.next());
                permissao = dados.getLong(1);
                exigirDev(!dados.next());
            }
        }

        long operador = inserir(conexao, """
                INSERT INTO usuario (email, senha, status, criado_em) VALUES (?, ?, ?, UTC_TIMESTAMP())
                """, EMAIL_DEV, new BCryptPasswordEncoder().encode(senha), ATIVO);
        long perfil = inserir(conexao, """
                INSERT INTO perfil_plataforma (nome, status, criado_em) VALUES (?, ?, UTC_TIMESTAMP())
                """, PERFIL_DEV, ATIVO);
        inserir(conexao, """
                INSERT INTO perfil_plataforma_permissao
                    (id_perfil_plataforma, id_permissao, status, criado_em) VALUES (?, ?, ?, UTC_TIMESTAMP())
                """, perfil, permissao, ATIVO);
        inserir(conexao, """
                INSERT INTO usuario_perfil_plataforma
                    (id_usuario, id_perfil_plataforma, status, criado_em) VALUES (?, ?, ?, UTC_TIMESTAMP())
                """, operador, perfil, ATIVO);
        exigirDev(operadorDevValido(conexao, operador));
        return operador;
    }

    private static boolean operadorDevValido(Connection conexao, long operador) throws SQLException {
        try (var comando = conexao.prepareStatement("""
                SELECT u.email, f.nome, p.chave, p.escopo, p.sistema
                FROM usuario u
                JOIN usuario_perfil_plataforma m ON m.id_usuario = u.id AND m.status = 0
                JOIN perfil_plataforma f ON f.id = m.id_perfil_plataforma AND f.status = 0
                JOIN perfil_plataforma_permissao g ON g.id_perfil_plataforma = f.id AND g.status = 0
                JOIN permissao p ON p.id = g.id_permissao AND p.status = 0
                WHERE u.id = ? AND u.status = 0 FOR SHARE
                """)) {
            comando.setLong(1, operador);
            try (var dados = comando.executeQuery()) {
                return dados.next() && EMAIL_DEV.equals(dados.getString(1)) && PERFIL_DEV.equals(dados.getString(2))
                        && AUTORIDADE_DEV.equals(dados.getString(3)) && "PLATAFORMA".equals(dados.getString(4))
                        && dados.getBoolean(5) && !dados.next();
            }
        }
    }

    private static void exigirDev(boolean condicao) {
        if (!condicao) {
            throw new IllegalStateException("Identidade, escopo ou estado do operador incompatível.");
        }
    }
    @Test
    void preparaTresOperadoresEmCatalogoCentralDescartavel() throws Exception {
        org.junit.jupiter.api.Assumptions.abort("Preparação dos três operadores no catálogo central descartável desabilitada.");

        var senhas = new BCryptPasswordEncoder();
        var hashes = new java.util.ArrayList<String>();
        var entradas = new HashSet<String>();
        for (String funcao : FUNCOES) {
            String senha = OnboardingMySqlIsoladoFixture.ambiente("DPT_IT_ONBOARDING_OPERADOR_" + funcao + "_SENHA");
            assertTrue(senha.getBytes(java.nio.charset.StandardCharsets.UTF_8).length <= 72 && entradas.add(senha),
                    "Use senhas sintéticas distintas e compatíveis com BCrypt.");
            hashes.add(senhas.encode(senha));
        }
        try (var conexao = OnboardingMySqlIsoladoFixture.conectar("DPT_IT_ONBOARDING_CENTRAL_FIXTURE",
                "erpdptcentralfixture[a-z0-9_]{1,37}", false)) {
            conexao.setAutoCommit(false);
            try {
                for (int i = 0; i < FUNCOES.size(); i++) {
                    criarOperador(conexao, FUNCOES.get(i), hashes.get(i));
                }
                conexao.commit();
            } finally {
                conexao.rollback();
            }
        } catch (SQLException falha) {
            throw new AssertionError("A preparação dos operadores isolados falhou.");
        }
    }

    private static void criarOperador(Connection conexao, String funcao, String hash) throws SQLException {
        long permissao;
        try (var consulta = conexao.prepareStatement("SELECT id FROM permissao WHERE chave = ? AND status = ?")) {
            consulta.setString(1, "PLATAFORMA_TENANT_" + funcao);
            consulta.setInt(2, ATIVO);
            try (var linha = consulta.executeQuery()) {
                assertTrue(linha.next(), "Autoridade aprovada ausente ou inativa.");
                permissao = linha.getLong(1);
            }
        }
        String email = "operador-" + funcao.toLowerCase(java.util.Locale.ROOT) + "@onboarding.invalid";
        long usuario = inserir(conexao, "INSERT INTO usuario (email, senha, status) VALUES (?, ?, ?)", email, hash, ATIVO);
        long perfil = inserir(conexao, "INSERT INTO perfil_plataforma (nome, status) VALUES (?, ?)",
                "DPT isolado " + funcao, ATIVO);
        inserir(conexao, "INSERT INTO perfil_plataforma_permissao (id_perfil_plataforma, id_permissao, status) "
                + "VALUES (?, ?, ?)", perfil, permissao, ATIVO);
        inserir(conexao, "INSERT INTO usuario_perfil_plataforma (id_usuario, id_perfil_plataforma, status) "
                + "VALUES (?, ?, ?)", usuario, perfil, ATIVO);
    }

    private static long inserir(Connection conexao, String sql, Object... parametros) throws SQLException {
        try (var comando = conexao.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            for (int i = 0; i < parametros.length; i++) {
                comando.setObject(i + 1, parametros[i]);
            }
            assertEquals(1, comando.executeUpdate());
            try (var chaves = comando.getGeneratedKeys()) {
                assertTrue(chaves.next());
                return chaves.getLong(1);
            }
        }
    }
}
