package pe.arequipa.accesible.presentation.rest;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.util.List;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import pe.arequipa.accesible.application.usecase.PrioridadUseCase;
import pe.arequipa.accesible.application.usecase.PrioridadUseCase.Evaluacion;
import pe.arequipa.accesible.domain.model.AdministracionException;
import pe.arequipa.accesible.domain.model.PrioridadPiloto.Datos;
import pe.arequipa.accesible.domain.model.PrioridadPiloto.Tipo;
import pe.arequipa.accesible.domain.model.Severidad;

@RestController
class PrioridadController {
    private final PrioridadUseCase prioridad;

    PrioridadController(PrioridadUseCase prioridad) {
        this.prioridad = prioridad;
    }

    record Entrada(@NotNull Tipo tipo, @NotNull Boolean zonaSensible,
                   @NotNull @Min(1) @Max(5) Integer flujoPeatonal, Severidad correccion) {}

    @GetMapping("/api/admin/reportes/{id}/prioridad")
    ResponseEntity<Evaluacion> obtener(@PathVariable long id, @AuthenticationPrincipal Jwt jwt) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(
                prioridad.obtener(id, UUID.fromString(jwt.getSubject()))
                .orElseThrow(() -> new AdministracionException(AdministracionException.Motivo.NO_ENCONTRADO)));
    }

    @PutMapping("/api/admin/reportes/{id}/prioridad")
    ResponseEntity<Evaluacion> guardar(@PathVariable long id, @Valid @RequestBody Entrada datos,
            @AuthenticationPrincipal Jwt jwt) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(prioridad.guardar(id,
                new Datos(datos.tipo(), datos.zonaSensible(), datos.flujoPeatonal(), datos.correccion()),
                UUID.fromString(jwt.getSubject())));
    }

    @GetMapping("/api/admin/prioridades")
    ResponseEntity<List<Evaluacion>> bandeja(@AuthenticationPrincipal Jwt jwt) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(prioridad.bandeja(UUID.fromString(jwt.getSubject())));
    }
}
