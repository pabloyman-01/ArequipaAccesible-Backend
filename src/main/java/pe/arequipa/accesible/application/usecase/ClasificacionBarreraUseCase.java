package pe.arequipa.accesible.application.usecase;

import java.util.Optional;
import pe.arequipa.accesible.domain.port.out.ClasificadorBarreraPort;
import pe.arequipa.accesible.domain.port.out.ImagenValidatorPort;
import pe.arequipa.accesible.domain.port.out.ReporteRepositoryPort;
import pe.arequipa.accesible.domain.port.out.ReporteRepositoryPort.Catalogo;

public class ClasificacionBarreraUseCase {
    private final ReporteRepositoryPort reportes;
    private final ImagenValidatorPort imagenes;
    private final Optional<ClasificadorBarreraPort> clasificador;

    public ClasificacionBarreraUseCase(ReporteRepositoryPort reportes, ImagenValidatorPort imagenes,
            Optional<ClasificadorBarreraPort> clasificador) {
        this.reportes = reportes;
        this.imagenes = imagenes;
        this.clasificador = clasificador;
    }

    public boolean disponible() {
        return clasificador.isPresent();
    }

    public Optional<Catalogo> sugerir(byte[] bytes, String mimeType) {
        if (clasificador.isEmpty()) return Optional.empty();
        var imagen = imagenes.validar(bytes, mimeType);
        var tipos = reportes.tiposBarrera();
        if (tipos.isEmpty()) return Optional.empty();
        var sugerido = clasificador.get().sugerir(imagen, tipos);
        if (sugerido.isEmpty()) return Optional.empty();
        return tipos.stream().filter(tipo -> tipo.id() == sugerido.getAsLong()).findFirst();
    }
}
