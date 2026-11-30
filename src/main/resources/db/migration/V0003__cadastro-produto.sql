-- Cadastro de Produtos: RF-PRODUTOS / ET-PRODUTOS.
-- A unicidade abrange inclusive produtos inativos ou removidos.
CREATE TABLE produto (
    id BIGINT NOT NULL AUTO_INCREMENT,
    id_organizacao BIGINT NOT NULL,
    codigo BIGINT NOT NULL,
    nome VARCHAR(100) NOT NULL,
    descricao VARCHAR(250),
    status TINYINT NOT NULL DEFAULT 0,
    criado_em DATETIME,
    criado_por BIGINT,
    atualizado_em DATETIME,
    atualizado_por BIGINT,
    removido_em DATETIME,
    removido_por BIGINT,
    PRIMARY KEY (id),
    CONSTRAINT uk_produto_organizacao_codigo
        UNIQUE (id_organizacao, codigo),
    CONSTRAINT fk_produto_organizacao
        FOREIGN KEY (id_organizacao)
        REFERENCES organizacao (id),
    CONSTRAINT ck_produto_codigo_positivo
        CHECK (codigo > 0)
) ENGINE = InnoDB;

CREATE INDEX idx_produto_organizacao_status_id
ON produto (id_organizacao, status, id);

-- Contador independente do ID tecnico; inicializado sob demanda pelo servico.
CREATE TABLE produto_sequencia (
    id_organizacao BIGINT NOT NULL,
    ultimo_codigo BIGINT NOT NULL DEFAULT 0,
    PRIMARY KEY (id_organizacao),
    CONSTRAINT fk_produto_sequencia_organizacao
        FOREIGN KEY (id_organizacao)
        REFERENCES organizacao (id),
    CONSTRAINT ck_produto_sequencia_nao_negativa
        CHECK (ultimo_codigo >= 0)
) ENGINE = InnoDB;

INSERT INTO permissao (
    nome,
    chave,
    descricao,
    status,
    sistema,
    escopo
) VALUES
    ('Criar produtos', 'CADASTRO_PRODUTO_CRIAR',
     'Permite cadastrar produtos', 0, TRUE, 'ORGANIZACAO'),
    ('Listar produtos', 'CADASTRO_PRODUTO_LISTAR',
     'Permite listar produtos', 0, TRUE, 'ORGANIZACAO'),
    ('Detalhar produto', 'CADASTRO_PRODUTO_DETALHAR',
     'Permite consultar produto', 0, TRUE, 'ORGANIZACAO'),
    ('Editar produto', 'CADASTRO_PRODUTO_EDITAR',
     'Permite editar produto', 0, TRUE, 'ORGANIZACAO'),
    ('Excluir produto', 'CADASTRO_PRODUTO_EXCLUIR',
     'Permite remover produto', 0, TRUE, 'ORGANIZACAO');

INSERT INTO permissao_abrangencia (id_permissao, tipo_abrangencia)
SELECT id, 'ORGANIZACAO'
FROM permissao
WHERE chave IN (
    'CADASTRO_PRODUTO_CRIAR',
    'CADASTRO_PRODUTO_LISTAR',
    'CADASTRO_PRODUTO_DETALHAR',
    'CADASTRO_PRODUTO_EDITAR',
    'CADASTRO_PRODUTO_EXCLUIR'
);

-- Atualiza apenas Administradores organizacionais ativos ja existentes.
-- Novas organizacoes recebem estas permissoes de sistema pelo mecanismo
-- existente de ProvisionamentoOrganizacaoService.
INSERT INTO perfil_permissao (
    id_perfil,
    id_permissao,
    status,
    criado_em
)
SELECT perfil.id, permissao.id, 0, CURRENT_TIMESTAMP
FROM perfil
INNER JOIN organizacao ON organizacao.id = perfil.id_organizacao
CROSS JOIN permissao
WHERE perfil.tipo_sistema = 'ADMINISTRADOR'
  AND perfil.status = 0
  AND organizacao.status = 0
  AND permissao.chave IN (
      'CADASTRO_PRODUTO_CRIAR',
      'CADASTRO_PRODUTO_LISTAR',
      'CADASTRO_PRODUTO_DETALHAR',
      'CADASTRO_PRODUTO_EDITAR',
      'CADASTRO_PRODUTO_EXCLUIR'
  );
