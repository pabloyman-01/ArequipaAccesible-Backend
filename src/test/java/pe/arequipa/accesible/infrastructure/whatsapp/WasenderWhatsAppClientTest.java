package pe.arequipa.accesible.infrastructure.whatsapp;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import pe.arequipa.accesible.domain.model.ReporteException;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class WasenderWhatsAppClientTest {
    private static final String MEDIA_KEY = "ERERERERERERERERERERERERERERERERERERERERERE=";
    // Vector producido con HKDF, AES y HMAC de Node, independiente del cliente Java.
    private static final byte[] CIFRADO = Base64.getDecoder().decode("6MNXHVoVGzOSHV03ufaFlPBBbdQnDTGcsuL14B4w291+NoTc2z6m0Bo0");
    private final HttpClient http = mock(HttpClient.class);
    private final ObjectMapper json = new ObjectMapper();
    private final WasenderWhatsAppClient client = new WasenderWhatsAppClient(http, json, "test-session-key");

    @Test void downloadsEncryptedMediaWithoutSendingTheSessionKey() throws Exception {
        var respuesta = respuesta(CIFRADO);
        when(http.<byte[]>send(any(), any())).thenReturn(respuesta);
        var referencia = json.writeValueAsString(new WasenderFoto("https://mmg.whatsapp.net/v/t62/test.enc",
                MEDIA_KEY, "image/jpeg", 20));
        var foto = client.foto(referencia);
        assertThat(foto.mimeType()).isEqualTo("image/jpeg");
        assertThat(foto.contenido()).isEqualTo("fotografia de prueba".getBytes(StandardCharsets.UTF_8));
        var solicitud = ArgumentCaptor.forClass(HttpRequest.class);
        verify(http).send(solicitud.capture(), any());
        assertThat(solicitud.getValue().headers().firstValue("Authorization")).isEmpty();
        assertThat(solicitud.getValue().uri().getHost()).isEqualTo("mmg.whatsapp.net");
    }

    @Test void rejectsATamperedImageAndAnUntrustedMediaOrigin() throws Exception {
        var modificado = CIFRADO.clone();
        modificado[0] ^= 1;
        assertThatThrownBy(() -> WasenderWhatsAppClient.descifrar(modificado, Base64.getDecoder().decode(MEDIA_KEY)))
                .isInstanceOf(ReporteException.class).hasMessage("FOTO_INVALIDA");
        var referencia = json.writeValueAsString(new WasenderFoto("https://mmg.whatsapp.net.example.test/image",
                MEDIA_KEY, "image/jpeg", 20));
        assertThatThrownBy(() -> client.foto(referencia)).isInstanceOf(ReporteException.class).hasMessage("FOTO_INVALIDA");
        verifyNoInteractions(http);
    }

    @Test void sendsOnlyToTheConfiguredProviderEndpoint() throws Exception {
        var respuesta = respuesta("""
                {"success":true,"data":{"msgId":100000,"status":"in_progress"}}
                """.getBytes(StandardCharsets.UTF_8));
        when(http.<byte[]>send(any(), any())).thenReturn(respuesta);
        client.responder("51900000001", "Reporte recibido");
        var solicitud = ArgumentCaptor.forClass(HttpRequest.class);
        verify(http).send(solicitud.capture(), any());
        assertThat(solicitud.getValue().uri().toString()).isEqualTo("https://www.wasenderapi.com/api/send-message");
        assertThat(solicitud.getValue().method()).isEqualTo("POST");
        assertThat(solicitud.getValue().headers().firstValue("Authorization")).contains("Bearer test-session-key");
    }

    @SuppressWarnings("unchecked")
    private static HttpResponse<byte[]> respuesta(byte[] cuerpo) {
        HttpResponse<byte[]> respuesta = mock(HttpResponse.class);
        when(respuesta.statusCode()).thenReturn(200);
        when(respuesta.body()).thenReturn(cuerpo);
        return respuesta;
    }
}
