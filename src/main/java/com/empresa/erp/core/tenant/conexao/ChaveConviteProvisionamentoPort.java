package com.empresa.erp.core.tenant.conexao;

import java.util.Optional;

import javax.crypto.SecretKey;

/** Chaves externas e exclusivas para o conteúdo de envio de convites de provisionamento. */
public interface ChaveConviteProvisionamentoPort {

    Chave vigente();

    Optional<SecretKey> autorizada(String versao);

    record Chave(String versao, SecretKey material) {
        public Chave {
            if (versao == null || !versao.matches("[A-Za-z0-9._-]{1,100}")
                    || material == null || !"AES".equals(material.getAlgorithm())) {
                throw new IllegalArgumentException("Chave de convite invalida.");
            }
        }

        @Override
        public String toString() {
            return "ChaveConvite[conteudo=REDACTED]";
        }
    }
}
