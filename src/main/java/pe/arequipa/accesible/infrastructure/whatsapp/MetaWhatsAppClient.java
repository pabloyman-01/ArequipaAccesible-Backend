package pe.arequipa.accesible.infrastructure.whatsapp;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;
import pe.arequipa.accesible.application.usecase.ReportesUseCase.FotoContenido;
import pe.arequipa.accesible.domain.model.ImagenValidada;
import pe.arequipa.accesible.domain.model.ReporteException;
import pe.arequipa.accesible.infrastructure.http.CuerpoHttpLimitado;
import static pe.arequipa.accesible.domain.model.ReporteException.Motivo.*;

public final class MetaWhatsAppClient implements WhatsAppMensajeria {
    private final HttpClient http;
    private final ObjectMapper json;
    private final URI api;
    private final String phoneId;
    private final String token;

    public MetaWhatsAppClient(HttpClient http, ObjectMapper json, String version, String phoneId, String token) {
        this.http = http;
        this.json = json;
        this.api = URI.create("https://graph.facebook.com/" + version + "/");
        this.phoneId = phoneId;
        this.token = token;
    }

    @Override public FotoContenido foto(String mediaId) {
        if (mediaId == null || !mediaId.matches("[0-9]{1,30}")) throw new ReporteException(FOTO_INVALIDA);
        var metadata = enviar(peticion(api.resolve(mediaId + "?phone_number_id=" + phoneId)).GET().build(), 64 * 1024);
        if (metadata.statusCode() == 404 || metadata.statusCode() == 410) throw new ReporteException(FOTO_INVALIDA);
        var media = objeto(metadata);
        var mime = media.path("mime_type").asText();
        if (!mime.equals("image/jpeg") && !mime.equals("image/png")) throw new ReporteException(FOTO_INVALIDA);
        if (media.path("file_size").asLong(-1) > ImagenValidada.MAX_BYTES) throw new ReporteException(FOTO_GRANDE);

        URI url;
        try {
            url = URI.create(media.path("url").asText());
        } catch (IllegalArgumentException e) {
            throw new ReporteException(STORAGE_NO_DISPONIBLE);
        }
        if (!esUrlDeMeta(url)) throw new ReporteException(STORAGE_NO_DISPONIBLE);
        var respuesta = enviar(peticion(url).GET().build(), ImagenValidada.MAX_BYTES);
        if (respuesta.statusCode() == 404 || respuesta.statusCode() == 410) throw new ReporteException(FOTO_INVALIDA);
        verificarRespuesta(respuesta);
        return new FotoContenido(mime, respuesta.body());
    }

    @Override public void responder(String destinatario, String texto) {
        if (!destinatario.matches("[1-9][0-9]{6,14}") || texto.length() > 4096) {
            throw new ReporteException(STORAGE_NO_DISPONIBLE);
        }
        try {
            var cuerpo = json.writeValueAsBytes(Map.of("messaging_product", "whatsapp", "to", destinatario,
                    "type", "text", "text", Map.of("body", texto, "preview_url", false)));
            var respuesta = enviar(peticion(api.resolve(phoneId + "/messages"))
                    .header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofByteArray(cuerpo)).build(),
                    64 * 1024);
            if (objeto(respuesta).path("messages").path(0).path("id").asText().isBlank()) {
                throw new ReporteException(STORAGE_NO_DISPONIBLE);
            }
        } catch (IOException e) {
            throw new ReporteException(STORAGE_NO_DISPONIBLE);
        }
    }

    static boolean esUrlDeMeta(URI url) {
        return "https".equalsIgnoreCase(url.getScheme()) && url.getUserInfo() == null
                && (url.getPort() == -1 || url.getPort() == 443) && url.getFragment() == null
                && ("lookaside.fbsbx.com".equalsIgnoreCase(url.getHost())
                    || "lookaside.facebook.com".equalsIgnoreCase(url.getHost()));
    }

    private HttpRequest.Builder peticion(URI uri) {
        return HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(8)).header("Authorization", "Bearer " + token);
    }

    private HttpResponse<byte[]> enviar(HttpRequest solicitud, int maximo) {
        try {
            return http.send(solicitud, info -> new CuerpoHttpLimitado(maximo));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ReporteException(STORAGE_NO_DISPONIBLE);
        } catch (IOException e) {
            if (maximo == ImagenValidada.MAX_BYTES && (e instanceof CuerpoHttpLimitado.LimiteExcedido
                    || e.getCause() instanceof CuerpoHttpLimitado.LimiteExcedido)) throw new ReporteException(FOTO_GRANDE);
            throw new ReporteException(STORAGE_NO_DISPONIBLE);
        }
    }

    private static void verificarRespuesta(HttpResponse<?> respuesta) {
        if (respuesta.statusCode() < 200 || respuesta.statusCode() >= 300) throw new ReporteException(STORAGE_NO_DISPONIBLE);
    }

    private JsonNode objeto(HttpResponse<byte[]> respuesta) {
        verificarRespuesta(respuesta);
        try {
            var contenido = json.readTree(respuesta.body());
            if (contenido == null || !contenido.isObject()) throw new ReporteException(STORAGE_NO_DISPONIBLE);
            return contenido;
        } catch (IOException e) {
            throw new ReporteException(STORAGE_NO_DISPONIBLE);
        }
    }
}
