package pe.arequipa.accesible.presentation.rest;

import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import pe.arequipa.accesible.application.usecase.WhatsAppUseCase;

@RestController
@RequestMapping("/api/whatsapp/codigo")
@ConditionalOnProperty(name = "app.whatsapp.habilitado", havingValue = "true")
public class WhatsAppCuentaController {
    private final WhatsAppUseCase bot;
    private final String numero;

    public WhatsAppCuentaController(WhatsAppUseCase bot, @Value("${app.whatsapp.public-number:}") String numero) {
        this.bot = bot;
        this.numero = numero.startsWith("+") ? numero.substring(1) : numero;
        if (!this.numero.isEmpty() && !this.numero.matches("[1-9][0-9]{6,14}")) {
            throw new IllegalArgumentException("Configura el número público de WhatsApp con su prefijo de país.");
        }
    }

    public record Disponibilidad(boolean habilitado, String numero) {}

    @GetMapping
    public ResponseEntity<Disponibilidad> disponible() {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new Disponibilidad(true, numero));
    }

    @PostMapping
    public ResponseEntity<WhatsAppUseCase.Codigo> codigo(@AuthenticationPrincipal Jwt jwt) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(bot.emitir(UUID.fromString(jwt.getSubject())));
    }
}
