package pe.arequipa.accesible.presentation.rest;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import pe.arequipa.accesible.application.usecase.WhatsAppUseCase;
import pe.arequipa.accesible.domain.model.WhatsApp.Entrada;
import pe.arequipa.accesible.domain.model.WhatsApp.Tipo;
import pe.arequipa.accesible.infrastructure.persistence.JdbcWhatsAppStore;

@RestController
@RequestMapping("/api/whatsapp")
@ConditionalOnProperty(name = "app.whatsapp.habilitado", havingValue = "true")
public class WhatsAppController {
    private static final int MAX_WEBHOOK_BYTES = 512 * 1024;
    private final WhatsAppUseCase bot;
    private final JdbcWhatsAppStore store;
    private final ObjectMapper json;
    private final byte[] verifyToken;
    private final byte[] appSecret;
    private final String phoneId;
    private final String numero;

    public WhatsAppController(WhatsAppUseCase bot, JdbcWhatsAppStore store, ObjectMapper json,
            @Value("${app.whatsapp.verify-token}") String verifyToken,
            @Value("${app.whatsapp.app-secret}") String appSecret,
            @Value("${app.whatsapp.phone-number-id}") String phoneId,
            @Value("${app.whatsapp.public-number:}") String numero) {
        if (!verifyToken.matches("[!-~]{24,128}") || !appSecret.matches("[!-~]{24,128}")) {
            throw new IllegalArgumentException("Configura el token de verificación y el App Secret de WhatsApp.");
        }
        this.bot = bot;
        this.store = store;
        this.json = json;
        this.verifyToken = verifyToken.getBytes(StandardCharsets.UTF_8);
        this.appSecret = appSecret.getBytes(StandardCharsets.UTF_8);
        this.phoneId = phoneId;
        this.numero = numero.startsWith("+") ? numero.substring(1) : numero;
        if (!this.numero.isEmpty() && !this.numero.matches("[1-9][0-9]{6,14}")) {
            throw new IllegalArgumentException("Configura el número público de WhatsApp con su prefijo de país.");
        }
    }

    public record Disponibilidad(boolean habilitado, String numero) {}

    @GetMapping("/codigo")
    public ResponseEntity<Disponibilidad> disponible() {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new Disponibilidad(true, numero));
    }

    @PostMapping("/codigo")
    public ResponseEntity<WhatsAppUseCase.Codigo> codigo(@AuthenticationPrincipal Jwt jwt) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(bot.emitir(UUID.fromString(jwt.getSubject())));
    }

    @GetMapping(value = "/webhook", produces = MediaType.TEXT_PLAIN_VALUE)
    public ResponseEntity<String> verificar(@RequestParam("hub.mode") String modo,
            @RequestParam("hub.verify_token") String token, @RequestParam("hub.challenge") String reto) {
        if (!"subscribe".equals(modo) || !MessageDigest.isEqual(verifyToken, token.getBytes(StandardCharsets.UTF_8))) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        }
        if (!reto.matches("[0-9]{1,64}")) return ResponseEntity.badRequest().build();
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(reto);
    }

    @PostMapping(value = "/webhook", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Void> recibir(HttpServletRequest request,
            @RequestHeader(value = "X-Hub-Signature-256", required = false) String firma) throws IOException {
        if (firma == null || !firma.matches("sha256=[0-9a-f]{64}")) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        }
        var cuerpo = request.getInputStream().readNBytes(MAX_WEBHOOK_BYTES + 1);
        if (cuerpo.length > MAX_WEBHOOK_BYTES) return ResponseEntity.status(HttpStatus.PAYLOAD_TOO_LARGE).build();
        if (!firmaValida(cuerpo, firma)) return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        List<Entrada> entradas;
        try {
            entradas = leerEntradas(json.readTree(cuerpo));
        } catch (IOException e) {
            return ResponseEntity.badRequest().build();
        }
        if (!entradas.isEmpty()) store.almacenar(entradas);
        return ResponseEntity.ok().build();
    }

    private boolean firmaValida(byte[] cuerpo, String firma) {
        try {
            var mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(appSecret, "HmacSHA256"));
            return MessageDigest.isEqual(mac.doFinal(cuerpo), HexFormat.of().parseHex(firma.substring(7)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HMAC-SHA256 unavailable", e);
        }
    }

    private List<Entrada> leerEntradas(JsonNode payload) {
        var entradas = new ArrayList<Entrada>();
        if (payload == null || !payload.path("object").asText().equals("whatsapp_business_account")) return entradas;
        for (var entry : arreglo(payload.path("entry"))) {
            for (var cambio : arreglo(entry.path("changes"))) {
                var valor = cambio.path("value");
                if (!"messages".equals(cambio.path("field").asText()) || !"whatsapp".equals(valor.path("messaging_product").asText())
                        || !phoneId.equals(valor.path("metadata").path("phone_number_id").asText())) continue;
                for (var mensaje : arreglo(valor.path("messages"))) {
                    var id = mensaje.path("id").asText();
                    var remitente = mensaje.path("from").asText();
                    if (!id.matches("[A-Za-z0-9_.:/+=-]{1,255}") || !remitente.matches("[1-9][0-9]{6,14}")) continue;
                    entradas.add(entrada(id, remitente, mensaje));
                }
            }
        }
        return entradas;
    }

    private static Iterable<JsonNode> arreglo(JsonNode nodo) {
        return nodo.isArray() ? nodo : List.of();
    }

    private static Entrada entrada(String id, String remitente, JsonNode mensaje) {
        return switch (mensaje.path("type").asText()) {
            case "text" -> WhatsAppUseCase.entradaTexto(id, remitente, mensaje.path("text").path("body").asText());
            case "image" -> {
                String foto = mensaje.path("image").path("id").asText();
                yield new Entrada(id, remitente, Tipo.FOTO, foto.matches("[0-9]{1,30}") ? foto : null, null, null);
            }
            case "location" -> {
                var ubicacion = mensaje.path("location");
                yield new Entrada(id, remitente, Tipo.UBICACION, null, coordenada(ubicacion.path("latitude")),
                        coordenada(ubicacion.path("longitude")));
            }
            default -> new Entrada(id, remitente, Tipo.OTRO, null, null, null);
        };
    }

    private static BigDecimal coordenada(JsonNode nodo) {
        return nodo.isNumber() && Double.isFinite(nodo.asDouble()) ? BigDecimal.valueOf(nodo.asDouble()) : null;
    }
}
