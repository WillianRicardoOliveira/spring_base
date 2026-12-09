package com.empresa.erp.domain.acesso.perfil.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Objects;
import java.util.UUID;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;

import com.empresa.erp.core.security.model.UsuarioAutenticado;
import com.empresa.erp.core.tenant.contexto.ContextoOrigemPersistencia.Origem;
import com.empresa.erp.domain.base.model.StatusEnum;
import com.empresa.erp.domain.plataforma.tenant.service.DiarioRevogacaoTenant.Evento;
import com.empresa.erp.domain.plataforma.tenant.service.DiarioRevogacaoTenant.Tipo;

/** Contrato do produtor. O estado atual deve ser obtido dentro da transação, sob bloqueio. */
public record IntencaoRevogacaoPerfil(Tipo tipo, long tenant, long organizacao, long alvo,
        Long perfilRelacionado, long revisao, StatusEnum estado) {

    public IntencaoRevogacaoPerfil {
        Objects.requireNonNull(estado);
        autoridade(tipo);
        if (tenant <= 0 || organizacao <= 0 || alvo <= 0 || revisao <= 0
                || (tipo == Tipo.PERFIL ? perfilRelacionado != null : perfilRelacionado == null || perfilRelacionado <= 0)) {
            throw new IllegalArgumentException("Alvo de revogacao invalido.");
        }
    }

    public Evento autorizar(Origem origem, long tenantVigente, long organizacaoVigente, Authentication autenticacao) {
        if (origem != Origem.TENANT || tenantVigente != tenant || organizacaoVigente != organizacao
                || estado != StatusEnum.ATIVO || autenticacao == null || !autenticacao.isAuthenticated()
                || !(autenticacao.getPrincipal() instanceof UsuarioAutenticado ator) || !ator.isEnabled()
                || ator.getId() == null || ator.getId() <= 0
                || autenticacao.getAuthorities().stream().noneMatch(a -> autoridade(tipo).equals(a.getAuthority()))) {
            throw new AccessDeniedException("Operador de revogacao invalido.");
        }
        return evento(ator.getId());
    }

    public boolean permiteAlteracao(Evento esperado, Origem origem, long tenantVigente,
            long organizacaoVigente, Authentication autenticacao) {
        return esperado != null && esperado.equals(autorizar(origem, tenantVigente, organizacaoVigente, autenticacao));
    }

    private Evento evento(long ator) {
        byte[] dados = ("dpt-revogacao-perfil-v1:" + tipo + ":" + tenant + ":" + organizacao + ":" + alvo
                + ":" + Objects.toString(perfilRelacionado, "") + ":" + revisao + ":" + ator)
                .getBytes(StandardCharsets.US_ASCII);
        return new Evento(tenant, UUID.nameUUIDFromBytes(dados), tipo, alvo, perfilRelacionado, null,
                com.empresa.erp.domain.plataforma.tenant.service.DiarioRevogacaoTenant.Origem.EMPRESARIAL,
                null, ator, null, revisao, sha256(dados));
    }

    /** Reconstitui somente a identidade da intenção, sem conceder autorização de escrita. */
    public static boolean escopoCorresponde(Evento evento, long organizacao) {
        if (evento == null || organizacao <= 0 || evento.atorEmpresarial() == null
                || (evento.tipo() != Tipo.PERFIL && evento.tipo() != Tipo.USUARIO_PERFIL
                        && evento.tipo() != Tipo.PERFIL_PERMISSAO)) {
            return false;
        }
        var alvo = new IntencaoRevogacaoPerfil(evento.tipo(), evento.tenant(), organizacao, evento.alvo(),
                evento.relacionado(), evento.revisao(), StatusEnum.ATIVO);
        return alvo.evento(evento.atorEmpresarial()).equals(evento);
    }

    public static String reciboExecutado(Evento evento) {
        autoridade(evento.tipo());
        return sha256(("dpt-revogacao-perfil-executada-v1:" + evento.id() + ":" + evento.digest())
                .getBytes(StandardCharsets.US_ASCII));
    }

    /**
     * Contrato da próxima versão. O produtor fornece a revisão observada sob bloqueio,
     * após o flush. A confirmação central assina o digest resultante.
     */
    public static String reciboExecutadoComPerfil(Evento evento, long revisaoPerfilResultante) {
        Objects.requireNonNull(evento);
        if ((evento.tipo() != Tipo.USUARIO_PERFIL && evento.tipo() != Tipo.PERFIL_PERMISSAO)
                || evento.origem() != com.empresa.erp.domain.plataforma.tenant.service.DiarioRevogacaoTenant.Origem.EMPRESARIAL
                || revisaoPerfilResultante <= 0) {
            throw new IllegalArgumentException("Evidencia de revisao do perfil invalida.");
        }
        return sha256(("dpt-revogacao-perfil-executada-v2:" + evento.id() + ":" + evento.digest()
                + ":" + evento.relacionado() + ":" + revisaoPerfilResultante).getBytes(StandardCharsets.US_ASCII));
    }

    public static boolean comprovanteCorresponde(Evento evento, String digest, Long revisaoPerfilResultante) {
        if (evento == null || digest == null
                || evento.origem() != com.empresa.erp.domain.plataforma.tenant.service.DiarioRevogacaoTenant.Origem.EMPRESARIAL) {
            return false;
        }
        return switch (evento.tipo()) {
            case PERFIL -> revisaoPerfilResultante == null && reciboExecutado(evento).equals(digest);
            case USUARIO_PERFIL, PERFIL_PERMISSAO -> revisaoPerfilResultante != null && revisaoPerfilResultante > 0
                    && reciboExecutadoComPerfil(evento, revisaoPerfilResultante).equals(digest);
            default -> false;
        };
    }

    static String autoridade(Tipo tipo) {
        return switch (Objects.requireNonNull(tipo)) {
            case PERFIL -> "ACESSO_PERFIL_EXCLUIR";
            case USUARIO_PERFIL -> "ACESSO_USUARIO_PERFIL_EXCLUIR";
            case PERFIL_PERMISSAO -> "ACESSO_PERFIL_PERMISSAO_EXCLUIR";
            default -> throw new IllegalArgumentException("Tipo de revogacao invalido.");
        };
    }

    private static String sha256(byte[] dados) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(dados));
        } catch (NoSuchAlgorithmException falha) {
            throw new IllegalStateException("Digest de revogacao indisponivel.", falha);
        }
    }
}