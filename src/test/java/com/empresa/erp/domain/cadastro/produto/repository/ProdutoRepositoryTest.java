package com.empresa.erp.domain.cadastro.produto.repository;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.BeanUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.util.ReflectionTestUtils;

import com.empresa.erp.domain.base.model.StatusEnum;
import com.empresa.erp.domain.cadastro.produto.model.ProdutoModel;
import com.empresa.erp.domain.cadastro.unidademedida.model.UnidadeMedidaModel;
import com.empresa.erp.domain.organizacao.model.OrganizacaoModel;
import com.empresa.erp.domain.organizacao.repository.OrganizacaoRepository;

import jakarta.persistence.EntityManager;

/**
 * Valida mapeamento e consultas em memória.
 * Não substitui a verificação das migrações e da concorrência no MySQL.
 */
@ActiveProfiles("test")
@DataJpaTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:produto_repository_test;MODE=MySQL;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.flyway.enabled=false",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "app.bootstrap.enabled=false"
})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@ContextConfiguration(classes = ProdutoRepositoryTest.JpaH2.class)
@org.junit.jupiter.api.Tag("integracao-interna")
class ProdutoRepositoryTest {

    @Configuration(proxyBeanMethods = false)
    @EntityScan(basePackageClasses = {ProdutoModel.class, OrganizacaoModel.class, UnidadeMedidaModel.class})
    @EnableJpaRepositories(basePackageClasses = {ProdutoRepository.class, OrganizacaoRepository.class})
    static class JpaH2 {
    }

    @Autowired ProdutoRepository repository;
    @Autowired OrganizacaoRepository organizacaoRepository;
    @Autowired EntityManager entityManager;

    private OrganizacaoModel organizacao;
    private OrganizacaoModel outraOrganizacao;
    private Map<Long, UnidadeMedidaModel> unidades;
    private final PageRequest pagina = PageRequest.of(0, 10);

    @BeforeEach
    void preparar() {
        organizacao = organizacaoRepository.saveAndFlush(new OrganizacaoModel("Organizacao"));
        outraOrganizacao = organizacaoRepository.saveAndFlush(new OrganizacaoModel("Outra organizacao"));
        unidades = Map.of(
                organizacao.getId(), criarUnidade(organizacao),
                outraOrganizacao.getId(), criarUnidade(outraOrganizacao));
    }

    /**
     * Prepara o catálogo da fixture sem adicionar operações de manutenção à produção.
     */
    private UnidadeMedidaModel criarUnidade(OrganizacaoModel org) {
        UnidadeMedidaModel unidade = BeanUtils.instantiateClass(UnidadeMedidaModel.class);
        ReflectionTestUtils.setField(unidade, "organizacao", org);
        ReflectionTestUtils.setField(unidade, "codigo", "UN");
        ReflectionTestUtils.setField(unidade, "descricao", "Unidade");
        ReflectionTestUtils.setField(unidade, "status", StatusEnum.ATIVO);
        entityManager.persist(unidade);
        return unidade;
    }

    private ProdutoModel salvar(OrganizacaoModel org, long codigo, String nome) {
        return repository.saveAndFlush(new ProdutoModel(
                org, codigo, nome, null, unidades.get(org.getId())));
    }

    @Test
    void pesquisaCodigoExatoNaoIncluiCorrespondenciaParcialNoCodigo() {
        var exato = salvar(organizacao, 12L, "Motor");
        salvar(organizacao, 112L, "Bomba");
        salvar(outraOrganizacao, 12L, "Outro motor");

        assertThat(repository.pesquisar(organizacao.getId(), StatusEnum.ATIVO, 12L, "%12%", pagina))
                .extracting(ProdutoModel::getId).containsExactly(exato.getId());
    }

    @Test
    void pesquisaNomeParcialIgnoraCaixaEFiltraOrganizacaoEStatus() {
        var ativo = salvar(organizacao, 1L, "Motor eletrico");
        var removido = salvar(organizacao, 2L, "Motor removido");
        removido.remover(1L);
        var inativo = salvar(organizacao, 3L, "Motor inativo");
        ReflectionTestUtils.setField(inativo, "status", StatusEnum.INATIVO);
        salvar(outraOrganizacao, 1L, "Motor outra organizacao");
        repository.flush();

        assertThat(repository.pesquisar(organizacao.getId(), StatusEnum.ATIVO, null, "%OTOR%", pagina))
                .extracting(ProdutoModel::getId).containsExactly(ativo.getId());
        assertThat(repository.findAllByOrganizacaoIdAndStatus(organizacao.getId(), StatusEnum.ATIVO, pagina))
                .extracting(ProdutoModel::getId).containsExactly(ativo.getId());
    }

    @Test
    void consultaInterpretaPercentualSublinhadoEExclamacaoComoTextoLiteral() {
        var literal = salvar(organizacao, 1L, "Motor 100%_!");
        salvar(organizacao, 2L, "Motor 100ABC!");

        assertThat(repository.pesquisar(organizacao.getId(), StatusEnum.ATIVO, null, "%!%!_!!%", pagina))
                .extracting(ProdutoModel::getId).containsExactly(literal.getId());
    }

    @Test
    void consultaPorIdEBloqueioExigemOrganizacaoERegistroAtivo() {
        var produto = salvar(organizacao, 9007199254740993L, "Motor");
        assertThat(repository.findByIdAndOrganizacaoIdAndStatus(produto.getId(), outraOrganizacao.getId(),
                StatusEnum.ATIVO)).isEmpty();
        assertThat(repository.buscarParaAtualizacao(produto.getId(), organizacao.getId(), StatusEnum.ATIVO))
                .contains(produto);

        produto.remover(1L);
        repository.flush();

        assertThat(repository.findByIdAndOrganizacaoIdAndStatus(produto.getId(), organizacao.getId(),
                StatusEnum.ATIVO)).isEmpty();
        assertThat(repository.buscarParaAtualizacao(produto.getId(), organizacao.getId(), StatusEnum.ATIVO))
                .isEmpty();
        assertThat(repository.findById(produto.getId())).get().extracting(ProdutoModel::getCodigo)
                .isEqualTo(9007199254740993L);
    }
}
