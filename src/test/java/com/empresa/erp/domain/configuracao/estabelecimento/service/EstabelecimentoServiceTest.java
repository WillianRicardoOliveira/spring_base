package com.empresa.erp.domain.configuracao.estabelecimento.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.util.ReflectionTestUtils;

import com.empresa.erp.core.exception.ValidacaoException;
import com.empresa.erp.core.organizacao.contexto.ContextoOrganizacao;
import com.empresa.erp.core.security.service.UsuarioLogadoService;
import com.empresa.erp.domain.acesso.usuarioEstabelecimento.repository.UsuarioEstabelecimentoRepository;
import com.empresa.erp.domain.base.model.StatusEnum;
import com.empresa.erp.domain.configuracao.empresa.model.EmpresaModel;
import com.empresa.erp.domain.configuracao.empresa.model.TipoDocumentoFiscalEnum;
import com.empresa.erp.domain.configuracao.empresa.record.EmpresaRecord;
import com.empresa.erp.domain.configuracao.empresa.repository.EmpresaRepository;
import com.empresa.erp.domain.configuracao.estabelecimento.model.EstabelecimentoModel;
import com.empresa.erp.domain.configuracao.estabelecimento.model.TipoEstabelecimentoEnum;
import com.empresa.erp.domain.configuracao.estabelecimento.record.AtualizaEstabelecimentoRecord;
import com.empresa.erp.domain.configuracao.estabelecimento.record.EstabelecimentoRecord;
import com.empresa.erp.domain.configuracao.estabelecimento.repository.EstabelecimentoRepository;
import com.empresa.erp.domain.configuracao.pais.repository.PaisRepository;
import com.empresa.erp.domain.configuracao.paisTipoDocumentoFiscal.repository.PaisTipoDocumentoFiscalRepository;
import com.empresa.erp.domain.organizacao.model.OrganizacaoModel;

@ExtendWith(MockitoExtension.class)
class EstabelecimentoServiceTest {

    private static final Long ID_ORGANIZACAO = 1L;

    @Mock
    private EstabelecimentoRepository repository;

    @Mock
    private EmpresaRepository empresaRepository;

    @Mock
    private UsuarioEstabelecimentoRepository usuarioEstabelecimentoRepository;

    @Mock
    private PaisRepository paisRepository;

    @Mock
    private PaisTipoDocumentoFiscalRepository paisTipoDocumentoFiscalRepository;

    @Mock
    private UsuarioLogadoService usuarioLogadoService;

    @Mock
    private ContextoOrganizacao contextoOrganizacao;

    @InjectMocks
    private EstabelecimentoService service;

    @BeforeEach
    void setUp() {
        when(contextoOrganizacao.getIdOrganizacao())
                .thenReturn(ID_ORGANIZACAO);

        lenient()
                .when(paisRepository.existsByCodigoAndStatus(
                        any(),
                        eq(StatusEnum.ATIVO)
                ))
                .thenReturn(true);

        lenient()
                .when(paisTipoDocumentoFiscalRepository
                        .existsAtivoPorPaisETipoDocumentoFiscal(
                                any(),
                                any(),
                                eq(StatusEnum.ATIVO)
                        ))
                .thenReturn(true);
    }

    @Test
    @DisplayName(
            "Deve cadastrar estabelecimento na organizacao atual"
    )
    void deveCadastrarEstabelecimentoNaOrganizacaoAtual() {
        var empresa = criarEmpresa(1L);

        when(empresaRepository
                .findByIdAndOrganizacaoIdAndStatus(
                        1L,
                        ID_ORGANIZACAO,
                        StatusEnum.ATIVO
                )
        ).thenReturn(Optional.of(empresa));

        when(repository
                .existsByEmpresaAndNomeIgnoreCaseAndStatus(
                        empresa,
                        "Filial Curitiba",
                        StatusEnum.ATIVO
                )
        ).thenReturn(false);

        when(repository
                .existsByEmpresaAndPaisIgnoreCaseAndTipoDocumentoFiscalAndDocumentoFiscalAndStatus(
                        empresa,
                        "BR",
                        TipoDocumentoFiscalEnum.CNPJ,
                        "12345678000199",
                        StatusEnum.ATIVO
                )
        ).thenReturn(false);

        when(repository.save(
                any(EstabelecimentoModel.class)
        )).thenAnswer(
                invocacao ->
                        invocacao.getArgument(0)
        );

        var resultado = service.cadastrar(
                criarEstabelecimentoRecord(
                        "  Filial   Curitiba  ",
                        TipoEstabelecimentoEnum.FILIAL,
                        " br ",
                        TipoDocumentoFiscalEnum.CNPJ,
                        "12.345.678/0001-99",
                        "  9046329101  ",
                        "  123456  "
                )
        );

        assertThat(resultado.getEmpresa())
                .isSameAs(empresa);

        assertThat(resultado.getNome())
                .isEqualTo("Filial Curitiba");

        assertThat(resultado.getTipo())
                .isEqualTo(TipoEstabelecimentoEnum.FILIAL);

        assertThat(resultado.getPais())
                .isEqualTo("BR");

        assertThat(resultado.getTipoDocumentoFiscal())
                .isEqualTo(TipoDocumentoFiscalEnum.CNPJ);

        assertThat(resultado.getDocumentoFiscal())
                .isEqualTo("12345678000199");

        assertThat(resultado.getInscricaoEstadual())
                .isEqualTo("9046329101");

        assertThat(resultado.getInscricaoMunicipal())
                .isEqualTo("123456");

        assertThat(resultado.getStatus())
                .isEqualTo(StatusEnum.ATIVO);
    }

    @Test
    @DisplayName(
            "Deve bloquear cadastro para empresa fora da organizacao"
    )
    void deveBloquearCadastroParaEmpresaForaDaOrganizacao() {
        when(empresaRepository
                .findByIdAndOrganizacaoIdAndStatus(
                        1L,
                        ID_ORGANIZACAO,
                        StatusEnum.ATIVO
                )
        ).thenReturn(Optional.empty());

        assertThatThrownBy(() ->
                service.cadastrar(
                        criarEstabelecimentoRecord("Filial Curitiba")
                )
        )
                .isInstanceOf(ValidacaoException.class)
                .hasMessage(
                        "Empresa nao encontrada ou removida."
                );

        verify(repository, never())
                .save(any(EstabelecimentoModel.class));
    }

    @Test
    @DisplayName(
            "Deve bloquear nome duplicado na mesma empresa"
    )
    void deveBloquearNomeDuplicadoNaMesmaEmpresa() {
        var empresa = criarEmpresa(1L);

        when(empresaRepository
                .findByIdAndOrganizacaoIdAndStatus(
                        1L,
                        ID_ORGANIZACAO,
                        StatusEnum.ATIVO
                )
        ).thenReturn(Optional.of(empresa));

        when(repository
                .existsByEmpresaAndNomeIgnoreCaseAndStatus(
                        empresa,
                        "Filial Curitiba",
                        StatusEnum.ATIVO
                )
        ).thenReturn(true);

        assertThatThrownBy(() ->
                service.cadastrar(
                        criarEstabelecimentoRecord("Filial Curitiba")
                )
        )
                .isInstanceOf(ValidacaoException.class)
                .hasMessage(
                        "Estabelecimento ja cadastrado para esta empresa."
                );

        verify(repository, never())
                .save(any(EstabelecimentoModel.class));
    }

    @Test
    @DisplayName(
            "Deve bloquear cadastro com pais inexistente ou inativo"
    )
    void deveBloquearCadastroComPaisInexistenteOuInativo() {
        var empresa = criarEmpresa(1L);

        when(empresaRepository
                .findByIdAndOrganizacaoIdAndStatus(
                        1L,
                        ID_ORGANIZACAO,
                        StatusEnum.ATIVO
                )
        ).thenReturn(Optional.of(empresa));

        when(repository
                .existsByEmpresaAndNomeIgnoreCaseAndStatus(
                        empresa,
                        "Filial Curitiba",
                        StatusEnum.ATIVO
                )
        ).thenReturn(false);

        when(paisRepository.existsByCodigoAndStatus(
                "ZZ",
                StatusEnum.ATIVO
        )).thenReturn(false);

        assertThatThrownBy(() ->
                service.cadastrar(
                        criarEstabelecimentoRecord(
                                "Filial Curitiba",
                                TipoEstabelecimentoEnum.FILIAL,
                                "ZZ",
                                TipoDocumentoFiscalEnum.CNPJ,
                                "12.345.678/0001-99",
                                null,
                                null
                        )
                )
        )
                .isInstanceOf(ValidacaoException.class)
                .hasMessage(
                        "Pais nao encontrado ou inativo."
                );

        verify(repository, never())
                .save(any(EstabelecimentoModel.class));
    }

    @Test
    @DisplayName(
            "Deve bloquear cadastro com tipo e documento fiscal parciais"
    )
    void deveBloquearCadastroComTipoEDocumentoFiscalParciais() {
        var empresa = criarEmpresa(1L);

        when(empresaRepository
                .findByIdAndOrganizacaoIdAndStatus(
                        1L,
                        ID_ORGANIZACAO,
                        StatusEnum.ATIVO
                )
        ).thenReturn(Optional.of(empresa));

        when(repository
                .existsByEmpresaAndNomeIgnoreCaseAndStatus(
                        empresa,
                        "Filial Curitiba",
                        StatusEnum.ATIVO
                )
        ).thenReturn(false);

        assertThatThrownBy(() ->
                service.cadastrar(
                        criarEstabelecimentoRecord(
                                "Filial Curitiba",
                                TipoEstabelecimentoEnum.FILIAL,
                                "BR",
                                TipoDocumentoFiscalEnum.CNPJ,
                                null,
                                null,
                                null
                        )
                )
        )
                .isInstanceOf(ValidacaoException.class)
                .hasMessage(
                        "Tipo de documento fiscal e documento fiscal devem ser informados juntos."
                );

        verify(repository, never())
                .save(any(EstabelecimentoModel.class));
    }

    @Test
    @DisplayName(
            "Deve bloquear cadastro com tipo de documento fiscal incompativel com o pais"
    )
    void deveBloquearCadastroComTipoDocumentoFiscalIncompativelComPais() {
        var empresa = criarEmpresa(1L);

        when(empresaRepository
                .findByIdAndOrganizacaoIdAndStatus(
                        1L,
                        ID_ORGANIZACAO,
                        StatusEnum.ATIVO
                )
        ).thenReturn(Optional.of(empresa));

        when(repository
                .existsByEmpresaAndNomeIgnoreCaseAndStatus(
                        empresa,
                        "Filial Curitiba",
                        StatusEnum.ATIVO
                )
        ).thenReturn(false);

        when(paisTipoDocumentoFiscalRepository
                .existsAtivoPorPaisETipoDocumentoFiscal(
                        "PY",
                        "CNPJ",
                        StatusEnum.ATIVO
                ))
                .thenReturn(false);

        assertThatThrownBy(() ->
                service.cadastrar(
                        criarEstabelecimentoRecord(
                                "Filial Curitiba",
                                TipoEstabelecimentoEnum.FILIAL,
                                "PY",
                                TipoDocumentoFiscalEnum.CNPJ,
                                "12.345.678/0001-99",
                                null,
                                null
                        )
                )
        )
                .isInstanceOf(ValidacaoException.class)
                .hasMessage(
                        "Tipo de documento fiscal nao compativel com o pais informado."
                );

        verify(repository, never())
                .save(any(EstabelecimentoModel.class));
    }

    @Test
    @DisplayName(
            "Deve bloquear cadastro com documento fiscal duplicado na mesma empresa"
    )
    void deveBloquearCadastroComDocumentoFiscalDuplicadoNaMesmaEmpresa() {
        var empresa = criarEmpresa(1L);

        when(empresaRepository
                .findByIdAndOrganizacaoIdAndStatus(
                        1L,
                        ID_ORGANIZACAO,
                        StatusEnum.ATIVO
                )
        ).thenReturn(Optional.of(empresa));

        when(repository
                .existsByEmpresaAndNomeIgnoreCaseAndStatus(
                        empresa,
                        "Filial Curitiba",
                        StatusEnum.ATIVO
                )
        ).thenReturn(false);

        when(repository
                .existsByEmpresaAndPaisIgnoreCaseAndTipoDocumentoFiscalAndDocumentoFiscalAndStatus(
                        empresa,
                        "BR",
                        TipoDocumentoFiscalEnum.CNPJ,
                        "12345678000199",
                        StatusEnum.ATIVO
                )
        ).thenReturn(true);

        assertThatThrownBy(() ->
                service.cadastrar(
                        criarEstabelecimentoRecord("Filial Curitiba")
                )
        )
                .isInstanceOf(ValidacaoException.class)
                .hasMessage(
                        "Documento fiscal ja cadastrado para esta empresa."
                );

        verify(repository, never())
                .save(any(EstabelecimentoModel.class));
    }

    @Test
    @DisplayName(
            "Deve listar estabelecimentos da organizacao sem filtros"
    )
    void deveListarEstabelecimentosDaOrganizacaoSemFiltros() {
        var paginacao = PageRequest.of(0, 10);
        var estabelecimento = criarEstabelecimento();

        when(repository
                .findAllByEmpresaOrganizacaoIdAndStatus(
                        paginacao,
                        ID_ORGANIZACAO,
                        StatusEnum.ATIVO
                )
        ).thenReturn(
                new PageImpl<>(
                        List.of(estabelecimento)
                )
        );

        var resultado = service.listar(
                paginacao,
                null,
                null
        );

        assertThat(resultado.getContent())
                .hasSize(1);

        verify(repository)
                .findAllByEmpresaOrganizacaoIdAndStatus(
                        paginacao,
                        ID_ORGANIZACAO,
                        StatusEnum.ATIVO
                );
    }

    @Test
    @DisplayName(
            "Deve considerar filtro em branco como ausente"
    )
    void deveConsiderarFiltroEmBrancoComoAusente() {
        var paginacao = PageRequest.of(0, 10);

        when(repository
                .findAllByEmpresaOrganizacaoIdAndStatus(
                        paginacao,
                        ID_ORGANIZACAO,
                        StatusEnum.ATIVO
                )
        ).thenReturn(
                new PageImpl<>(List.of())
        );

        service.listar(
                paginacao,
                null,
                "   "
        );

        verify(repository)
                .findAllByEmpresaOrganizacaoIdAndStatus(
                        paginacao,
                        ID_ORGANIZACAO,
                        StatusEnum.ATIVO
                );
    }

    @Test
    @DisplayName(
            "Deve listar por empresa e organizacao"
    )
    void deveListarPorEmpresaEOrganizacao() {
        var paginacao = PageRequest.of(0, 10);

        when(repository
                .findAllByEmpresaIdAndEmpresaOrganizacaoIdAndStatus(
                        paginacao,
                        1L,
                        ID_ORGANIZACAO,
                        StatusEnum.ATIVO
                )
        ).thenReturn(
                new PageImpl<>(List.of())
        );

        service.listar(
                paginacao,
                1L,
                null
        );

        verify(repository)
                .findAllByEmpresaIdAndEmpresaOrganizacaoIdAndStatus(
                        paginacao,
                        1L,
                        ID_ORGANIZACAO,
                        StatusEnum.ATIVO
                );
    }

    @Test
    @DisplayName(
            "Deve listar por nome e organizacao"
    )
    void deveListarPorNomeEOrganizacao() {
        var paginacao = PageRequest.of(0, 10);

        when(repository
                .findByEmpresaOrganizacaoIdAndNomeContainingIgnoreCaseAndStatus(
                        paginacao,
                        ID_ORGANIZACAO,
                        "Curitiba",
                        StatusEnum.ATIVO
                )
        ).thenReturn(
                new PageImpl<>(List.of())
        );

        service.listar(
                paginacao,
                null,
                "  Curitiba  "
        );

        verify(repository)
                .findByEmpresaOrganizacaoIdAndNomeContainingIgnoreCaseAndStatus(
                        paginacao,
                        ID_ORGANIZACAO,
                        "Curitiba",
                        StatusEnum.ATIVO
                );
    }

    @Test
    @DisplayName(
            "Deve listar por empresa nome e organizacao"
    )
    void deveListarPorEmpresaNomeEOrganizacao() {
        var paginacao = PageRequest.of(0, 10);

        when(repository
                .findByEmpresaIdAndEmpresaOrganizacaoIdAndNomeContainingIgnoreCaseAndStatus(
                        paginacao,
                        1L,
                        ID_ORGANIZACAO,
                        "Curitiba",
                        StatusEnum.ATIVO
                )
        ).thenReturn(
                new PageImpl<>(List.of())
        );

        service.listar(
                paginacao,
                1L,
                "  Curitiba  "
        );

        verify(repository)
                .findByEmpresaIdAndEmpresaOrganizacaoIdAndNomeContainingIgnoreCaseAndStatus(
                        paginacao,
                        1L,
                        ID_ORGANIZACAO,
                        "Curitiba",
                        StatusEnum.ATIVO
                );
    }

    @Test
    @DisplayName(
            "Deve detalhar estabelecimento da organizacao atual"
    )
    void deveDetalharEstabelecimentoDaOrganizacaoAtual() {
        var estabelecimento = criarEstabelecimento();

        when(repository
                .findByIdAndEmpresaOrganizacaoIdAndStatus(
                        2L,
                        ID_ORGANIZACAO,
                        StatusEnum.ATIVO
                )
        ).thenReturn(Optional.of(estabelecimento));

        var resultado = service.detalhar(2L);

        assertThat(resultado.id())
                .isEqualTo(2L);

        assertThat(resultado.idEmpresa())
                .isEqualTo(1L);

        assertThat(resultado.nome())
                .isEqualTo("Filial Curitiba");

        assertThat(resultado.tipo())
                .isEqualTo(TipoEstabelecimentoEnum.FILIAL);

        assertThat(resultado.pais())
                .isEqualTo("BR");

        assertThat(resultado.tipoDocumentoFiscal())
                .isEqualTo(TipoDocumentoFiscalEnum.CNPJ);

        assertThat(resultado.documentoFiscal())
                .isEqualTo("12345678000199");
    }

    @Test
    @DisplayName(
            "Deve bloquear detalhe de outra organizacao"
    )
    void deveBloquearDetalheDeOutraOrganizacao() {
        when(repository
                .findByIdAndEmpresaOrganizacaoIdAndStatus(
                        2L,
                        ID_ORGANIZACAO,
                        StatusEnum.ATIVO
                )
        ).thenReturn(Optional.empty());

        assertThatThrownBy(() ->
                service.detalhar(2L)
        )
                .isInstanceOf(ValidacaoException.class)
                .hasMessage(
                        "Estabelecimento nao encontrado ou removido."
                );
    }

    @Test
    @DisplayName(
            "Deve atualizar estabelecimento da organizacao"
    )
    void deveAtualizarEstabelecimentoDaOrganizacao() {
        var estabelecimento = criarEstabelecimento();

        when(repository
                .findByIdAndEmpresaOrganizacaoIdAndStatus(
                        2L,
                        ID_ORGANIZACAO,
                        StatusEnum.ATIVO
                )
        ).thenReturn(Optional.of(estabelecimento));

        when(repository
                .existsByEmpresaAndNomeIgnoreCaseAndStatusAndIdNot(
                        estabelecimento.getEmpresa(),
                        "Filial Atualizada",
                        StatusEnum.ATIVO,
                        2L
                )
        ).thenReturn(false);

        when(repository
                .existsByEmpresaAndPaisIgnoreCaseAndTipoDocumentoFiscalAndDocumentoFiscalAndStatusAndIdNot(
                        estabelecimento.getEmpresa(),
                        "PY",
                        TipoDocumentoFiscalEnum.RUC,
                        "800207530",
                        StatusEnum.ATIVO,
                        2L
                )
        ).thenReturn(false);

        var resultado = service.atualizar(
                criarAtualizaEstabelecimentoRecord(
                        2L,
                        "  Filial   Atualizada  ",
                        TipoEstabelecimentoEnum.FILIAL,
                        " py ",
                        TipoDocumentoFiscalEnum.RUC,
                        "80020753-0",
                        "  123  ",
                        "  456  "
                )
        );

        assertThat(resultado.nome())
                .isEqualTo("Filial Atualizada");

        assertThat(resultado.tipo())
                .isEqualTo(TipoEstabelecimentoEnum.FILIAL);

        assertThat(resultado.pais())
                .isEqualTo("PY");

        assertThat(resultado.tipoDocumentoFiscal())
                .isEqualTo(TipoDocumentoFiscalEnum.RUC);

        assertThat(resultado.documentoFiscal())
                .isEqualTo("800207530");

        assertThat(resultado.inscricaoEstadual())
                .isEqualTo("123");

        assertThat(resultado.inscricaoMunicipal())
                .isEqualTo("456");
    }

    @Test
    @DisplayName(
            "Deve permitir atualizacao mantendo o mesmo nome"
    )
    void devePermitirAtualizacaoMantendoMesmoNome() {
        var estabelecimento = criarEstabelecimento();

        when(repository
                .findByIdAndEmpresaOrganizacaoIdAndStatus(
                        2L,
                        ID_ORGANIZACAO,
                        StatusEnum.ATIVO
                )
        ).thenReturn(Optional.of(estabelecimento));

        when(repository
                .existsByEmpresaAndNomeIgnoreCaseAndStatusAndIdNot(
                        estabelecimento.getEmpresa(),
                        "Filial Curitiba",
                        StatusEnum.ATIVO,
                        2L
                )
        ).thenReturn(false);

        when(repository
                .existsByEmpresaAndPaisIgnoreCaseAndTipoDocumentoFiscalAndDocumentoFiscalAndStatusAndIdNot(
                        estabelecimento.getEmpresa(),
                        "BR",
                        TipoDocumentoFiscalEnum.CNPJ,
                        "12345678000199",
                        StatusEnum.ATIVO,
                        2L
                )
        ).thenReturn(false);

        var resultado = service.atualizar(
                criarAtualizaEstabelecimentoRecord(
                        2L,
                        "Filial Curitiba"
                )
        );

        assertThat(resultado.nome())
                .isEqualTo("Filial Curitiba");
    }

    @Test
    @DisplayName(
            "Deve bloquear atualizacao duplicada"
    )
    void deveBloquearAtualizacaoDuplicada() {
        var estabelecimento = criarEstabelecimento();

        when(repository
                .findByIdAndEmpresaOrganizacaoIdAndStatus(
                        2L,
                        ID_ORGANIZACAO,
                        StatusEnum.ATIVO
                )
        ).thenReturn(Optional.of(estabelecimento));

        when(repository
                .existsByEmpresaAndNomeIgnoreCaseAndStatusAndIdNot(
                        estabelecimento.getEmpresa(),
                        "Matriz",
                        StatusEnum.ATIVO,
                        2L
                )
        ).thenReturn(true);

        assertThatThrownBy(() ->
                service.atualizar(
                        criarAtualizaEstabelecimentoRecord(
                                2L,
                                "Matriz"
                        )
                )
        )
                .isInstanceOf(ValidacaoException.class)
                .hasMessage(
                        "Estabelecimento ja cadastrado para esta empresa."
                );

        assertThat(estabelecimento.getNome())
                .isEqualTo("Filial Curitiba");
    }

    @Test
    @DisplayName(
            "Deve bloquear atualizacao com pais inexistente ou inativo"
    )
    void deveBloquearAtualizacaoComPaisInexistenteOuInativo() {
        var estabelecimento = criarEstabelecimento();

        when(repository
                .findByIdAndEmpresaOrganizacaoIdAndStatus(
                        2L,
                        ID_ORGANIZACAO,
                        StatusEnum.ATIVO
                )
        ).thenReturn(Optional.of(estabelecimento));

        when(repository
                .existsByEmpresaAndNomeIgnoreCaseAndStatusAndIdNot(
                        estabelecimento.getEmpresa(),
                        "Filial Atualizada",
                        StatusEnum.ATIVO,
                        2L
                )
        ).thenReturn(false);

        when(paisRepository.existsByCodigoAndStatus(
                "ZZ",
                StatusEnum.ATIVO
        )).thenReturn(false);

        assertThatThrownBy(() ->
                service.atualizar(
                        criarAtualizaEstabelecimentoRecord(
                                2L,
                                "Filial Atualizada",
                                TipoEstabelecimentoEnum.FILIAL,
                                "ZZ",
                                TipoDocumentoFiscalEnum.CNPJ,
                                "12.345.678/0001-99",
                                null,
                                null
                        )
                )
        )
                .isInstanceOf(ValidacaoException.class)
                .hasMessage(
                        "Pais nao encontrado ou inativo."
                );

        assertThat(estabelecimento.getNome())
                .isEqualTo("Filial Curitiba");
    }

    @Test
    @DisplayName(
            "Deve bloquear atualizacao com tipo de documento fiscal incompativel com o pais"
    )
    void deveBloquearAtualizacaoComTipoDocumentoFiscalIncompativelComPais() {
        var estabelecimento = criarEstabelecimento();

        when(repository
                .findByIdAndEmpresaOrganizacaoIdAndStatus(
                        2L,
                        ID_ORGANIZACAO,
                        StatusEnum.ATIVO
                )
        ).thenReturn(Optional.of(estabelecimento));

        when(repository
                .existsByEmpresaAndNomeIgnoreCaseAndStatusAndIdNot(
                        estabelecimento.getEmpresa(),
                        "Filial Atualizada",
                        StatusEnum.ATIVO,
                        2L
                )
        ).thenReturn(false);

        when(paisTipoDocumentoFiscalRepository
                .existsAtivoPorPaisETipoDocumentoFiscal(
                        "PY",
                        "CNPJ",
                        StatusEnum.ATIVO
                ))
                .thenReturn(false);

        assertThatThrownBy(() ->
                service.atualizar(
                        criarAtualizaEstabelecimentoRecord(
                                2L,
                                "Filial Atualizada",
                                TipoEstabelecimentoEnum.FILIAL,
                                "PY",
                                TipoDocumentoFiscalEnum.CNPJ,
                                "12.345.678/0001-99",
                                null,
                                null
                        )
                )
        )
                .isInstanceOf(ValidacaoException.class)
                .hasMessage(
                        "Tipo de documento fiscal nao compativel com o pais informado."
                );

        assertThat(estabelecimento.getNome())
                .isEqualTo("Filial Curitiba");
    }

    @Test
    @DisplayName(
            "Deve bloquear atualizacao com documento fiscal duplicado"
    )
    void deveBloquearAtualizacaoComDocumentoFiscalDuplicado() {
        var estabelecimento = criarEstabelecimento();

        when(repository
                .findByIdAndEmpresaOrganizacaoIdAndStatus(
                        2L,
                        ID_ORGANIZACAO,
                        StatusEnum.ATIVO
                )
        ).thenReturn(Optional.of(estabelecimento));

        when(repository
                .existsByEmpresaAndNomeIgnoreCaseAndStatusAndIdNot(
                        estabelecimento.getEmpresa(),
                        "Filial Atualizada",
                        StatusEnum.ATIVO,
                        2L
                )
        ).thenReturn(false);

        when(repository
                .existsByEmpresaAndPaisIgnoreCaseAndTipoDocumentoFiscalAndDocumentoFiscalAndStatusAndIdNot(
                        estabelecimento.getEmpresa(),
                        "BR",
                        TipoDocumentoFiscalEnum.CNPJ,
                        "12345678000199",
                        StatusEnum.ATIVO,
                        2L
                )
        ).thenReturn(true);

        assertThatThrownBy(() ->
                service.atualizar(
                        criarAtualizaEstabelecimentoRecord(
                                2L,
                                "Filial Atualizada"
                        )
                )
        )
                .isInstanceOf(ValidacaoException.class)
                .hasMessage(
                        "Documento fiscal ja cadastrado para esta empresa."
                );

        assertThat(estabelecimento.getNome())
                .isEqualTo("Filial Curitiba");
    }

    @Test
    @DisplayName(
            "Deve bloquear atualizacao fora da organizacao"
    )
    void deveBloquearAtualizacaoForaDaOrganizacao() {
        when(repository
                .findByIdAndEmpresaOrganizacaoIdAndStatus(
                        2L,
                        ID_ORGANIZACAO,
                        StatusEnum.ATIVO
                )
        ).thenReturn(Optional.empty());

        assertThatThrownBy(() ->
                service.atualizar(
                        criarAtualizaEstabelecimentoRecord(
                                2L,
                                "Filial Atualizada"
                        )
                )
        )
                .isInstanceOf(ValidacaoException.class)
                .hasMessage(
                        "Estabelecimento nao encontrado ou removido."
                );

        verify(repository, never())
                .existsByEmpresaAndNomeIgnoreCaseAndStatusAndIdNot(
                        any(),
                        any(),
                        any(),
                        any()
                );
    }

    @Test
    @DisplayName(
            "Deve remover estabelecimento da organizacao com auditoria"
    )
    void deveRemoverEstabelecimentoDaOrganizacaoComAuditoria() {
        var estabelecimento = criarEstabelecimento();

        when(repository
                .findByIdAndEmpresaOrganizacaoIdAndStatus(
                        2L,
                        ID_ORGANIZACAO,
                        StatusEnum.ATIVO
                )
        ).thenReturn(Optional.of(estabelecimento));

        when(usuarioEstabelecimentoRepository
                .existsByEstabelecimentoIdAndStatus(
                        2L,
                        StatusEnum.ATIVO
                )
        ).thenReturn(false);

        when(usuarioLogadoService.getId())
                .thenReturn(10L);

        service.excluir(2L);

        assertThat(estabelecimento.getStatus())
                .isEqualTo(StatusEnum.REMOVIDO);

        assertThat(estabelecimento.getRemovidoPor())
                .isEqualTo(10L);

        assertThat(estabelecimento.getRemovidoEm())
                .isNotNull();
    }

    @Test
    @DisplayName(
            "Deve bloquear exclusao com usuarios vinculados"
    )
    void deveBloquearExclusaoComUsuariosVinculados() {
        var estabelecimento = criarEstabelecimento();

        when(repository
                .findByIdAndEmpresaOrganizacaoIdAndStatus(
                        2L,
                        ID_ORGANIZACAO,
                        StatusEnum.ATIVO
                )
        ).thenReturn(Optional.of(estabelecimento));

        when(usuarioEstabelecimentoRepository
                .existsByEstabelecimentoIdAndStatus(
                        2L,
                        StatusEnum.ATIVO
                )
        ).thenReturn(true);

        assertThatThrownBy(() ->
                service.excluir(2L)
        )
                .isInstanceOf(ValidacaoException.class)
                .hasMessage(
                        "Estabelecimento possui usuarios vinculados "
                                + "e nao pode ser removido."
                );

        assertThat(estabelecimento.getStatus())
                .isEqualTo(StatusEnum.ATIVO);

        verify(usuarioLogadoService, never())
                .getId();
    }

    @Test
    @DisplayName(
            "Deve bloquear exclusao fora da organizacao"
    )
    void deveBloquearExclusaoForaDaOrganizacao() {
        when(repository
                .findByIdAndEmpresaOrganizacaoIdAndStatus(
                        2L,
                        ID_ORGANIZACAO,
                        StatusEnum.ATIVO
                )
        ).thenReturn(Optional.empty());

        assertThatThrownBy(() ->
                service.excluir(2L)
        )
                .isInstanceOf(ValidacaoException.class)
                .hasMessage(
                        "Estabelecimento nao encontrado ou removido."
                );

        verify(usuarioEstabelecimentoRepository, never())
                .existsByEstabelecimentoIdAndStatus(
                        any(),
                        any()
                );

        verify(usuarioLogadoService, never())
                .getId();
    }

    private EmpresaModel criarEmpresa(Long id) {
        var organizacao =
                new OrganizacaoModel(
                        "Organizacao Principal"
                );

        ReflectionTestUtils.setField(
                organizacao,
                "id",
                ID_ORGANIZACAO
        );

        var empresa = new EmpresaModel(
                organizacao,
                null,
                new EmpresaRecord(
                        null,
                        "Empresa Exemplo",
                        "Empresa Exemplo Ltda",
                        "BR",
                        TipoDocumentoFiscalEnum.CNPJ,
                        "10.409.614/0001-85",
                        null,
                        null
                )
        );

        ReflectionTestUtils.setField(
                empresa,
                "id",
                id
        );

        return empresa;
    }

    private EstabelecimentoModel criarEstabelecimento() {
        var estabelecimento = new EstabelecimentoModel(
                criarEmpresa(1L),
                criarEstabelecimentoRecord("Filial Curitiba")
        );

        ReflectionTestUtils.setField(
                estabelecimento,
                "id",
                2L
        );

        return estabelecimento;
    }

    private EstabelecimentoRecord criarEstabelecimentoRecord(
            String nome
    ) {
        return criarEstabelecimentoRecord(
                nome,
                TipoEstabelecimentoEnum.FILIAL,
                "BR",
                TipoDocumentoFiscalEnum.CNPJ,
                "12.345.678/0001-99",
                null,
                null
        );
    }

    private EstabelecimentoRecord criarEstabelecimentoRecord(
            String nome,
            TipoEstabelecimentoEnum tipo,
            String pais,
            TipoDocumentoFiscalEnum tipoDocumentoFiscal,
            String documentoFiscal,
            String inscricaoEstadual,
            String inscricaoMunicipal
    ) {
        return new EstabelecimentoRecord(
                1L,
                nome,
                tipo,
                pais,
                tipoDocumentoFiscal,
                documentoFiscal,
                inscricaoEstadual,
                inscricaoMunicipal
        );
    }

    private AtualizaEstabelecimentoRecord
            criarAtualizaEstabelecimentoRecord(
                    Long id,
                    String nome
            ) {
        return criarAtualizaEstabelecimentoRecord(
                id,
                nome,
                TipoEstabelecimentoEnum.FILIAL,
                "BR",
                TipoDocumentoFiscalEnum.CNPJ,
                "12.345.678/0001-99",
                null,
                null
        );
    }

    private AtualizaEstabelecimentoRecord
            criarAtualizaEstabelecimentoRecord(
                    Long id,
                    String nome,
                    TipoEstabelecimentoEnum tipo,
                    String pais,
                    TipoDocumentoFiscalEnum tipoDocumentoFiscal,
                    String documentoFiscal,
                    String inscricaoEstadual,
                    String inscricaoMunicipal
            ) {
        return new AtualizaEstabelecimentoRecord(
                id,
                nome,
                tipo,
                pais,
                tipoDocumentoFiscal,
                documentoFiscal,
                inscricaoEstadual,
                inscricaoMunicipal
        );
    }
}