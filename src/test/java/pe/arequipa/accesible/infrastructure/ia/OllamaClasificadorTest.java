package pe.arequipa.accesible.infrastructure.ia;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import pe.arequipa.accesible.domain.model.ImagenValidada;
import pe.arequipa.accesible.domain.model.ReporteException;
import pe.arequipa.accesible.domain.port.out.ReporteRepositoryPort.Catalogo;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OllamaClasificadorTest {
    @Test void sendsBytesToLocalModelAndOnlyAcceptsAnActiveCategory() throws Exception {
        var json = new ObjectMapper();
        var solicitud = new AtomicReference<com.fasterxml.jackson.databind.JsonNode>();
        var respuesta = new AtomicReference<>("{\"tipoBarreraId\":7}");
        var servidor = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        servidor.createContext("/api/chat", exchange -> {
            try (exchange) {
                solicitud.set(json.readTree(exchange.getRequestBody()));
                var body = json.writeValueAsBytes(Map.of("message", Map.of("content", respuesta.get())));
                exchange.sendResponseHeaders(200, body.length);
                exchange.getResponseBody().write(body);
            }
        });
        servidor.start();
        try {
            var url = URI.create("http://127.0.0.1:" + servidor.getAddress().getPort() + "/api/chat");
            var modelo = new OllamaClasificador(HttpClient.newHttpClient(), url, json, "local-test");
            var imagen = new ImagenValidada(new byte[] {1, 2, 3}, "image/png", "png");
            var catalogo = List.of(new Catalogo(7, "TEST", "Rampa", null));
            assertThat(modelo.sugerir(imagen, catalogo)).hasValue(7);
            assertThat(solicitud.get().at("/messages/0/images/0").asText()).isEqualTo("AQID");
            respuesta.set("{\"tipoBarreraId\":0}");
            assertThat(modelo.sugerir(imagen, catalogo)).isEmpty();
            respuesta.set("{\"tipoBarreraId\":8}");
            assertThatThrownBy(() -> modelo.sugerir(imagen, catalogo))
                    .isInstanceOf(ReporteException.class).hasMessage("CLASIFICACION_NO_DISPONIBLE");
        } finally {
            servidor.stop(0);
        }
    }
}
