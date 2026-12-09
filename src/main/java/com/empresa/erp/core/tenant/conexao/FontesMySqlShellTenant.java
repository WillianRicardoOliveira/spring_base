package com.empresa.erp.core.tenant.conexao;

import java.io.IOException;
import java.util.Objects;

import com.empresa.erp.core.tenant.conexao.AdaptadorMySqlShellTenant.Acesso;
import com.empresa.erp.core.tenant.conexao.AdaptadorMySqlShellTenant.Verificacao;
import com.empresa.erp.core.tenant.conexao.PreflightBackupTenant.Identidade;
import com.empresa.erp.domain.plataforma.tenant.service.PosseManutencaoTenantRepository.DestinoObservacaoRestauracao;

/** Composição neutra: a credencial de exportação não é uma alternativa para a leitura candidata. */
public final class FontesMySqlShellTenant implements AdaptadorMySqlShellTenant.Fontes {
    private final Origem origem;
    private final Candidato candidato;

    public FontesMySqlShellTenant(Origem origem, Candidato candidato) {
        this.origem = Objects.requireNonNull(origem);
        this.candidato = Objects.requireNonNull(candidato);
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

    @FunctionalInterface
    public interface Origem {
        Acesso resolver(Identidade origem, long prazo) throws IOException;
    }

    @FunctionalInterface
    public interface Candidato {
        Verificacao resolver(DestinoObservacaoRestauracao candidato, long prazo) throws IOException;
    }
}
