package pe.arequipa.accesible.infrastructure.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.HttpClient;
import java.time.Clock;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import pe.arequipa.accesible.application.usecase.ReportesUseCase;
import pe.arequipa.accesible.application.usecase.WhatsAppUseCase;
import pe.arequipa.accesible.domain.port.out.ReporteRepositoryPort;
import pe.arequipa.accesible.domain.port.out.UsuarioRepositoryPort;
import pe.arequipa.accesible.domain.port.out.WhatsAppCodigoPort;
import pe.arequipa.accesible.infrastructure.whatsapp.MetaWhatsAppClient;

@Configuration
@ConditionalOnProperty(name = "app.whatsapp.habilitado", havingValue = "true")
public class WhatsAppConfig {
    @Bean
    MetaWhatsAppClient metaWhatsAppClient(ObjectMapper json,
            @Value("${app.whatsapp.phone-number-id}") String phoneId,
            @Value("${app.whatsapp.graph-version}") String version,
            @Value("${app.whatsapp.access-token}") String token) {
        if (!phoneId.matches("[0-9]{1,30}") || !version.matches("v[0-9]{1,3}\\.[0-9]{1,2}")
                || !token.matches("[!-~]{16,2048}")) {
            throw new IllegalArgumentException("Configura el ID, la versión de Graph y el token de WhatsApp.");
        }
        var http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5))
                .followRedirects(HttpClient.Redirect.NEVER).build();
        return new MetaWhatsAppClient(http, json, version, phoneId, token);
    }

    @Bean
    WhatsAppUseCase whatsAppUseCase(UsuarioRepositoryPort usuarios, ReporteRepositoryPort catalogos,
            WhatsAppCodigoPort codigos, ReportesUseCase reportes, MetaWhatsAppClient meta,
            PlatformTransactionManager transacciones,
            @Value("${app.reportes.habilitado:false}") boolean reportesActivos,
            @Value("${app.whatsapp.frontend-url}") String frontendUrl) {
        URI frontend = URI.create(frontendUrl);
        if (!reportesActivos || !"https".equals(frontend.getScheme()) || frontend.getHost() == null
                || frontend.getUserInfo() != null || frontend.getQuery() != null || frontend.getFragment() != null
                || !(frontend.getPath().isEmpty() || frontend.getPath().equals("/"))) {
            throw new IllegalArgumentException("WhatsApp necesita reportes habilitados y el origen HTTPS del frontend.");
        }
        var fueraDeCola = new TransactionTemplate(transacciones);
        fueraDeCola.setPropagationBehavior(TransactionDefinition.PROPAGATION_NOT_SUPPORTED);
        // La reserva de evidencia debe confirmarse antes de acceder al Storage, como en la web.
        return new WhatsAppUseCase(usuarios, catalogos, codigos, reportes,
                borrador -> fueraDeCola.execute(ignorado -> reportes.crearWhatsApp(borrador.reporte(),
                        () -> meta.foto(borrador.foto()), borrador.ciudadano(), borrador.solicitud())),
                Clock.systemUTC(), frontend.resolve("/ciudadano/cuenta").toString());
    }
}
