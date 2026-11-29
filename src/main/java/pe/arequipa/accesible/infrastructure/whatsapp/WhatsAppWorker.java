package pe.arequipa.accesible.infrastructure.whatsapp;

import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import pe.arequipa.accesible.application.usecase.WhatsAppUseCase;
import pe.arequipa.accesible.domain.model.ReporteException;
import pe.arequipa.accesible.infrastructure.persistence.JdbcWhatsAppStore;

@Component
@ConditionalOnProperty(name = "app.whatsapp.habilitado", havingValue = "true")
public class WhatsAppWorker {
    private static final org.slf4j.Logger LOG = LoggerFactory.getLogger(WhatsAppWorker.class);
    private final JdbcWhatsAppStore store;
    private final WhatsAppUseCase bot;
    private final WhatsAppMensajeria mensajeria;

    public WhatsAppWorker(JdbcWhatsAppStore store, WhatsAppUseCase bot, WhatsAppMensajeria mensajeria) {
        this.store = store;
        this.bot = bot;
        this.mensajeria = mensajeria;
    }

    @Scheduled(fixedDelay = 2_000)
    public void procesar() {
        for (int turno = 0; turno < 5; turno++) {
            boolean procesado = store.procesarSiguiente(bot);
            var siguiente = store.tomarRespuesta();
            if (!procesado && siguiente.isEmpty()) return;
            siguiente.ifPresent(this::responder);
        }
    }

    private void responder(JdbcWhatsAppStore.Envio envio) {
        boolean aceptado = false;
        try {
            mensajeria.responder(envio.remitente(), envio.texto());
            aceptado = true;
        } catch (ReporteException e) {
            // Una respuesta incierta no se repite automáticamente para evitar mensajes duplicados.
            LOG.warn("El proveedor no confirmó la aceptación de una respuesta de WhatsApp");
        } finally {
            store.terminar(envio, aceptado);
        }
    }

    @Scheduled(fixedDelay = 60_000)
    public void limpiar() {
        store.limpiar();
    }
}
