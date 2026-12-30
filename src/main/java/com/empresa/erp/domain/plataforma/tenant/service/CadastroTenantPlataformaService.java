package com.empresa.erp.domain.plataforma.tenant.service;

import com.empresa.erp.core.contrato.IdentificadorJson;

import java.sql.SQLException;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import com.empresa.erp.core.exception.ValidacaoException;
import com.empresa.erp.core.tenant.contexto.ContextoOrigemPersistencia;
import com.empresa.erp.core.tenant.identificador.SubdominioTenant;
import com.empresa.erp.domain.plataforma.tenant.model.TenantModel;
import com.empresa.erp.domain.plataforma.tenant.repository.TenantPlataformaRepository;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;

@Service
public class CadastroTenantPlataformaService {

    public static final String AUTORIDADE = "PLATAFORMA_TENANT_PROVISIONAR";

    private final ContextoOrigemPersistencia origem;
    private final TenantPlataformaRepository tenants;
    private final TransactionTemplate transacao;

    @PersistenceContext(unitName = "plataforma")
    private EntityManager central;

    public CadastroTenantPlataformaService(ContextoOrigemPersistencia origem, TenantPlataformaRepository tenants,
            @Qualifier("plataformaTransactionManager") PlatformTransactionManager gerenciador) {
        this.origem = origem;
        this.tenants = tenants;
        this.transacao = new TransactionTemplate(gerenciador);
        this.transacao.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.transacao.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    public Resultado cadastrar(String subdominio, UUID chaveIdempotencia) {
        var nome = new SubdominioTenant(subdominio);
        if (chaveIdempotencia == null) {
            throw new ValidacaoException("Chave de idempotencia obrigatoria.");
        }
        try {
            return transacao.execute(status -> cadastrarNaTransacao(nome, chaveIdempotencia));
        } catch (RuntimeException falha) {
            if (!chaveDuplicada(falha)) {
                throw falha;
            }
            return transacao.execute(status -> {
                long ator = OperadorCatalogoTenant.exigir(origem, central, AUTORIDADE);
                Resultado anterior = reler(nome, chaveIdempotencia, ator);
                if (anterior != null) {
                    return anterior;
                }
                // Um cadastro concorrente com outra chave pode ter reservado o subdominio.
                if (central.createQuery("""
                        SELECT tenant.id FROM TenantModel tenant WHERE tenant.subdominio = :nome
                        """, Long.class).setParameter("nome", nome.valor()).getSingleResultOrNull() != null) {
                    return Resultado.conflito();
                }
                throw falha;
            });
        }
    }

    private Resultado cadastrarNaTransacao(SubdominioTenant nome, UUID chave, long ator) {
        Resultado anterior = reler(nome, chave, ator);
        if (anterior != null) {
            return anterior;
        }

        var tenant = tenants.save(new TenantModel(nome));
        central.createNativeQuery("""
                INSERT INTO tenant_cadastro_evento (chave_idempotencia, tenant_id, autorizado_por)
                VALUES (UNHEX(REPLACE(:chave, '-', '')), :tenant, :ator)
                """).setParameter("chave", chave.toString()).setParameter("tenant", tenant.getId())
                .setParameter("ator", ator).executeUpdate();
        return new Resultado(Estado.CRIADO, tenant.getId());
    }

    private Resultado cadastrarNaTransacao(SubdominioTenant nome, UUID chave) {
        long ator = OperadorCatalogoTenant.exigir(origem, central, AUTORIDADE);
        return cadastrarNaTransacao(nome, chave, ator);
    }

    private Resultado reler(SubdominioTenant nome, UUID chave, long ator) {
        var anterior = (Object[]) central.createNativeQuery("""
                SELECT evento.tenant_id, evento.autorizado_por, tenant.subdominio
                  FROM tenant_cadastro_evento evento
                  JOIN tenant ON tenant.id = evento.tenant_id
                 WHERE evento.chave_idempotencia = UNHEX(REPLACE(:chave, '-', ''))
                """).setParameter("chave", chave.toString()).getSingleResultOrNull();
        if (anterior == null) {
            return null;
        }
        if (((Number) anterior[1]).longValue() != ator || !nome.valor().equals(anterior[2])) {
            return Resultado.conflito();
        }
        return new Resultado(Estado.REPETIDO, ((Number) anterior[0]).longValue());
    }

    private static boolean chaveDuplicada(Throwable falha) {
        for (Throwable causa = falha; causa != null; causa = causa.getCause()) {
            if (causa instanceof SQLException sql && sql.getErrorCode() == 1062
                    && "23000".equals(sql.getSQLState())) {
                return true;
            }
        }
        return false;
    }

    public record Resultado(Estado estado, @IdentificadorJson Long tenantId) {
        private static Resultado conflito() {
            return new Resultado(Estado.CONFLITO, null);
        }
    }

    public enum Estado {
        CRIADO, REPETIDO, CONFLITO
    }
}
