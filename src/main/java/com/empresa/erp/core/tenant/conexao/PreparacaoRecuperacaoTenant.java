package com.empresa.erp.core.tenant.conexao;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.Optional;
import org.springframework.jdbc.datasource.AbstractDataSource;
import javax.sql.DataSource;

import com.empresa.erp.domain.plataforma.tenant.service.AutorizacoesEfetivasRecuperacao;
import com.empresa.erp.domain.plataforma.tenant.service.ControleReconciliacaoSegurancaTenant;
import com.empresa.erp.domain.plataforma.tenant.service.DiarioRevogacaoTenant;
import com.empresa.erp.domain.plataforma.tenant.service.ReservaGeracaoRecuperacaoTenant;
import com.empresa.erp.domain.plataforma.tenant.service.PosseManutencaoTenantRepository;
import com.empresa.erp.domain.plataforma.tenant.service.PosseManutencaoTenantRepository.Posse;

import com.empresa.erp.core.tenant.conexao.LeitorBackupTenantIsolado.ArtefatoVerificado;
import com.empresa.erp.core.tenant.conexao.PreflightBackupTenant.ObservacaoDestino;
import com.empresa.erp.core.tenant.conexao.PreflightBackupTenant.Plano;
import com.empresa.erp.domain.plataforma.localizacaoBancoTenant.repository.LocalizacaoBancoTenantPlataformaRepository;
import com.empresa.erp.domain.plataforma.tenant.service.ConfiguracaoEvidenciaEncerramentoTenant;
import com.empresa.erp.domain.plataforma.tenant.service.ConfiguracaoEvidenciaEncerramentoTenant.Drenagem;
import com.empresa.erp.domain.plataforma.tenant.service.EvidenciaEncerramentoTenantPort.Alvo;

/** Preparação isolada e somente leitura. Declarações precisam vir do coordenador autenticado. */
public final class PreparacaoRecuperacaoTenant {

    private final LocalizacaoBancoTenantPlataformaRepository catalogo;
    private final LeitorBackupTenantIsolado leitor;

    public PreparacaoRecuperacaoTenant(LocalizacaoBancoTenantPlataformaRepository catalogo, LeitorBackupTenantIsolado leitor) {
        this.catalogo = java.util.Objects.requireNonNull(catalogo);
        this.leitor = java.util.Objects.requireNonNull(leitor);
    }

    public Optional<Preparado> preparar(long referencia, Plano plano, ObservacaoDestino destino,
            Alvo alvo, Drenagem drenagem, int limiteBytes, long expiraNanos) {
        if (plano == null || alvo == null || plano.origem().tenant() != alvo.tenant()
                || plano.origem().localizacao() != alvo.localizacao()
                || !ConfiguracaoEvidenciaEncerramentoTenant.drenagemConcluida(alvo, drenagem)
                || !contencaoVigente(alvo)) {
            return Optional.empty();
        }
        Optional<ArtefatoVerificado> verificado = leitor.capturar(referencia, plano, destino, limiteBytes, expiraNanos);
        return verificado.filter(artefato -> expiraNanos - System.nanoTime() > 0 && contencaoVigente(alvo))
                .map(artefato -> new Preparado(alvo, new Artefato(artefato, null), expiraNanos, () -> contencaoVigente(alvo)));
    }

    public Optional<Preparado> prepararVersao(PreflightBackupTenant.ReferenciaVerificada referencia,
            Alvo alvo, Drenagem drenagem, long expiraNanos) {
        if (referencia == null || alvo == null || expiraNanos - System.nanoTime() <= 0
                || referencia.plano().origem().tenant() != alvo.tenant()
                || referencia.plano().origem().localizacao() != alvo.localizacao()
                || !ConfiguracaoEvidenciaEncerramentoTenant.drenagemConcluida(alvo, drenagem)
                || !contencaoVigente(alvo) || expiraNanos - System.nanoTime() <= 0) {
            return Optional.empty();
        }
        return Optional.of(new Preparado(alvo, new Artefato(null, referencia),
                expiraNanos, () -> contencaoVigente(alvo)));
    }

    /**
     * Etapa pós-restauração. A composição autorizada deve fornecer observação pós-restauro
     * autenticada e fontes segregadas, vinculadas à política TLS do candidato.
     */
    boolean reconciliarAposRestauracao(Preparado preparado, Posse posse, Drenagem drenagem,
            ObservacaoDestino propriedadeAtual, ControleReconciliacaoSegurancaTenant.Marco reservado,
            ControleReconciliacaoSegurancaTenant.Marco ancorado, ControleReconciliacaoSegurancaTenant.Evidencia evidencia,
            DataSource fonteReconstrucao, String contaReconstrucao, DataSource fonteValidacao, String contaValidacao,
            DiarioRevogacaoTenant diario, ReservaGeracaoRecuperacaoTenant testemunho, PosseManutencaoTenantRepository operacoes,
            ValidadorDestinoRecuperadoTenant validador, GerenciadorPoolsTenant pools, ConferenciaPerfis perfis, long expira) {
        if (perfis == null || preparado == null || posse == null || propriedadeAtual == null || !propriedadeAtual.propriedadeConfirmada()
                || propriedadeAtual.ausenciaConfirmada() || fonteReconstrucao == null || fonteValidacao == null
                || fonteReconstrucao == fonteValidacao || !identidadesSegregadas(contaReconstrucao, contaValidacao)
                || !ControleReconciliacaoSegurancaTenant.podeConfirmar(reservado, ancorado, evidencia)) {
            return false;
        }
        var alvo = preparado.alvo();
        var artefato = preparado.artefato();
        var destino = artefato.plano().destino();
        if (!destino.equals(propriedadeAtual.destino()) || !artefato.sha256().equals(evidencia.artefatoSha256())
                || destino.localizacao() != evidencia.localizacaoDestino() || !destino.instancia().equals(evidencia.instanciaDestino())
                || posse.chave().tenant() != alvo.tenant() || posse.chave().operacao() != alvo.operacao()
                || ancorado.tenant() != alvo.tenant() || ancorado.operacao() != alvo.operacao()
                || ancorado.revisao() != alvo.revisaoOperacao() || ancorado.geracao() <= alvo.geracao()
                || !ConfiguracaoEvidenciaEncerramentoTenant.drenagemConcluida(alvo, drenagem)) {
            return false;
        }
        java.util.function.BooleanSupplier vigente = () -> expira - System.nanoTime() > 0 && contencaoVigente(alvo)
                && operacoes.validacaoRecuperacaoVigente(posse, alvo.localizacao(), destino.localizacao(), destino.banco());
        if (diario == null || testemunho == null || !vigente.getAsBoolean()
                || !testemunho.conferirDesfechos(ancorado, diario, posse.chave().revisao()) || !vigente.getAsBoolean()
                || diario.pisosVinculoConfirmados(ancorado)
                .filter(evidencia.revisoesVinculo().pisosAutenticados()::equals).isEmpty()) {
            return false;
        }
        DataSource leituraRestrita = new AbstractDataSource() {
            @Override
            public Connection getConnection() throws SQLException {
                if (!vigente.getAsBoolean()) {
                    throw new SQLException("Leitura de recuperação indisponível");
                }
                Connection conexao = fonteValidacao.getConnection();
                boolean aprovada = false;
                try {
                    aprovada = conexao.getAutoCommit()
                            && SondaObservacaoProvisionamentoMySql.confirmarContaInstancia(conexao,
                                    destino.instancia(), contaValidacao, destino.banco(), expira)
                            && GrantsProvisionamentoTenant.somenteLeitura(conexao, destino.banco(), expira)
                            && vigente.getAsBoolean();
                    if (aprovada) {
                        return conexao;
                    }
                    throw new SQLException("Leitura de recuperação indisponível");
                } finally {
                    if (!aprovada) {
                        conexao.close();
                    }
                }
            }

            @Override
            public Connection getConnection(String usuario, String senha) throws SQLException {
                throw new SQLException("Leitura de recuperação indisponível");
            }
        };
        if (!geracaoContida(leituraRestrita, ancorado, expira)) {
            return false;
        }
        if (!vigente.getAsBoolean()
                || !perfis.conferir(ancorado, destino.localizacao(), destino.instancia(), leituraRestrita, expira)) {
            return false;
        }
        var registros = diario.registrosNegativosDaRecuperacao(ancorado);
        return registros.isPresent() && new ReconstrutorMarcadoresNegativosMySql().reconstruir(
                        destino, fonteReconstrucao, contaReconstrucao, registros.get(), vigente, expira)
                && vigente.getAsBoolean()
                && validador.compativelAposReconciliacao(artefato.plano(), artefato.sha256(), alvo, drenagem, reservado, ancorado,
                        evidencia, leituraRestrita, diario, catalogo, pools, expira)
                && vigente.getAsBoolean()
                && perfis.conferir(ancorado, destino.localizacao(), destino.instancia(), leituraRestrita, expira)
                && geracaoContida(leituraRestrita, ancorado, expira)
                && vigente.getAsBoolean();
    }

    private static boolean geracaoContida(DataSource fonte, ControleReconciliacaoSegurancaTenant.Marco marco,
            long expira) {
        try (Connection conexao = fonte.getConnection();
                var consulta = conexao.prepareStatement("""
                        SELECT geracao FROM tenant_seguranca_sessao
                        WHERE id = 1 AND tenant_id = ? AND emissao_bloqueada = TRUE
                        """)) {
            SondaObservacaoProvisionamentoMySql.limitarConsulta(consulta, expira);
            consulta.setLong(1, marco.tenant());
            try (var linhas = consulta.executeQuery()) {
                return linhas.next() && linhas.getLong(1) == marco.geracao() && !linhas.next()
                        && expira - System.nanoTime() > 0;
            }
        } catch (SQLException | RuntimeException falha) {
            return false;
        }
    }

    /** Fonte operacional que deve resolver prova pós-restauro e acessos segregados sem fallback. */
    public interface FontesPosRestauracao {
        Optional<ContextoPosRestauracao> resolver(Preparado preparado, Posse posse);

        /** Obtém evidência independente após o despacho ou durante uma retomada somente leitura. */
        default Optional<ContextoPosRestauracao> resolverComprovacaoGeracao(Preparado preparado, Posse posse) {
            return resolver(preparado, posse);
        }

        default Optional<EscritaGeracao> resolverEscritaGeracao(Preparado preparado, Posse posse) {
            return Optional.empty();
        }
    }

    /** Escritor exclusivo de geração; não é a fonte de marcadores nem a de validação. */
    public record EscritaGeracao(DataSource fonte, String conta) {
    }

    public record ContextoPosRestauracao(PreparacaoRecuperacaoTenant preparacao, Drenagem drenagem,
            ObservacaoDestino propriedadeAtual, ControleReconciliacaoSegurancaTenant.Marco reservado,
            ControleReconciliacaoSegurancaTenant.Marco ancorado, ControleReconciliacaoSegurancaTenant.Evidencia evidencia,
            DataSource escrita, String contaEscrita, DataSource leitura, String contaLeitura, DiarioRevogacaoTenant diario,
            ReservaGeracaoRecuperacaoTenant testemunho,
            ValidadorDestinoRecuperadoTenant validador, GerenciadorPoolsTenant pools, ConferenciaPerfis perfis, long expira) {
        public String digestGeracao(Preparado preparado) {
            if (preparado == null || reservado == null || !reservado.equals(ancorado) || propriedadeAtual == null
                    || !propriedadeAtual.propriedadeConfirmada() || propriedadeAtual.ausenciaConfirmada()
                    || expira - System.nanoTime() <= 0) {
                return null;
            }
            var destino = preparado.artefato().plano().destino();
            if (!destino.equals(propriedadeAtual.destino()) || destino.tenant() != ancorado.tenant()
                    || ancorado.operacao() != preparado.alvo().operacao() || ancorado.revisao() != preparado.alvo().revisaoOperacao()
                    || ancorado.geracao() <= preparado.alvo().geracao()) {
                return null;
            }
            String canonico = String.join("\n", "dpt-geracao-recuperacao-v1", Long.toString(ancorado.tenant()),
                    Long.toString(ancorado.operacao()), Long.toString(ancorado.revisao()), Long.toString(ancorado.geracao()),
                    Long.toString(ancorado.ultimaSequencia()), ancorado.ancora().toString(),
                    Long.toString(destino.localizacao()), destino.instancia().toString(), destino.banco(),
                    preparado.artefato().sha256());
            try {
                return java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256")
                        .digest(canonico.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
            } catch (java.security.NoSuchAlgorithmException impossivel) {
                throw new IllegalStateException("SHA-256 indisponível.", impossivel);
            }
        }

        public boolean autorizaEscritaInicial(Preparado preparado, EscritaGeracao geracao, Posse posse) {
            return digestGeracao(preparado) != null && geracao != null && geracao.fonte() != null
                    && geracao.fonte() != escrita && geracao.fonte() != leitura
                    && escrita != null && leitura != null && escrita != leitura
                    && identidadesSegregadas(geracao.conta(), contaEscrita)
                    && identidadesSegregadas(geracao.conta(), contaLeitura)
                    && identidadesSegregadas(contaEscrita, contaLeitura)
                    && ConfiguracaoEvidenciaEncerramentoTenant.drenagemConcluida(preparado.alvo(), drenagem)
                    && testemunho != null && diario != null && posse != null
                    && "SEGURANCA".equals(posse.etapa()) && posse.chave().tenant() == ancorado.tenant()
                    && posse.chave().operacao() == ancorado.operacao()
                    && testemunho.conferirDesfechos(ancorado, diario, posse.chave().revisao())
                    && expira - System.nanoTime() > 0;
        }

        public boolean aplicarGeracaoInicial(Preparado preparado, EscritaGeracao geracao, Posse posse,
                java.util.function.BooleanSupplier despachoVigente) {
            if (despachoVigente == null || !despachoVigente.getAsBoolean()
                    || !autorizaEscritaInicial(preparado, geracao, posse)) {
                return false;
            }
            var resultado = new AplicadorGeracaoRecuperacaoMySql().aplicar(preparado.artefato().plano(),
                    propriedadeAtual, reservado, ancorado, geracao.fonte(), geracao.conta(),
                    GrantsProvisionamentoTenant::escritaGeracaoRecuperacao, despachoVigente, expira);
            // Mesmo APLICADA depende da releitura segregada. INDETERMINADA nunca autoriza nova escrita.
            return resultado != AplicadorGeracaoRecuperacaoMySql.Resultado.REJEITADA;
        }

        public boolean reconciliar(Preparado preparado, Posse posse, PosseManutencaoTenantRepository operacoes) {
            return preparacao.reconciliarAposRestauracao(preparado, posse, drenagem, propriedadeAtual, reservado, ancorado,
                    evidencia, escrita, contaEscrita, leitura, contaLeitura, diario, testemunho, operacoes, validador, pools, perfis, expira);
        }
    }

    /** A fonte de pós-restauração fornece a evidência autenticada e a leitura independente. */
    public record ConferenciaPerfis(
            java.util.Map<ControleReconciliacaoSegurancaTenant.IdentidadePerfil, Long> pisosDoDiario,
            java.util.Map<ControleReconciliacaoSegurancaTenant.IdentidadePerfil, Long> pisosAutenticados,
            java.util.Map<ControleReconciliacaoSegurancaTenant.IdentidadePerfil, Long> revisoesAutenticadas,
            AutorizacoesEfetivasRecuperacao.Leitura autorizacoesAutenticadas) {
        public ConferenciaPerfis {
            pisosDoDiario = java.util.Map.copyOf(pisosDoDiario);
            pisosAutenticados = java.util.Map.copyOf(pisosAutenticados);
            revisoesAutenticadas = java.util.Map.copyOf(revisoesAutenticadas);
        }

        boolean conferir(ControleReconciliacaoSegurancaTenant.Marco marco, long localizacao,
                java.util.UUID instancia, DataSource fonte, long expira) {
            var escopo = new AutorizacoesEfetivasRecuperacao.Escopo(marco, localizacao, instancia);
            return autorizacoesAutenticadas != null && escopo.equals(autorizacoesAutenticadas.escopo())
                    && LeitorAutorizacoesEfetivasMySql.ler(fonte, escopo, expira)
                            .filter(observadas -> AutorizacoesEfetivasRecuperacao.conferem(autorizacoesAutenticadas, observadas))
                            .isPresent()
                    && ValidadorDestinoRecuperadoTenant.revisoesPerfisConferem(
                            pisosDoDiario, pisosAutenticados, revisoesAutenticadas, fonte, expira);
        }
    }

    public static final class Preparado {
        private final Alvo alvo;
        private final Artefato artefato;
        private final long prazo;
        private final java.util.function.BooleanSupplier contencao;

        private Preparado(Alvo alvo, Artefato artefato, long prazo,
                java.util.function.BooleanSupplier contencao) {
            this.alvo = alvo;
            this.artefato = artefato;
            this.prazo = prazo;
            this.contencao = contencao;
        }

        public boolean vigenteParaRestaurar() {
            return prazo - System.nanoTime() > 0 && !Thread.currentThread().isInterrupted()
                    && contencao.getAsBoolean() && prazo - System.nanoTime() > 0;
        }

        public Alvo alvo() {
            return alvo;
        }

        public Artefato artefato() {
            return artefato;
        }
    }

    public record Artefato(ArtefatoVerificado local, PreflightBackupTenant.ReferenciaVerificada versionado) {
        public Plano plano() {
            return versionado == null ? local.plano() : versionado.plano();
        }

        public String sha256() {
            return versionado == null ? local.sha256() : versionado.sha256();
        }

        public java.io.InputStream abrir() throws java.io.IOException {
            return versionado == null ? local.abrir() : versionado.abrir();
        }
    }

    private static boolean identidadesSegregadas(String escrita, String leitura) {
        if (escrita == null || leitura == null) {
            return false;
        }
        int separadorEscrita = escrita.lastIndexOf('@');
        int separadorLeitura = leitura.lastIndexOf('@');
        return separadorEscrita > 0 && separadorEscrita < escrita.length() - 1
                && separadorLeitura > 0 && separadorLeitura < leitura.length() - 1
                && !escrita.substring(0, separadorEscrita).equalsIgnoreCase(leitura.substring(0, separadorLeitura));
    }

    private boolean contencaoVigente(Alvo alvo) {
        return catalogo.contarContencaoRecuperacao(alvo.tenant(), alvo.revisaoCatalogo(), alvo.localizacao()) == 1;
    }
}
