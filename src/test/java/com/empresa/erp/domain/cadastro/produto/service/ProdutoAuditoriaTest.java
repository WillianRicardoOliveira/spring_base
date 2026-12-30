package com.empresa.erp.domain.cadastro.produto.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.BeanUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.util.ReflectionTestUtils;

import com.empresa.erp.core.auditoria.AuditoriaConfig;
import com.empresa.erp.core.organizacao.contexto.ContextoOrganizacao;
import com.empresa.erp.core.security.model.UsuarioAutenticado;
import com.empresa.erp.core.security.service.UsuarioLogadoService;
import com.empresa.erp.domain.base.model.StatusEnum;
import com.empresa.erp.domain.estoque.repository.MovimentoEstoqueRepository;
import com.empresa.erp.domain.cadastro.produto.model.ProdutoModel;
import com.empresa.erp.domain.cadastro.produto.record.AtualizaProdutoRecord;
import com.empresa.erp.domain.cadastro.produto.repository.ProdutoRepository;
import com.empresa.erp.domain.cadastro.unidademedida.model.UnidadeMedidaModel;
import com.empresa.erp.domain.cadastro.unidademedida.service.UnidadeMedidaService;
import com.empresa.erp.domain.organizacao.model.OrganizacaoModel;
import com.empresa.erp.domain.organizacao.repository.OrganizacaoRepository;

import jakarta.persistence.EntityManager;

/**
 * Verifica a auditoria real do JPA na resposta de edição e nos dados persistidos.
 */
@ActiveProfiles("test")
@DataJpaTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:produto_auditoria_test;MODE=MySQL;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.flyway.enabled=false",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "app.bootstrap.enabled=false"
})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@ContextConfiguration(classes = ProdutoAuditoriaTest.JpaH2.class)
@org.junit.jupiter.api.Tag("integracao-interna")
class ProdutoAuditoriaTest {

    @Configuration(proxyBeanMethods = false)
    @EntityScan(basePackageClasses = {ProdutoModel.class, OrganizacaoModel.class, UnidadeMedidaModel.class})
    @EnableJpaRepositories(basePackageClasses = {ProdutoRepository.class, OrganizacaoRepository.class})
    @Import(AuditoriaConfig.class)
    static class JpaH2 {
    }

    @Autowired ProdutoRepository repository;
    @Autowired OrganizacaoRepository organizacaoRepository;
    @Autowired EntityManager entityManager;

    @AfterEach
    void limparAutenticacao() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void respostaDeEdicaoContemAuditoriaAtualizadaEPersistida() {
        autenticar(10L);
        var organizacao = organizacaoRepository.saveAndFlush(new OrganizacaoModel("Organizacao"));
        var unidadeMedida = criarUnidade(organizacao);
        var produto = repository.saveAndFlush(new ProdutoModel(
                organizacao, 1L, "Motor", null, unidadeMedida));
        var criadoEm = produto.getCriadoEm();
        var atualizacaoAnterior = produto.getAtualizadoEm();
        assertThat(produto.getAtualizadoPor()).isEqualTo(10L);
        entityManager.clear();

        var contexto = new ContextoOrganizacao();
        contexto.definir(organizacao.getId());
        var service = new ProdutoService(repository, mock(ProdutoSequenciaService.class),
                organizacaoRepository, contexto, mock(UsuarioLogadoService.class),
                mock(UnidadeMedidaService.class), mock(MovimentoEstoqueRepository.class));

        autenticar(20L);
        var resposta = service.atualizar(new AtualizaProdutoRecord(
                produto.getId(), "Motor novo", "Descricao", unidadeMedida.getId()));

        // Verifica a resposta antes de qualquer flush ou consulta adicional do teste.
        assertThat(resposta.auditoria().atualizadoPor()).isEqualTo(20L);
        assertThat(resposta.auditoria().atualizadoEm()).isAfterOrEqualTo(atualizacaoAnterior);
        assertThat(resposta.auditoria().criadoPor()).isEqualTo(10L);
        assertThat(resposta.auditoria().criadoEm()).isEqualToIgnoringNanos(criadoEm);
        assertThat(resposta.codigo()).isEqualTo("1");

        entityManager.clear();
        var persistido = repository.findById(produto.getId()).orElseThrow();
        assertThat(persistido.getAtualizadoPor()).isEqualTo(resposta.auditoria().atualizadoPor());
        assertThat(persistido.getAtualizadoEm()).isEqualToIgnoringNanos(resposta.auditoria().atualizadoEm());
        assertThat(persistido.getCriadoPor()).isEqualTo(10L);
        assertThat(persistido.getNome()).isEqualTo("Motor novo");
    }

    /**
     * Prepara a unidade da fixture sem acrescentar manutenção à entidade de produção.
     */
    private UnidadeMedidaModel criarUnidade(OrganizacaoModel organizacao) {
        UnidadeMedidaModel unidade = BeanUtils.instantiateClass(UnidadeMedidaModel.class);
        ReflectionTestUtils.setField(unidade, "organizacao", organizacao);
        ReflectionTestUtils.setField(unidade, "codigo", "UN");
        ReflectionTestUtils.setField(unidade, "descricao", "Unidade");
        ReflectionTestUtils.setField(unidade, "status", StatusEnum.ATIVO);
        entityManager.persist(unidade);
        return unidade;
    }

    private void autenticar(Long idUsuario) {
        var usuario = mock(UsuarioAutenticado.class);
        when(usuario.getId()).thenReturn(idUsuario);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(usuario, null, List.of()));
    }
}
