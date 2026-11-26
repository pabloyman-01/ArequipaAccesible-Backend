package pe.arequipa.accesible.infrastructure.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import pe.arequipa.accesible.application.usecase.ClasificacionBarreraUseCase;
import pe.arequipa.accesible.domain.port.out.ClasificadorBarreraPort;
import pe.arequipa.accesible.domain.port.out.ImagenValidatorPort;
import pe.arequipa.accesible.domain.port.out.ReporteRepositoryPort;
import pe.arequipa.accesible.infrastructure.ia.OllamaClasificador;

@Configuration
class ClasificacionConfig {
    @Bean
    ClasificacionBarreraUseCase clasificacionBarrera(ReporteRepositoryPort reportes, ImagenValidatorPort imagenes,
            ObjectMapper json, @Value("${app.reportes.modelo-vision:}") String modelo) {
        Optional<ClasificadorBarreraPort> clasificador = modelo.isBlank()
                ? Optional.empty() : Optional.of(new OllamaClasificador(json, modelo.strip()));
        return new ClasificacionBarreraUseCase(reportes, imagenes, clasificador);
    }
}
