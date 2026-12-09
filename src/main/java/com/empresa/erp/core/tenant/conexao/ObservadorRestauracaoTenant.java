package com.empresa.erp.core.tenant.conexao;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

import com.empresa.erp.core.tenant.conexao.PreflightBackupTenant.Identidade;
import com.empresa.erp.core.tenant.conexao.PreflightBackupTenant.ReferenciaVerificada;
import com.empresa.erp.domain.plataforma.tenant.service.PosseManutencaoTenantRepository;
import com.empresa.erp.domain.plataforma.tenant.service.PosseManutencaoTenantRepository.Chave;
import com.empresa.erp.domain.plataforma.tenant.service.PosseManutencaoTenantRepository.DestinoObservacaoRestauracao;

/** Observação sem acesso à chave de assinatura ou ao executor. */
public final class ObservadorRestauracaoTenant {
    private final PosseManutencaoTenantRepository catalogo;
    private final LeituraSegregada leitura;

    public ObservadorRestauracaoTenant(PosseManutencaoTenantRepository catalogo, LeituraSegregada leitura) {
        this.catalogo = Objects.requireNonNull(catalogo);
        this.leitura = Objects.requireNonNull(leitura);
    }

    public Optional<Evidencia> observar(Chave chave, UUID despacho, ReferenciaVerificada backup, long prazo) {
        if (chave == null || despacho == null || backup == null || backup.conteudoSha256() == null
                || !vigente(prazo)) {
            return Optional.empty();
        }
        var destino = backup.plano().destino();
        if (destino.tenant() != chave.tenant()) {
            return Optional.empty();
        }
        try {
            var candidato = catalogo.destinoObservacaoRestauracao(chave, despacho);
            byte[] requisicao = ReciboRestauracaoAssinado.requisicao(
                    new PreparacaoRecuperacaoTenant.Artefato(null, backup));
            if (candidato == null || destino.localizacao() != candidato.localizacao()
                    || !destino.banco().equals(candidato.banco())
                    || !ReciboRestauracaoAssinado.sha256(requisicao).equals(candidato.intencao().digestRequisicao())
                    || !vigente(prazo)) {
                return Optional.empty();
            }
            var observado = leitura.observar(candidato, prazo);
            if (observado == null || !destino.equals(observado.identidade()) || !observado.estruturaCompativel()
                    || !backup.conteudoSha256().equals(observado.conteudoSha256())
                    || !Objects.equals(backup.perfilConteudo(), observado.perfilConteudo()) || !vigente(prazo)
                    || !candidato.equals(catalogo.destinoObservacaoRestauracao(chave, despacho))
                    || !vigente(prazo)) {
                return Optional.empty();
            }
            return Optional.of(new Evidencia(despacho,
                    ReciboRestauracaoAssinado.conteudo(candidato.intencao(), requisicao), backup.perfilConteudo(), prazo));
        } catch (RuntimeException falha) {
            return Optional.empty();
        }
    }

    private static boolean vigente(long prazo) {
        return prazo - System.nanoTime() > 0 && !Thread.currentThread().isInterrupted();
    }

    /** Produz compromisso completo no formato do manifesto, sob leitura autenticada e segregada. */
    @FunctionalInterface
    public interface LeituraSegregada {
        Observacao observar(DestinoObservacaoRestauracao candidato, long prazo);
    }

    public record Observacao(Identidade identidade, boolean estruturaCompativel, String conteudoSha256,
            String perfilConteudo) {
        public Observacao(Identidade identidade, boolean estruturaCompativel, String conteudoSha256) {
            this(identidade, estruturaCompativel, conteudoSha256, null);
        }
    }

    public static final class Evidencia {
        private final UUID despacho;
        private final byte[] dados;
        private final long prazo;
        private final String perfilConteudo;

        private Evidencia(UUID despacho, byte[] dados, String perfilConteudo, long prazo) {
            this.despacho = despacho;
            this.dados = dados;
            this.prazo = prazo;
            this.perfilConteudo = perfilConteudo;
        }

        UUID despacho() { return despacho; }
        byte[] dados() { return dados.clone(); }
        boolean vigente() { return ObservadorRestauracaoTenant.vigente(prazo); }

        public byte[] autenticar(java.security.PrivateKey chave) throws java.security.GeneralSecurityException {
            if (perfilConteudo == null || !vigente()) {
                throw new java.security.SignatureException("Observacao sem perfil autenticado.");
            }
            var assinatura = java.security.Signature.getInstance("Ed25519");
            assinatura.initSign(chave);
            assinatura.update(conteudoAutenticado());
            return assinatura.sign();
        }

        byte[] conteudoAutenticado() {
            if (perfilConteudo == null) {
                throw new IllegalStateException("Observacao sem perfil autenticado.");
            }
            String cabecalho = "dpt-observacao-restauracao-v1\n" + perfilConteudo + "\n" + despacho + "\n";
            byte[] prefixo = cabecalho.getBytes(java.nio.charset.StandardCharsets.UTF_8);
            byte[] conteudo = java.util.Arrays.copyOf(prefixo, prefixo.length + dados.length);
            System.arraycopy(dados, 0, conteudo, prefixo.length, dados.length);
            return conteudo;
        }
    }
}
