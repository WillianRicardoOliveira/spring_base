package com.empresa.erp.core.security.service;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.empresa.erp.core.exception.SsoAuthenticationException;
import com.empresa.erp.core.security.jwt.TokenSecurity;
import com.empresa.erp.core.security.record.TokenJwtSecurity;
import com.empresa.erp.core.tenant.contexto.ContextoOrigemPersistencia;
import com.empresa.erp.domain.acesso.usuarioIdentidadeExterna.service.ConsultaIdentidadeExternaService;
import com.empresa.erp.domain.acesso.usuarioSessao.service.UsuarioSessaoService;
import com.empresa.erp.domain.usuario.model.UsuarioModel;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.persistence.PersistenceContext;

/**
 * Coordena a emissão interna de uma sessão SSO. Seu registro no Spring
 * depende de importação explícita em um incremento de integração.
 */
public class AutenticacaoExternaService {

    private final ValidadorCredencialExterna validador;
    private final ContextoOrigemPersistencia contextoOrigem;
    private final ConsultaIdentidadeExternaService vinculos;
    private final UsuarioSessaoService sessoes;
    private final TokenSecurity tokenSecurity;
    private final TransactionTemplate plataforma;
    private final TransactionTemplate tenant;

    @PersistenceContext(unitName = "plataforma")
    private EntityManager entityManagerPlataforma;

    @PersistenceContext(unitName = "tenant")
    private EntityManager entityManagerTenant;

    public AutenticacaoExternaService(
            ValidadorCredencialExterna validador,
            ContextoOrigemPersistencia contextoOrigem,
            ConsultaIdentidadeExternaService vinculos,
            UsuarioSessaoService sessoes,
            TokenSecurity tokenSecurity,
            @Qualifier("plataformaTransactionManager") PlatformTransactionManager transacoesPlataforma,
            @Qualifier("tenantTransactionManager") PlatformTransactionManager transacoesTenant
    ) {
        this.validador = validador;
        this.contextoOrigem = contextoOrigem;
        this.vinculos = vinculos;
        this.sessoes = sessoes;
        this.tokenSecurity = tokenSecurity;
        plataforma = new TransactionTemplate(transacoesPlataforma);
        tenant = new TransactionTemplate(transacoesTenant);
    }

    public TokenJwtSecurity autenticar(String credencial, String ip, String userAgent) {
        return autenticar(credencial, ip, userAgent, null);
    }

    public TokenJwtSecurity autenticar(String credencial, String ip, String userAgent, byte[] revogacao) {
        if (TransactionSynchronizationManager.isActualTransactionActive()
                || TransactionSynchronizationManager.isSynchronizationActive()) {
            throw new IllegalStateException("A autenticacao externa deve iniciar fora de uma transacao.");
        }

        var origem = contextoOrigem.getOrigem();
        var geracao = origem == ContextoOrigemPersistencia.Origem.TENANT
                ? sessoes.capturarGeracaoDeAutenticacao() : null;
        var identidade = validador.validar(credencial);
        var transacao = switch (origem) {
            case PLATAFORMA -> plataforma;
            case TENANT -> tenant;
        };
        var entityManager = switch (origem) {
            case PLATAFORMA -> entityManagerPlataforma;
            case TENANT -> entityManagerTenant;
        };

        return transacao.execute(status -> {
            if (geracao != null) {
                sessoes.protegerGeracaoDeEmissao(geracao);
            }
            var vinculo = vinculos.buscarAtivoParaEmissao(identidade.issuer(), identidade.subject())
                    .orElseThrow(AutenticacaoExternaService::identidadeNaoAutorizada);

            // Ordem para emissão: vínculo, usuário local e gravação da sessão.
            var usuario = entityManager.find(UsuarioModel.class, vinculo.getIdUsuario());
            if (usuario == null) {
                throw identidadeNaoAutorizada();
            }
            entityManager.refresh(usuario, LockModeType.PESSIMISTIC_WRITE);
            if (!usuario.isEnabled()) {
                throw identidadeNaoAutorizada();
            }

            var acesso = tokenSecurity.gerarTokenComJti(usuario);
            String renovacao = revogacao != null
                    ? sessoes.criarSessaoExterna(usuario, vinculo, acesso.jti(), ip, userAgent, geracao, revogacao)
                    : geracao == null
                    ? sessoes.criarSessaoExterna(usuario, vinculo, acesso.jti(), ip, userAgent)
                    : sessoes.criarSessaoExterna(usuario, vinculo, acesso.jti(), ip, userAgent, geracao);
            return new TokenJwtSecurity(acesso.token(), renovacao);
        });
    }

    private static SsoAuthenticationException identidadeNaoAutorizada() {
        return new SsoAuthenticationException("Identidade externa nao autorizada.");
    }
}
