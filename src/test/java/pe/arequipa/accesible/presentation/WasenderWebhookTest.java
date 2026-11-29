package pe.arequipa.accesible.presentation;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import pe.arequipa.accesible.domain.model.WhatsApp.Entrada;
import pe.arequipa.accesible.domain.model.WhatsApp.Tipo;
import pe.arequipa.accesible.infrastructure.persistence.JdbcWhatsAppStore;
import pe.arequipa.accesible.presentation.rest.WasenderWebhookController;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class WasenderWebhookTest {
    private static final String WEBHOOK = "/api/whatsapp/wasender/webhook";
    private static final String SECRET = "webhook-secret-para-pruebas-locales";
    private final JdbcWhatsAppStore store = mock(JdbcWhatsAppStore.class);
    private final ObjectMapper json = new ObjectMapper();
    private final org.springframework.test.web.servlet.MockMvc mvc = MockMvcBuilders.standaloneSetup(
            new WasenderWebhookController(store, json, SECRET)).build();

    @Test void rejectsAnUntrustedWebhookBeforeProcessing() throws Exception {
        mvc.perform(post(WEBHOOK).contentType(MediaType.APPLICATION_JSON).content("{}")
                .header("X-Webhook-Signature", "incorrecto")).andExpect(status().isForbidden());
        mvc.perform(post(WEBHOOK).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isForbidden());
        verifyNoInteractions(store);
    }

    @Test void hashesTheOneTimeCodeAndRecognizesExplicitOptIn() throws Exception {
        var codigo = UUID.randomUUID().toString();
        enviar(evento("123456@lid", false, "REPORTAR " + codigo, "{}"));
        var entrada = ArgumentCaptor.forClass(Entrada.class);
        verify(store).almacenarPrivado(entrada.capture(), eq(true));
        assertThat(entrada.getValue().tipo()).isEqualTo(Tipo.CODIGO);
        assertThat(entrada.getValue().contenido()).matches("[0-9a-f]{64}").isNotEqualTo(codigo);
        assertThat(entrada.getValue().remitente()).isEqualTo("51900000001");
        assertThat(entrada.getValue().id()).isEqualTo("wasender:3EB0INV123");
    }

    @Test void ignoresGroupsAndMessagesSentByTheLinkedPhone() throws Exception {
        enviar(evento("123456@g.us", false, "REPORTAR", "{}"));
        enviar(evento("123456@s.whatsapp.net", true, "REPORTAR", "{}"));
        verifyNoInteractions(store);
    }

    @Test void normalizesLocationAndEncryptedImageForAnActiveConversation() throws Exception {
        enviar(evento("123456@s.whatsapp.net", false, "", """
                {"locationMessage":{"degreesLatitude":-16.4,"degreesLongitude":-71.53}}
                """));
        enviar(evento("123456@s.whatsapp.net", false, "", """
                {"imageMessage":{"url":"https://mmg.whatsapp.net/v/t62/test.enc",
                    "mediaKey":"ERERERERERERERERERERERERERERERERERERERERERE=",
                    "mimetype":"image/jpeg","fileLength":"2000"}}
                """));
        var entradas = ArgumentCaptor.forClass(Entrada.class);
        verify(store, times(2)).almacenarPrivado(entradas.capture(), eq(false));
        assertThat(entradas.getAllValues().getFirst().latitud()).isEqualByComparingTo("-16.4");
        assertThat(entradas.getAllValues().getFirst().longitud()).isEqualByComparingTo("-71.53");
        var foto = entradas.getAllValues().getLast();
        assertThat(foto.tipo()).isEqualTo(Tipo.FOTO);
        assertThat(json.readTree(foto.contenido()).path("url").asText()).isEqualTo("https://mmg.whatsapp.net/v/t62/test.enc");
    }

    private void enviar(String contenido) throws Exception {
        mvc.perform(post(WEBHOOK).contentType(MediaType.APPLICATION_JSON).content(contenido)
                .header("X-Webhook-Signature", SECRET)).andExpect(status().isOk());
    }

    private static String evento(String chat, boolean propio, String texto, String mensaje) {
        return """
                {"event":"messages-personal.received","data":{"messages":{
                  "key":{"id":"3EB0INV123","fromMe":%s,"remoteJid":"%s","cleanedSenderPn":"51900000001"},
                  "messageBody":"%s","message":%s
                }}}
                """.formatted(propio, chat, texto, mensaje);
    }
}
