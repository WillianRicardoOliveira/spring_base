package com.empresa.erp.domain.plataforma.tenant.service;

import com.empresa.erp.core.contrato.IdentificadorJson;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import com.empresa.erp.core.tenant.contexto.ContextoOrigemPersistencia;
import com.empresa.erp.core.tenant.localizacao.NomeBancoTenant;
import com.empresa.erp.domain.plataforma.localizacaoBancoTenant.model.LocalizacaoBancoTenantModel;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;

@Service
public class RegistroLocalizacaoCandidataService {

    private final ContextoOrigemPersistencia origem;

    @PersistenceContext(unitName = "plataforma")
    private EntityManager central;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.empresa.erp.domain.plataforma.tenant.repository.GuardaAdministrativaTenant guarda;

    public RegistroLocalizacaoCandidataService(ContextoOrigemPersistencia origem) {
        this.origem = origem;
    }

    @Transactional(transactionManager = "plataformaTransactionManager", isolation = Isolation.READ_COMMITTED)
    public Resultado registrar(long tenantId, long servidorId, String banco, String referencia, String versao) {
        return registrarOuReler(central, tenantId, servidorId, banco, referencia, versao, true, false);
    }

    @Transactional(transactionManager = "plataformaTransactionManager", isolation = Isolation.READ_COMMITTED)
    public Resultado reler(long tenantId, long servidorId, String banco, String referencia, String versao) {
        return registrarOuReler(central, tenantId, servidorId, banco, referencia, versao, false, false);
    }

    void exigirGuardaCompativelComSessaoDev() {
        if (guarda != null) {
            throw new IllegalStateException("A guarda ativa não participa da sessão segregada de desenvolvimento.");
        }
    }

    Resultado registrarDev(EntityManager sessao, long tenantId, long servidorId, String banco,
            String referencia, String versao, boolean inserir) {
        exigirGuardaCompativelComSessaoDev();
        return registrarOuReler(sessao, tenantId, servidorId, banco, referencia, versao, inserir, true);
    }

    private Resultado registrarOuReler(EntityManager central, long tenantId, long servidorId, String banco,
            String referencia, String versao, boolean inserir, boolean dev) {
        long ator = OperadorCatalogoTenant.exigir(origem, central, "PLATAFORMA_TENANT_PROVISIONAR");
        var nome = new NomeBancoTenant(banco);
        if (!nome.valor().equals(banco)) {
            return Resultado.conflito();
        }
        var candidata = new LocalizacaoBancoTenantModel(tenantId, servidorId, nome, referencia, versao);
        if (guarda != null && (!guarda.bloquearTenant(tenantId) || !guarda.livre(tenantId))) {
            return Resultado.conflito();
        }
        // O banco arbitra a disputa pelo mesmo destino pelo índice único servidor/nome.
        if (central.createNativeQuery("""
                SELECT id FROM tenant WHERE id = :tenant AND estado_ciclo_vida = 'EM_PROVISIONAMENTO'
                  AND acesso_habilitado = FALSE AND localizacao_banco_tenant_id IS NULL
                %s
                """.formatted(dev ? "FOR SHARE" : "FOR UPDATE")).setParameter("tenant", tenantId).getSingleResultOrNull() == null
                || central.createNativeQuery("""
                SELECT id FROM servidor_banco WHERE id = :servidor AND estado_servidor = 'ATIVO'
                FOR SHARE
                """).setParameter("servidor", servidorId).getSingleResultOrNull() == null
                || banco.equals(central.createNativeQuery("SELECT DATABASE()").getSingleResult())) {
            return Resultado.conflito();
        }
        var existente = (Object[]) central.createNativeQuery("""
                SELECT l.id, l.tenant_id, l.referencia_segredo, l.versao_schema_esperada, l.estado_localizacao,
                       registro.localizacao_id
                FROM localizacao_banco_tenant l
                LEFT JOIN tenant_localizacao_registro registro ON registro.localizacao_id = l.id
                WHERE l.servidor_banco_id = :servidor AND l.nome_banco = :banco
                %s OF l
                """.formatted(dev ? "FOR SHARE" : "FOR UPDATE")).setParameter("servidor", servidorId).setParameter("banco", banco).getSingleResultOrNull();
        if (existente != null) {
            return existente[5] != null && ((Number) existente[1]).longValue() == tenantId
                    && referencia.equals(existente[2]) && versao.equals(existente[3]) && "PREPARANDO".equals(existente[4])
                    ? new Resultado(((Number) existente[0]).longValue(), false) : Resultado.conflito();
        }
        if (!inserir) {
            return Resultado.conflito();
        }
        central.persist(candidata);
        central.flush();
        if (central.createNativeQuery("""
                INSERT INTO tenant_localizacao_registro (localizacao_id, autorizado_por)
                VALUES (:localizacao, :ator)
                """).setParameter("localizacao", candidata.getId()).setParameter("ator", ator).executeUpdate() != 1) {
            throw new IllegalStateException("Registro central da localizacao sem auditoria.");
        }
        return new Resultado(candidata.getId(), true);
    }

    public record Resultado(@IdentificadorJson Long localizacaoId, boolean criada) {
        private static Resultado conflito() {
            return new Resultado(null, false);
        }
    }
}
