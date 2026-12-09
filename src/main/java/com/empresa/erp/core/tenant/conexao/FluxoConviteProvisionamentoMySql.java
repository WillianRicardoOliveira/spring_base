package com.empresa.erp.core.tenant.conexao;

import java.nio.ByteBuffer;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

import com.empresa.erp.core.tenant.conexao.CriptografiaConviteProvisionamento.Envelope;
import com.empresa.erp.core.tenant.conexao.CriptografiaConviteProvisionamento.Vinculo;
import com.empresa.erp.core.tenant.conexao.RegistroObservacaoProvisionamento.Conta;
import com.empresa.erp.core.tenant.conexao.RegistroObservacaoProvisionamento.Evidencia;
import com.empresa.erp.domain.plataforma.organizacao.convite.record.ConviteOrganizacaoRecord;
import com.empresa.erp.domain.plataforma.tenant.provisionamento.EfeitosExternosProvisionamentoTenantPort.EstadoEfeito;
import com.empresa.erp.domain.plataforma.tenant.provisionamento.EfeitosExternosProvisionamentoTenantPort.Identidade;
import com.empresa.erp.domain.plataforma.tenant.repository.OperacaoProvisionamentoTenantPlataformaRepository.IntencaoEfeito;
import com.mysql.cj.jdbc.MysqlDataSource;

/** Acesso dedicado ao ciclo posterior ao registro do convite. */
final class FluxoConviteProvisionamentoMySql {

    private final PoliticaDestinoTenant politica;
    private final ConfiguradorPoolTenant.Parametros parametros;
    private final ResolvedorCredencialBancoTenantPort segredos;
    private final CriptografiaConviteProvisionamento criptografia;
    private final EntregaConviteProvisionamentoPort entrega;
    private final String host;
    private final String usuarioCriacao;
    private final Semaphore vagas;

    FluxoConviteProvisionamentoMySql(PoliticaDestinoTenantProperties politica,
            ConfiguradorPoolTenant.Parametros parametros, ResolvedorCredencialBancoTenantPort segredos,
            ChaveConviteProvisionamentoPort chaves, EntregaConviteProvisionamentoPort entrega,
            String host, String contaCriacao, int concorrencia) {
        if (!host.matches("[A-Za-z0-9_.:-]{1,255}") || !contaCriacao.contains("@")) {
            throw new IllegalArgumentException("Identidade de onboarding invalida.");
        }
        this.politica = politica.politica();
        this.parametros = parametros;
        this.segredos = segredos;
        this.criptografia = new CriptografiaConviteProvisionamento(chaves);
        this.entrega = entrega;
        this.host = host;
        this.usuarioCriacao = contaCriacao.substring(0, contaCriacao.indexOf('@'));
        this.vagas = new Semaphore(concorrencia);
    }

    EstadoEfeito enviar(Identidade identidade, MetadadosConexaoTenant alvo, Evidencia prova,
            ConviteOrganizacaoRecord dados, String subdominio, IntencaoEfeito registro, IntencaoEfeito envio,
            long expira, BooleanSupplier vigente, Supplier<IntencaoEfeito> autorizar) {
        Convite convite = usar(alvo, prova, identidade, expira, vigente,
                conexao -> consultar(conexao, identidade, dados, registro, expira, false));
        if (convite == null) {
            return EstadoEfeito.INDETERMINADO;
        }
        if ("CONFIRMADO".equals(convite.envio())) {
            return envio == null ? EstadoEfeito.INDETERMINADO : EstadoEfeito.CONCLUIDO_CONFIRMADO;
        }
        if ("RECUSADO".equals(convite.envio())) {
            return EstadoEfeito.PARCIAL_CONFIRMADO;
        }
        if (!convite.valido() || !"PENDENTE".equals(convite.estado()) || convite.aceito()
                || convite.envelope() == null || envio != null) {
            return EstadoEfeito.INDETERMINADO;
        }
        var vinculo = new Vinculo(identidade.tenantId(), identidade.operacaoId(), convite.id(), convite.expiraUtc());
        if (autorizar == null) {
            return criptografia.confirmaHash(convite.envelope(), vinculo, convite.hash())
                    ? EstadoEfeito.AUSENTE_CONFIRMADO : EstadoEfeito.INDETERMINADO;
        }
        if (entrega == null || !vigente.getAsBoolean()) {
            return EstadoEfeito.INDETERMINADO;
        }
        String token = criptografia.abrirParaEnvio(convite.envelope(), vinculo, convite.hash());
        IntencaoEfeito intencao = autorizar.get();
        long restante = TimeUnit.NANOSECONDS.toMillis(expira - System.nanoTime());
        if (intencao == null || restante <= 0 || !vigente.getAsBoolean()
                || !convite.expiraUtc().isAfter(LocalDateTime.now(java.time.ZoneOffset.UTC))) {
            return EstadoEfeito.INDETERMINADO;
        }
        EntregaConviteProvisionamentoPort.Resultado resultado = entrega.entregar(intencao.chave(),
                identidade.operacaoId(), subdominio, dados.emailAdministrador(), dados.nomeOrganizacao(),
                token, convite.expiraUtc(), restante);
        if (resultado == null || resultado == EntregaConviteProvisionamentoPort.Resultado.INDETERMINADO) {
            return EstadoEfeito.INDETERMINADO;
        }
        Boolean gravado = usar(alvo, prova, identidade, expira, vigente, conexao ->
                registrarResultado(conexao, identidade, dados, registro, convite.id(), resultado, expira, vigente));
        return Boolean.TRUE.equals(gravado)
                ? resultado == EntregaConviteProvisionamentoPort.Resultado.CONFIRMADO
                    ? EstadoEfeito.CONCLUIDO_CONFIRMADO : EstadoEfeito.PARCIAL_CONFIRMADO
                : EstadoEfeito.INDETERMINADO;
    }

    boolean consultarResgate(Identidade identidade, MetadadosConexaoTenant alvo, Evidencia prova,
            ConviteOrganizacaoRecord dados, IntencaoEfeito registro, String hash,
            long expira, BooleanSupplier vigente) {
        return Boolean.TRUE.equals(usar(alvo, prova, identidade, expira, vigente, conexao -> {
            Convite convite = consultar(conexao, identidade, dados, registro, expira, false);
            return convite != null && convite.valido() && "PENDENTE".equals(convite.estado())
                    && !convite.aceito() && !"RECUSADO".equals(convite.envio()) && confereHash(convite, hash)
                    && vigente.getAsBoolean();
        }));
    }

    boolean confirmarAceitePersistido(Identidade identidade, MetadadosConexaoTenant alvo, Evidencia prova,
            ConviteOrganizacaoRecord dados, IntencaoEfeito registro, long expira, BooleanSupplier vigente) {
        return Boolean.TRUE.equals(usar(alvo, prova, identidade, expira, vigente, conexao -> {
            Convite convite = consultar(conexao, identidade, dados, registro, expira, false);
            return convite != null && convite.aceito() && convite.credencialDefinida() && convite.aceitoEm().isBefore(convite.expiraUtc())
                    && vigente.getAsBoolean();
        }));
    }

    boolean aceitarResgate(Identidade identidade, MetadadosConexaoTenant alvo, Evidencia prova,
            ConviteOrganizacaoRecord dados, IntencaoEfeito registro, String hash,
            long expira, BooleanSupplier vigente, boolean somenteConfirmacao, Supplier<String> protegerSenha) {
        return Boolean.TRUE.equals(usar(alvo, prova, identidade, expira, vigente, conexao -> {
            var previo = consultar(conexao, identidade, dados, registro, expira, false);
            if (previo == null || (hash != null && (!previo.valido() || !confereHash(previo, hash)))) {
                return false;
            }
            String senhaProtegida = somenteConfirmacao || previo.aceito() || hash == null
                    || !"PENDENTE".equals(previo.estado()) || "RECUSADO".equals(previo.envio())
                    ? null : protegerSenha.get();
            if (!vigente.getAsBoolean()) {
                return false;
            }
            conexao.setAutoCommit(false);
            try {
                Convite convite = consultar(conexao, identidade, dados, registro, expira, true);
                if (convite == null || !vigente.getAsBoolean()
                        || (hash != null && (!convite.valido() || !confereHash(convite, hash)))) {
                    conexao.rollback();
                    return false;
                }
                if (convite.aceito()) {
                    conexao.rollback();
                    return convite.credencialDefinida();
                }
                if (somenteConfirmacao || hash == null || senhaProtegida == null || !"PENDENTE".equals(convite.estado())
                        || "RECUSADO".equals(convite.envio())) {
                    conexao.rollback();
                    return false;
                }
                try (var comando = conexao.prepareStatement("""
                        UPDATE convite_organizacao SET status = 'ACEITO', aceito_em = UTC_TIMESTAMP(),
                            email_pendente = NULL, atualizado_em = UTC_TIMESTAMP(),
                            provisionamento_credencial_em = UTC_TIMESTAMP(6)
                        WHERE id = ? AND status = 'PENDENTE' AND aceito_em IS NULL
                          AND expira_em > UTC_TIMESTAMP() AND removido_em IS NULL
                        """)) {
                    SondaObservacaoProvisionamentoMySql.limitarConsulta(comando, expira);
                    comando.setLong(1, convite.id());
                    if (comando.executeUpdate() != 1) {
                        conexao.rollback();
                        return false;
                    }
                }
                try (var comando = conexao.prepareStatement("""
                        INSERT INTO convite_provisionamento_credencial (convite_id, senha_hash)
                        VALUES (?, ?)
                        """)) {
                    SondaObservacaoProvisionamentoMySql.limitarConsulta(comando, expira);
                    comando.setLong(1, convite.id());
                    comando.setString(2, senhaProtegida);
                    if (comando.executeUpdate() != 1) {
                        conexao.rollback();
                        return false;
                    }
                }
                removerEnvelope(conexao, convite.id(), expira);
                if (!vigente.getAsBoolean()) {
                    conexao.rollback();
                    return false;
                }
                conexao.commit();
                return true;
            } catch (SQLException | RuntimeException falha) {
                tentarRollback(conexao);
                throw falha;
            }
        }));
    }

    private static boolean confereHash(Convite convite, String hash) {
        return java.security.MessageDigest.isEqual(
                convite.hash().getBytes(java.nio.charset.StandardCharsets.US_ASCII),
                hash.getBytes(java.nio.charset.StandardCharsets.US_ASCII));
    }

    private boolean registrarResultado(Connection conexao, Identidade identidade, ConviteOrganizacaoRecord dados,
            IntencaoEfeito registro, long id, EntregaConviteProvisionamentoPort.Resultado resultado,
            long expira, BooleanSupplier vigente) throws SQLException {
        conexao.setAutoCommit(false);
        try {
            var atual = consultar(conexao, identidade, dados, registro, expira, true);
            if (atual == null || atual.id() != id || atual.envio() != null || atual.aceito() || !vigente.getAsBoolean()) {
                conexao.rollback();
                return false;
            }
            try (var comando = conexao.prepareStatement("""
                    UPDATE convite_organizacao
                    SET provisionamento_envio_resultado = ?, provisionamento_envio_em = UTC_TIMESTAMP(6)
                    WHERE id = ? AND provisionamento_envio_resultado IS NULL
                    """)) {
                SondaObservacaoProvisionamentoMySql.limitarConsulta(comando, expira);
                comando.setString(1, resultado.name());
                comando.setLong(2, id);
                if (comando.executeUpdate() != 1) {
                    conexao.rollback();
                    return false;
                }
            }
            if (resultado == EntregaConviteProvisionamentoPort.Resultado.CONFIRMADO) {
                removerEnvelope(conexao, id, expira);
            }
            if (!vigente.getAsBoolean()) {
                conexao.rollback();
                return false;
            }
            conexao.commit();
            return true;
        } catch (SQLException | RuntimeException falha) {
            tentarRollback(conexao);
            throw falha;
        }
    }

    boolean limparEnvelopeTerminal(Identidade identidade, MetadadosConexaoTenant alvo, Evidencia prova,
            IntencaoEfeito registro, boolean cancelada, long expira, BooleanSupplier vigente) {
        return Boolean.TRUE.equals(usar(alvo, prova, identidade, expira, vigente, conexao -> {
            conexao.setAutoCommit(false);
            try {
                long convite;
                boolean revogado;
                try (var consulta = conexao.prepareStatement("""
                        SELECT id, status = 'REVOGADO' OR removido_em IS NOT NULL
                        FROM convite_organizacao
                        WHERE provisionamento_operacao_id = ? AND provisionamento_geracao = ?
                          AND provisionamento_intencao = ?
                        FOR UPDATE SKIP LOCKED
                        """)) {
                    SondaObservacaoProvisionamentoMySql.limitarConsulta(consulta, expira);
                    consulta.setLong(1, identidade.operacaoId());
                    consulta.setLong(2, registro.geracao());
                    consulta.setBytes(3, binario(registro.chave()));
                    try (var linhas = consulta.executeQuery()) {
                        if (!linhas.next()) {
                            conexao.rollback();
                            return true;
                        }
                        convite = linhas.getLong(1);
                        revogado = linhas.getBoolean(2);
                    }
                }
                if (!vigente.getAsBoolean()) {
                    conexao.rollback();
                    return false;
                }
                try (var comando = conexao.prepareStatement("""
                        DELETE FROM convite_provisionamento_envio
                        WHERE convite_id = ? AND (? OR expira_em <= UTC_TIMESTAMP())
                        """)) {
                    SondaObservacaoProvisionamentoMySql.limitarConsulta(comando, expira);
                    comando.setLong(1, convite);
                    comando.setBoolean(2, cancelada || revogado);
                    comando.executeUpdate();
                }
                if (!vigente.getAsBoolean()) {
                    conexao.rollback();
                    return false;
                }
                conexao.commit();
                return true;
            } catch (SQLException | RuntimeException falha) {
                tentarRollback(conexao);
                throw falha;
            }
        }));
    }

    private static void removerEnvelope(Connection conexao, long id, long expira) throws SQLException {
        try (var comando = conexao.prepareStatement("DELETE FROM convite_provisionamento_envio WHERE convite_id = ?")) {
            SondaObservacaoProvisionamentoMySql.limitarConsulta(comando, expira);
            comando.setLong(1, id);
            comando.executeUpdate();
        }
    }

    private static Convite consultar(Connection conexao, Identidade identidade, ConviteOrganizacaoRecord dados,
            IntencaoEfeito registro, long expira, boolean bloquear) throws SQLException {
        String sql = """
                SELECT convite.id, convite.provisionamento_geracao, convite.provisionamento_intencao,
                       convite.nome_organizacao, convite.email_administrador, convite.token_hash,
                       convite.expira_em, convite.status, convite.aceito_em, convite.provisionamento_envio_resultado,
                       envio.formato, envio.chave_versao, envio.nonce, envio.conteudo_cifrado,
                       convite.expira_em > UTC_TIMESTAMP() AND convite.removido_em IS NULL,
                       convite.provisionamento_credencial_em IS NOT NULL
                FROM convite_organizacao convite
                LEFT JOIN convite_provisionamento_envio envio ON envio.convite_id = convite.id
                  AND envio.expira_em = convite.expira_em AND envio.expira_em > UTC_TIMESTAMP()
                WHERE convite.provisionamento_operacao_id = ?
                """ + (bloquear ? " FOR UPDATE" : "");
        try (var comando = conexao.prepareStatement(sql)) {
            SondaObservacaoProvisionamentoMySql.limitarConsulta(comando, expira);
            comando.setLong(1, identidade.operacaoId());
            try (var linhas = comando.executeQuery()) {
                if (!linhas.next() || registro.geracao() != linhas.getLong(2)
                        || !Arrays.equals(binario(registro.chave()), linhas.getBytes(3))
                        || !dados.nomeOrganizacao().equals(linhas.getString(4))
                        || !dados.emailAdministrador().equals(linhas.getString(5))) {
                    return null;
                }
                Envelope envelope = linhas.getInt(11) == CriptografiaConviteProvisionamento.FORMATO
                        ? new Envelope(linhas.getString(12), linhas.getBytes(13), linhas.getBytes(14)) : null;
                return new Convite(linhas.getLong(1), linhas.getString(6), linhas.getObject(7, LocalDateTime.class),
                        linhas.getString(8), linhas.getObject(9, LocalDateTime.class), linhas.getString(10),
                        envelope, linhas.getBoolean(15), linhas.getBoolean(16));
            }
        }
    }

    private <T> T usar(MetadadosConexaoTenant alvo, Evidencia prova, Identidade identidade, long expira,
            BooleanSupplier vigente, Consulta<T> consulta) {
        if (!vigente.getAsBoolean() || !vagas.tryAcquire()) {
            return null;
        }
        RecursosFisicosPool recursos = null;
        T resultado;
        try {
            String referencia = "dpt-fluxo-convite:" + identidade.tenantId() + ":" + identidade.localizacaoId();
            var credencial = segredos.resolver(referencia).orElseThrow();
            var conta = new Conta(referencia, credencial.identificadorVersao(), credencial.usuario() + "@" + host);
            if (!contaSeparada(conta, prova) || !segredos.confirmarAutorizacao(referencia, conta.versao())
                    || !vigente.getAsBoolean()) {
                return null;
            }
            var config = ConfiguradorPoolTenant.configurar(alvo,
                    politica.paraConexao(alvo.servidorBancoId(), alvo.hostname().valor(), alvo.porta()),
                    credencial, SondaObservacaoProvisionamentoMySql.parametrosLimitados(parametros, expira));
            recursos = ConfiguradorPoolTenant.recursosFisicos(config);
            var fonte = (MysqlDataSource) config.getDataSource();
            fonte.setQueryTimeoutKillsConnection(true);
            try (Connection conexao = fonte.getConnection()) {
                if (!SondaObservacaoProvisionamentoMySql.confirmarContaInstancia(conexao, prova.servidorUuid(),
                        conta.identidade(), prova.banco(), expira)
                        || !CredenciaisProvisionamentoMySql.conferirPropriedade(conexao, prova, conta, expira)
                        || !grantsRestritos(conexao, prova.banco(), expira)) {
                    return null;
                }
                resultado = consulta.executar(conexao);
            }
        } catch (SQLException | RuntimeException falha) {
            return null;
        } finally {
            if (recursos == null || SondaObservacaoProvisionamentoMySql.fecharTransportes(recursos)) {
                vagas.release();
            } else {
                resultado = null;
            }
        }
        return resultado;
    }

    private boolean contaSeparada(Conta conta, Evidencia prova) {
        String usuario = conta.usuario();
        return !usuario.equalsIgnoreCase(usuarioCriacao)
                && !usuario.equalsIgnoreCase(prova.contas().migration().usuario())
                && !usuario.equalsIgnoreCase(prova.contas().runtime().usuario())
                && !prova.contaObservador().regionMatches(true, 0, usuario + "@", 0, usuario.length() + 1);
    }

    private static boolean grantsRestritos(Connection conexao, String banco, long expira) throws SQLException {
        Set<String> encontrados = new HashSet<>();
        Set<String> esperados = Set.of(
                "SELECT, UPDATE ON `" + banco + "`.`convite_organizacao`",
                "SELECT, DELETE ON `" + banco + "`.`convite_provisionamento_envio`",
                "INSERT ON `" + banco + "`.`convite_provisionamento_credencial`");
        try (var consulta = conexao.createStatement()) {
            SondaObservacaoProvisionamentoMySql.limitarConsulta(consulta, expira);
            try (var grant = consulta.executeQuery("SHOW GRANTS FOR CURRENT_USER()")) {
                while (grant.next()) {
                    String linha = grant.getString(1);
                    if (linha == null || !linha.startsWith("GRANT ") || linha.contains(" WITH ")) {
                        return false;
                    }
                    if (!linha.startsWith("GRANT USAGE ON *.* TO ")) {
                        int fim = linha.indexOf(" TO ");
                        if (fim <= 6 || !encontrados.add(linha.substring(6, fim))) {
                            return false;
                        }
                    }
                }
            }
        }
        return encontrados.equals(esperados);
    }

    private static void tentarRollback(Connection conexao) {
        try {
            conexao.rollback();
        } catch (SQLException falhaSecundaria) {
            // Falha principal preservada e resultado tratado como indeterminado.
        }
    }

    private static byte[] binario(UUID chave) {
        return ByteBuffer.allocate(16).putLong(chave.getMostSignificantBits())
                .putLong(chave.getLeastSignificantBits()).array();
    }

    @FunctionalInterface
    private interface Consulta<T> {
        T executar(Connection conexao) throws SQLException;
    }

    private record Convite(long id, String hash, LocalDateTime expiraUtc, String estado,
            LocalDateTime aceitoEm, String envio, Envelope envelope, boolean valido, boolean credencialDefinida) {
        boolean aceito() {
            return aceitoEm != null && "ACEITO".equals(estado);
        }

        @Override
        public String toString() {
            return "ConviteProvisionamento[conteudo=REDACTED]";
        }
    }
}
