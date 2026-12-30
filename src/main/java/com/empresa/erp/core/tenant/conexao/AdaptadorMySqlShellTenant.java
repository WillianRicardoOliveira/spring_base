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
import java.util.UUID;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import java.util.zip.ZipInputStream;

import com.empresa.erp.core.tenant.conexao.PreflightBackupTenant.Identidade;
import com.empresa.erp.core.tenant.conexao.PreflightBackupTenant.ReferenciaVerificada;
import com.empresa.erp.core.tenant.conexao.RestaurarBackupTenant.Importador;
import com.empresa.erp.domain.plataforma.tenant.service.PosseManutencaoTenantRepository.DestinoObservacaoRestauracao;
import tools.jackson.databind.json.JsonMapper;

/** Adaptador opt-in. O processo recebe opções fixas e a senha somente pelo pipe de entrada. */
public final class AdaptadorMySqlShellTenant implements ExportarBackupMySqlShellTenant.Shell,
        LeituraConteudoRestauradoMySql.VerificacaoNativa, Importador {
    private static final String CONCLUIDO = "DPT_MYSQLSH_CONCLUIDO";
    private static final int LIMITE_SAIDA = 256 * 1024;
    private static final Pattern ALERTA = Pattern.compile("(?im)\\b(warnings?|errors?|inconsisten\\w*|failed|skipp(?:ed|ing))\\b");
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private final Ambiente ambiente;
    private final Fontes fontes;
    private final Cobertura cobertura;
    private final Processos processos;
    private final FonteRestauracao fonteRestauracao;

    public AdaptadorMySqlShellTenant(Ambiente ambiente, Fontes fontes, Cobertura cobertura) {
        this(ambiente, fontes, cobertura, (despacho, destino, pacote) -> null, ProcessBuilder::start);
    }

    AdaptadorMySqlShellTenant(Ambiente ambiente, Fontes fontes, Cobertura cobertura, Processos processos) {
        this(ambiente, fontes, cobertura, (despacho, destino, pacote) -> null, processos);
    }

    public AdaptadorMySqlShellTenant(Ambiente ambiente, Fontes fontes, Cobertura cobertura,
            FonteRestauracao fonteRestauracao) {
        this(ambiente, fontes, cobertura, fonteRestauracao, ProcessBuilder::start);
    }

    private AdaptadorMySqlShellTenant(Ambiente ambiente, Fontes fontes, Cobertura cobertura,
            FonteRestauracao fonteRestauracao, Processos processos) {
        this.ambiente = Objects.requireNonNull(ambiente);
        this.fontes = Objects.requireNonNull(fontes);
        this.cobertura = Objects.requireNonNull(cobertura);
        this.fonteRestauracao = Objects.requireNonNull(fonteRestauracao);
        this.processos = Objects.requireNonNull(processos);
    }

    @Override
    public void importar(UUID despacho, Identidade destino, java.io.InputStream entrada,
            java.util.function.BooleanSupplier vigente) throws IOException {
        throw new IOException("Importacao generica nao autorizada neste adaptador.");
    }

    @Override
    public void importarNativo(UUID despacho, Identidade destino, ReferenciaVerificada backup,
            java.io.InputStream entrada, java.util.function.BooleanSupplier vigente) throws IOException {
        if (despacho == null || destino == null || backup == null || entrada == null || vigente == null
                || !vigente.getAsBoolean() || backup.plano() == null || !destino.equals(backup.plano().destino())
                || !ExportarBackupMySqlShellTenant.PERFIL.equals(backup.perfilConteudo())
                || backup.tamanho() <= 0 || !hexadecimalSha256(backup.sha256())
                || !hexadecimalSha256(backup.conteudoSha256())) {
            throw new IOException("Pacote ou destino de restauracao nao autorizado.");
        }
        var acesso = fonteRestauracao.resolver(despacho, destino, backup);
        if (acesso == null || acesso.somenteLeitura() || acesso.leituraTls() != null
                || !destino.equals(acesso.identidade()) || !vigente.getAsBoolean()) {
            throw new IOException("Acesso de restauracao isolado indisponivel.");
        }

        try (var trabalho = new Temporario("dpt-restaurar-")) {
            Path arquivoPacote = trabalho.raiz.resolve("pacote.zip");
            Path dump = trabalho.raiz.resolve("dump");
            copiarPacoteVerificado(entrada, arquivoPacote, backup, vigente);
            Files.createDirectory(dump);
            try (var pacote = Files.newInputStream(arquivoPacote, LinkOption.NOFOLLOW_LINKS)) {
                extrair(pacote, dump, vigente);
            }
            Path checksums = dump.resolve("@.checksums.json");
            if (!Files.isRegularFile(checksums, LinkOption.NOFOLLOW_LINKS)
                    || !backup.conteudoSha256().equals(sha256(checksums, ambiente.limiteExpandido(), vigente))
                    || !vigente.getAsBoolean()) {
                throw new IOException("Conteudo do pacote restaurado nao confere.");
            }
            var opcoes = new java.util.HashMap<String, Object>();
            opcoes.put("schema", destino.banco());
            opcoes.put("checksum", true);
            opcoes.put("loadData", true);
            opcoes.put("loadDdl", true);
            opcoes.put("loadIndexes", true);
            opcoes.put("loadUsers", false);
            opcoes.put("updateGtidSet", "off");
            opcoes.put("analyzeTables", "off");
            opcoes.put("progressFile", "");
            opcoes.put("showProgress", false);
            opcoes.put("threads", 1);
            opcoes.put("backgroundThreads", 1);
            String operacao = "util.loadDump(" + json(dump.toString()) + "," + json(opcoes) + ");";
            executar(trabalho, acesso, operacao, Long.MAX_VALUE, true, vigente);
        }
    }

    private static boolean hexadecimalSha256(String valor) {
        return valor != null && valor.matches("[0-9a-f]{64}");
    }

    private static void copiarPacoteVerificado(java.io.InputStream entrada, Path destino,
            ReferenciaVerificada backup, java.util.function.BooleanSupplier vigente) throws IOException {
        MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (java.security.NoSuchAlgorithmException falha) {
            throw new IOException("SHA-256 indisponivel.");
        }
        long total = 0;
        try (var saida = Files.newOutputStream(destino, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {
            byte[] bloco = new byte[8192];
            int lidos;
            while ((lidos = entrada.read(bloco)) != -1) {
                if (!vigente.getAsBoolean() || lidos > backup.tamanho() - total) {
                    throw new IOException("Pacote excede o tamanho ou o prazo autorizado.");
                }
                total += lidos;
                digest.update(bloco, 0, lidos);
                saida.write(bloco, 0, lidos);
            }
        }
        if (total != backup.tamanho() || !MessageDigest.isEqual(digest.digest(), HexFormat.of().parseHex(backup.sha256()))
                || !vigente.getAsBoolean()) {
            throw new IOException("Integridade do pacote de restauracao nao comprovada.");
        }
    }

    private final class Temporario implements java.io.Closeable {
        private final Path raiz;
        private final java.nio.file.attribute.BasicFileAttributes criado;
        private final Path marcador;
        private boolean encerrado = true;
        private boolean fechado;

        Temporario(String prefixo) throws IOException {
            raiz = Files.createTempDirectory(diretorioSeguro(), prefixo);
            criado = atributos();
            marcador = criado.fileKey() == null ? Files.createTempFile(raiz, ".dpt-", ".tmp") : null;
        }

        private java.nio.file.attribute.BasicFileAttributes atributos() throws IOException {
            return Files.readAttributes(raiz, java.nio.file.attribute.BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        }

        Process iniciar(List<String> comando) throws IOException {
            var processo = new ProcessBuilder(comando);
            var variaveis = processo.environment();
            String systemRoot = variaveis.get("SystemRoot");
            variaveis.clear();
            if (java.io.File.separatorChar == '\\' && systemRoot != null) {
                variaveis.put("SystemRoot", systemRoot);
            }
            Path configuracao = Files.createTempDirectory(raiz, "dpt-shell-config-");
            variaveis.put("MYSQLSH_USER_CONFIG_HOME", configuracao.toString());
            Process ativo = processos.iniciar(processo);
            encerrado = false;
            return ativo;
        }

        void encerrar(Process processo) {
            if (processo == null) {
                return;
            }
            try {
                if (processo.isAlive()) {
                    List<ProcessHandle> filhos;
                    try {
                        filhos = processo.descendants().toList();
                        filhos.forEach(ProcessHandle::destroyForcibly);
                    } finally {
                        processo.destroyForcibly();
                    }
                    if (filhos.stream().anyMatch(ProcessHandle::isAlive)) {
                        return;
                    }
                }
                encerrado = !processo.isAlive();
            } catch (RuntimeException falha) {
                // close() sinaliza a retenção sem substituir a falha original.
                encerrado = false;
            }
        }

        @Override
        public void close() {
            if (fechado) {
                return;
            }
            fechado = true;
            try {
                if (encerrado && raiz.equals(raiz.toRealPath())) {
                    var atual = atributos();
                    boolean mesmaRaiz = marcador == null ? criado.fileKey().equals(atual.fileKey())
                            : Files.isRegularFile(marcador, LinkOption.NOFOLLOW_LINKS);
                    if (atual.isDirectory() && mesmaRaiz
                            && criado.creationTime().equals(atual.creationTime())) {
                        removerArvore(raiz);
                        return;
                    }
                }
            } catch (IOException | SecurityException falha) {
                // Não divulgar caminhos nem invalidar uma publicação já confirmada.
            }
            System.getLogger(AdaptadorMySqlShellTenant.class.getName()).log(System.Logger.Level.WARNING,
                    "Limpeza de temporarios MySQL Shell pendente.");
        }
    }

    private static void removerArvore(Path raiz) throws IOException {
        if (raiz == null || !Files.exists(raiz, LinkOption.NOFOLLOW_LINKS)) {
            return;
        }
        Files.walkFileTree(raiz, new java.nio.file.SimpleFileVisitor<>() {
            @Override
            public java.nio.file.FileVisitResult preVisitDirectory(Path pasta,
                    java.nio.file.attribute.BasicFileAttributes atributos) throws IOException {
                if (atributos.isOther() || !pasta.equals(pasta.toRealPath())) {
                    throw new IOException("Diretorio temporario divergente.");
                }
                return java.nio.file.FileVisitResult.CONTINUE;
            }

            @Override
            public java.nio.file.FileVisitResult visitFile(Path arquivo,
                    java.nio.file.attribute.BasicFileAttributes atributos) throws IOException {
                Files.deleteIfExists(arquivo);
                return java.nio.file.FileVisitResult.CONTINUE;
            }

            @Override
            public java.nio.file.FileVisitResult postVisitDirectory(Path pasta, IOException falha) throws IOException {
                if (falha != null) {
                    throw falha;
                }
                Files.deleteIfExists(pasta);
                return java.nio.file.FileVisitResult.CONTINUE;
            }
        });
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
        var trabalho = new Temporario("dpt-dump-");
        try {
            Path dump = trabalho.raiz.resolve("dump");
            var options = new java.util.HashMap<>(opcoes);
            options.put("chunking", false);
            executar(trabalho, acesso, "util.dumpSchemas(" + json(List.of(origem.banco())) + ","
                    + json(dump.toString()) + "," + json(options) + ");", prazo);
            CompromissoConteudoMySql.exigirPrazo(prazo);
            Set<String> cobertas = cobertura.ler(dump.resolve("@.checksums.json"), origem.banco(), prazo);
            if (cobertas == null || cobertas.isEmpty()) {
                throw new IOException("Cobertura nativa nao comprovada.");
            }
            return new ExportarBackupMySqlShellTenant.Dump(origem, dump, cobertas, true, trabalho);
        } catch (IOException | RuntimeException | Error falha) {
            trabalho.close();
            throw falha;
        }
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
        try (var trabalho = new Temporario("dpt-verificar-")) {
            Path dump = Files.createDirectory(trabalho.raiz.resolve("dump"));
            extrair(backup, dump, prazo);
            Path metadado = dump.resolve("@.checksums.json");
            Set<String> tabelas = cobertura.ler(metadado, backup.plano().origem().banco(), prazo);
            if (!entrada.tabelas().equals(tabelas)
                    || !backup.conteudoSha256().equals(sha256(metadado, ambiente.limiteExpandido(), prazo))) {
                return null;
            }
            var verificacao = new java.util.HashMap<>(opcoes);
            verificacao.put("schema", candidato.banco());
            executar(trabalho, acesso, "util.loadDump(" + json(dump.toString()) + "," + json(verificacao) + ");", prazo);
            if (!tabelas.equals(cobertura.ler(metadado, backup.plano().origem().banco(), prazo))
                    || !backup.conteudoSha256().equals(sha256(metadado, ambiente.limiteExpandido(), prazo))) {
                return null;
            }
            return new LeituraConteudoRestauradoMySql.ResultadoNativo(acesso.identidade(), backup,
                    tabelas, backup.conteudoSha256(), true);
        }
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

    private void executar(Temporario trabalho, Acesso acesso, String operacao, long prazo) throws IOException {
        executar(trabalho, acesso, operacao, prazo, false,
                () -> prazo - System.nanoTime() > 0 && !Thread.currentThread().isInterrupted());
    }

    private void executar(Temporario trabalho, Acesso acesso, String operacao, long prazo, boolean localInfile,
            java.util.function.BooleanSupplier vigente) throws IOException {
        if (prazo != Long.MAX_VALUE) {
            CompromissoConteudoMySql.exigirPrazo(prazo);
        }
        exigirVigente(vigente);
        if (!ambiente.binarioSha256().equals(sha256(arquivoSeguro(ambiente.binario()),
                512L * 1024 * 1024, vigente))) {
            throw new IOException("Binario MySQL Shell nao autorizado.");
        }
        confirmarVersao(trabalho, prazo, vigente);
        Path ca = arquivoSeguro(ambiente.ca());
        if (prazo != Long.MAX_VALUE) {
            CompromissoConteudoMySql.exigirPrazo(prazo);
        }
        long restante = prazo == Long.MAX_VALUE ? TimeUnit.SECONDS.toNanos(15) : prazo - System.nanoTime();
        long timeout = Math.max(1L, Math.min(15L, TimeUnit.NANOSECONDS.toSeconds(Math.max(1, restante))));
        var comando = new ArrayList<>(List.of(ambiente.binario().toString(), "--mysql", "--js",
                "--password", "--passwords-from-stdin", "--credential-store-helper=<disabled>",
                "--log-level=none", "--log-sql=off", "--local-infile=" + (localInfile ? "ON" : "OFF"),
                "--ssl-mode=VERIFY_IDENTITY",
                "--ssl-ca=" + ca, "--connect-timeout=" + timeout, "--host=" + acesso.host(),
                "--port=" + acesso.porta(), "--user=" + acesso.usuario(), "--schema=" + acesso.identidade().banco()));
        String sql = "SELECT DATABASE(), @@server_uuid, CURRENT_USER(), CURRENT_ROLE(), @@GLOBAL.local_infile";
        String script = "var ident = session.runSql(" + json(sql) + ").fetchOne();"
                + "if (!ident || ident[0] !== " + json(acesso.identidade().banco())
                + " || ident[1] !== " + json(acesso.identidade().instancia().toString())
                + " || ident[2] !== " + json(acesso.contaEfetiva())
                + " || ident[3] !== 'NONE'"
                + (localInfile ? " || ident[4] !== 1" : "")
                + ") { throw Error('identidade'); } "
                + operacao + " print(" + json(CONCLUIDO) + ");";
        comando.add("--execute=" + script);
        Process processo = null;
        try {
            processo = trabalho.iniciar(List.copyOf(comando));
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
            aguardar(entrada, prazo, vigente);
            while (vigente.getAsBoolean() && dentroDoPrazo(prazo)
                    && ativo.isAlive() && !ativo.waitFor(Math.min(TimeUnit.MILLISECONDS.toNanos(100),
                            restante(prazo)), TimeUnit.NANOSECONDS)) {
                // Revalida a autorização e a contenção durante toda a operação externa.
            }
            exigirVigente(vigente);
            if (ativo.isAlive() || ativo.exitValue() != 0) {
                throw new IOException("Operacao MySQL Shell nao confirmada.");
            }
            String resposta = aguardar(saida, prazo, vigente);
            String stderr = aguardar(erros, prazo, vigente);
            if (!stderr.isBlank() || ALERTA.matcher(resposta).find()
                    || resposta.lines().filter(CONCLUIDO::equals).count() != 1) {
                throw new IOException("Operacao MySQL Shell nao confirmada.");
            }
            if (prazo != Long.MAX_VALUE) {
                CompromissoConteudoMySql.exigirPrazo(prazo);
            }
        } catch (InterruptedException falha) {
            Thread.currentThread().interrupt();
            throw new IOException("Operacao MySQL Shell interrompida.");
        } catch (Exception falha) {
            throw new IOException("Operacao MySQL Shell indisponivel ou inconclusiva.");
        } finally {
            trabalho.encerrar(processo);
        }
    }

    private static <T> T aguardar(FutureTask<T> tarefa, long prazo,
            java.util.function.BooleanSupplier vigente)
            throws InterruptedException, java.util.concurrent.ExecutionException, IOException {
        while (vigente.getAsBoolean() && dentroDoPrazo(prazo)) {
            try {
                return tarefa.get(Math.min(TimeUnit.MILLISECONDS.toNanos(100),
                        restante(prazo)), TimeUnit.NANOSECONDS);
            } catch (java.util.concurrent.TimeoutException aguardar) {
                // Aguarda em intervalos curtos para revalidar autorização e prazo.
            }
        }
        throw new IOException("Autorizacao ou prazo da operacao encerrado.");
    }

    private static boolean dentroDoPrazo(long prazo) {
        return prazo == Long.MAX_VALUE || prazo - System.nanoTime() > 0;
    }

    private static long restante(long prazo) {
        return prazo == Long.MAX_VALUE ? TimeUnit.MILLISECONDS.toNanos(100)
                : Math.max(1, prazo - System.nanoTime());
    }

    private static void exigirVigente(java.util.function.BooleanSupplier vigente) throws IOException {
        try {
            if (vigente == null || !vigente.getAsBoolean() || Thread.currentThread().isInterrupted()) {
                throw new IOException("Autorizacao de restauracao encerrada.");
            }
        } catch (RuntimeException falha) {
            throw new IOException("Autorizacao de restauracao indisponivel.");
        }
    }

    private void confirmarVersao(Temporario trabalho, long prazo, java.util.function.BooleanSupplier vigente) throws IOException {
        Process processo = null;
        try {
            if (prazo != Long.MAX_VALUE) {
                CompromissoConteudoMySql.exigirPrazo(prazo);
            }
            exigirVigente(vigente);
            processo = trabalho.iniciar(List.of(ambiente.binario().toString(), "--version"));
            final Process ativo = processo;
            ativo.getOutputStream().close();
            var saida = tarefa(() -> lerSaida(ativo.getInputStream()));
            var erros = tarefa(() -> lerSaida(ativo.getErrorStream()));
            while (vigente.getAsBoolean() && dentroDoPrazo(prazo)
                    && ativo.isAlive() && !ativo.waitFor(Math.min(TimeUnit.MILLISECONDS.toNanos(100),
                            restante(prazo)), TimeUnit.NANOSECONDS)) {
                // Revalida autorização e prazo enquanto confirma o executável.
            }
            exigirVigente(vigente);
            if (ativo.isAlive() || ativo.exitValue() != 0) {
                throw new IOException("Versao do binario nao comprovada.");
            }
            String versao = aguardar(saida, prazo, vigente);
            String erro = aguardar(erros, prazo, vigente);
            var esperado = Pattern.compile("(?im)(?:^|[/\\\\])mysqlsh(?:\\.exe)?\\s+Ver\\s+"
                    + Pattern.quote(ambiente.versao()) + "(?:\\s|$)");
            if (!erro.isBlank() || !esperado.matcher(versao).find()) {
                throw new IOException("Versao do binario nao autorizada.");
            }
            if (prazo != Long.MAX_VALUE) {
                CompromissoConteudoMySql.exigirPrazo(prazo);
            }
        } catch (InterruptedException falha) {
            Thread.currentThread().interrupt();
            throw new IOException("Conferencia de versao interrompida.");
        } catch (java.util.concurrent.ExecutionException falha) {
            throw new IOException("Versao do binario nao comprovada.");
        } finally {
            trabalho.encerrar(processo);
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
        try (var entrada = backup.abrir()) {
            extrair(entrada, dump, () -> prazo - System.nanoTime() > 0
                    && !Thread.currentThread().isInterrupted());
        }
    }

    private void extrair(java.io.InputStream origem, Path dump,
            java.util.function.BooleanSupplier vigente) throws IOException {
        long total = 0;
        int quantidade = 0;
        try (var pacote = new ZipInputStream(origem)) {
            java.util.zip.ZipEntry item;
            byte[] bloco = new byte[8192];
            while ((item = pacote.getNextEntry()) != null) {
                exigirVigente(vigente);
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
                        exigirVigente(vigente);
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

    private static String sha256(Path caminho, long limite,
            java.util.function.BooleanSupplier vigente) throws IOException {
        try (var entrada = Files.newInputStream(caminho, LinkOption.NOFOLLOW_LINKS)) {
            var digest = MessageDigest.getInstance("SHA-256");
            byte[] bloco = new byte[8192];
            long total = 0;
            int lidos;
            while ((lidos = entrada.read(bloco)) != -1) {
                exigirVigente(vigente);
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
    public interface FonteRestauracao {
        /** Resolve somente acesso de escrita já autorizado para o candidato isolado e este despacho. */
        Acesso resolver(UUID despacho, Identidade destino, ReferenciaVerificada pacote) throws IOException;
    }

    @FunctionalInterface
    public interface Cobertura {
        /** Confere a estrutura da versão aprovada dos checksums e enumera as tabelas integralmente cobertas. */
        Set<String> ler(Path metadadoNativo, String schema, long prazo) throws IOException;
    }

    @FunctionalInterface
    interface Processos {
        Process iniciar(ProcessBuilder processo) throws IOException;
    }
}
