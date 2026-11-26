package pe.arequipa.accesible.presentation.rest;

import java.io.IOException;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import pe.arequipa.accesible.application.usecase.ClasificacionBarreraUseCase;
import pe.arequipa.accesible.domain.model.ImagenValidada;
import pe.arequipa.accesible.domain.model.ReporteException;

@RestController
@RequestMapping("/api/reportes/ia")
class ClasificacionController {
    private final ClasificacionBarreraUseCase clasificacion;

    ClasificacionController(ClasificacionBarreraUseCase clasificacion) {
        this.clasificacion = clasificacion;
    }

    record Disponibilidad(boolean disponible) {}
    record Sugerencia(long tipoBarreraId, String nombre) {}

    @GetMapping
    Disponibilidad disponibilidad() {
        return new Disponibilidad(clasificacion.disponible());
    }

    @PostMapping(value = "/sugerencia", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    ResponseEntity<Sugerencia> sugerir(@RequestPart("foto") MultipartFile foto) throws IOException {
        if (foto.getSize() > ImagenValidada.MAX_BYTES) {
            throw new ReporteException(ReporteException.Motivo.FOTO_GRANDE);
        }
        try (var stream = foto.getInputStream()) {
            var sugerencia = clasificacion.sugerir(stream.readNBytes(ImagenValidada.MAX_BYTES + 1),
                    foto.getContentType());
            if (sugerencia.isEmpty()) return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
            var tipo = sugerencia.get();
            return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new Sugerencia(tipo.id(), tipo.nombre()));
        }
    }
}
