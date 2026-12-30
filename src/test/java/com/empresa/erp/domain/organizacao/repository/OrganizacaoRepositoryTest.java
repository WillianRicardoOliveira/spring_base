package com.empresa.erp.domain.organizacao.repository;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.EmbeddedDatabaseConnection;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.test.context.ContextConfiguration;

import com.empresa.erp.domain.base.model.StatusEnum;
import com.empresa.erp.domain.organizacao.model.OrganizacaoModel;

@DataJpaTest(properties = {
        "spring.flyway.enabled=false",
        "spring.jpa.hibernate.ddl-auto=create-drop"
})
@AutoConfigureTestDatabase(connection = EmbeddedDatabaseConnection.H2)
@ContextConfiguration(classes = OrganizacaoRepositoryTest.JpaH2.class)
@org.junit.jupiter.api.Tag("integracao-interna")
class OrganizacaoRepositoryTest {

    @Configuration(proxyBeanMethods = false)
    @EntityScan(basePackageClasses = OrganizacaoModel.class)
    @EnableJpaRepositories(basePackageClasses = OrganizacaoRepository.class)
    static class JpaH2 {
    }

    @Autowired
    private OrganizacaoRepository repository;

    @Test
    @DisplayName("Deve salvar e buscar organização")
    void deveSalvarEBuscarOrganizacao() {
        var organizacao = repository.save(
                new OrganizacaoModel("Organização Exemplo")
        );

        var resultado = repository.findById(
                organizacao.getId()
        );

        assertThat(resultado).isPresent();

        assertThat(resultado.get().getNome())
                .isEqualTo("Organização Exemplo");

        assertThat(resultado.get().getStatus())
                .isEqualTo(StatusEnum.ATIVO);
    }
    
    @Test
    @DisplayName("Deve verificar organização ativa por id e status")
    void deveVerificarOrganizacaoAtivaPorIdEStatus() {
        var organizacao = repository.save(
                new OrganizacaoModel(
                        "Organização Exemplo"
                )
        );

        boolean ativa = repository.existsByIdAndStatus(
                organizacao.getId(),
                StatusEnum.ATIVO
        );

        boolean inativa = repository.existsByIdAndStatus(
                organizacao.getId(),
                StatusEnum.INATIVO
        );

        assertThat(ativa).isTrue();
        assertThat(inativa).isFalse();
    }

    @Test
    @DisplayName("Deve buscar organização ativa com bloqueio compartilhado")
    void deveBuscarOrganizacaoAtivaComBloqueioCompartilhado() {
        var organizacao = repository.saveAndFlush(
                new OrganizacaoModel("Organização Exemplo")
        );

        var resultado = repository
                .buscarPorIdEStatusComBloqueioCompartilhado(
                        organizacao.getId(),
                        StatusEnum.ATIVO
                );

        assertThat(resultado).isPresent();

        assertThat(resultado.get().getId())
                .isEqualTo(organizacao.getId());

        assertThat(resultado.get().getStatus())
                .isEqualTo(StatusEnum.ATIVO);
    }

    @Test
    @DisplayName("Não deve buscar organização inativa com bloqueio compartilhado")
    void naoDeveBuscarOrganizacaoInativaComBloqueioCompartilhado() {
        var organizacao = new OrganizacaoModel("Organização Exemplo");
        organizacao.inativar();

        organizacao = repository.saveAndFlush(organizacao);

        var resultado = repository
                .buscarPorIdEStatusComBloqueioCompartilhado(
                        organizacao.getId(),
                        StatusEnum.ATIVO
                );

        assertThat(resultado).isEmpty();
    }
}