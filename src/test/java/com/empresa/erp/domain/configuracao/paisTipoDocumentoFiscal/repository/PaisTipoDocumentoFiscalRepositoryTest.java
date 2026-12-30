package com.empresa.erp.domain.configuracao.paisTipoDocumentoFiscal.repository;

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
import org.springframework.test.util.ReflectionTestUtils;

import com.empresa.erp.domain.base.model.StatusEnum;
import com.empresa.erp.domain.configuracao.pais.model.PaisModel;
import com.empresa.erp.domain.configuracao.paisTipoDocumentoFiscal.model.PaisTipoDocumentoFiscalModel;
import com.empresa.erp.domain.configuracao.tipoDocumentoFiscal.model.TipoDocumentoFiscalModel;

import jakarta.persistence.EntityManager;

@DataJpaTest(properties = {
        "spring.flyway.enabled=false",
        "spring.jpa.hibernate.ddl-auto=create-drop"
})
@AutoConfigureTestDatabase(connection = EmbeddedDatabaseConnection.H2)
@ContextConfiguration(classes = PaisTipoDocumentoFiscalRepositoryTest.JpaH2.class)
@org.junit.jupiter.api.Tag("integracao-interna")
class PaisTipoDocumentoFiscalRepositoryTest {

    @Configuration(proxyBeanMethods = false)
    @EntityScan(basePackageClasses = {
            PaisTipoDocumentoFiscalModel.class, PaisModel.class, TipoDocumentoFiscalModel.class
    })
    @EnableJpaRepositories(basePackageClasses = PaisTipoDocumentoFiscalRepository.class)
    static class JpaH2 {
    }

    @Autowired
    private PaisTipoDocumentoFiscalRepository repository;

    @Autowired
    private EntityManager entityManager;

    @Test
    @DisplayName(
            "Deve listar tipos de documento fiscal ativos por pais"
    )
    void deveListarTiposDocumentoFiscalAtivosPorPais() {
        var brasil =
                salvarPais(
                        "BR",
                        "Brasil"
                );

        var paraguai =
                salvarPais(
                        "PY",
                        "Paraguai"
                );

        var cnpj =
                salvarTipoDocumentoFiscal(
                        "CNPJ",
                        "CNPJ"
                );

        var ruc =
                salvarTipoDocumentoFiscal(
                        "RUC",
                        "RUC"
                );

        var outro =
                salvarTipoDocumentoFiscal(
                        "OUTRO",
                        "Outro"
                );

        salvarVinculo(
                brasil,
                cnpj
        );

        salvarVinculo(
                brasil,
                ruc
        );

        salvarVinculo(
                paraguai,
                ruc
        );

        var vinculoInativo =
                new PaisTipoDocumentoFiscalModel(
                        brasil,
                        outro
                );

        ReflectionTestUtils.setField(
                vinculoInativo,
                "status",
                StatusEnum.INATIVO
        );

        entityManager.persist(vinculoInativo);
        entityManager.flush();
        entityManager.clear();

        var resultado =
                repository.listarPorPaisEStatus(
                        "BR",
                        StatusEnum.ATIVO
                );

        assertThat(resultado)
                .extracting("codigo")
                .containsExactly(
                        "CNPJ",
                        "RUC"
                );

        assertThat(resultado)
                .extracting("nome")
                .containsExactly(
                        "CNPJ",
                        "RUC"
                );
    }

    @Test
    @DisplayName(
            "Deve verificar compatibilidade ativa entre pais e tipo de documento fiscal"
    )
    void deveVerificarCompatibilidadeAtivaEntrePaisETipoDocumentoFiscal() {
        var brasil =
                salvarPais(
                        "BR",
                        "Brasil"
                );

        var paraguai =
                salvarPais(
                        "PY",
                        "Paraguai"
                );

        var cnpj =
                salvarTipoDocumentoFiscal(
                        "CNPJ",
                        "CNPJ"
                );

        var ruc =
                salvarTipoDocumentoFiscal(
                        "RUC",
                        "RUC"
                );

        var outro =
                salvarTipoDocumentoFiscal(
                        "OUTRO",
                        "Outro"
                );

        salvarVinculo(
                brasil,
                cnpj
        );

        salvarVinculo(
                paraguai,
                ruc
        );

        var vinculoInativo =
                new PaisTipoDocumentoFiscalModel(
                        brasil,
                        outro
                );

        ReflectionTestUtils.setField(
                vinculoInativo,
                "status",
                StatusEnum.INATIVO
        );

        entityManager.persist(vinculoInativo);
        entityManager.flush();
        entityManager.clear();

        assertThat(repository
                .existsAtivoPorPaisETipoDocumentoFiscal(
                        "BR",
                        "CNPJ",
                        StatusEnum.ATIVO
                ))
                .isTrue();

        assertThat(repository
                .existsAtivoPorPaisETipoDocumentoFiscal(
                        "PY",
                        "RUC",
                        StatusEnum.ATIVO
                ))
                .isTrue();

        assertThat(repository
                .existsAtivoPorPaisETipoDocumentoFiscal(
                        "BR",
                        "RUC",
                        StatusEnum.ATIVO
                ))
                .isFalse();

        assertThat(repository
                .existsAtivoPorPaisETipoDocumentoFiscal(
                        "BR",
                        "OUTRO",
                        StatusEnum.ATIVO
                ))
                .isFalse();
    }

    @Test
    @DisplayName(
            "Nao deve considerar compatibilidade quando pais ou tipo estiver inativo"
    )
    void naoDeveConsiderarCompatibilidadeQuandoPaisOuTipoEstiverInativo() {
        var argentina =
                salvarPais(
                        "AR",
                        "Argentina"
                );

        var ein =
                salvarTipoDocumentoFiscal(
                        "EIN",
                        "EIN"
                );

        ReflectionTestUtils.setField(
                argentina,
                "status",
                StatusEnum.INATIVO
        );

        ReflectionTestUtils.setField(
                ein,
                "status",
                StatusEnum.INATIVO
        );

        salvarVinculo(
                argentina,
                ein
        );

        entityManager.flush();
        entityManager.clear();

        assertThat(repository
                .listarPorPaisEStatus(
                        "AR",
                        StatusEnum.ATIVO
                ))
                .isEmpty();

        assertThat(repository
                .existsAtivoPorPaisETipoDocumentoFiscal(
                        "AR",
                        "EIN",
                        StatusEnum.ATIVO
                ))
                .isFalse();
    }

    private PaisModel salvarPais(
            String codigo,
            String nome
    ) {
        var pais =
                new PaisModel(
                        codigo,
                        nome
                );

        entityManager.persist(pais);

        return pais;
    }

    private TipoDocumentoFiscalModel salvarTipoDocumentoFiscal(
            String codigo,
            String nome
    ) {
        var tipoDocumentoFiscal =
                new TipoDocumentoFiscalModel(
                        codigo,
                        nome
                );

        entityManager.persist(tipoDocumentoFiscal);

        return tipoDocumentoFiscal;
    }

    private PaisTipoDocumentoFiscalModel salvarVinculo(
            PaisModel pais,
            TipoDocumentoFiscalModel tipoDocumentoFiscal
    ) {
        var vinculo =
                new PaisTipoDocumentoFiscalModel(
                        pais,
                        tipoDocumentoFiscal
                );

        entityManager.persist(vinculo);

        return vinculo;
    }
}