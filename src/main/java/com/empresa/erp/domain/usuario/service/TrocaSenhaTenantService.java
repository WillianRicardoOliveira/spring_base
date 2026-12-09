package com.empresa.erp.domain.usuario.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.empresa.erp.core.exception.ValidacaoException;
import com.empresa.erp.core.security.model.UsuarioAutenticado;
import com.empresa.erp.core.tenant.contexto.ContextoOrigemPersistencia;
import com.empresa.erp.core.tenant.contexto.ContextoOrigemPersistencia.Origem;
import com.empresa.erp.core.tenant.contexto.ContextoTenant;
import com.empresa.erp.core.validation.SenhaForteValidator;
import com.empresa.erp.domain.acesso.usuarioLoginTentativa.service.UsuarioLoginTentativaService;
import com.empresa.erp.domain.acesso.usuarioSessao.service.UsuarioSessaoService;
import com.empresa.erp.domain.base.model.StatusEnum;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;

@Service
@ConditionalOnProperty(prefix = "app.tenant.diario", name = "troca-senha-habilitada", havingValue = "true")
public class TrocaSenhaTenantService {
    private static final int LIMITE_BYTES_BCRYPT = 72;
    private final ContextoOrigemPersistencia origem;
    private final ContextoTenant tenant;
    private final UsuarioLoginTentativaService tentativas;
    private final UsuarioSessaoService sessoes;
    private final PasswordEncoder encoder;
    private final DiarioSegurancaContaTenant diario;
    private final TransactionTemplate leitura;

    @PersistenceContext(unitName = "tenant")
    private EntityManager empresarial;

    public TrocaSenhaTenantService(ContextoOrigemPersistencia origem, ContextoTenant tenant,
            UsuarioLoginTentativaService tentativas, UsuarioSessaoService sessoes, PasswordEncoder encoder,
            DiarioSegurancaContaTenant diario, @Qualifier("tenantTransactionManager") PlatformTransactionManager transacoes) {
        this.origem = origem;
        this.tenant = tenant;
        this.tentativas = tentativas;
        this.sessoes = sessoes;
        this.encoder = encoder;
        this.diario = diario;
        leitura = new TransactionTemplate(transacoes);
        leitura.setReadOnly(true);
        leitura.setTimeout(4);
    }

    public void trocar(UUID operacao, String senhaAtual, String senhaNova) {
        long ator = exigirTitular();
        long idTenant = tenant.getIdTenant();
        if (operacao == null || !tamanhoValido(senhaAtual) || !tamanhoValido(senhaNova)
                || !new SenhaForteValidator().isValid(senhaNova, null)) {
            throw new ValidacaoException("Dados da troca de senha invalidos.");
        }
        var geracao = sessoes.capturarGeracaoDeAutenticacao();
        Credencial anterior = leitura.execute(status -> consultar(ator, false));
        if (anterior == null || anterior.revisao() <= 0) {
            throw negado();
        }
        reautenticar(anterior, senhaAtual);
        if (encoder.matches(senhaNova, anterior.verificador())) {
            throw new ValidacaoException("Informe uma senha diferente da atual.");
        }
        String novoVerificador = encoder.encode(senhaNova);
        var evento = EvidenciaAlteracaoCredencial.intencao(operacao, idTenant, ator, ator, anterior.revisao());
        diario.executar(evento, () -> {
            if (exigirTitular() != ator || tenant.getIdTenant() != idTenant) {
                throw negado();
            }
            sessoes.protegerGeracaoDeEmissao(geracao);
            Credencial atual = consultar(ator, true);
            if (atual == null || !EvidenciaAlteracaoCredencial.permiteAlteracao(evento, idTenant, ator, atual.revisao())
                    || !MessageDigest.isEqual(atual.verificador().getBytes(StandardCharsets.UTF_8),
                            anterior.verificador().getBytes(StandardCharsets.UTF_8))) {
                throw negado();
            }
            return diario.gravarSenhaERevogarSessoes(evento, novoVerificador);
        });
    }

    private void reautenticar(Credencial anterior, String senhaAtual) {
        var reserva = tentativas.reservar(anterior.email());
        boolean finalizada = false;
        try {
            if (!encoder.matches(senhaAtual, anterior.verificador())) {
                tentativas.registrarCredencialInvalida(reserva);
                finalizada = true;
                throw new BadCredentialsException("Credenciais invalidas.");
            }
            tentativas.confirmarSucesso(reserva);
            finalizada = true;
        } finally {
            if (!finalizada) {
                tentativas.liberarReserva(reserva);
            }
        }
    }

    private long exigirTitular() {
        var autenticacao = SecurityContextHolder.getContext().getAuthentication();
        if (origem.getOrigem() != Origem.TENANT || autenticacao == null || !autenticacao.isAuthenticated()
                || !(autenticacao.getPrincipal() instanceof UsuarioAutenticado titular)
                || !titular.isEnabled() || titular.getId() == null || titular.getId() <= 0) {
            throw negado();
        }
        return titular.getId();
    }

    private Credencial consultar(long ator, boolean bloquear) {
        var linha = (Object[]) empresarial.createNativeQuery("""
                SELECT email, senha, revisao_credencial FROM usuario WHERE id = :id AND status = :ativo
                """ + (bloquear ? " FOR UPDATE" : "")).setParameter("id", ator)
                .setParameter("ativo", StatusEnum.ATIVO.ordinal()).getSingleResultOrNull();
        return linha == null ? null : new Credencial((String) linha[0], (String) linha[1], ((Number) linha[2]).longValue());
    }

    private static boolean tamanhoValido(String senha) {
        return senha != null && !senha.isBlank() && senha.length() <= LIMITE_BYTES_BCRYPT
                && senha.getBytes(StandardCharsets.UTF_8).length <= LIMITE_BYTES_BCRYPT;
    }

    private static AccessDeniedException negado() {
        return new AccessDeniedException("Troca de senha nao autorizada.");
    }

    private record Credencial(String email, String verificador, long revisao) {
        @Override public String toString() { return "Credencial protegida"; }
    }
}
