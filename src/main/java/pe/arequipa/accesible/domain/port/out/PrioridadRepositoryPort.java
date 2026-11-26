package pe.arequipa.accesible.domain.port.out;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import pe.arequipa.accesible.domain.model.PrioridadPiloto.Datos;
import pe.arequipa.accesible.domain.model.PrioridadPiloto.Factores;

public interface PrioridadRepositoryPort {
    Optional<Factores> factores(long id);
    List<Factores> bandeja();
    Factores guardar(long id, Datos datos, UUID actor);
}
