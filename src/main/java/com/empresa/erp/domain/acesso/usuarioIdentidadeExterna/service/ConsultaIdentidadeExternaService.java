package com.empresa.erp.domain.acesso.usuarioIdentidadeExterna.service;

import java.util.Optional;

import org.springframework.stereotype.Service;

import com.empresa.erp.core.tenant.contexto.ContextoOrigemPersistencia;
import com.empresa.erp.domain.acesso.usuarioIdentidadeExterna.model.UsuarioIdentidadeExternaModel;
import com.empresa.erp.domain.acesso.usuarioIdentidadeExterna.repository.UsuarioIdentidadeExternaTenantRepository;
import com.empresa.erp.domain.plataforma.acesso.usuarioIdentidadeExterna.repository.UsuarioIdentidadeExternaPlataformaRepository;

import lombok.RequiredArgsConstructor;

/**
 * Consulta o vínculo externo exclusivamente na unidade da origem resolvida.
 */
@Service
@RequiredArgsConstructor
public class ConsultaIdentidadeExternaService {

    private final ContextoOrigemPersistencia contextoOrigem;
    private final UsuarioIdentidadeExternaPlataformaRepository plataforma;
    private final UsuarioIdentidadeExternaTenantRepository tenant;

    /**
     * Busca e bloqueia o vínculo ativo de um usuário ativo.
     *
     * <p>O chamador deve iniciar uma transação de escrita na unidade correta
     * antes da consulta. O repositório exige essa transação e mantém o
     * bloqueio do vínculo até seu término. Na futura emissão, a mesma
     * transação deve gravar a sessão após bloquear o vínculo.</p>
     *
     * @param issuer Emissor da credencial externa já validada.
     * @param subject Identificador da identidade externa já validada.
     * @return Vínculo ativo e bloqueado, quando encontrado.
     */
    public Optional<UsuarioIdentidadeExternaModel> buscarAtivoParaEmissao(String issuer, String subject) {
        var origem = contextoOrigem.getOrigem();
        byte[] issuerBinario = UsuarioIdentidadeExternaModel.codificarIssuer(issuer);
        byte[] subjectBinario = UsuarioIdentidadeExternaModel.codificarSubject(subject);

        return switch (origem) {
            case PLATAFORMA -> plataforma.buscarAtivoParaEmissao(issuerBinario, subjectBinario);
            case TENANT -> tenant.buscarAtivoParaEmissao(issuerBinario, subjectBinario);
        };
    }
}
