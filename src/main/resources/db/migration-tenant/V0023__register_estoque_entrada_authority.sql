INSERT INTO permissao (nome, chave, descricao, status, sistema, escopo)
VALUES (
    'Registrar entrada de estoque',
    'ESTOQUE_ENTRADA_REGISTRAR',
    'Permite registrar entrada de estoque no estabelecimento autorizado',
    0,
    TRUE,
    'ORGANIZACAO'
);

INSERT INTO permissao_abrangencia (id_permissao, tipo_abrangencia)
SELECT id, 'ESTABELECIMENTO'
FROM permissao
WHERE chave = 'ESTOQUE_ENTRADA_REGISTRAR';
