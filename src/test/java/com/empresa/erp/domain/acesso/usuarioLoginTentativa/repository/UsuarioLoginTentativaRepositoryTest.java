package com.empresa.erp.domain.acesso.usuarioLoginTentativa.repository;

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

import com.empresa.erp.domain.acesso.usuarioLoginTentativa.model.UsuarioLoginTentativaModel;
import com.empresa.erp.domain.base.model.StatusEnum;

@DataJpaTest(properties = {
        "spring.flyway.enabled=false",
        "spring.jpa.hibernate.ddl-auto=create-drop"
})
@AutoConfigureTestDatabase(connection = EmbeddedDatabaseConnection.H2)
@ContextConfiguration(classes = UsuarioLoginTentativaRepositoryTest.JpaH2.class)
@org.junit.jupiter.api.Tag("integracao-interna")
class UsuarioLoginTentativaRepositoryTest {

    @Configuration(proxyBeanMethods = false)
    @EntityScan(basePackageClasses = UsuarioLoginTentativaModel.class)
    @EnableJpaRepositories(basePackageClasses = UsuarioLoginTentativaRepository.class)
    static class JpaH2 {
    }

    @Autowired
    private UsuarioLoginTentativaRepository repository;

    @Test
    @DisplayName("Deve buscar tentativa ativa por email ignorando maiusculas e minusculas")
    void deveBuscarTentativaAtivaPorEmailIgnorandoMaiusculasEMinusculas() {
        var tentativa = new UsuarioLoginTentativaModel("usuario@teste.com");

        repository.save(tentativa);

        var resultado = repository.findByEmailIgnoreCaseAndStatus("USUARIO@TESTE.COM", StatusEnum.ATIVO);

        assertThat(resultado).isPresent();
        assertThat(resultado.get().getEmail()).isEqualTo("usuario@teste.com");
        assertThat(resultado.get().getStatus()).isEqualTo(StatusEnum.ATIVO);
    }

    @Test
    @DisplayName("Deve retornar vazio quando tentativa nao existir")
    void deveRetornarVazioQuandoTentativaNaoExistir() {
        var resultado = repository.findByEmailIgnoreCaseAndStatus("naoexiste@teste.com", StatusEnum.ATIVO);

        assertThat(resultado).isEmpty();
    }

    @Test
    @DisplayName("Deve retornar vazio quando tentativa estiver removida")
    void deveRetornarVazioQuandoTentativaEstiverRemovida() {
        var tentativa = new UsuarioLoginTentativaModel("usuario@teste.com");
        tentativa.remover(1L);

        repository.save(tentativa);

        var resultado = repository.findByEmailIgnoreCaseAndStatus("usuario@teste.com", StatusEnum.ATIVO);

        assertThat(resultado).isEmpty();
    }
}