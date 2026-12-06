package com.empresa.erp.core.tenant.conexao;

import java.io.Serial;
import java.sql.Connection;
import java.sql.SQLException;

import org.hibernate.engine.jdbc.connections.spi.MultiTenantConnectionProvider;
import org.hibernate.service.UnknownUnwrapTypeException;
import org.springframework.beans.factory.support.ScopeNotActiveException;

import com.empresa.erp.core.exception.ValidacaoException;
import com.empresa.erp.core.tenant.contexto.ContextoTenant;

/**
 * Fornece ao Hibernate conexões empresariais do tenant em contexto.
 *
 * <p>A aquisição exige correspondência com o tenant resolvido pela aplicação.
 * A devolução fecha o próprio recurso recebido, independentemente do contexto
 * vigente. A seleção do banco não substitui a autorização.</p>
 */
public final class ProvedorConexaoTenant
        implements MultiTenantConnectionProvider<Long> {

    @Serial
    private static final long serialVersionUID = 1L;

    private final GerenciadorPoolsTenant gerenciadorPoolsTenant;
    private final ContextoTenant contextoTenant;

    /**
     * Cria o provedor da unidade de persistência empresarial.
     *
     * @param gerenciadorPoolsTenant - Gerenciador dos pools empresariais.
     * @param contextoTenant - Contexto do tenant resolvido para a requisição.
     */
    ProvedorConexaoTenant(
            GerenciadorPoolsTenant gerenciadorPoolsTenant,
            ContextoTenant contextoTenant
    ) {
        this.gerenciadorPoolsTenant = gerenciadorPoolsTenant;
        this.contextoTenant = contextoTenant;
    }

    /**
     * Impede a aquisição de conexão sem identificação do tenant.
     *
     * @return Nenhuma conexão.
     * @throws SQLException Sempre, pois a unidade não possui banco padrão.
     */
    @Override
    public Connection getAnyConnection() throws SQLException {
        throw new SQLException(
                "A unidade empresarial exige um tenant para obter conexão."
        );
    }

    /**
     * Fecha o recurso fornecido em uma chamada de limpeza do Hibernate.
     *
     * @param connection - Conexão entregue para fechamento.
     * @throws SQLException Se o fechamento falhar.
     */
    @Override
    public void releaseAnyConnection(Connection connection)
            throws SQLException {
        connection.close();
    }

    /**
     * Obtém uma conexão para o tenant solicitado pelo Hibernate.
     *
     * @param tenantIdentifier - Identificador associado à sessão Hibernate.
     * @return Conexão nativa do pool do tenant em contexto.
     * @throws SQLException Se o identificador estiver ausente, for inválido
     *                      ou divergir do contexto, ou se o contexto faltar.
     * @throws ValidacaoException Se o gerenciador recusar a aquisição.
     */
    @Override
    public Connection getConnection(Long tenantIdentifier) throws SQLException {
        if (tenantIdentifier == null || tenantIdentifier <= 0L) {
            throw conexaoNaoPermitida();
        }

        Long tenantAtual;
        try {
            tenantAtual = contextoTenant.getIdTenant();
        } catch (ScopeNotActiveException | ValidacaoException excecao) {
            throw conexaoNaoPermitida();
        }

        if (!tenantIdentifier.equals(tenantAtual)) {
            throw conexaoNaoPermitida();
        }

        return gerenciadorPoolsTenant.obterConexao();
    }

    /**
     * Devolve a conexão ao pool que a forneceu.
     *
     * @param tenantIdentifier - Identificador associado à sessão Hibernate.
     * @param connection - Conexão nativa entregue para devolução.
     * @throws SQLException Se a devolução falhar.
     */
    @Override
    public void releaseConnection(Long tenantIdentifier, Connection connection)
            throws SQLException {
        connection.close();
    }

    /**
     * Informa se a mesma conexão pode ser recuperada após liberação antecipada.
     *
     * @return {@code false}, pois o pool não garante a mesma conexão física.
     */
    @Override
    public boolean supportsAggressiveRelease() {
        return false;
    }

    /**
     * Verifica se o tipo solicitado é compatível com este provedor.
     *
     * @param unwrapType - Tipo solicitado pelo Hibernate.
     * @return {@code true} se este provedor puder ser retornado nesse tipo.
     */
    @Override
    public boolean isUnwrappableAs(Class<?> unwrapType) {
        return unwrapType.isInstance(this);
    }

    /**
     * Retorna este provedor no tipo solicitado.
     *
     * @param unwrapType - Tipo solicitado pelo Hibernate.
     * @param <T> - Tipo do resultado.
     * @return Este provedor, convertido para o tipo solicitado.
     * @throws UnknownUnwrapTypeException Se o tipo não for compatível.
     */
    @Override
    public <T> T unwrap(Class<T> unwrapType) {
        if (isUnwrappableAs(unwrapType)) {
            return unwrapType.cast(this);
        }

        throw new UnknownUnwrapTypeException(unwrapType);
    }

    private static SQLException conexaoNaoPermitida() {
        return new SQLException("Conexão empresarial não permitida.");
    }
}
