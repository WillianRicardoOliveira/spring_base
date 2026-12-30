package com.empresa.erp.domain.configuracao.pais.repository;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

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
import org.springframework.test.util.ReflectionTestUtils;

import com.empresa.erp.domain.base.model.StatusEnum;
import com.empresa.erp.domain.configuracao.pais.model.PaisModel;

@DataJpaTest(properties = {
        "spring.flyway.enabled=false",
        "spring.jpa.hibernate.ddl-auto=create-drop"
})
@AutoConfigureTestDatabase(connection = EmbeddedDatabaseConnection.H2)
@ContextConfiguration(classes = PaisRepositoryTest.JpaH2.class)
@org.junit.jupiter.api.Tag("integracao-interna")
class PaisRepositoryTest {

    @Configuration(proxyBeanMethods = false)
    @EntityScan(basePackageClasses = PaisModel.class)
    @EnableJpaRepositories(basePackageClasses = PaisRepository.class)
    static class JpaH2 {
    }

    @Autowired
    private PaisRepository repository;

    @Test
    @DisplayName(
            "Deve listar somente paises ativos ordenados por nome"
    )
    void deveListarSomentePaisesAtivosOrdenadosPorNome() {
        var paraguai =
                new PaisModel(
                        "PY",
                        "Paraguai"
                );

        var brasil =
                new PaisModel(
                        "BR",
                        "Brasil"
                );

        var argentina =
                new PaisModel(
                        "AR",
                        "Argentina"
                );

        ReflectionTestUtils.setField(
                argentina,
                "status",
                StatusEnum.INATIVO
        );

        repository.saveAll(
                List.of(
                        paraguai,
                        brasil,
                        argentina
                )
        );

        var resultado =
                repository.findAllByStatusOrderByNomeAsc(
                        StatusEnum.ATIVO
                );

        assertThat(resultado)
                .extracting(PaisModel::getCodigo)
                .containsExactly(
                        "BR",
                        "PY"
                );

        assertThat(resultado)
                .extracting(PaisModel::getNome)
                .containsExactly(
                        "Brasil",
                        "Paraguai"
                );
    }

    @Test
    @DisplayName(
            "Deve verificar pais ativo pelo codigo"
    )
    void deveVerificarPaisAtivoPeloCodigo() {
        var brasil =
                new PaisModel(
                        "BR",
                        "Brasil"
                );

        var argentina =
                new PaisModel(
                        "AR",
                        "Argentina"
                );

        ReflectionTestUtils.setField(
                argentina,
                "status",
                StatusEnum.INATIVO
        );

        repository.saveAll(
                List.of(
                        brasil,
                        argentina
                )
        );

        assertThat(repository.existsByCodigoAndStatus(
                "BR",
                StatusEnum.ATIVO
        )).isTrue();

        assertThat(repository.existsByCodigoAndStatus(
                "AR",
                StatusEnum.ATIVO
        )).isFalse();

        assertThat(repository.existsByCodigoAndStatus(
                "ZZ",
                StatusEnum.ATIVO
        )).isFalse();
    }
}