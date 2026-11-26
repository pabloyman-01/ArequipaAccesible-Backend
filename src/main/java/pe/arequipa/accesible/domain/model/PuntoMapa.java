package pe.arequipa.accesible.domain.model;

import java.math.BigDecimal;

public record PuntoMapa(long tipoBarreraId, String tipo, String estado, BigDecimal latitud,
                        BigDecimal longitud, long cantidad) {}
