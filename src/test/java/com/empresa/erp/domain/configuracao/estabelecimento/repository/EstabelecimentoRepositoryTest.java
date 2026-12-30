package com.empresa.erp.domain.configuracao.estabelecimento.repository;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.EmbeddedDatabaseConnection;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.test.context.ContextConfiguration;

import com.empresa.erp.domain.base.model.StatusEnum;
import com.empresa.erp.domain.configuracao.empresa.model.EmpresaModel;
import com.empresa.erp.domain.configuracao.empresa.model.TipoDocumentoFiscalEnum;
import com.empresa.erp.domain.configuracao.empresa.record.EmpresaRecord;
import com.empresa.erp.domain.configuracao.empresa.repository.EmpresaRepository;
import com.empresa.erp.domain.configuracao.estabelecimento.model.EstabelecimentoModel;
import com.empresa.erp.domain.configuracao.estabelecimento.model.TipoEstabelecimentoEnum;
import com.empresa.erp.domain.configuracao.estabelecimento.record.EstabelecimentoRecord;
import com.empresa.erp.domain.organizacao.model.OrganizacaoModel;
import com.empresa.erp.domain.organizacao.repository.OrganizacaoRepository;

@DataJpaTest(properties = {
        "spring.flyway.enabled=false",
        "spring.jpa.hibernate.ddl-auto=create-drop"
})
@AutoConfigureTestDatabase(connection = EmbeddedDatabaseConnection.H2)
@ContextConfiguration(classes = EstabelecimentoRepositoryTest.JpaH2.class)
@org.junit.jupiter.api.Tag("integracao-interna")
class EstabelecimentoRepositoryTest {

    @Configuration(proxyBeanMethods = false)
    @EntityScan(basePackageClasses = {EstabelecimentoModel.class, EmpresaModel.class, OrganizacaoModel.class})
    @EnableJpaRepositories(basePackageClasses = {
            EstabelecimentoRepository.class, EmpresaRepository.class, OrganizacaoRepository.class
    })
    static class JpaH2 {
    }

    @Autowired
    private EstabelecimentoRepository repository;

    @Autowired
    private EmpresaRepository empresaRepository;

    @Autowired
    private OrganizacaoRepository
            organizacaoRepository;

    private OrganizacaoModel organizacao;
    private OrganizacaoModel outraOrganizacao;
    private EmpresaModel empresa;
    private EmpresaModel empresaDeOutraOrganizacao;

    @BeforeEach
    void setUp() {
        organizacao = organizacaoRepository.save(
                new OrganizacaoModel(
                        "Organizacao Principal"
                )
        );

        outraOrganizacao = organizacaoRepository.save(
                new OrganizacaoModel(
                        "Outra Organizacao"
                )
        );

        empresa = criarEmpresa(
                organizacao,
                "Empresa Exemplo"
        );

        empresaDeOutraOrganizacao = criarEmpresa(
                outraOrganizacao,
                "Empresa Externa"
        );
    }

    @Test
    @DisplayName(
            "Deve listar somente estabelecimentos ativos da organizacao"
    )
    void deveListarSomenteEstabelecimentosAtivosDaOrganizacao() {
        var ativo = criarEstabelecimento(
                empresa,
                "Filial Ativa"
        );

        var inativo = criarEstabelecimento(
                empresa,
                "Filial Inativa"
        );

        inativo.inativar();
        repository.save(inativo);

        var externo = criarEstabelecimento(
                empresaDeOutraOrganizacao,
                "Filial Externa"
        );

        var resultado = repository
                .findAllByEmpresaOrganizacaoIdAndStatus(
                        PageRequest.of(0, 10),
                        organizacao.getId(),
                        StatusEnum.ATIVO
                );

        assertThat(resultado.getContent())
                .extracting(EstabelecimentoModel::getId)
                .containsExactly(ativo.getId())
                .doesNotContain(
                        inativo.getId(),
                        externo.getId()
                );
    }

    @Test
    @DisplayName(
            "Deve filtrar nome somente dentro da organizacao"
    )
    void deveFiltrarNomeSomenteDentroDaOrganizacao() {
        criarEstabelecimento(
                empresa,
                "Filial Curitiba"
        );

        criarEstabelecimento(
                empresa,
                "Filial Londrina"
        );

        criarEstabelecimento(
                empresaDeOutraOrganizacao,
                "Filial Curitiba Externa"
        );

        var resultado = repository
                .findByEmpresaOrganizacaoIdAndNomeContainingIgnoreCaseAndStatus(
                        PageRequest.of(0, 10),
                        organizacao.getId(),
                        "CURITIBA",
                        StatusEnum.ATIVO
                );

        assertThat(resultado.getContent())
                .extracting(EstabelecimentoModel::getNome)
                .containsExactly("Filial Curitiba");
    }

    @Test
    @DisplayName(
            "Deve listar por empresa somente na organizacao informada"
    )
    void deveListarPorEmpresaSomenteNaOrganizacaoInformada() {
        criarEstabelecimento(
                empresa,
                "Filial Curitiba"
        );

        var resultadoCorreto = repository
                .findAllByEmpresaIdAndEmpresaOrganizacaoIdAndStatus(
                        PageRequest.of(0, 10),
                        empresa.getId(),
                        organizacao.getId(),
                        StatusEnum.ATIVO
                );

        var resultadoOutraOrganizacao = repository
                .findAllByEmpresaIdAndEmpresaOrganizacaoIdAndStatus(
                        PageRequest.of(0, 10),
                        empresa.getId(),
                        outraOrganizacao.getId(),
                        StatusEnum.ATIVO
                );

        assertThat(resultadoCorreto.getContent())
                .hasSize(1);

        assertThat(resultadoOutraOrganizacao.getContent())
                .isEmpty();
    }

    @Test
    @DisplayName(
            "Deve filtrar nome por empresa e organizacao"
    )
    void deveFiltrarNomePorEmpresaEOrganizacao() {
        criarEstabelecimento(
                empresa,
                "Filial Curitiba"
        );

        criarEstabelecimento(
                empresa,
                "Filial Londrina"
        );

        var resultado = repository
                .findByEmpresaIdAndEmpresaOrganizacaoIdAndNomeContainingIgnoreCaseAndStatus(
                        PageRequest.of(0, 10),
                        empresa.getId(),
                        organizacao.getId(),
                        "curitiba",
                        StatusEnum.ATIVO
                );

        assertThat(resultado.getContent())
                .extracting(EstabelecimentoModel::getNome)
                .containsExactly("Filial Curitiba");
    }

    @Test
    @DisplayName(
            "Nao deve filtrar empresa usando outra organizacao"
    )
    void naoDeveFiltrarEmpresaUsandoOutraOrganizacao() {
        criarEstabelecimento(
                empresa,
                "Filial Curitiba"
        );

        var resultado = repository
                .findByEmpresaIdAndEmpresaOrganizacaoIdAndNomeContainingIgnoreCaseAndStatus(
                        PageRequest.of(0, 10),
                        empresa.getId(),
                        outraOrganizacao.getId(),
                        "Curitiba",
                        StatusEnum.ATIVO
                );

        assertThat(resultado.getContent())
                .isEmpty();
    }

    @Test
    @DisplayName(
            "Deve verificar nome duplicado na mesma empresa"
    )
    void deveVerificarNomeDuplicadoNaMesmaEmpresa() {
        criarEstabelecimento(
                empresa,
                "Filial Curitiba"
        );

        boolean existe = repository
                .existsByEmpresaAndNomeIgnoreCaseAndStatus(
                        empresa,
                        "filial curitiba",
                        StatusEnum.ATIVO
                );

        assertThat(existe).isTrue();
    }

    @Test
    @DisplayName(
            "Deve permitir mesmo nome em empresas diferentes"
    )
    void devePermitirMesmoNomeEmEmpresasDiferentes() {
        criarEstabelecimento(
                empresa,
                "Matriz"
        );

        var outraEmpresaDaMesmaOrganizacao = criarEmpresa(
                organizacao,
                "Outra Empresa"
        );

        boolean existeNaOutraEmpresa = repository
                .existsByEmpresaAndNomeIgnoreCaseAndStatus(
                        outraEmpresaDaMesmaOrganizacao,
                        "Matriz",
                        StatusEnum.ATIVO
                );

        assertThat(existeNaOutraEmpresa).isFalse();
    }

    @Test
    @DisplayName(
            "Deve desconsiderar o proprio id na duplicidade"
    )
    void deveDesconsiderarProprioIdNaDuplicidade() {
        var estabelecimento = criarEstabelecimento(
                empresa,
                "Filial Curitiba"
        );

        boolean existe = repository
                .existsByEmpresaAndNomeIgnoreCaseAndStatusAndIdNot(
                        empresa,
                        "Filial Curitiba",
                        StatusEnum.ATIVO,
                        estabelecimento.getId()
                );

        assertThat(existe).isFalse();
    }

    @Test
    @DisplayName(
            "Deve identificar nome duplicado em outro estabelecimento"
    )
    void deveIdentificarNomeDuplicadoEmOutroEstabelecimento() {
        var primeiro = criarEstabelecimento(
                empresa,
                "Filial Curitiba"
        );

        criarEstabelecimento(
                empresa,
                "Filial Londrina"
        );

        boolean existe = repository
                .existsByEmpresaAndNomeIgnoreCaseAndStatusAndIdNot(
                        empresa,
                        "filial londrina",
                        StatusEnum.ATIVO,
                        primeiro.getId()
                );

        assertThat(existe).isTrue();
    }

    @Test
    @DisplayName(
            "Deve verificar documento fiscal duplicado na mesma empresa"
    )
    void deveVerificarDocumentoFiscalDuplicadoNaMesmaEmpresa() {
        criarEstabelecimento(
                empresa,
                "Filial Curitiba",
                TipoEstabelecimentoEnum.FILIAL,
                "BR",
                TipoDocumentoFiscalEnum.CNPJ,
                "12345678000199"
        );

        boolean existe = repository
                .existsByEmpresaAndPaisIgnoreCaseAndTipoDocumentoFiscalAndDocumentoFiscalAndStatus(
                        empresa,
                        "br",
                        TipoDocumentoFiscalEnum.CNPJ,
                        "12345678000199",
                        StatusEnum.ATIVO
                );

        assertThat(existe).isTrue();
    }

    @Test
    @DisplayName(
            "Deve desconsiderar o proprio id na duplicidade do documento fiscal"
    )
    void deveDesconsiderarProprioIdNaDuplicidadeDoDocumentoFiscal() {
        var estabelecimento = criarEstabelecimento(
                empresa,
                "Filial Curitiba",
                TipoEstabelecimentoEnum.FILIAL,
                "BR",
                TipoDocumentoFiscalEnum.CNPJ,
                "12345678000199"
        );

        boolean existe = repository
                .existsByEmpresaAndPaisIgnoreCaseAndTipoDocumentoFiscalAndDocumentoFiscalAndStatusAndIdNot(
                        empresa,
                        "br",
                        TipoDocumentoFiscalEnum.CNPJ,
                        "12345678000199",
                        StatusEnum.ATIVO,
                        estabelecimento.getId()
                );

        assertThat(existe).isFalse();
    }

    @Test
    @DisplayName(
            "Deve identificar documento fiscal duplicado em outro estabelecimento"
    )
    void deveIdentificarDocumentoFiscalDuplicadoEmOutroEstabelecimento() {
        var primeiro = criarEstabelecimento(
                empresa,
                "Filial Curitiba",
                TipoEstabelecimentoEnum.FILIAL,
                "BR",
                TipoDocumentoFiscalEnum.CNPJ,
                "12345678000199"
        );

        criarEstabelecimento(
                empresa,
                "Filial Londrina",
                TipoEstabelecimentoEnum.FILIAL,
                "BR",
                TipoDocumentoFiscalEnum.CNPJ,
                "98765432000188"
        );

        boolean existe = repository
                .existsByEmpresaAndPaisIgnoreCaseAndTipoDocumentoFiscalAndDocumentoFiscalAndStatusAndIdNot(
                        empresa,
                        "br",
                        TipoDocumentoFiscalEnum.CNPJ,
                        "98765432000188",
                        StatusEnum.ATIVO,
                        primeiro.getId()
                );

        assertThat(existe).isTrue();
    }

    @Test
    @DisplayName(
            "Deve verificar estabelecimento ativo da empresa"
    )
    void deveVerificarEstabelecimentoAtivoDaEmpresa() {
        criarEstabelecimento(
                empresa,
                "Filial Curitiba"
        );

        boolean existe =
                repository.existsByEmpresaIdAndStatus(
                        empresa.getId(),
                        StatusEnum.ATIVO
                );

        assertThat(existe).isTrue();
    }

    @Test
    @DisplayName(
            "Nao deve considerar estabelecimento inativo como ativo"
    )
    void naoDeveConsiderarEstabelecimentoInativoComoAtivo() {
        var estabelecimento = criarEstabelecimento(
                empresa,
                "Filial Curitiba"
        );

        estabelecimento.inativar();
        repository.save(estabelecimento);

        boolean existe =
                repository.existsByEmpresaIdAndStatus(
                        empresa.getId(),
                        StatusEnum.ATIVO
                );

        assertThat(existe).isFalse();
    }

    @Test
    @DisplayName(
            "Deve buscar estabelecimento somente na organizacao"
    )
    void deveBuscarEstabelecimentoSomenteNaOrganizacao() {
        var estabelecimento = criarEstabelecimento(
                empresa,
                "Filial Curitiba"
        );

        var resultadoCorreto = repository
                .findByIdAndEmpresaOrganizacaoIdAndStatus(
                        estabelecimento.getId(),
                        organizacao.getId(),
                        StatusEnum.ATIVO
                );

        var resultadoOutraOrganizacao = repository
                .findByIdAndEmpresaOrganizacaoIdAndStatus(
                        estabelecimento.getId(),
                        outraOrganizacao.getId(),
                        StatusEnum.ATIVO
                );

        assertThat(resultadoCorreto).isPresent();

        assertThat(resultadoCorreto.get().getNome())
                .isEqualTo("Filial Curitiba");

        assertThat(resultadoOutraOrganizacao)
                .isEmpty();
    }

    @Test
    @DisplayName(
            "Deve buscar estabelecimento por empresa e organizacao"
    )
    void deveBuscarEstabelecimentoPorEmpresaEOrganizacao() {
        var estabelecimento = criarEstabelecimento(
                empresa,
                "Filial Curitiba"
        );

        var resultadoCorreto = repository
                .findByIdAndEmpresaIdAndEmpresaOrganizacaoIdAndStatus(
                        estabelecimento.getId(),
                        empresa.getId(),
                        organizacao.getId(),
                        StatusEnum.ATIVO
                );

        var resultadoOutraEmpresa = repository
                .findByIdAndEmpresaIdAndEmpresaOrganizacaoIdAndStatus(
                        estabelecimento.getId(),
                        empresaDeOutraOrganizacao.getId(),
                        organizacao.getId(),
                        StatusEnum.ATIVO
                );

        var resultadoOutraOrganizacao = repository
                .findByIdAndEmpresaIdAndEmpresaOrganizacaoIdAndStatus(
                        estabelecimento.getId(),
                        empresa.getId(),
                        outraOrganizacao.getId(),
                        StatusEnum.ATIVO
                );

        assertThat(resultadoCorreto)
                .isPresent();

        assertThat(resultadoCorreto.get().getId())
                .isEqualTo(estabelecimento.getId());

        assertThat(resultadoOutraEmpresa)
                .isEmpty();

        assertThat(resultadoOutraOrganizacao)
                .isEmpty();
    }

    @Test
    @DisplayName(
            "Nao deve buscar estabelecimento inativo por empresa e organizacao"
    )
    void naoDeveBuscarEstabelecimentoInativoPorEmpresaEOrganizacao() {
        var estabelecimento = criarEstabelecimento(
                empresa,
                "Filial Curitiba"
        );

        estabelecimento.inativar();
        repository.save(estabelecimento);

        var resultado = repository
                .findByIdAndEmpresaIdAndEmpresaOrganizacaoIdAndStatus(
                        estabelecimento.getId(),
                        empresa.getId(),
                        organizacao.getId(),
                        StatusEnum.ATIVO
                );

        assertThat(resultado)
                .isEmpty();
    }

    @Test
    @DisplayName(
            "Nao deve buscar estabelecimento inativo como ativo"
    )
    void naoDeveBuscarEstabelecimentoInativoComoAtivo() {
        var estabelecimento = criarEstabelecimento(
                empresa,
                "Filial Curitiba"
        );

        estabelecimento.inativar();
        repository.save(estabelecimento);

        var resultado = repository
                .findByIdAndEmpresaOrganizacaoIdAndStatus(
                        estabelecimento.getId(),
                        organizacao.getId(),
                        StatusEnum.ATIVO
                );

        assertThat(resultado).isEmpty();
    }

    private EmpresaModel criarEmpresa(
            OrganizacaoModel organizacao,
            String nome
    ) {
        return empresaRepository.save(
                new EmpresaModel(
                        organizacao,
                        null,
                        new EmpresaRecord(
                                null,
                                nome,
                                nome + " Ltda",
                                "BR",
                                TipoDocumentoFiscalEnum.CNPJ,
                                documentoFiscalPorNome(nome),
                                null,
                                null
                        )
                )
        );
    }

    private EstabelecimentoModel criarEstabelecimento(
            EmpresaModel empresa,
            String nome
    ) {
        return criarEstabelecimento(
                empresa,
                nome,
                TipoEstabelecimentoEnum.FILIAL,
                "BR",
                TipoDocumentoFiscalEnum.CNPJ,
                documentoFiscalPorNome(nome)
        );
    }

    private EstabelecimentoModel criarEstabelecimento(
            EmpresaModel empresa,
            String nome,
            TipoEstabelecimentoEnum tipo,
            String pais,
            TipoDocumentoFiscalEnum tipoDocumentoFiscal,
            String documentoFiscal
    ) {
        return repository.save(
                new EstabelecimentoModel(
                        empresa,
                        new EstabelecimentoRecord(
                                empresa.getId(),
                                nome,
                                tipo,
                                pais,
                                tipoDocumentoFiscal,
                                documentoFiscal,
                                null,
                                null
                        )
                )
        );
    }

    private String documentoFiscalPorNome(String nome) {
        return String.format(
                "%014d",
                Math.abs((long) nome.hashCode())
        );
    }
}