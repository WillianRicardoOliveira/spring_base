package com.empresa.erp.domain.acesso.usuarioPerfil.service;

import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import com.empresa.erp.core.exception.ValidacaoException;
import com.empresa.erp.core.organizacao.contexto.ContextoOrganizacao;
import com.empresa.erp.core.security.service.UsuarioLogadoService;
import com.empresa.erp.domain.acesso.abrangencia.record.ReferenciaAbrangencia;
import com.empresa.erp.domain.acesso.abrangencia.repository.AtribuicaoAbrangenciaRepository;
import com.empresa.erp.domain.acesso.abrangencia.service.CompatibilidadePerfilAbrangenciaService;
import com.empresa.erp.domain.acesso.abrangencia.service.RegistroValidadoresDestinatarioAbrangencia;
import com.empresa.erp.domain.acesso.administrador.service.ProtecaoAdministradorOrganizacaoService;
import com.empresa.erp.domain.acesso.perfil.model.PerfilModel;
import com.empresa.erp.domain.acesso.perfil.repository.PerfilRepository;
import com.empresa.erp.domain.acesso.usuarioOrganizacao.model.UsuarioOrganizacaoModel;
import com.empresa.erp.domain.acesso.usuarioOrganizacao.repository.UsuarioOrganizacaoRepository;
import com.empresa.erp.domain.acesso.usuarioPerfil.model.UsuarioPerfilModel;
import com.empresa.erp.domain.acesso.usuarioPerfil.record.DetalheUsuarioPerfilRecord;
import com.empresa.erp.domain.acesso.usuarioPerfil.record.ListaUsuarioPerfilRecord;
import com.empresa.erp.domain.acesso.usuarioPerfil.record.UsuarioPerfilRecord;
import com.empresa.erp.domain.acesso.usuarioPerfil.repository.UsuarioPerfilRepository;
import com.empresa.erp.domain.base.model.StatusEnum;

import lombok.RequiredArgsConstructor;

@Service
@org.springframework.beans.factory.annotation.Qualifier("tenantTransactionManager")
@RequiredArgsConstructor
public class UsuarioPerfilService {

    private static final String TIPO_ORGANIZACAO =
            "ORGANIZACAO";

    private final UsuarioPerfilRepository repository;
    private final PerfilRepository perfis;

    private final UsuarioOrganizacaoRepository
            usuarioOrganizacaoRepository;

    private final UsuarioLogadoService
            usuarioLogadoService;

    private final ContextoOrganizacao
            contextoOrganizacao;

    private final ProtecaoAdministradorOrganizacaoService
            protecaoAdministradorOrganizacaoService;

    private final CompatibilidadePerfilAbrangenciaService
            compatibilidadePerfilAbrangenciaService;

    private final AtribuicaoAbrangenciaRepository
            atribuicaoAbrangenciaRepository;

    private final RegistroValidadoresDestinatarioAbrangencia
            registroValidadoresDestinatarioAbrangencia;

    @Transactional(transactionManager = "tenantTransactionManager", isolation = Isolation.READ_COMMITTED)
    public UsuarioPerfilModel cadastrar(
            UsuarioPerfilRecord dados
    ) {
        validarDadosCadastro(dados);

        Long idOrganizacao =
                contextoOrganizacao.getIdOrganizacao();

        ReferenciaAbrangencia abrangencia =
                resolverAbrangencia(
                        dados,
                        idOrganizacao
                );

        UsuarioOrganizacaoModel usuarioOrganizacao =
                buscarUsuarioAtivoNaOrganizacao(
                        dados.idUsuario(),
                        idOrganizacao
                );

        PerfilModel perfil =
                compatibilidadePerfilAbrangenciaService
                        .validarParaAtribuicao(
                                dados.idPerfil(),
                                abrangencia
                        );

        registroValidadoresDestinatarioAbrangencia
                .validarDestinatario(
                        dados.idUsuario(),
                        abrangencia
                );

        boolean atribuicaoExistente =
                atribuicaoAbrangenciaRepository
                        .existeAtribuicaoNaAbrangencia(
                                usuarioOrganizacao.getId(),
                                perfil.getId(),
                                abrangencia.idOrganizacao(),
                                abrangencia.tipo(),
                                abrangencia.idAlvo(),
                                StatusEnum.ATIVO
                        );

        if (atribuicaoExistente) {
            throw new ValidacaoException(
                    "Perfil ja vinculado ao usuario "
                            + "nesta abrangencia."
            );
        }

        UsuarioPerfilModel usuarioPerfil =
                new UsuarioPerfilModel(
                        usuarioOrganizacao,
                        perfil,
                        abrangencia
                );

        return repository.save(usuarioPerfil);
    }

    @Transactional(transactionManager = "tenantTransactionManager", readOnly = true)
    public List<ListaUsuarioPerfilRecord> listarPorUsuario(
            Long idUsuario
    ) {
        Long idOrganizacao =
                contextoOrganizacao.getIdOrganizacao();

        UsuarioOrganizacaoModel usuarioOrganizacao =
                buscarUsuarioAtivoNaOrganizacao(
                        idUsuario,
                        idOrganizacao
                );

        return repository
                .findAllByUsuarioOrganizacaoIdAndPerfilOrganizacaoIdAndStatus(
                        usuarioOrganizacao.getId(),
                        idOrganizacao,
                        StatusEnum.ATIVO
                )
                .stream()
                .map(ListaUsuarioPerfilRecord::new)
                .toList();
    }

    @Transactional(transactionManager = "tenantTransactionManager", readOnly = true)
    public DetalheUsuarioPerfilRecord detalhar(
            Long id
    ) {
        UsuarioPerfilModel usuarioPerfil =
                buscarVinculoAtivo(id);

        return new DetalheUsuarioPerfilRecord(
                usuarioPerfil
        );
    }

    @Transactional(transactionManager = "tenantTransactionManager", isolation = Isolation.READ_COMMITTED)
    public void excluir(
            Long id
    ) {
        efetivarExclusao(id);
    }

    @Transactional(transactionManager = "tenantTransactionManager",
            propagation = org.springframework.transaction.annotation.Propagation.MANDATORY)
    public void excluirEmpresarial(Long id) {
        efetivarExclusao(id);
    }

    private void efetivarExclusao(Long id) {
        Long idOrganizacao =
                contextoOrganizacao.getIdOrganizacao();

        protecaoAdministradorOrganizacaoService.bloquearOrganizacao(idOrganizacao);
        Long idPerfil = repository.localizarPerfilDaAtribuicao(id, idOrganizacao, StatusEnum.ATIVO)
                .orElseThrow(() -> new ValidacaoException("Vinculo de perfil nao encontrado ou removido."));
        perfis.buscarPorIdEOrganizacaoEStatusParaAtualizacao(idPerfil, idOrganizacao, StatusEnum.ATIVO)
                .orElseThrow(() -> new ValidacaoException("Perfil nao encontrado ou removido."));

        UsuarioPerfilModel usuarioPerfil =
                buscarVinculoAtivo(id);

        protecaoAdministradorOrganizacaoService
                .validarRemocaoPerfil(
                        usuarioPerfil,
                        idOrganizacao
                );

        Long idUsuario =
                usuarioLogadoService.getId();

        usuarioPerfil.remover(idUsuario);
    }

    private void validarDadosCadastro(
            UsuarioPerfilRecord dados
    ) {
        if (dados == null) {
            throw new ValidacaoException(
                    "Dados da atribuicao obrigatorios."
            );
        }

        if (dados.idUsuario() == null
                || dados.idUsuario() <= 0) {
            throw new ValidacaoException(
                    "Usuario destinatario invalido."
            );
        }

        if (dados.idPerfil() == null
                || dados.idPerfil() <= 0) {
            throw new ValidacaoException(
                    "Perfil invalido."
            );
        }
    }

    private ReferenciaAbrangencia resolverAbrangencia(
            UsuarioPerfilRecord dados,
            Long idOrganizacao
    ) {
        if (dados.abrangencia() == null) {
            return new ReferenciaAbrangencia(
                    idOrganizacao,
                    TIPO_ORGANIZACAO,
                    idOrganizacao
            );
        }

        return new ReferenciaAbrangencia(
                idOrganizacao,
                dados.abrangencia().tipo(),
                dados.abrangencia().idAlvo()
        );
    }

    private UsuarioPerfilModel buscarVinculoAtivo(
            Long id
    ) {
        Long idOrganizacao =
                contextoOrganizacao.getIdOrganizacao();

        return repository
                .findByIdAndUsuarioOrganizacaoOrganizacaoIdAndPerfilOrganizacaoIdAndStatus(
                        id,
                        idOrganizacao,
                        idOrganizacao,
                        StatusEnum.ATIVO
                )
                .orElseThrow(() ->
                        new ValidacaoException(
                                "Vinculo de perfil nao encontrado "
                                        + "ou removido."
                        )
                );
    }

    private UsuarioOrganizacaoModel
            buscarUsuarioAtivoNaOrganizacao(
                    Long idUsuario,
                    Long idOrganizacao
            ) {
        return usuarioOrganizacaoRepository
                .findByUsuarioIdAndOrganizacaoIdAndStatusAndUsuarioStatus(
                        idUsuario,
                        idOrganizacao,
                        StatusEnum.ATIVO,
                        StatusEnum.ATIVO
                )
                .orElseThrow(() ->
                        new ValidacaoException(
                                "Usuario nao encontrado "
                                        + "na organizacao."
                        )
                );
    }
}