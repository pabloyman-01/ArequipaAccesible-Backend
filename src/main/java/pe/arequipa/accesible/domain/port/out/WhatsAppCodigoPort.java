package pe.arequipa.accesible.domain.port.out;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface WhatsAppCodigoPort {
    void emitir(UUID ciudadano, String hash, Instant vence);
    Optional<UUID> canjear(String hash);
}
