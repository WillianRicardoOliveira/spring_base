package com.empresa.erp.core.tenant.conexao;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.Optional;
import java.util.UUID;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.context.annotation.Profile;

/** Transporte opt-in para testes locais. Não registra nem envia mensagens. */
@TestConfiguration(proxyBeanMethods = false)
@Profile("test")
class CapturaConviteOnboardingP03 {

    @Bean
    @Primary
    Caixa caixaConviteP03() {
        return new Caixa();
    }

    static final class Caixa implements EntregaConviteProvisionamentoPort {

        private final HashMap<Long, Convite> convites = new HashMap<>();

        @Override
        public synchronized Resultado entregar(UUID chave, long operacao, String subdominio,
                String email, String organizacao, String token, LocalDateTime expiraUtc, long prazo) {
            var agora = LocalDateTime.now(ZoneOffset.UTC);
            if (chave == null || operacao <= 0 || subdominio == null || !subdominio.matches("[a-z0-9-]{1,63}")
                    || email == null || !email.matches("administrador-[ab]@onboarding[.]invalid")
                    || token == null || !token.matches("[A-Za-z0-9_-]{43}")
                    || expiraUtc == null || !expiraUtc.isAfter(agora) || prazo <= 0) {
                return Resultado.RECUSADO;
            }
            var convite = new Convite(chave, subdominio, email, token, expiraUtc);
            var anterior = convites.get(operacao);
            if (anterior != null) {
                return anterior.equals(convite) ? Resultado.CONFIRMADO : Resultado.RECUSADO;
            }
            if (convites.size() >= 2 || convites.values().stream()
                    .anyMatch(registro -> registro.chave().equals(chave) || registro.email().equals(email))) {
                return Resultado.RECUSADO;
            }
            convites.put(operacao, convite);
            return Resultado.CONFIRMADO;
        }

        synchronized Optional<String> token(long operacao, UUID chave, String subdominio, String email) {
            return Optional.ofNullable(convites.get(operacao))
                    .filter(convite -> convite.chave().equals(chave) && convite.subdominio().equals(subdominio)
                            && convite.email().equals(email)
                            && convite.expiraUtc().isAfter(LocalDateTime.now(ZoneOffset.UTC)))
                    .map(Convite::token);
        }

        synchronized void limpar() {
            convites.clear();
        }
    }

    private record Convite(UUID chave, String subdominio, String email, String token, LocalDateTime expiraUtc) {
        @Override
        public String toString() {
            return "Convite[conteudo=REDACTED]";
        }
    }
}

