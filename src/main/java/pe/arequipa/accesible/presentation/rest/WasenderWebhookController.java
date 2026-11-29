package pe.arequipa.accesible.presentation.rest;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;
import pe.arequipa.accesible.application.usecase.WhatsAppUseCase;
import pe.arequipa.accesible.domain.model.WhatsApp.Entrada;
import pe.arequipa.accesible.domain.model.WhatsApp.Tipo;
import pe.arequipa.accesible.infrastructure.persistence.JdbcWhatsAppStore;
import pe.arequipa.accesible.infrastructure.whatsapp.WasenderFoto;

@RestController
@ConditionalOnProperty(name = "app.whatsapp.habilitado", havingValue = "true")
@ConditionalOnProperty(name = "app.whatsapp.proveedor", havingValue = "wasender")
public class WasenderWebhookController {
    private static final int MAX_WEBHOOK_BYTES = 512 * 1024;
    private final JdbcWhatsAppStore store;
    private final ObjectMapper json;
    private final byte[] secreto;

    public WasenderWebhookController(JdbcWhatsAppStore store, ObjectMapper json,
            @Value("${app.whatsapp.wasender.webhook-secret}") String secreto) {
        if (!secreto.matches("[!-~]{16,256}")) {
            throw new IllegalArgumentException("Configura el secreto del webhook de WasenderAPI.");
        }
        this.store = store;
        this.json = json;
        this.secreto = secreto.getBytes(StandardCharsets.UTF_8);
    }

    @PostMapping(value = "/api/whatsapp/wasender/webhook", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Void> recibir(HttpServletRequest peticion,
            @RequestHeader(value = "X-Webhook-Signature", required = false) String firma) throws IOException {
        if (firma == null || firma.length() > 256
                || !MessageDigest.isEqual(secreto, firma.getBytes(StandardCharsets.UTF_8))) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        }
        var cuerpo = peticion.getInputStream().readNBytes(MAX_WEBHOOK_BYTES + 1);
        if (cuerpo.length > MAX_WEBHOOK_BYTES) return ResponseEntity.status(HttpStatus.PAYLOAD_TOO_LARGE).build();
        JsonNode evento;
        try {
            evento = json.readTree(cuerpo);
        } catch (IOException e) {
            return ResponseEntity.badRequest().build();
        }
        if (evento != null) procesar(evento);
        return ResponseEntity.ok().build();
    }

    private void procesar(JsonNode evento) throws IOException {
        var tipoEvento = evento.path("event").asText();
        if (!tipoEvento.equals("messages-personal.received") && !tipoEvento.equals("messages.received")) return;
        var datos = evento.path("data").path("messages");
        var clave = datos.path("key");
        String id = clave.path("id").asText();
        String remitente = clave.path("cleanedSenderPn").asText();
        String chat = clave.path("remoteJid").asText();
        if (!clave.path("fromMe").isBoolean() || clave.path("fromMe").asBoolean()
                || !chat.matches("[0-9]+(?::[0-9]+)?@(s\\.whatsapp\\.net|lid|c\\.us)")
                || !id.matches("[A-Za-z0-9_.:/+=-]{1,246}") || !remitente.matches("[1-9][0-9]{6,14}")) return;
        id = "wasender:" + id;
        var mensaje = datos.path("message");
        var imagen = mensaje.path("imageMessage");
        var ubicacion = mensaje.path("locationMessage");
        if (imagen.isObject()) {
            var foto = WasenderFoto.desde(imagen);
            store.almacenarPrivado(new Entrada(id, remitente, Tipo.FOTO,
                    foto.valida() ? json.writeValueAsString(foto) : null, null, null), false);
        } else if (ubicacion.isObject()) {
            store.almacenarPrivado(new Entrada(id, remitente, Tipo.UBICACION, null,
                    coordenada(ubicacion.path("degreesLatitude")), coordenada(ubicacion.path("degreesLongitude"))), false);
        } else {
            String texto = datos.path("messageBody").asText().strip();
            boolean inicio = texto.equalsIgnoreCase("REPORTAR");
            if (texto.regionMatches(true, 0, "REPORTAR ", 0, 9)) {
                inicio = true;
                texto = texto.substring(9).strip();
            }
            store.almacenarPrivado(WhatsAppUseCase.entradaTexto(id, remitente, texto), inicio);
        }
    }

    private static BigDecimal coordenada(JsonNode nodo) {
        return nodo.isNumber() && Double.isFinite(nodo.asDouble()) ? BigDecimal.valueOf(nodo.asDouble()) : null;
    }
}
