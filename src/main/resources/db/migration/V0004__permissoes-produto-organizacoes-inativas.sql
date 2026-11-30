-- Complementa a V0003 sem alterar uma migration ja aplicada.
-- Inclui organizacoes inativas, pois sua reativacao preserva as permissoes
-- existentes e nao executa novamente o provisionamento do Administrador.
-- Organizacoes ja reativadas tambem podem possuir concessoes ausentes.
-- A concessao nao ativa a organizacao nem libera acesso enquanto inativa.
INSERT INTO perfil_permissao (
    id_perfil,
    id_permissao,
    status,
    criado_em
)
SELECT perfil.id, permissao.id, 0, CURRENT_TIMESTAMP
FROM perfil
INNER JOIN organizacao
    ON organizacao.id = perfil.id_organizacao
INNER JOIN permissao
    ON permissao.chave IN (
        'CADASTRO_PRODUTO_CRIAR',
        'CADASTRO_PRODUTO_LISTAR',
        'CADASTRO_PRODUTO_DETALHAR',
        'CADASTRO_PRODUTO_EDITAR',
        'CADASTRO_PRODUTO_EXCLUIR'
    )
    AND permissao.status = 0
    AND permissao.sistema = TRUE
    AND permissao.escopo = 'ORGANIZACAO'
LEFT JOIN perfil_permissao AS existente
    ON existente.id_perfil = perfil.id
    AND existente.id_permissao = permissao.id
WHERE perfil.tipo_sistema = 'ADMINISTRADOR'
  AND perfil.status = 0
  AND organizacao.status IN (0, 1)
  -- Preserva vinculos existentes em qualquer status, sem duplica-los
  -- ou reativar concessoes que tenham sido inativadas ou removidas.
  AND existente.id IS NULL;
