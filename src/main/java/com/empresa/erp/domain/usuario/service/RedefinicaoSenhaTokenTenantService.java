package com.empresa.erp.domain.usuario.service;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.empresa.erp.core.exception.ValidacaoException;
import com.empresa.erp.core.tenant.contexto.ContextoOrigemPersistencia;
import com.empresa.erp.core.tenant.contexto.ContextoOrigemPersistencia.Origem;
import com.empresa.erp.core.tenant.contexto.ContextoTenant;
import com.empresa.erp.core.validation.SenhaForteValidator;
import com.empresa.erp.domain.acesso.usuarioSessao.service.UsuarioSessaoService;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;

@Service
@ConditionalOnProperty(prefix = "app.tenant.diario", name = "reset-senha-habilitada", havingValue = "true")
public class RedefinicaoSenhaTokenTenantService {
    private final ContextoOrigemPersistencia origem;
    private final ContextoTenant tenant;
    private final UsuarioSessaoService sessoes;
    private final PasswordEncoder encoder;
    private final DiarioSegurancaContaTenant diario;
    private final ObjectProvider<EntregaAutorizada> entregas;
    private final TransactionTemplate leitura;
    private final TransactionTemplate escrita;
    private final int validade;
    private final int intervalo;

    @PersistenceContext(unitName = "tenant")
    private EntityManager empresarial;

    public RedefinicaoSenhaTokenTenantService(ContextoOrigemPersistencia origem, ContextoTenant tenant,
            UsuarioSessaoService sessoes, PasswordEncoder encoder, DiarioSegurancaContaTenant diario,
            ObjectProvider<EntregaAutorizada> entregas,
            @Qualifier("tenantTransactionManager") PlatformTransactionManager transacoes,
            @Value("${app.tenant.reset-senha.validade-segundos:900}") int validade,
            @Value("${app.tenant.reset-senha.intervalo-segundos:60}") int intervalo) {
        if (validade < 1 || validade > 3600 || intervalo < 1 || intervalo > 3600) {
            throw new IllegalArgumentException("Prazos da recuperacao de senha invalidos.");
        }
        this.origem = origem;
        this.tenant = tenant;
        this.sessoes = sessoes;
        this.encoder = encoder;
        this.diario = diario;
        this.entregas = entregas;
        this.validade = validade;
        this.intervalo = intervalo;
        leitura = new TransactionTemplate(transacoes);
        leitura.setReadOnly(true);
        leitura.setTimeout(4);
        escrita = new TransactionTemplate(transacoes);
        escrita.setTimeout(4);
    }

    /** Entrada interna. O ingresso deve limitar a origem e dar a mesma resposta para todos os pedidos. */
    public void solicitar(String email) {
        if (origem.getOrigem() != Origem.TENANT || email == null || email.isBlank() || email.length() > 100) {
            return;
        }
        exigirSemTransacao();
        var entrega = entregas.getIfAvailable();
        if (entrega == null) {
            return;
        }
        long idTenant = tenant.getIdTenant();
        URI pagina = entrega.paginaAutorizada(idTenant).orElse(null);
        if (pagina == null) {
            return;
        }
        var geracao = sessoes.capturarGeracaoDeAutenticacao();
        String token = TokenOpacoRecuperacaoSenha.gerar();
        URI link = TokenOpacoRecuperacaoSenha.link(pagina, token);
        byte[] digest = TokenOpacoRecuperacaoSenha.digest(token, idTenant, geracao.numero());
        String destinatario = escrita.execute(status -> {
            sessoes.protegerGeracaoDeEmissao(geracao);
            var linha = (Object[]) empresarial.createNativeQuery("""
                    SELECT id, email, revisao_credencial FROM usuario
                    WHERE email = :email AND status = 0 FOR UPDATE
                    """).setParameter("email", email.strip().toLowerCase(Locale.ROOT)).getSingleResultOrNull();
            if (linha == null) {
                return null;
            }
            long usuario = ((Number) linha[0]).longValue();
            if (empresarial.createNativeQuery("""
                    SELECT 1 FROM usuario_recuperacao_credencial WHERE usuario_id = :id
                      AND finalidade = 'RESET_SENHA'
                      AND emitido_em > TIMESTAMPADD(SECOND, :intervalo, UTC_TIMESTAMP(6))
                    """).setParameter("id", usuario).setParameter("intervalo", -intervalo)
                    .setMaxResults(1).getSingleResultOrNull() != null) {
                return null;
            }
            if (empresarial.createNativeQuery("""
                    INSERT INTO usuario_recuperacao_credencial
                        (digest_token, usuario_id, revisao_emissao, finalidade, emitido_em, expira_em)
                    VALUES (:digest, :id, :revisao, 'RESET_SENHA', UTC_TIMESTAMP(6),
                            TIMESTAMPADD(SECOND, :validade, UTC_TIMESTAMP(6)))
                    """).setParameter("digest", digest).setParameter("id", usuario)
                    .setParameter("revisao", ((Number) linha[2]).longValue()).setParameter("validade", validade)
                    .executeUpdate() != 1) {
                throw new IllegalStateException("Emissao de recuperacao indisponivel.");
            }
            return (String) linha[1];
        });
        if (destinatario != null) {
            entrega.encaminhar(idTenant, destinatario, link);
        }
    }

    /** Somente o aceite explícito altera o token. Nenhum token de sessão é devolvido. */
    public void redefinir(UUID operacao, String token, String senhaNova) {
        if (origem.getOrigem() != Origem.TENANT || operacao == null || senhaNova == null || senhaNova.isBlank()
                || senhaNova.length() > 72 || senhaNova.getBytes(StandardCharsets.UTF_8).length > 72
                || !new SenhaForteValidator().isValid(senhaNova, null)) {
            throw invalido();
        }
        exigirSemTransacao();
        long idTenant = tenant.getIdTenant();
        var geracao = sessoes.capturarGeracaoDeAutenticacao();
        byte[] digest;
        try {
            digest = TokenOpacoRecuperacaoSenha.digest(token, idTenant, geracao.numero());
        } catch (IllegalArgumentException falha) {
            throw invalido();
        }
        var linha = leitura.execute(status -> (Object[]) empresarial.createNativeQuery("""
                SELECT usuario_id, revisao_emissao FROM usuario_recuperacao_credencial
                WHERE digest_token = :digest AND finalidade = 'RESET_SENHA'
                    AND consumido_em IS NULL AND expira_em > UTC_TIMESTAMP(6)
                """).setParameter("digest", digest).getSingleResultOrNull());
        if (linha == null) {
            throw invalido();
        }
        long usuario = ((Number) linha[0]).longValue();
        long revisao = ((Number) linha[1]).longValue();
        String verificador = encoder.encode(senhaNova);
        var evento = EvidenciaAlteracaoCredencial.intencaoRecuperacao(operacao, idTenant, usuario, revisao);
        diario.executar(evento, () -> {
            if (origem.getOrigem() != Origem.TENANT || tenant.getIdTenant() != idTenant) {
                throw invalido();
            }
            sessoes.protegerGeracaoDeEmissao(geracao);
            Number atual = (Number) empresarial.createNativeQuery("""
                    SELECT revisao_credencial FROM usuario WHERE id = :id AND status = 0 FOR UPDATE
                    """).setParameter("id", usuario).getSingleResultOrNull();
            if (atual == null || atual.longValue() != revisao || empresarial.createNativeQuery("""
                    UPDATE usuario_recuperacao_credencial SET consumido_em = UTC_TIMESTAMP(6)
                    WHERE digest_token = :digest AND usuario_id = :id AND revisao_emissao = :revisao
                      AND finalidade = 'RESET_SENHA' AND consumido_em IS NULL AND expira_em > UTC_TIMESTAMP(6)
                    """).setParameter("digest", digest).setParameter("id", usuario)
                    .setParameter("revisao", revisao).executeUpdate() != 1) {
                throw invalido();
            }
            return diario.gravarSenhaERevogarSessoes(evento, verificador);
        });
    }

    private static void exigirSemTransacao() {
        if (TransactionSynchronizationManager.isActualTransactionActive()
                || TransactionSynchronizationManager.isSynchronizationActive()) {
            throw new IllegalStateException("Recuperacao de senha exige transacoes independentes.");
        }
    }

    private static ValidacaoException invalido() {
        return new ValidacaoException("Recuperacao de senha invalida.");
    }

    public interface EntregaAutorizada {
        Optional<URI> paginaAutorizada(long tenant);
        /** Despacho assíncrono, limitado e sem persistir o token bruto. */
        void encaminhar(long tenant, String destinatario, URI link);
    }
}
