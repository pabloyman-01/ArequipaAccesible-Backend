package pe.arequipa.accesible.presentation.rest;

import java.util.List;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import pe.arequipa.accesible.application.usecase.ReportesUseCase;
import pe.arequipa.accesible.domain.model.EstadoReporte;
import pe.arequipa.accesible.domain.model.PuntoMapa;

@RestController
class MapaController {
    private final ReportesUseCase reportes;

    MapaController(ReportesUseCase reportes) {
        this.reportes = reportes;
    }

    record Mapa(List<PuntoMapa> puntos, boolean hayMas) {}

    @GetMapping("/api/publico/mapa")
    ResponseEntity<Mapa> mapa(@RequestParam(required = false) EstadoReporte estado,
                              @RequestParam(required = false) Long tipoBarreraId) {
        var puntos = reportes.mapa(estado, tipoBarreraId);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(new Mapa(List.copyOf(puntos.subList(0, Math.min(puntos.size(), 500))), puntos.size() > 500));
    }
}
