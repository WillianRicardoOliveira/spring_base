INSERT INTO permissao (nome, chave, descricao, status, sistema, escopo)
VALUES (
    'Registrar saida de estoque',
    'ESTOQUE_SAIDA_REGISTRAR',
    'Permite registrar saida de estoque no estabelecimento autorizado',
    0,
    TRUE,
    'ORGANIZACAO'
);

INSERT INTO permissao_abrangencia (id_permissao, tipo_abrangencia)
SELECT id, 'ESTABELECIMENTO'
FROM permissao
WHERE chave = 'ESTOQUE_SAIDA_REGISTRAR';
