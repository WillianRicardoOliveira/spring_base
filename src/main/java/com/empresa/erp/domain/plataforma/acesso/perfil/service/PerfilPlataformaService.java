package com.empresa.erp.domain.plataforma.acesso.perfil.service;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.empresa.erp.core.tenant.contexto.ContextoOrigemPersistencia;
import com.empresa.erp.core.tenant.contexto.ContextoOrigemPersistencia.Origem;
import com.empresa.erp.domain.plataforma.acesso.perfil.model.PerfilPlataformaModel;
import com.empresa.erp.domain.plataforma.acesso.perfil.repository.PerfilPlataformaRepository;

@Service
public class PerfilPlataformaService {

    public static final String AUTORIDADE = "PLATAFORMA_PERFIL_CADASTRAR";

    private final ContextoOrigemPersistencia origem;
    private final PerfilPlataformaRepository perfis;

    public PerfilPlataformaService(ContextoOrigemPersistencia origem, PerfilPlataformaRepository perfis) {
        this.origem = origem;
        this.perfis = perfis;
    }

    @PreAuthorize("hasAuthority('" + AUTORIDADE + "')")
    @Transactional(transactionManager = "plataformaTransactionManager")
    public PerfilPlataformaModel cadastrar(String nome, String descricao) {
        if (origem.getOrigem() != Origem.PLATAFORMA) {
            throw new AccessDeniedException("Cadastro de perfil restrito a plataforma.");
        }

        return perfis.save(new PerfilPlataformaModel(nome, descricao));
    }
}
