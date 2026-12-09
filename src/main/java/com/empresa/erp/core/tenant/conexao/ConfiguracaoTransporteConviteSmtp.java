package com.empresa.erp.core.tenant.conexao;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import org.springframework.context.annotation.Bean;
import org.springframework.core.env.Environment;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.JavaMailSenderImpl;

import jakarta.mail.Address;
import jakarta.mail.Message;
import jakarta.mail.MessagingException;
import jakarta.mail.SendFailedException;
import jakarta.mail.Session;
import jakarta.mail.Transport;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;

/** Importação explícita. Reusa o servidor e as credenciais SMTP da plataforma. */
public class ConfiguracaoTransporteConviteSmtp {

    @Bean
    EntregaConviteProvisionamentoPort entregaConviteProvisionamentoSmtp(JavaMailSender mail,
            Environment ambiente) {
        try {
            if (!(mail instanceof JavaMailSenderImpl sender) || sender.getHost() == null
                    || sender.getHost().isBlank() || sender.getPort() <= 0
                    || sender.getUsername() == null || sender.getUsername().isBlank()
                    || sender.getPassword() == null || sender.getPassword().isBlank()) {
                throw invalida();
            }
            URI pagina = URI.create(ambiente.getRequiredProperty("app.tenant.provisionamento.convite.url-onboarding"));
            if (!"https".equalsIgnoreCase(pagina.getScheme()) || pagina.getHost() == null || pagina.getUserInfo() != null
                    || pagina.getRawQuery() != null || pagina.getRawFragment() != null) {
                throw invalida();
            }
            InternetAddress de = destinatario(ambiente.getRequiredProperty("app.convite-organizacao.remetente"));
            int limite = ambiente.getRequiredProperty("app.tenant.provisionamento.convite.smtp-timeout-ms", Integer.class);
            if (limite <= 0) {
                throw invalida();
            }
            boolean somenteSintetico = ambiente.getProperty(
                    "app.tenant.provisionamento.convite.somente-destinatario-sintetico", Boolean.class, false);
            return (chave, operacao, subdominio, email, organizacao, token, expiraUtc, prazo) ->
                    somenteSintetico && (email == null || !email.matches("[a-z0-9-]+@onboarding[.]invalid"))
                    ? EntregaConviteProvisionamentoPort.Resultado.RECUSADO :
                    entregar(sender, de, pagina, limite, chave, operacao, subdominio, email, organizacao, token, expiraUtc, prazo);
        } catch (MessagingException | RuntimeException falha) {
            throw invalida();
        }
    }

    private static EntregaConviteProvisionamentoPort.Resultado entregar(JavaMailSenderImpl sender, InternetAddress de,
            URI pagina, int limite, UUID chave, long operacao, String subdominio, String email, String organizacao,
            String token, LocalDateTime expiraUtc, long prazo) {
        if (chave == null || operacao <= 0 || subdominio == null || !subdominio.matches("[a-z0-9-]{1,63}")
                || token == null || !token.matches("[A-Za-z0-9_-]{43}") || organizacao == null || expiraUtc == null
                || !expiraUtc.isAfter(LocalDateTime.now(ZoneOffset.UTC)) || prazo <= 0) {
            return EntregaConviteProvisionamentoPort.Resultado.RECUSADO;
        }
        int tempo = (int) Math.min(prazo, limite);
        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(tempo);
        Properties propriedades = new Properties();
        propriedades.setProperty("mail.smtp.auth", "true");
        propriedades.setProperty("mail.smtp.starttls.enable", "true");
        propriedades.setProperty("mail.smtp.starttls.required", "true");
        propriedades.setProperty("mail.smtp.ssl.checkserveridentity", "true");
        propriedades.setProperty("mail.smtp.quitwait", "false");
        propriedades.setProperty("mail.smtp.sendpartial", "false");
        propriedades.setProperty("mail.debug", "false");
        for (String timeout : new String[]{"connectiontimeout", "timeout", "writetimeout"}) {
            propriedades.setProperty("mail.smtp." + timeout, Integer.toString(tempo));
        }
        Transport transporte = null;
        boolean abriuDespacho = false;
        try {
            InternetAddress destino = destinatario(email);
            Session sessao = Session.getInstance(propriedades);
            var mensagem = new MimeMessage(sessao);
            mensagem.setFrom(de);
            mensagem.setRecipient(Message.RecipientType.TO, destino);
            mensagem.setSubject("Convite inicial para administrar uma organizacao", StandardCharsets.UTF_8.name());
            mensagem.setHeader("X-ERP-Onboarding-Delivery", chave.toString());
            String link = pagina.toASCIIString() + "#fluxo=onboarding&operacao=" + operacao
                    + "&subdominio=" + subdominio + "&token=" + token;
            mensagem.setText(("Voce foi convidado para administrar %s.\n\nAcesse %s\n\n"
                    + "Valido ate %s UTC. Se nao esperava este convite, ignore esta mensagem.")
                    .formatted(organizacao, link, expiraUtc), StandardCharsets.UTF_8.name());
            mensagem.saveChanges();
            transporte = sessao.getTransport("smtp");
            if (Thread.currentThread().isInterrupted() || deadline - System.nanoTime() <= 0) {
                return EntregaConviteProvisionamentoPort.Resultado.RECUSADO;
            }
            transporte.connect(sender.getHost(), sender.getPort(), sender.getUsername(), sender.getPassword());
            if (Thread.currentThread().isInterrupted() || deadline - System.nanoTime() <= 0
                    || !expiraUtc.isAfter(LocalDateTime.now(ZoneOffset.UTC))) {
                return EntregaConviteProvisionamentoPort.Resultado.RECUSADO;
            }
            abriuDespacho = true;
            transporte.sendMessage(mensagem, new Address[]{destino});
            // A resposta positiva significa aceitação pelo relay SMTP.
            return EntregaConviteProvisionamentoPort.Resultado.CONFIRMADO;
        } catch (SendFailedException falha) {
            if (falha.getInvalidAddresses() != null && falha.getInvalidAddresses().length == 1
                    && (falha.getValidSentAddresses() == null || falha.getValidSentAddresses().length == 0)) {
                return EntregaConviteProvisionamentoPort.Resultado.RECUSADO;
            }
            return abriuDespacho ? EntregaConviteProvisionamentoPort.Resultado.INDETERMINADO
                    : EntregaConviteProvisionamentoPort.Resultado.RECUSADO;
        } catch (MessagingException | RuntimeException falha) {
            return abriuDespacho ? EntregaConviteProvisionamentoPort.Resultado.INDETERMINADO
                    : EntregaConviteProvisionamentoPort.Resultado.RECUSADO;
        } finally {
            if (transporte != null) {
                try {
                    transporte.close();
                } catch (MessagingException | RuntimeException falhaSecundaria) {
                    // A falha de fechamento não modifica o resultado de DATA.
                }
            }
        }
    }

    private static InternetAddress destinatario(String email) throws MessagingException {
        if (email == null || email.indexOf('\r') >= 0 || email.indexOf('\n') >= 0) {
            throw invalida();
        }
        InternetAddress[] enderecos = InternetAddress.parse(email, true);
        if (enderecos.length != 1 || enderecos[0].isGroup() || !email.equals(enderecos[0].getAddress())) {
            throw invalida();
        }
        enderecos[0].validate();
        return enderecos[0];
    }

    private static IllegalStateException invalida() {
        return new IllegalStateException("Configuracao SMTP de onboarding invalida.");
    }
}
