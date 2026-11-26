package pe.arequipa.accesible.domain.model;

import java.math.BigDecimal;
import pe.arequipa.accesible.domain.model.Severidad;

public record CrearReporte(Long tipoBarreraId, Severidad severidadDeclarada, String descripcion,
        Long distritoId, String direccionReferencia, BigDecimal latitud, BigDecimal longitud,
        boolean publicarEnMapa) {
    public CrearReporte(Long tipoBarreraId, Severidad severidadDeclarada, String descripcion,
            Long distritoId, String direccionReferencia, BigDecimal latitud, BigDecimal longitud) {
        this(tipoBarreraId, severidadDeclarada, descripcion, distritoId, direccionReferencia, latitud, longitud, false);
    }
}
