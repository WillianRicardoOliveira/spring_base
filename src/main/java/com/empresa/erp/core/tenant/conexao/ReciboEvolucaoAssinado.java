package com.empresa.erp.core.tenant.conexao;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.PublicKey;
import java.security.Signature;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.Objects;

import com.empresa.erp.domain.plataforma.tenant.service.PosseManutencaoTenantRepository.IntencaoObservada;
import com.empresa.erp.domain.plataforma.tenant.service.PosseManutencaoTenantRepository.VerificadorRecibo;

/** Valida um atestado durável do observador autorizado da evolução, sem produzir efeitos. */
final class ReciboEvolucaoAssinado implements VerificadorRecibo {

    private final Path diretorio;
    private final PublicKey chave;
    private final java.util.function.Function<IntencaoObservada, String> observadorSegregado;

    ReciboEvolucaoAssinado(Path diretorio, PublicKey chave) {
        this(diretorio, chave, null);
    }

    ReciboEvolucaoAssinado(Path diretorio, PublicKey chave,
            java.util.function.Function<IntencaoObservada, String> observadorSegregado) {
        this.observadorSegregado = observadorSegregado;
        this.diretorio = Objects.requireNonNull(diretorio);
        this.chave = Objects.requireNonNull(chave);
    }

    @Override
    public String confirmar(IntencaoObservada intencao) {
        return confirmar(intencao, null, false);
    }

    @Override
    public boolean historicoAtualDisponivel() {
        return observadorSegregado != null;
    }

    @Override
    public String confirmarComHistoricoAtual(IntencaoObservada intencao) {
        return observadorSegregado == null ? null : confirmar(intencao, null, true);
    }

    String confirmarHistoricoObservado(IntencaoObservada intencao, String historicoObservado) {
        return digest(historicoObservado) ? confirmar(intencao, historicoObservado, false) : null;
    }

    private String confirmar(IntencaoObservada intencao, String historicoObservado, boolean reconferirHistorico) {
        if (intencao == null || intencao.chave() == null
                || intencao.chave().tenant() <= 0 || intencao.chave().operacao() <= 0
                || !"APLICACAO".equals(intencao.etapa()) || intencao.despacho() == null
                || intencao.geracao() <= 0 || intencao.revisaoDespacho() <= 0
                || !digest(intencao.digestRequisicao()) || !digest(intencao.atestadoDestino())) {
            return null;
        }
        String arquivo = intencao.despacho().toString();
        try {
            RegistroObservacaoProvisionamento.ArquivoProtegido.verificarDiretorioLeitura(diretorio);
            byte[] dados = RegistroObservacaoProvisionamento.ArquivoProtegido.lerProtegido(
                    diretorio.resolve(arquivo + ".receipt"), 512);
            byte[] assinatura = RegistroObservacaoProvisionamento.ArquivoProtegido.lerProtegido(
                    diretorio.resolve(arquivo + ".sig"), 64);
            if (assinatura.length != 64 || !conteudoCorresponde(intencao, dados, historicoObservado)) {
                return null;
            }
            Signature verificador = Signature.getInstance("Ed25519");
            verificador.initVerify(chave);
            verificador.update(dados);
            if (!verificador.verify(assinatura)) {
                return null;
            }
            if (reconferirHistorico) {
                String observado = observadorSegregado.apply(intencao);
                if (!digest(observado) || !conteudoCorresponde(intencao, dados, observado)) {
                    return null;
                }
            }
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(dados));
        } catch (IOException | GeneralSecurityException | RuntimeException falha) {
            return null;
        }
    }

    static boolean conteudoCorresponde(IntencaoObservada intencao, byte[] dados, String historicoObservado) {
        byte[] prefixo = prefixo(intencao);
        if (dados.length != prefixo.length + 64
                || !Arrays.equals(prefixo, 0, prefixo.length, dados, 0, prefixo.length)) {
            return false;
        }
        String historico = new String(dados, prefixo.length, 64, StandardCharsets.US_ASCII);
        return digest(historico) && (historicoObservado == null || historico.equals(historicoObservado));
    }

    static byte[] prefixo(IntencaoObservada intencao) {
        // A revisão atual pode mudar na recuperação. A assinatura fixa a revisão do despacho original.
        return String.join("\n", "dpt-evolucao-recibo-v1", "FLYWAY_VALIDADO",
                Long.toString(intencao.chave().tenant()), Long.toString(intencao.chave().operacao()),
                intencao.despacho().toString(), Long.toString(intencao.revisaoDespacho()),
                Long.toString(intencao.geracao()), intencao.etapa(), intencao.digestRequisicao(),
                intencao.atestadoDestino(), "").getBytes(StandardCharsets.US_ASCII);
    }

    private static boolean digest(String valor) {
        return valor != null && valor.matches("[0-9a-f]{64}");
    }
}
