package com.empresa.erp.core.tenant.conexao;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import java.util.zip.ZipInputStream;

import com.empresa.erp.core.tenant.conexao.PreflightBackupTenant.Identidade;
import com.empresa.erp.core.tenant.conexao.PreflightBackupTenant.ReferenciaVerificada;
import com.empresa.erp.domain.plataforma.tenant.service.PosseManutencaoTenantRepository.DestinoObservacaoRestauracao;
import tools.jackson.databind.json.JsonMapper;

/** Adaptador opt-in. O processo recebe opções fixas e a senha somente pelo pipe de entrada. */
public final class AdaptadorMySqlShellTenant implements ExportarBackupMySqlShellTenant.Shell,
        LeituraConteudoRestauradoMySql.VerificacaoNativa {
    private static final String CONCLUIDO = "DPT_MYSQLSH_CONCLUIDO";
    private static final int LIMITE_SAIDA = 256 * 1024;
    private static final Pattern ALERTA = Pattern.compile("(?im)\\b(warnings?|errors?|inconsisten\\w*|failed|skipp(?:ed|ing))\\b");
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private final Ambiente ambiente;
    private final Fontes fontes;
    private final Cobertura cobertura;
    private final Processos processos;

    public AdaptadorMySqlShellTenant(Ambiente ambiente, Fontes fontes, Cobertura cobertura) {
        this(ambiente, fontes, cobertura, comando -> {
            var processo = new ProcessBuilder(comando);
            processo.environment().keySet().removeIf(k -> k.toUpperCase(java.util.Locale.ROOT).startsWith("MYSQL"));
            Path raiz = ambiente.diretorio();
            if (!raiz.equals(raiz.toRealPath()) || !Files.isDirectory(raiz, LinkOption.NOFOLLOW_LINKS)) {
                throw new IOException("Diretorio de configuracao MySQL Shell invalido.");
            }
            Path configuracao = Files.createTempDirectory(raiz, "dpt-shell-config-");
            processo.environment().put("MYSQLSH_USER_CONFIG_HOME", configuracao.toString());
            return processo.start();
        });
    }

    AdaptadorMySqlShellTenant(Ambiente ambiente, Fontes fontes, Cobertura cobertura, Processos processos) {
        this.ambiente = Objects.requireNonNull(ambiente);
        this.fontes = Objects.requireNonNull(fontes);
        this.cobertura = Objects.requireNonNull(cobertura);
        this.processos = Objects.requireNonNull(processos);
    }

    @Override
    public ExportarBackupMySqlShellTenant.Dump dumpSchemas(Identidade origem, Map<String, Boolean> opcoes,
            long prazo) throws IOException {
        if (origem == null || !ExportarBackupMySqlShellTenant.OPCOES_DUMP.equals(opcoes)) {
            throw new IOException("Exportacao MySQL Shell inelegivel.");
        }
        var acesso = fontes.exportacao(origem, prazo);
        if (acesso == null || !origem.equals(acesso.identidade())) {
            throw new IOException("Origem MySQL Shell divergente.");
        }
        Path raiz = Files.createTempDirectory(diretorioSeguro(), "dpt-dump-");
        Path dump = raiz.resolve("dump");
        var options = new java.util.HashMap<>(opcoes);
        options.put("chunking", false);
        executar(acesso, "util.dumpSchemas(" + json(List.of(origem.banco())) + ","
                + json(dump.toString()) + "," + json(options) + ");", prazo);
        CompromissoConteudoMySql.exigirPrazo(prazo);
        Set<String> cobertas = cobertura.ler(dump.resolve("@.checksums.json"), origem.banco(), prazo);
        if (cobertas == null || cobertas.isEmpty()) {
            throw new IOException("Cobertura nativa nao comprovada.");
        }
        return new ExportarBackupMySqlShellTenant.Dump(origem, dump, cobertas, true);
    }

    @Override
    public LeituraConteudoRestauradoMySql.ResultadoNativo verificar(DestinoObservacaoRestauracao candidato,
            Map<String, Object> opcoes, long prazo) throws IOException {
        if (candidato == null || !ExportarBackupMySqlShellTenant.OPCOES_CONFERENCIA.equals(opcoes)) {
            return null;
        }
        var entrada = fontes.verificacao(candidato, prazo);
        if (entrada == null) {
            return null;
        }
        var acesso = entrada.acesso();
        var backup = entrada.backup();
        if (!acesso.identidade().equals(backup.plano().destino())
                || acesso.identidade().tenant() != candidato.intencao().chave().tenant()
                || acesso.identidade().localizacao() != candidato.localizacao()
                || !acesso.identidade().banco().equals(candidato.banco())
                || !acesso.host().equals(candidato.host()) || acesso.porta() != candidato.porta()
                || !acesso.somenteLeitura() || !ExportarBackupMySqlShellTenant.PERFIL.equals(backup.perfilConteudo())) {
            return null;
        }
        var requisicao = ReciboRestauracaoAssinado.requisicao(new PreparacaoRecuperacaoTenant.Artefato(null, backup));
        if (!ReciboRestauracaoAssinado.sha256(requisicao).equals(candidato.intencao().digestRequisicao())
                || !conferirGrants(acesso, entrada.tabelas(), prazo)) {
            return null;
        }
        Path dump = Files.createTempDirectory(diretorioSeguro(), "dpt-verificar-");
        extrair(backup, dump, prazo);
        Path metadado = dump.resolve("@.checksums.json");
        Set<String> tabelas = cobertura.ler(metadado, backup.plano().origem().banco(), prazo);
        if (!entrada.tabelas().equals(tabelas)
                || !backup.conteudoSha256().equals(sha256(metadado, ambiente.limiteExpandido(), prazo))) {
            return null;
        }
        var verificacao = new java.util.HashMap<>(opcoes);
        verificacao.put("schema", candidato.banco());
        executar(acesso, "util.loadDump(" + json(dump.toString()) + "," + json(verificacao) + ");", prazo);
        if (!tabelas.equals(cobertura.ler(metadado, backup.plano().origem().banco(), prazo))
                || !backup.conteudoSha256().equals(sha256(metadado, ambiente.limiteExpandido(), prazo))) {
            return null;
        }
        return new LeituraConteudoRestauradoMySql.ResultadoNativo(acesso.identidade(), backup,
                tabelas, backup.conteudoSha256(), true);
    }

    private static boolean conferirGrants(Acesso acesso, Set<String> tabelas, long prazo) throws IOException {
        if (acesso.leituraTls() == null || tabelas.isEmpty()) {
            return false;
        }
        try (var conexao = acesso.leituraTls().getConnection()) {
            var grants = new java.util.HashMap<String, Set<String>>();
            tabelas.forEach(t -> grants.put(t, Set.of("SELECT")));
            return SondaObservacaoProvisionamentoMySql.confirmarContaInstancia(conexao,
                    acesso.identidade().instancia(), acesso.contaEfetiva(), acesso.identidade().banco(), prazo)
                    && GrantsProvisionamentoTenant.iguais(conexao, acesso.identidade().banco(), grants, prazo);
        } catch (java.sql.SQLException falha) {
            throw new IOException("Conta de verificacao nao comprovada.");
        }
    }

    private void executar(Acesso acesso, String operacao, long prazo) throws IOException {
        CompromissoConteudoMySql.exigirPrazo(prazo);
        if (!ambiente.binarioSha256().equals(sha256(arquivoSeguro(ambiente.binario()), 512L * 1024 * 1024, prazo))) {
            throw new IOException("Binario MySQL Shell nao autorizado.");
        }
        confirmarVersao(prazo);
        Path ca = arquivoSeguro(ambiente.ca());
        long restante = prazo - System.nanoTime();
        CompromissoConteudoMySql.exigirPrazo(prazo);
        long timeout = Math.max(1L, Math.min(15L, TimeUnit.NANOSECONDS.toSeconds(restante)));
        var comando = new ArrayList<>(List.of(ambiente.binario().toString(), "--mysql", "--js",
                "--password", "--passwords-from-stdin", "--credential-store-helper=<disabled>",
                "--log-level=none", "--log-sql=off", "--local-infile=OFF", "--ssl-mode=VERIFY_IDENTITY",
                "--ssl-ca=" + ca, "--connect-timeout=" + timeout, "--host=" + acesso.host(),
                "--port=" + acesso.porta(), "--user=" + acesso.usuario(), "--schema=" + acesso.identidade().banco()));
        String sql = "SELECT DATABASE(), @@server_uuid, CURRENT_USER(), CURRENT_ROLE()";
        String script = "var ident = session.runSql(" + json(sql) + ").fetchOne();"
                + "if (!ident || ident[0] !== " + json(acesso.identidade().banco())
                + " || ident[1] !== " + json(acesso.identidade().instancia().toString())
                + " || ident[2] !== " + json(acesso.contaEfetiva())
                + " || ident[3] !== 'NONE') { throw Error('identidade'); } "
                + operacao + " print(" + json(CONCLUIDO) + ");";
        comando.add("--execute=" + script);
        Process processo = null;
        try {
            processo = processos.iniciar(List.copyOf(comando));
            final Process ativo = processo;
            var saida = tarefa(() -> lerSaida(ativo.getInputStream()));
            var erros = tarefa(() -> lerSaida(ativo.getErrorStream()));
            var entrada = tarefa(() -> {
                char[] senha = acesso.senha().obter();
                try (var pipe = new java.io.OutputStreamWriter(ativo.getOutputStream(), StandardCharsets.UTF_8)) {
                    if (senha == null || senha.length == 0 || senha.length > 4096) {
                        throw new IOException("Credencial indisponivel.");
                    }
                    for (char c : senha) {
                        if (c == '\r' || c == '\n' || c == '\0') {
                            throw new IOException("Credencial incompatível com stdin.");
                        }
                    }
                    pipe.write(senha);
                    pipe.write('\n');
                } finally {
                    if (senha != null) {
                        Arrays.fill(senha, '\0');
                    }
                }
                return true;
            });
            entrada.get(Math.max(1, prazo - System.nanoTime()), TimeUnit.NANOSECONDS);
            if (!ativo.waitFor(Math.max(1, prazo - System.nanoTime()), TimeUnit.NANOSECONDS)
                    || ativo.exitValue() != 0) {
                throw new IOException("Operacao MySQL Shell nao confirmada.");
            }
            String resposta = saida.get(Math.max(1, prazo - System.nanoTime()), TimeUnit.NANOSECONDS);
            String stderr = erros.get(Math.max(1, prazo - System.nanoTime()), TimeUnit.NANOSECONDS);
            if (!stderr.isBlank() || ALERTA.matcher(resposta).find()
                    || resposta.lines().filter(CONCLUIDO::equals).count() != 1) {
                throw new IOException("Operacao MySQL Shell nao confirmada.");
            }
            CompromissoConteudoMySql.exigirPrazo(prazo);
        } catch (InterruptedException falha) {
            Thread.currentThread().interrupt();
            throw new IOException("Operacao MySQL Shell interrompida.");
        } catch (Exception falha) {
            throw new IOException("Operacao MySQL Shell indisponivel ou inconclusiva.");
        } finally {
            if (processo != null && processo.isAlive()) {
                processo.descendants().forEach(ProcessHandle::destroyForcibly);
                processo.destroyForcibly();
            }
        }
    }

    private void confirmarVersao(long prazo) throws IOException {
        Process processo = null;
        try {
            CompromissoConteudoMySql.exigirPrazo(prazo);
            processo = processos.iniciar(List.of(ambiente.binario().toString(), "--version"));
            final Process ativo = processo;
            ativo.getOutputStream().close();
            var saida = tarefa(() -> lerSaida(ativo.getInputStream()));
            var erros = tarefa(() -> lerSaida(ativo.getErrorStream()));
            if (!ativo.waitFor(Math.max(1, prazo - System.nanoTime()), TimeUnit.NANOSECONDS)
                    || ativo.exitValue() != 0) {
                throw new IOException("Versao do binario nao comprovada.");
            }
            String versao = saida.get(Math.max(1, prazo - System.nanoTime()), TimeUnit.NANOSECONDS);
            String erro = erros.get(Math.max(1, prazo - System.nanoTime()), TimeUnit.NANOSECONDS);
            var esperado = Pattern.compile("(?im)(?:^|[/\\\\])mysqlsh(?:\\.exe)?\\s+Ver\\s+"
                    + Pattern.quote(ambiente.versao()) + "(?:\\s|$)");
            if (!erro.isBlank() || !esperado.matcher(versao).find()) {
                throw new IOException("Versao do binario nao autorizada.");
            }
            CompromissoConteudoMySql.exigirPrazo(prazo);
        } catch (InterruptedException falha) {
            Thread.currentThread().interrupt();
            throw new IOException("Conferencia de versao interrompida.");
        } catch (java.util.concurrent.ExecutionException | java.util.concurrent.TimeoutException falha) {
            throw new IOException("Versao do binario nao comprovada.");
        } finally {
            if (processo != null && processo.isAlive()) {
                processo.descendants().forEach(ProcessHandle::destroyForcibly);
                processo.destroyForcibly();
            }
        }
    }

    private static <T> FutureTask<T> tarefa(java.util.concurrent.Callable<T> callable) {
        var tarefa = new FutureTask<>(callable);
        var thread = new Thread(tarefa, "dpt-mysql-shell-pipe");
        thread.setDaemon(true);
        thread.start();
        return tarefa;
    }

    private static String lerSaida(java.io.InputStream entrada) throws IOException {
        try (entrada) {
            byte[] dados = entrada.readNBytes(LIMITE_SAIDA + 1);
            if (dados.length > LIMITE_SAIDA) {
                throw new IOException("Saida do Shell excedeu o limite.");
            }
            return new String(dados, StandardCharsets.UTF_8);
        }
    }

    private void extrair(ReferenciaVerificada backup, Path dump, long prazo) throws IOException {
        long total = 0;
        int quantidade = 0;
        try (var pacote = new ZipInputStream(backup.abrir())) {
            java.util.zip.ZipEntry item;
            byte[] bloco = new byte[8192];
            while ((item = pacote.getNextEntry()) != null) {
                CompromissoConteudoMySql.exigirPrazo(prazo);
                String nome = item.getName();
                if (++quantidade > 10000 || !nome.matches("[A-Za-z0-9_@%.+-]{1,255}")
                        || nome.endsWith(".") || item.isDirectory()) {
                    throw new IOException("Entrada de dump invalida.");
                }
                Path destino = dump.resolve(nome);
                if (!dump.equals(destino.normalize().getParent())) {
                    throw new IOException("Caminho de dump invalido.");
                }
                try (var saida = Files.newOutputStream(destino, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {
                    int lidos;
                    while ((lidos = pacote.read(bloco)) != -1) {
                        CompromissoConteudoMySql.exigirPrazo(prazo);
                        if (lidos > ambiente.limiteExpandido() - total) {
                            throw new IOException("Dump excede limite.");
                        }
                        total += lidos;
                        saida.write(bloco, 0, lidos);
                    }
                }
            }
        }
    }

    private Path diretorioSeguro() throws IOException {
        Path pasta = ambiente.diretorio();
        if (!pasta.isAbsolute() || !pasta.equals(pasta.toRealPath()) || !Files.isDirectory(pasta, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Diretorio de trabalho invalido.");
        }
        return pasta;
    }

    private static Path arquivoSeguro(Path caminho) throws IOException {
        if (!caminho.isAbsolute() || !caminho.equals(caminho.toRealPath())
                || !Files.isRegularFile(caminho, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("Arquivo de configuracao invalido.");
        }
        return caminho;
    }

    private static String sha256(Path caminho, long limite, long prazo) throws IOException {
        try (var entrada = Files.newInputStream(caminho, LinkOption.NOFOLLOW_LINKS)) {
            var digest = MessageDigest.getInstance("SHA-256");
            byte[] bloco = new byte[8192];
            long total = 0;
            int lidos;
            while ((lidos = entrada.read(bloco)) != -1) {
                CompromissoConteudoMySql.exigirPrazo(prazo);
                if (lidos > limite - total) {
                    throw new IOException("Arquivo excede limite.");
                }
                total += lidos;
                digest.update(bloco, 0, lidos);
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (java.security.NoSuchAlgorithmException falha) {
            throw new IOException("SHA-256 indisponivel.");
        }
    }

    private static String json(Object valor) {
        return JSON.writeValueAsString(valor);
    }

    public record Ambiente(Path binario, String binarioSha256, String versao, Path ca, Path diretorio, long limiteExpandido) {
        public Ambiente {
            Objects.requireNonNull(binario);
            Objects.requireNonNull(ca);
            Objects.requireNonNull(diretorio);
            if (!binario.isAbsolute() || !ca.isAbsolute() || !diretorio.isAbsolute()
                    || binarioSha256 == null || !binarioSha256.matches("[0-9a-f]{64}")
                    || versao == null || !versao.matches("[0-9]+\\.[0-9]+\\.[0-9]+") || limiteExpandido <= 0) {
                throw new IllegalArgumentException("Ambiente MySQL Shell invalido.");
            }
        }
    }

    public record Acesso(Identidade identidade, String host, int porta, String usuario, String contaEfetiva,
            Senha senha, boolean somenteLeitura, javax.sql.DataSource leituraTls) {
        public Acesso {
            Objects.requireNonNull(identidade);
            Objects.requireNonNull(senha);
            if (host == null || !host.matches("[a-zA-Z0-9][a-zA-Z0-9.-]{0,252}") || porta <= 0 || porta > 65535
                    || usuario == null || !usuario.matches("[a-zA-Z0-9_]{1,32}") || contaEfetiva == null
                    || !contaEfetiva.startsWith(usuario + "@")) {
                throw new IllegalArgumentException("Identidade de conexao MySQL Shell invalida.");
            }
        }
    }

    public record Verificacao(Acesso acesso, ReferenciaVerificada backup, Set<String> tabelas) {
        public Verificacao {
            Objects.requireNonNull(acesso);
            Objects.requireNonNull(backup);
            tabelas = Set.copyOf(tabelas);
        }
    }

    @FunctionalInterface
    public interface Senha {
        /** A cada chamada fornece um vetor descartável, que o adaptador apaga ao concluir. */
        char[] obter() throws IOException;
    }

    public interface Fontes {
        Acesso exportacao(Identidade origem, long prazo) throws IOException;
        Verificacao verificacao(DestinoObservacaoRestauracao candidato, long prazo) throws IOException;
    }

    @FunctionalInterface
    public interface Cobertura {
        /** Confere a estrutura da versão aprovada dos checksums e enumera as tabelas integralmente cobertas. */
        Set<String> ler(Path metadadoNativo, String schema, long prazo) throws IOException;
    }

    @FunctionalInterface
    interface Processos {
        Process iniciar(List<String> comando) throws IOException;
    }
}
