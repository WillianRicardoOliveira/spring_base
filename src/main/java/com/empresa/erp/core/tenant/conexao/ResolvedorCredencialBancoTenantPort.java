package com.empresa.erp.core.tenant.conexao;

import java.util.Optional;

/**
 * Define a recuperação e a confirmação interna das credenciais operacionais
 * de um tenant.
 *
 * <p>O contrato não depende do fornecedor do gerenciador de segredos. A
 * referência recebida é opaca e deve vir exclusivamente dos metadados centrais
 * já validados. A versão da credencial é opaca, não secreta e fornecida pela
 * fonte confiável. Falhas não autorizam credenciais padrão nem a seleção de
 * outro tenant ou banco.</p>

 * <p>Em homologação e produção, o adaptador deve obter acesso à fonte por
 * identidade de workload e verificar a identidade do serviço remoto.
 * A autorização deve ser consultada para a combinação exata de referência
 * e versão, sem cache, e com prazo total finito que inclua as retentativas.
 * A confirmação de autorização não deve ler o conteúdo do segredo.
 * Novas conexões usam a versão vigente. Durante rotação, uma versão anterior
 * só permanece elegível enquanto a fonte a autorizar explicitamente.
 * A identidade do consumidor não deve possuir privilégios para publicar
 * versões, alterar autorizações ou ler referências fora de seu escopo.</p>
 */
public interface ResolvedorCredencialBancoTenantPort {

    /**
     * Recupera a credencial operacional vigente para a referência informada.
     *
     * @param referenciaSegredo - Referência opaca obtida dos metadados centrais.
     * @return Credencial vigente, incluindo o identificador opaco de sua
     *         versão, ou {@code Optional} vazio se a referência for inválida,
     *         inexistente ou revogada.
     * @throws IllegalStateException Se a fonte confiável estiver indisponível;
     *         a mensagem não deve conter referência, credencial, versão ou
     *         detalhe do fornecedor.
     */
    Optional<CredencialBancoTenant> resolver(String referenciaSegredo);

    /**
     * Confirma se a versão específica da credencial ainda está autorizada para
     * uso pelo tenant, inclusive durante uma sobreposição de rotação
     * explicitamente permitida.
     *
     * <p>Retornar {@code true} significa que a fonte confiável confirmou a
     * autorização operacional daquela geração. A mera existência ou
     * recuperabilidade da versão não é confirmação suficiente.</p>
     *
     * <p>A implementação deve usar limites de tempo finitos. Se não puder
     * concluir a confirmação, deve falhar sem expor dados sensíveis; o
     * gerenciador tratará a falha como ausência de autorização.</p>
     *
     * @param referenciaSegredo - Referência opaca obtida dos metadados centrais.
     * @param identificadorVersao - Identificador opaco fornecido junto à
     *        credencial vigente.
     * @return {@code true} somente se essa versão estiver autorizada; falso se
     *         estiver revogada ou não autorizada.
     * @throws IllegalStateException Se a confirmação não puder ser concluída;
     *         a mensagem não deve conter referência, credencial, versão ou
     *         detalhe do fornecedor.
     */
    boolean confirmarAutorizacao(
            String referenciaSegredo,
            String identificadorVersao
    );
}
