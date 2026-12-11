package com.empresa.erp.core.bootstrap.service;

import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.empresa.erp.core.bootstrap.config.BootstrapProperties;
import com.empresa.erp.core.bootstrap.validation.BootstrapPropertiesValidator;
import com.empresa.erp.domain.acesso.permissao.model.EscopoPermissaoEnum;
import com.empresa.erp.domain.acesso.permissao.model.PermissaoModel;
import com.empresa.erp.domain.base.model.StatusEnum;
import com.empresa.erp.domain.plataforma.acesso.perfil.model.PerfilPlataformaModel;
import com.empresa.erp.domain.plataforma.acesso.perfil.repository.PerfilPlataformaRepository;
import com.empresa.erp.domain.plataforma.acesso.perfilPermissao.model.PerfilPlataformaPermissaoModel;
import com.empresa.erp.domain.plataforma.acesso.perfilPermissao.repository.PerfilPlataformaPermissaoRepository;
import com.empresa.erp.domain.plataforma.acesso.usuarioPerfil.model.UsuarioPerfilPlataformaModel;
import com.empresa.erp.domain.plataforma.acesso.usuarioPerfil.repository.UsuarioPerfilPlataformaRepository;
import com.empresa.erp.domain.plataforma.usuario.repository.UsuarioPlataformaRepository;
import com.empresa.erp.domain.usuario.criacao.service.CriacaoUsuarioService;
import com.empresa.erp.domain.usuario.model.UsuarioModel;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class BootstrapService {

    private static final EscopoPermissaoEnum
            ESCOPO_PLATAFORMA =
            EscopoPermissaoEnum.PLATAFORMA;

    private final BootstrapProperties properties;

    private final BootstrapPropertiesValidator
            propertiesValidator;

    private final CriacaoUsuarioService
            criacaoUsuarioService;

    private final UsuarioPlataformaRepository usuarioPlataformaRepository;

    private final PerfilPlataformaRepository
            perfilPlataformaRepository;

    private final PerfilPlataformaPermissaoRepository
            perfilPlataformaPermissaoRepository;

    private final UsuarioPerfilPlataformaRepository
            usuarioPerfilPlataformaRepository;

    @Transactional(transactionManager = "plataformaTransactionManager")
    public boolean provisionar() {
        if (!properties.enabled()) {
            return false;
        }

        if (plataformaJaProvisionada()) {
            return false;
        }

        propertiesValidator.validarPlataforma(properties);

        List<PermissaoModel> permissoesPlataforma =
                buscarPermissoesPlataforma();

        UsuarioModel administradorPlataforma =
                criarAdministradorPlataforma();

        PerfilPlataformaModel perfilAdministradorPlataforma =
                criarPerfilAdministradorPlataforma();

        vincularPermissoesPlataforma(
                perfilAdministradorPlataforma,
                permissoesPlataforma
        );

        vincularPerfilAoAdministradorPlataforma(
                administradorPlataforma,
                perfilAdministradorPlataforma
        );

        return true;
    }

    private boolean plataformaJaProvisionada() {
        long quantidadeUsuarios = usuarioPlataformaRepository.count();

        long quantidadePerfisPlataforma =
                perfilPlataformaRepository.count();

        long quantidadePermissoesPerfisPlataforma =
                perfilPlataformaPermissaoRepository.count();

        long quantidadePerfisUsuariosPlataforma =
                usuarioPerfilPlataformaRepository.count();

        boolean instalacaoVazia =
                quantidadeUsuarios == 0
                        && quantidadePerfisPlataforma == 0
                        && quantidadePermissoesPerfisPlataforma == 0
                        && quantidadePerfisUsuariosPlataforma == 0;

        if (instalacaoVazia) {
            return false;
        }

        boolean instalacaoCompleta =
                quantidadeUsuarios > 0
                        && quantidadePerfisPlataforma > 0
                        && quantidadePermissoesPerfisPlataforma > 0
                        && quantidadePerfisUsuariosPlataforma > 0;

        if (instalacaoCompleta) {
            return true;
        }

        throw new IllegalStateException(
                "Bootstrap nao pode continuar: "
                        + "estado inicial da plataforma inconsistente"
        );
    }

    private List<PermissaoModel>
            buscarPermissoesPlataforma() {
        List<PermissaoModel> permissoes =
                perfilPlataformaPermissaoRepository.buscarPermissoesDeSistema(
                                ESCOPO_PLATAFORMA,
                                StatusEnum.ATIVO
                        );

        if (permissoes.isEmpty()) {
            throw new IllegalStateException(
                    "Bootstrap nao pode continuar: "
                            + "nenhuma permissao ativa do sistema "
                            + "encontrada para o escopo plataforma"
            );
        }

        return permissoes;
    }

    private UsuarioModel criarAdministradorPlataforma() {
        return criacaoUsuarioService.criarNaPlataforma(
                properties.platformAdminEmail(),
                properties.platformAdminPassword()
        );
    }

    private PerfilPlataformaModel
            criarPerfilAdministradorPlataforma() {
        PerfilPlataformaModel perfil =
                PerfilPlataformaModel
                        .criarAdministradorSistema();

        return perfilPlataformaRepository.save(perfil);
    }

    private void vincularPermissoesPlataforma(
            PerfilPlataformaModel perfil,
            List<PermissaoModel> permissoes
    ) {
        List<PerfilPlataformaPermissaoModel> vinculos =
                permissoes.stream()
                        .map(permissao ->
                                new PerfilPlataformaPermissaoModel(
                                        perfil,
                                        permissao
                                )
                        )
                        .toList();

        perfilPlataformaPermissaoRepository
                .saveAll(vinculos);
    }

    private void vincularPerfilAoAdministradorPlataforma(
            UsuarioModel administrador,
            PerfilPlataformaModel perfilAdministrador
    ) {
        UsuarioPerfilPlataformaModel usuarioPerfil =
                new UsuarioPerfilPlataformaModel(
                        administrador,
                        perfilAdministrador
                );

        usuarioPerfilPlataformaRepository.save(
                usuarioPerfil
        );
    }
}