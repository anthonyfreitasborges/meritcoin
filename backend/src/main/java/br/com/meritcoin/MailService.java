package br.com.meritcoin;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Service;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Map;

interface EnvioDeEmail {
    void enviar(String remetente, String destinatario, String assunto, String corpo) throws Exception;
}

class EnvioSmtp implements EnvioDeEmail {
    private final JavaMailSender smtp;
    EnvioSmtp(JavaMailSender smtp) { this.smtp=smtp; }
    @Override public void enviar(String remetente, String destinatario, String assunto, String corpo) {
        SimpleMailMessage message=new SimpleMailMessage();
        message.setFrom(remetente); message.setTo(destinatario); message.setSubject(assunto); message.setText(corpo);
        smtp.send(message);
    }
}

class EnvioBrevo implements EnvioDeEmail {
    private final ObjectMapper json;
    private final String chave;
    private final HttpClient http=HttpClient.newHttpClient();
    EnvioBrevo(ObjectMapper json, String chave) { this.json=json; this.chave=chave; }
    @Override public void enviar(String remetente, String destinatario, String assunto, String corpo) throws Exception {
        String payload=json.writeValueAsString(Map.of("sender",Map.of("email",remetente),"to",new Object[]{Map.of("email",destinatario)},"subject",assunto,"textContent",corpo));
        HttpRequest request=HttpRequest.newBuilder(URI.create("https://api.brevo.com/v3/smtp/email"))
            .header("api-key",chave).header("Content-Type","application/json")
            .POST(HttpRequest.BodyPublishers.ofString(payload)).build();
        HttpResponse<String> response=http.send(request,HttpResponse.BodyHandlers.ofString());
        if(response.statusCode()<200 || response.statusCode()>=300) throw new IllegalStateException("Serviço de email recusou o envio (HTTP "+response.statusCode()+").");
    }
}

@Service
class MailService {
    private final EnvioDeEmail envio;
    private final String from;
    MailService(JavaMailSender smtp, ObjectMapper json, @Value("${app.mail.brevo-key:}") String brevoKey, @Value("${app.mail.from:}") String from) {
        this.from=from;
        this.envio=brevoKey==null || brevoKey.isBlank() ? new EnvioSmtp(smtp) : new EnvioBrevo(json, brevoKey);
    }

    void send(String to, String subject, String body) {
        if(from==null || from.isBlank()) throw new IllegalStateException("Configure MAIL_FROM para enviar emails.");
        try {
            envio.enviar(from, to, subject, body);
        } catch(InterruptedException ex) {
            Thread.currentThread().interrupt(); throw new IllegalStateException("Envio de email interrompido.",ex);
        } catch(Exception ex) { throw new IllegalStateException("Falha ao enviar email para "+to+": "+ex.getMessage(),ex); }
    }
}
