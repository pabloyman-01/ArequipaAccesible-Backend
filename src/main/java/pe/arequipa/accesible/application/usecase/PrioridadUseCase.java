package pe.arequipa.accesible.application.usecase;

import java.time.Clock;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import pe.arequipa.accesible.domain.model.AdministracionException;
import pe.arequipa.accesible.domain.model.PrioridadPiloto;
import pe.arequipa.accesible.domain.model.Rol;
import pe.arequipa.accesible.domain.port.out.PrioridadRepositoryPort;
import pe.arequipa.accesible.domain.port.out.UsuarioRepositoryPort;

public final class PrioridadUseCase {
    private static final ZoneId LIMA = ZoneId.of("America/Lima");
    private final UsuarioRepositoryPort usuarios;
    private final PrioridadRepositoryPort prioridades;
    private final Clock clock;

    public PrioridadUseCase(UsuarioRepositoryPort usuarios, PrioridadRepositoryPort prioridades, Clock clock) {
        this.usuarios = usuarios;
        this.prioridades = prioridades;
        this.clock = clock;
    }

    public record Evaluacion(long reportesCercanos, long diasSinAtencion, PrioridadPiloto prioridad) {}

    public Optional<Evaluacion> obtener(long reporte, UUID actor) {
        autorizar(actor);
        return prioridades.factores(reporte).map(this::evaluacion);
    }

    public Evaluacion guardar(long reporte, PrioridadPiloto.Datos datos, UUID actor) {
        autorizar(actor);
        if (datos == null || datos.tipo() == null || datos.flujoPeatonal() < 1 || datos.flujoPeatonal() > 5) {
            throw new AdministracionException(AdministracionException.Motivo.CONSULTA_INVALIDA);
        }
        return evaluacion(prioridades.guardar(reporte, datos, actor));
    }

    public List<Evaluacion> bandeja(UUID actor) {
        autorizar(actor);
        return prioridades.bandeja().stream().map(this::evaluacion)
                .sorted(Comparator.comparing((Evaluacion e) -> e.prioridad().nivelAplicado()).reversed()
                        .thenComparing(Comparator.comparingDouble((Evaluacion e) -> e.prioridad().probabilidad()).reversed())
                        .thenComparingLong(e -> e.prioridad().reporteId()))
                .toList();
    }

    private Evaluacion evaluacion(PrioridadPiloto.Factores factores) {
        var dias = Math.max(0, ChronoUnit.DAYS.between(factores.creado().atZone(LIMA).toLocalDate(),
                clock.instant().atZone(LIMA).toLocalDate()));
        return new Evaluacion(factores.cercanos(), dias,
                factores.datos() == null ? null : PrioridadPiloto.calcular(factores, dias));
    }

    private void autorizar(UUID actor) {
        if (usuarios.buscar(actor).filter(u -> u.activo() && u.roles().contains(Rol.ADMINISTRADOR)).isEmpty()) {
            throw new AdministracionException(AdministracionException.Motivo.SIN_PERMISO);
        }
    }
}
