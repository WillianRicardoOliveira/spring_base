-- Permissoes do Cadastro de Marcas: RF-MARCA / ET-MARCA.
INSERT INTO permissao (
    nome,
    chave,
    descricao,
    status,
    sistema,
    escopo
) VALUES
    ('Criar marcas', 'CADASTRO_MARCA_CRIAR',
     'Permite cadastrar marcas', 0, TRUE, 'ORGANIZACAO'),
    ('Listar marcas', 'CADASTRO_MARCA_LISTAR',
     'Permite listar marcas', 0, TRUE, 'ORGANIZACAO'),
    ('Detalhar marca', 'CADASTRO_MARCA_DETALHAR',
     'Permite consultar marca', 0, TRUE, 'ORGANIZACAO'),
    ('Editar marca', 'CADASTRO_MARCA_EDITAR',
     'Permite editar, inativar e reativar marca', 0, TRUE, 'ORGANIZACAO'),
    ('Excluir marca', 'CADASTRO_MARCA_EXCLUIR',
     'Permite remover marca', 0, TRUE, 'ORGANIZACAO');

INSERT INTO permissao_abrangencia (
    id_permissao,
    tipo_abrangencia
)
SELECT permissao.id, 'ORGANIZACAO'
FROM permissao
LEFT JOIN permissao_abrangencia AS existente
    ON existente.id_permissao = permissao.id
    AND existente.tipo_abrangencia = 'ORGANIZACAO'
WHERE permissao.chave IN (
    'CADASTRO_MARCA_CRIAR',
    'CADASTRO_MARCA_LISTAR',
    'CADASTRO_MARCA_DETALHAR',
    'CADASTRO_MARCA_EDITAR',
    'CADASTRO_MARCA_EXCLUIR'
)
  AND permissao.status = 0
  AND permissao.sistema = TRUE
  AND permissao.escopo = 'ORGANIZACAO'
  AND existente.id IS NULL;

-- Preserva concessoes existentes em qualquer situacao.
-- Inclui organizacoes inativas sem reativa-las.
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
        'CADASTRO_MARCA_CRIAR',
        'CADASTRO_MARCA_LISTAR',
        'CADASTRO_MARCA_DETALHAR',
        'CADASTRO_MARCA_EDITAR',
        'CADASTRO_MARCA_EXCLUIR'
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
  AND existente.id IS NULL;
