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
import com.empresa.erp.core.tenant.servidor.HostnameServidorBanco;
import com.empresa.erp.domain.plataforma.servidorBanco.model.ServidorBancoModel;
import com.empresa.erp.domain.plataforma.servidorBanco.repository.ServidorBancoPlataformaRepository;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;

@Service
public class CadastroServidorBancoPlataformaService {

    public static final String AUTORIDADE = "PLATAFORMA_SERVIDOR_BANCO_CADASTRAR";

    private final ContextoOrigemPersistencia origem;
    private final ServidorBancoPlataformaRepository servidores;
    private final TransactionTemplate transacao;

    @PersistenceContext(unitName = "plataforma")
    private EntityManager central;

    public CadastroServidorBancoPlataformaService(ContextoOrigemPersistencia origem,
            ServidorBancoPlataformaRepository servidores,
            @Qualifier("plataformaTransactionManager") PlatformTransactionManager gerenciador) {
        this.origem = origem;
        this.servidores = servidores;
        this.transacao = new TransactionTemplate(gerenciador);
        this.transacao.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.transacao.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    public Resultado cadastrar(String hostname, Integer porta, UUID chaveIdempotencia) {
        var servidor = new ServidorBancoModel(new HostnameServidorBanco(hostname), porta);
        if (chaveIdempotencia == null) {
            throw new ValidacaoException("Chave de idempotencia obrigatoria.");
        }

        try {
            return transacao.execute(status -> cadastrarNaTransacao(servidor, chaveIdempotencia));
        } catch (RuntimeException falha) {
            if (!chaveDuplicada(falha)) {
                throw falha;
            }
            return transacao.execute(status -> {
                long ator = OperadorCatalogoTenant.exigir(origem, central, AUTORIDADE);
                Resultado anterior = reler(servidor, chaveIdempotencia, ator);
                if (anterior != null) {
                    return anterior;
                }
                boolean destinoCadastrado = central.createQuery("""
                        SELECT servidor.id FROM ServidorBancoModel servidor
                        WHERE servidor.hostname = :hostname AND servidor.porta = :porta
                        """, Long.class).setParameter("hostname", servidor.getHostname())
                        .setParameter("porta", servidor.getPorta()).getSingleResultOrNull() != null;
                if (destinoCadastrado) {
                    return Resultado.conflito();
                }
                throw falha;
            });
        }
    }

    private Resultado cadastrarNaTransacao(ServidorBancoModel servidor, UUID chave) {
        long ator = OperadorCatalogoTenant.exigir(origem, central, AUTORIDADE);
        Resultado anterior = reler(servidor, chave, ator);
        if (anterior != null) {
            return anterior;
        }

        var gravado = servidores.save(servidor);
        central.createNativeQuery("""
                INSERT INTO servidor_banco_cadastro_evento (chave_idempotencia, servidor_banco_id, autorizado_por)
                VALUES (UNHEX(REPLACE(:chave, '-', '')), :servidor, :ator)
                """).setParameter("chave", chave.toString()).setParameter("servidor", gravado.getId())
                .setParameter("ator", ator).executeUpdate();
        return new Resultado(Estado.CRIADO, gravado.getId());
    }

    private Resultado reler(ServidorBancoModel servidor, UUID chave, long ator) {
        var anterior = (Object[]) central.createNativeQuery("""
                SELECT evento.servidor_banco_id, evento.autorizado_por, servidor.hostname, servidor.porta
                  FROM servidor_banco_cadastro_evento evento
                  JOIN servidor_banco servidor ON servidor.id = evento.servidor_banco_id
                 WHERE evento.chave_idempotencia = UNHEX(REPLACE(:chave, '-', ''))
                """).setParameter("chave", chave.toString()).getSingleResultOrNull();
        if (anterior == null) {
            return null;
        }
        if (((Number) anterior[1]).longValue() != ator || !servidor.getHostname().equals(anterior[2])
                || servidor.getPorta().intValue() != ((Number) anterior[3]).intValue()) {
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

    public record Resultado(Estado estado, @IdentificadorJson Long servidorId) {
        private static Resultado conflito() {
            return new Resultado(Estado.CONFLITO, null);
        }
    }

    public enum Estado {
        CRIADO, REPETIDO, CONFLITO
    }
}
