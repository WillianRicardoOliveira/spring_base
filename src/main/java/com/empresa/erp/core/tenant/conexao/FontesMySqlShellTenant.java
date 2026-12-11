package com.empresa.erp.core.tenant.conexao;

import java.io.IOException;
import java.util.Objects;

import com.empresa.erp.core.tenant.conexao.AdaptadorMySqlShellTenant.Acesso;
import com.empresa.erp.core.tenant.conexao.AdaptadorMySqlShellTenant.FonteRestauracao;
import com.empresa.erp.core.tenant.conexao.AdaptadorMySqlShellTenant.Verificacao;
import com.empresa.erp.core.tenant.conexao.PreflightBackupTenant.Identidade;
import com.empresa.erp.core.tenant.conexao.PreflightBackupTenant.ReferenciaVerificada;
import com.empresa.erp.domain.plataforma.tenant.service.PosseManutencaoTenantRepository.DestinoObservacaoRestauracao;

/** Composição neutra: a credencial de exportação não é uma alternativa para a leitura candidata. */
public final class FontesMySqlShellTenant implements AdaptadorMySqlShellTenant.Fontes, FonteRestauracao {
    private final Origem origem;
    private final Candidato candidato;
    private final Restauracao restauracao;

    /** Composição somente para backup; observação de candidato e restauração permanecem recusadas. */
    public FontesMySqlShellTenant(Origem origem) {
        this(origem, (alvo, prazo) -> null, (despacho, destino, pacote) -> null);
    }

    public FontesMySqlShellTenant(Origem origem, Candidato candidato) {
        this(origem, candidato, (despacho, destino, pacote) -> null);
    }

    public FontesMySqlShellTenant(Origem origem, Candidato candidato, Restauracao restauracao) {
        this.origem = Objects.requireNonNull(origem);
        this.candidato = Objects.requireNonNull(candidato);
        this.restauracao = Objects.requireNonNull(restauracao);
    }

    @Override
    public Acesso exportacao(Identidade identidade, long prazo) throws IOException {
        CompromissoConteudoMySql.exigirPrazo(prazo);
        if (identidade == null) {
            return null;
        }
        var acesso = origem.resolver(identidade, prazo);
        CompromissoConteudoMySql.exigirPrazo(prazo);
        return acesso != null && identidade.equals(acesso.identidade()) ? acesso : null;
    }

    @Override
    public Verificacao verificacao(DestinoObservacaoRestauracao alvo, long prazo) throws IOException {
        CompromissoConteudoMySql.exigirPrazo(prazo);
        if (alvo == null || alvo.intencao() == null || !"RESTAURACAO".equals(alvo.intencao().etapa())) {
            return null;
        }
        var resultado = candidato.resolver(alvo, prazo);
        CompromissoConteudoMySql.exigirPrazo(prazo);
        if (resultado == null || resultado.tabelas().isEmpty() || !resultado.acesso().somenteLeitura()
                || resultado.acesso().leituraTls() == null || !alvo.host().equals(resultado.acesso().host())
                || alvo.porta() != resultado.acesso().porta()
                || !alvo.banco().equals(resultado.acesso().identidade().banco())
                || alvo.localizacao() != resultado.acesso().identidade().localizacao()
                || alvo.intencao().chave().tenant() != resultado.acesso().identidade().tenant()
                || !resultado.acesso().identidade().equals(resultado.backup().plano().destino())
                || !ExportarBackupMySqlShellTenant.PERFIL.equals(resultado.backup().perfilConteudo())) {
            return null;
        }
        byte[] requisicao = ReciboRestauracaoAssinado.requisicao(
                new PreparacaoRecuperacaoTenant.Artefato(null, resultado.backup()));
        return ReciboRestauracaoAssinado.sha256(requisicao).equals(alvo.intencao().digestRequisicao()) ? resultado : null;
    }

    @Override
    public Acesso resolver(java.util.UUID despacho, Identidade destino, ReferenciaVerificada pacote) throws IOException {
        if (despacho == null || destino == null || pacote == null || pacote.plano() == null
                || !destino.equals(pacote.plano().destino())
                || !ExportarBackupMySqlShellTenant.PERFIL.equals(pacote.perfilConteudo())
                || pacote.sha256() == null || !pacote.sha256().matches("[0-9a-f]{64}")
                || pacote.conteudoSha256() == null || !pacote.conteudoSha256().matches("[0-9a-f]{64}")) {
            return null;
        }
        var acesso = restauracao.resolver(despacho, destino, pacote);
        if (acesso == null || acesso.somenteLeitura() || acesso.leituraTls() != null
                || !destino.equals(acesso.identidade())) {
            return null;
        }
        return acesso;
    }

    @FunctionalInterface
    public interface Origem {
        Acesso resolver(Identidade origem, long prazo) throws IOException;
    }

    @FunctionalInterface
    public interface Candidato {
        Verificacao resolver(DestinoObservacaoRestauracao candidato, long prazo) throws IOException;
    }

    @FunctionalInterface
    public interface Restauracao {
        /** Fonte separada; deve fornecer apenas credencial de escrita para o destino isolado e despacho autorizado. */
        Acesso resolver(java.util.UUID despacho, Identidade destino, ReferenciaVerificada pacote) throws IOException;
    }
}
