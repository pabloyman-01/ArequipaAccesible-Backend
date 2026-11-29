package pe.arequipa.accesible.presentation;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import java.util.List;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import pe.arequipa.accesible.application.usecase.WhatsAppUseCase;
import pe.arequipa.accesible.domain.model.WhatsApp.Entrada;
import pe.arequipa.accesible.domain.model.WhatsApp.Tipo;
import pe.arequipa.accesible.infrastructure.persistence.JdbcWhatsAppStore;
import pe.arequipa.accesible.presentation.rest.WhatsAppController;
import pe.arequipa.accesible.presentation.rest.WhatsAppCuentaController;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class WhatsAppWebhookTest {
    private static final String WEBHOOK = "/api/whatsapp/webhook";
    private static final String VERIFY = "verify-token-para-pruebas-locales";
    private static final String SECRET = "app-secret-para-pruebas-locales";
    private final JdbcWhatsAppStore store = mock(JdbcWhatsAppStore.class);
    private final org.springframework.test.web.servlet.MockMvc mvc = MockMvcBuilders.standaloneSetup(
            new WhatsAppController(store, new ObjectMapper(), VERIFY, SECRET, "12345"),
            new WhatsAppCuentaController(mock(WhatsAppUseCase.class), "+51900000000")).build();

    @Test void exposesThePublicNumberWithoutTheMetaIdOrSecrets() throws Exception {
        mvc.perform(get("/api/whatsapp/codigo"))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(content().json("{\"habilitado\":true,\"numero\":\"51900000000\"}",
                        org.springframework.test.json.JsonCompareMode.STRICT));
    }

    @Test void verificationEchoesChallengeOnlyForTheConfiguredToken() throws Exception {
        mvc.perform(get(WEBHOOK).param("hub.mode", "subscribe").param("hub.verify_token", VERIFY)
                .param("hub.challenge", "010023"))
                .andExpect(status().isOk()).andExpect(content().string("010023"));
        mvc.perform(get(WEBHOOK).param("hub.mode", "subscribe").param("hub.verify_token", "wrong")
                .param("hub.challenge", "010023")).andExpect(status().isForbidden());
        verifyNoInteractions(store);
    }

    @Test void rejectsMissingOrModifiedSignaturesWithoutQueuing() throws Exception {
        String signed = payload("12345");
        mvc.perform(post(WEBHOOK).contentType(MediaType.APPLICATION_JSON).content(signed))
                .andExpect(status().isForbidden());
        mvc.perform(post(WEBHOOK).contentType(MediaType.APPLICATION_JSON)
                .header("X-Hub-Signature-256", firma(signed)).content(signed.replace("51900000001", "51900000002")))
                .andExpect(status().isForbidden());
        verifyNoInteractions(store);
    }

    @Test void queuesTextImageAndLocationFromTheSignedBusinessNumber() throws Exception {
        String body = payload("12345");
        mvc.perform(post(WEBHOOK).contentType(MediaType.APPLICATION_JSON).content(body)
                .header("X-Hub-Signature-256", firma(body))).andExpect(status().isOk());
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<Entrada>> captor = ArgumentCaptor.forClass(List.class);
        verify(store).almacenar(captor.capture());
        assertThat(captor.getValue()).extracting(Entrada::tipo).containsExactly(Tipo.CODIGO, Tipo.FOTO, Tipo.UBICACION);
        assertThat(captor.getValue().get(0).contenido()).matches("[0-9a-f]{64}");
        assertThat(captor.getValue().get(1).contenido()).isEqualTo("555");
        assertThat(captor.getValue().get(2).latitud()).isEqualByComparingTo("-16.4");
    }

    @Test void ignoresOtherPhoneIdsAndDeliveryStatusUpdates() throws Exception {
        String otro = payload("99999");
        mvc.perform(post(WEBHOOK).contentType(MediaType.APPLICATION_JSON).content(otro)
                .header("X-Hub-Signature-256", firma(otro))).andExpect(status().isOk());
        String soloEstado = payload("12345").replace("\"messages\": [", "\"statuses\": [");
        mvc.perform(post(WEBHOOK).contentType(MediaType.APPLICATION_JSON).content(soloEstado)
                .header("X-Hub-Signature-256", firma(soloEstado))).andExpect(status().isOk());
        verifyNoInteractions(store);
    }

    private static String firma(String cuerpo) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        return "sha256=" + HexFormat.of().formatHex(mac.doFinal(cuerpo.getBytes(StandardCharsets.UTF_8)));
    }

    private static String payload(String phoneId) {
        return """
                {"object":"whatsapp_business_account","entry":[{"changes":[{"field":"messages","value":{
                "messaging_product":"whatsapp","metadata":{"phone_number_id":"%s"},"messages": [
                  {"id":"wamid.texto","from":"51900000001","type":"text","text":{"body":"4b33ee05-b5a4-4fc1-8170-f3d2e64a36eb"}},
                  {"id":"wamid.foto","from":"51900000001","type":"image","image":{"id":"555"}},
                  {"id":"wamid.ubicacion","from":"51900000001","type":"location","location":{"latitude":-16.4,"longitude":-71.53}}
                ]}}]}]}
                """.formatted(phoneId);
    }
}
