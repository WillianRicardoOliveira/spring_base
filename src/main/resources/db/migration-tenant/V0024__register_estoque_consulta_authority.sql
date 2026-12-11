INSERT INTO permissao (nome, chave, descricao, status, sistema, escopo)
VALUES (
    'Consultar estoque',
    'ESTOQUE_CONSULTAR',
    'Permite consultar saldos e movimentos do estabelecimento autorizado',
    0,
    TRUE,
    'ORGANIZACAO'
);

INSERT INTO permissao_abrangencia (id_permissao, tipo_abrangencia)
SELECT id, 'ESTABELECIMENTO'
FROM permissao
WHERE chave = 'ESTOQUE_CONSULTAR';
