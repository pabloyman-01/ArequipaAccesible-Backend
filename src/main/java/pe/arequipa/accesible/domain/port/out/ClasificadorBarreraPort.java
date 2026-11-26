package pe.arequipa.accesible.domain.port.out;

import java.util.List;
import java.util.OptionalLong;
import pe.arequipa.accesible.domain.model.ImagenValidada;

public interface ClasificadorBarreraPort {
    OptionalLong sugerir(ImagenValidada imagen, List<ReporteRepositoryPort.Catalogo> tipos);
}
