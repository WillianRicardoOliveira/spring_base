package com.empresa.erp.core.tenant.conexao;

import java.io.IOException;
import java.sql.SQLException;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import javax.sql.DataSource;

import com.empresa.erp.core.tenant.conexao.ObservadorRestauracaoTenant.Observacao;
import com.empresa.erp.core.tenant.conexao.PreflightBackupTenant.Identidade;
import com.empresa.erp.domain.plataforma.tenant.service.PosseManutencaoTenantRepository.DestinoObservacaoRestauracao;

/** Fonte candidata com credencial de leitura exclusiva e conexão TLS VERIFY_IDENTITY. */
public final class LeituraConteudoRestauradoMySql implements ObservadorRestauracaoTenant.LeituraSegregada {
    private final CompromissoConteudoMySql.Perfil perfil;
    private final Function<DestinoObservacaoRestauracao, Acesso> fonte;
    private final VerificacaoNativa nativa;

    public LeituraConteudoRestauradoMySql(CompromissoConteudoMySql.Perfil perfil,
            Function<DestinoObservacaoRestauracao, Acesso> fonte) {
        this(perfil, fonte, null);
    }

    public LeituraConteudoRestauradoMySql(CompromissoConteudoMySql.Perfil perfil,
            Function<DestinoObservacaoRestauracao, Acesso> fonte, VerificacaoNativa nativa) {
        this.perfil = Objects.requireNonNull(perfil);
        this.fonte = Objects.requireNonNull(fonte);
        this.nativa = nativa;
    }

    @Override
    public Observacao observar(DestinoObservacaoRestauracao candidato, long prazo) {
        if (candidato == null || prazo - System.nanoTime() <= 0) {
            return null;
        }
        try {
            var acesso = fonte.apply(candidato);
            if (acesso == null || acesso.identidade().tenant() != candidato.intencao().chave().tenant()
                    || acesso.identidade().localizacao() != candidato.localizacao()
                    || !acesso.identidade().banco().equals(candidato.banco())) {
                return null;
            }
            try (var conexao = acesso.fonteTls().getConnection()) {
                if (!SondaObservacaoProvisionamentoMySql.confirmarContaInstancia(conexao,
                        acesso.identidade().instancia(), acesso.conta(), candidato.banco(), prazo)) {
                    return null;
                }
                var grants = perfil.tabelas().stream().collect(Collectors.toMap(
                        CompromissoConteudoMySql.Tabela::nome, t -> Set.of("SELECT")));
                if (!GrantsProvisionamentoTenant.iguais(conexao, candidato.banco(), grants, prazo)) {
                    return null;
                }
                try (var consulta = conexao.createStatement()) {
                    SondaObservacaoProvisionamentoMySql.limitarConsulta(consulta, prazo);
                    try (var tls = consulta.executeQuery("SHOW SESSION STATUS LIKE 'Ssl_cipher'")) {
                        if (!tls.next() || tls.getString(2) == null || tls.getString(2).isBlank()) {
                            return null;
                        }
                    }
                }
                if (nativa != null) {
                    return observarNativo(candidato, acesso.identidade(), grants.keySet(), prazo);
                }
                CompromissoConteudoMySql.iniciarSnapshot(conexao, prazo);
                try {
                    String digest = new CompromissoConteudoMySql().calcular(conexao, candidato.banco(), perfil, prazo);
                    return new Observacao(acesso.identidade(), true, digest, perfil.id());
                } finally {
                    conexao.rollback();
                }
            }
        } catch (IOException | SQLException | RuntimeException falha) {
            return null;
        }
    }

    private Observacao observarNativo(DestinoObservacaoRestauracao candidato, Identidade identidade,
            Set<String> tabelas, long prazo) throws IOException {
        var observado = nativa.verificar(candidato, ExportarBackupMySqlShellTenant.OPCOES_CONFERENCIA, prazo);
        if (observado == null || observado.backup() == null || prazo - System.nanoTime() <= 0
                || !identidade.equals(observado.identidade()) || !observado.semAvisos()
                || !tabelas.equals(observado.tabelasVerificadas())) {
            return null;
        }
        var backup = observado.backup();
        byte[] requisicao = ReciboRestauracaoAssinado.requisicao(new PreparacaoRecuperacaoTenant.Artefato(null, backup));
        if (!identidade.equals(backup.plano().destino())
                || !ExportarBackupMySqlShellTenant.PERFIL.equals(backup.perfilConteudo())
                || !Objects.equals(backup.conteudoSha256(), observado.checksumsSha256())
                || !ReciboRestauracaoAssinado.sha256(requisicao).equals(candidato.intencao().digestRequisicao())) {
            return null;
        }
        return new Observacao(identidade, true, observado.checksumsSha256(), backup.perfilConteudo());
    }

    @FunctionalInterface
    public interface VerificacaoNativa {
        /** Resolve o pacote autenticado pelo despacho. Confere em sessão TLS dedicada somente de leitura. */
        ResultadoNativo verificar(DestinoObservacaoRestauracao candidato, java.util.Map<String, Object> opcoes,
                long prazo) throws IOException;
    }

    public record ResultadoNativo(Identidade identidade, PreflightBackupTenant.ReferenciaVerificada backup,
            Set<String> tabelasVerificadas, String checksumsSha256, boolean semAvisos) {
        public ResultadoNativo {
            tabelasVerificadas = Set.copyOf(tabelasVerificadas);
        }
    }

    /** O resolvedor deve usar destino de catálogo, credencial dedicada e TLS VERIFY_IDENTITY. */
    public record Acesso(Identidade identidade, String conta, DataSource fonteTls) {
        public Acesso {
            Objects.requireNonNull(identidade);
            Objects.requireNonNull(conta);
            Objects.requireNonNull(fonteTls);
        }
    }
}
