package com.empresa.erp.domain.acesso.usuarioEstabelecimento.repository;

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

import com.empresa.erp.domain.acesso.usuarioEmpresa.model.UsuarioEmpresaModel;
import com.empresa.erp.domain.acesso.usuarioEmpresa.repository.UsuarioEmpresaRepository;
import com.empresa.erp.domain.acesso.usuarioEstabelecimento.model.UsuarioEstabelecimentoModel;
import com.empresa.erp.domain.acesso.usuarioOrganizacao.model.UsuarioOrganizacaoModel;
import com.empresa.erp.domain.acesso.usuarioOrganizacao.repository.UsuarioOrganizacaoRepository;
import com.empresa.erp.domain.base.model.StatusEnum;
import com.empresa.erp.domain.configuracao.empresa.model.EmpresaModel;
import com.empresa.erp.domain.configuracao.empresa.model.TipoDocumentoFiscalEnum;
import com.empresa.erp.domain.configuracao.empresa.record.EmpresaRecord;
import com.empresa.erp.domain.configuracao.empresa.repository.EmpresaRepository;
import com.empresa.erp.domain.configuracao.estabelecimento.model.EstabelecimentoModel;
import com.empresa.erp.domain.configuracao.estabelecimento.model.TipoEstabelecimentoEnum;
import com.empresa.erp.domain.configuracao.estabelecimento.record.EstabelecimentoRecord;
import com.empresa.erp.domain.configuracao.estabelecimento.repository.EstabelecimentoRepository;
import com.empresa.erp.domain.organizacao.model.OrganizacaoModel;
import com.empresa.erp.domain.organizacao.repository.OrganizacaoRepository;
import com.empresa.erp.domain.usuario.model.UsuarioModel;
import com.empresa.erp.domain.usuario.record.UsuarioRecord;
import com.empresa.erp.domain.usuario.repository.UsuarioRepository;

@DataJpaTest(properties = {
        "spring.flyway.enabled=false",
        "spring.jpa.hibernate.ddl-auto=create-drop"
})
@AutoConfigureTestDatabase(connection = EmbeddedDatabaseConnection.H2)
@ContextConfiguration(classes = UsuarioEstabelecimentoRepositoryTest.JpaH2.class)
@org.junit.jupiter.api.Tag("integracao-interna")
class UsuarioEstabelecimentoRepositoryTest {

    @Configuration(proxyBeanMethods = false)
    @EntityScan(basePackageClasses = {
            UsuarioEstabelecimentoModel.class, UsuarioEmpresaModel.class, UsuarioOrganizacaoModel.class,
            UsuarioModel.class, EstabelecimentoModel.class, EmpresaModel.class, OrganizacaoModel.class
    })
    @EnableJpaRepositories(basePackageClasses = {
            UsuarioEstabelecimentoRepository.class, UsuarioEmpresaRepository.class,
            UsuarioOrganizacaoRepository.class, UsuarioRepository.class,
            EstabelecimentoRepository.class, EmpresaRepository.class, OrganizacaoRepository.class
    })
    static class JpaH2 {
    }

    @Autowired
    private UsuarioEstabelecimentoRepository repository;

    @Autowired
    private UsuarioEmpresaRepository
            usuarioEmpresaRepository;

    @Autowired
    private UsuarioOrganizacaoRepository
            usuarioOrganizacaoRepository;

    @Autowired
    private UsuarioRepository usuarioRepository;

    @Autowired
    private EmpresaRepository empresaRepository;

    @Autowired
    private EstabelecimentoRepository
            estabelecimentoRepository;

    @Autowired
    private OrganizacaoRepository
            organizacaoRepository;

    private OrganizacaoModel organizacao;
    private OrganizacaoModel outraOrganizacao;
    private UsuarioModel usuario;
    private UsuarioOrganizacaoModel usuarioOrganizacao;
    private UsuarioOrganizacaoModel
            usuarioOrganizacaoDeOutraOrganizacao;
    private UsuarioEmpresaModel usuarioEmpresa;
    private UsuarioEmpresaModel
            usuarioEmpresaDeOutraOrganizacao;
    private EstabelecimentoModel estabelecimento;
    private EstabelecimentoModel
            estabelecimentoDeOutraOrganizacao;

    @BeforeEach
    void setUp() {
        organizacao = organizacaoRepository.save(
                new OrganizacaoModel(
                        "Organizacao Principal"
                )
        );

        outraOrganizacao =
                organizacaoRepository.save(
                        new OrganizacaoModel(
                                "Outra Organizacao"
                        )
                );

        usuario = usuarioRepository.save(
                new UsuarioModel(
                        new UsuarioRecord(
                                "usuario@teste.com",
                                "123456"
                        ),
                        "senha-criptografada"
                )
        );

        usuarioOrganizacao =
                usuarioOrganizacaoRepository.save(
                        new UsuarioOrganizacaoModel(
                                usuario,
                                organizacao
                        )
                );

        usuarioOrganizacaoDeOutraOrganizacao =
                usuarioOrganizacaoRepository.save(
                        new UsuarioOrganizacaoModel(
                                usuario,
                                outraOrganizacao
                        )
                );

        var empresa = empresaRepository.save(
                new EmpresaModel(
                        organizacao,
                        null,
                        new EmpresaRecord(
                                null,
                                "Empresa Exemplo",
                                "Empresa Exemplo Ltda",
                                "BR",
                                TipoDocumentoFiscalEnum.CNPJ,
                                "10409614000185",
                                null,
                                null
                        )
                )
        );

        var empresaDeOutraOrganizacao =
                empresaRepository.save(
                        new EmpresaModel(
                                outraOrganizacao,
                                null,
                                new EmpresaRecord(
                                        null,
                                        "Empresa Externa",
                                        "Empresa Externa Ltda",
                                        "BR",
                                        TipoDocumentoFiscalEnum.CNPJ,
                                        "11509614000186",
                                        null,
                                        null
                                )
                        )
                );

        usuarioEmpresa =
                usuarioEmpresaRepository.save(
                        new UsuarioEmpresaModel(
                                usuarioOrganizacao,
                                empresa,
                                false
                        )
                );

        usuarioEmpresaDeOutraOrganizacao =
                usuarioEmpresaRepository.save(
                        new UsuarioEmpresaModel(
                                usuarioOrganizacaoDeOutraOrganizacao,
                                empresaDeOutraOrganizacao,
                                false
                        )
                );

        estabelecimento = criarEstabelecimento(
                empresa,
                "Filial Curitiba"
        );

        estabelecimentoDeOutraOrganizacao =
                criarEstabelecimento(
                        empresaDeOutraOrganizacao,
                        "Filial Externa"
                );
    }

    @Test
    @DisplayName(
            "Deve listar somente vinculos ativos da organizacao"
    )
    void deveListarSomenteVinculosAtivosDaOrganizacao() {
        var ativo = criarVinculo(
                usuarioEmpresa,
                estabelecimento
        );

        var outroEstabelecimento = criarEstabelecimento(
                usuarioEmpresa.getEmpresa(),
                "Filial Londrina"
        );

        var inativo = criarVinculo(
                usuarioEmpresa,
                outroEstabelecimento
        );

        inativo.inativar();
        repository.save(inativo);

        var externo = criarVinculo(
                usuarioEmpresaDeOutraOrganizacao,
                estabelecimentoDeOutraOrganizacao
        );

        var resultado = repository
                .buscarAtivosDaOrganizacao(
                        PageRequest.of(0, 10),
                        organizacao.getId(),
                        null,
                        StatusEnum.ATIVO
                );

        assertThat(resultado.getContent())
                .extracting(
                        UsuarioEstabelecimentoModel::getId
                )
                .containsExactly(ativo.getId())
                .doesNotContain(
                        inativo.getId(),
                        externo.getId()
                );
    }

    @Test
    @DisplayName(
            "Deve listar por usuario empresa somente na organizacao"
    )
    void deveListarPorUsuarioEmpresaSomenteNaOrganizacao() {
        criarVinculo(
                usuarioEmpresa,
                estabelecimento
        );

        var resultadoCorreto = repository
                .buscarAtivosDaOrganizacao(
                        PageRequest.of(0, 10),
                        organizacao.getId(),
                        usuarioEmpresa.getId(),
                        StatusEnum.ATIVO
                );

        var resultadoOutraOrganizacao = repository
                .buscarAtivosDaOrganizacao(
                        PageRequest.of(0, 10),
                        outraOrganizacao.getId(),
                        usuarioEmpresa.getId(),
                        StatusEnum.ATIVO
                );

        assertThat(resultadoCorreto.getContent())
                .hasSize(1);

        assertThat(resultadoOutraOrganizacao.getContent())
                .isEmpty();
    }

    @Test
    @DisplayName(
            "Nao deve listar vinculo externo na organizacao atual"
    )
    void naoDeveListarVinculoExternoNaOrganizacaoAtual() {
        criarVinculo(
                usuarioEmpresaDeOutraOrganizacao,
                estabelecimentoDeOutraOrganizacao
        );

        var resultado = repository
                .buscarAtivosDaOrganizacao(
                        PageRequest.of(0, 10),
                        organizacao.getId(),
                        usuarioEmpresaDeOutraOrganizacao.getId(),
                        StatusEnum.ATIVO
                );

        assertThat(resultado.getContent())
                .isEmpty();
    }

    @Test
    @DisplayName("Deve verificar vinculo duplicado")
    void deveVerificarVinculoDuplicado() {
        criarVinculo(
                usuarioEmpresa,
                estabelecimento
        );

        boolean existe = repository
                .existsByUsuarioEmpresaAndEstabelecimentoAndStatus(
                        usuarioEmpresa,
                        estabelecimento,
                        StatusEnum.ATIVO
                );

        assertThat(existe).isTrue();
    }

    @Test
    @DisplayName(
            "Nao deve considerar vinculo inativo como duplicado"
    )
    void naoDeveConsiderarVinculoInativoComoDuplicado() {
        var vinculo = criarVinculo(
                usuarioEmpresa,
                estabelecimento
        );

        vinculo.inativar();
        repository.save(vinculo);

        boolean existe = repository
                .existsByUsuarioEmpresaAndEstabelecimentoAndStatus(
                        usuarioEmpresa,
                        estabelecimento,
                        StatusEnum.ATIVO
                );

        assertThat(existe).isFalse();
    }

    @Test
    @DisplayName(
            "Deve verificar vinculo ativo por usuario empresa"
    )
    void deveVerificarVinculoAtivoPorUsuarioEmpresa() {
        criarVinculo(
                usuarioEmpresa,
                estabelecimento
        );

        boolean existe = repository
                .existsByUsuarioEmpresaIdAndStatus(
                        usuarioEmpresa.getId(),
                        StatusEnum.ATIVO
                );

        assertThat(existe).isTrue();
    }

    @Test
    @DisplayName(
            "Deve verificar vinculo ativo por estabelecimento"
    )
    void deveVerificarVinculoAtivoPorEstabelecimento() {
        criarVinculo(
                usuarioEmpresa,
                estabelecimento
        );

        boolean existe = repository
                .existsByEstabelecimentoIdAndStatus(
                        estabelecimento.getId(),
                        StatusEnum.ATIVO
                );

        assertThat(existe).isTrue();
    }

    @Test
    @DisplayName(
            "Metodos exists devem ignorar vinculo inativo"
    )
    void metodosExistsDevemIgnorarVinculoInativo() {
        var vinculo = criarVinculo(
                usuarioEmpresa,
                estabelecimento
        );

        vinculo.inativar();
        repository.save(vinculo);

        assertThat(
                repository.existsByUsuarioEmpresaIdAndStatus(
                        usuarioEmpresa.getId(),
                        StatusEnum.ATIVO
                )
        ).isFalse();

        assertThat(
                repository.existsByEstabelecimentoIdAndStatus(
                        estabelecimento.getId(),
                        StatusEnum.ATIVO
                )
        ).isFalse();
    }

    @Test
    @DisplayName(
            "Deve verificar acesso especifico ao estabelecimento"
    )
    void deveVerificarAcessoEspecificoAoEstabelecimento() {
        criarVinculo(
                usuarioEmpresa,
                estabelecimento
        );

        boolean existe = repository
                .existsByUsuarioEmpresaIdAndEstabelecimentoIdAndStatus(
                        usuarioEmpresa.getId(),
                        estabelecimento.getId(),
                        StatusEnum.ATIVO
                );

        assertThat(existe)
                .isTrue();
    }

    @Test
    @DisplayName(
            "Nao deve verificar acesso para outro estabelecimento"
    )
    void naoDeveVerificarAcessoParaOutroEstabelecimento() {
        criarVinculo(
                usuarioEmpresa,
                estabelecimento
        );

        var outroEstabelecimento = criarEstabelecimento(
                usuarioEmpresa.getEmpresa(),
                "Filial Londrina"
        );

        boolean existe = repository
                .existsByUsuarioEmpresaIdAndEstabelecimentoIdAndStatus(
                        usuarioEmpresa.getId(),
                        outroEstabelecimento.getId(),
                        StatusEnum.ATIVO
                );

        assertThat(existe)
                .isFalse();
    }

    @Test
    @DisplayName(
            "Nao deve verificar acesso especifico inativo"
    )
    void naoDeveVerificarAcessoEspecificoInativo() {
        var vinculo = criarVinculo(
                usuarioEmpresa,
                estabelecimento
        );

        vinculo.inativar();
        repository.save(vinculo);

        boolean existe = repository
                .existsByUsuarioEmpresaIdAndEstabelecimentoIdAndStatus(
                        usuarioEmpresa.getId(),
                        estabelecimento.getId(),
                        StatusEnum.ATIVO
                );

        assertThat(existe)
                .isFalse();
    }

    @Test
    @DisplayName(
            "Deve buscar vinculo por id somente na organizacao"
    )
    void deveBuscarVinculoPorIdSomenteNaOrganizacao() {
        var vinculo = criarVinculo(
                usuarioEmpresa,
                estabelecimento
        );

        var resultadoCorreto = repository
                .buscarAtivoDaOrganizacaoPorId(
                        vinculo.getId(),
                        organizacao.getId(),
                        StatusEnum.ATIVO
                );

        var resultadoOutraOrganizacao = repository
                .buscarAtivoDaOrganizacaoPorId(
                        vinculo.getId(),
                        outraOrganizacao.getId(),
                        StatusEnum.ATIVO
                );

        assertThat(resultadoCorreto).isPresent();

        assertThat(resultadoCorreto.get().getId())
                .isEqualTo(vinculo.getId());

        assertThat(resultadoOutraOrganizacao)
                .isEmpty();
    }

    @Test
    @DisplayName(
            "Nao deve buscar vinculo inativo como ativo"
    )
    void naoDeveBuscarVinculoInativoComoAtivo() {
        var vinculo = criarVinculo(
                usuarioEmpresa,
                estabelecimento
        );

        vinculo.inativar();
        repository.save(vinculo);

        var resultado = repository
                .buscarAtivoDaOrganizacaoPorId(
                        vinculo.getId(),
                        organizacao.getId(),
                        StatusEnum.ATIVO
                );

        assertThat(resultado).isEmpty();
    }

    private UsuarioEstabelecimentoModel criarVinculo(
            UsuarioEmpresaModel usuarioEmpresa,
            EstabelecimentoModel estabelecimento
    ) {
        return repository.save(
                new UsuarioEstabelecimentoModel(
                        usuarioEmpresa,
                        estabelecimento
                )
        );
    }

    private EstabelecimentoModel criarEstabelecimento(
            EmpresaModel empresa,
            String nome
    ) {
        return estabelecimentoRepository.save(
                new EstabelecimentoModel(
                        empresa,
                        new EstabelecimentoRecord(
                                empresa.getId(),
                                nome,
                                TipoEstabelecimentoEnum.FILIAL,
                                "BR",
                                TipoDocumentoFiscalEnum.CNPJ,
                                documentoFiscalPorNome(nome),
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