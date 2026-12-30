package com.empresa.erp.domain.cadastro.marca.repository;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.ContextConfiguration;

import com.empresa.erp.domain.base.model.StatusEnum;
import com.empresa.erp.domain.cadastro.marca.model.MarcaModel;
import com.empresa.erp.domain.organizacao.model.OrganizacaoModel;
import com.empresa.erp.domain.organizacao.repository.OrganizacaoRepository;

/**
 * Valida as consultas de Marca sem substituir as verificações específicas do MySQL.
 */
@ActiveProfiles("test")
@DataJpaTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:marca_repository_test;MODE=MySQL;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.flyway.enabled=false",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "app.bootstrap.enabled=false"
})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@ContextConfiguration(classes = MarcaRepositoryTest.JpaH2.class)
@org.junit.jupiter.api.Tag("integracao-interna")
class MarcaRepositoryTest {

    @Configuration(proxyBeanMethods = false)
    @EntityScan(basePackageClasses = {MarcaModel.class, OrganizacaoModel.class})
    @EnableJpaRepositories(basePackageClasses = {MarcaRepository.class, OrganizacaoRepository.class})
    static class JpaH2 {
    }

    @Autowired
    MarcaRepository repository;

    @Autowired
    OrganizacaoRepository organizacaoRepository;

    @Test
    void pesquisaNomeParcialIgnoraCaixaEFiltraOrganizacaoESituacao() {
        var organizacao = organizacaoRepository.saveAndFlush(
                new OrganizacaoModel("Organizacao"));
        var outraOrganizacao = organizacaoRepository.saveAndFlush(
                new OrganizacaoModel("Outra organizacao"));

        var ativa = new MarcaModel(organizacao, "Marca nacional");

        var inativa = new MarcaModel(organizacao, "Marca inativa");
        inativa.inativar();

        var removida = new MarcaModel(organizacao, "Marca removida");
        removida.remover(1L);

        repository.saveAndFlush(ativa);
        repository.saveAndFlush(inativa);
        repository.saveAndFlush(removida);
        repository.saveAndFlush(new MarcaModel(organizacao, "Outra identificacao"));
        repository.saveAndFlush(new MarcaModel(outraOrganizacao, "Marca externa"));

        assertThat(repository.pesquisar(
                organizacao.getId(), StatusEnum.ATIVO, "%ARCA%", PageRequest.of(0, 10)))
                .extracting(MarcaModel::getId)
                .containsExactly(ativa.getId());
    }

    @Test
    void pesquisaInterpretaPercentualSublinhadoEExclamacaoComoTextoLiteral() {
        var organizacao = organizacaoRepository.saveAndFlush(
                new OrganizacaoModel("Organizacao"));

        var literal = repository.saveAndFlush(
                new MarcaModel(organizacao, "Marca 100%_!"));

        repository.saveAndFlush(new MarcaModel(organizacao, "Marca 100ABC_!"));
        repository.saveAndFlush(new MarcaModel(organizacao, "Marca 100%A!"));
        repository.saveAndFlush(new MarcaModel(organizacao, "Marca 100%_"));

        assertThat(repository.pesquisar(
                organizacao.getId(), StatusEnum.ATIVO, "%!%!_!!%", PageRequest.of(0, 10)))
                .extracting(MarcaModel::getId)
                .containsExactly(literal.getId());
    }

    @Test
    void buscaParaAtualizacaoRespeitaIdentificadorEOrganizacao() {
        var organizacao = organizacaoRepository.saveAndFlush(
                new OrganizacaoModel("Organizacao"));
        var outraOrganizacao = organizacaoRepository.saveAndFlush(
                new OrganizacaoModel("Outra organizacao"));

        var marca = repository.saveAndFlush(
                new MarcaModel(organizacao, "Marca consultada"));
        repository.saveAndFlush(new MarcaModel(organizacao, "Outra marca"));
        repository.saveAndFlush(new MarcaModel(outraOrganizacao, "Marca externa"));

        assertThat(repository.buscarParaAtualizacao(marca.getId(), organizacao.getId()))
                .contains(marca);
        assertThat(repository.buscarParaAtualizacao(marca.getId(), outraOrganizacao.getId()))
                .isEmpty();
    }
}
