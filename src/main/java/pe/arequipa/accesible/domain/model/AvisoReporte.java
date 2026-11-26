package pe.arequipa.accesible.domain.model;

import java.time.Instant;

public record AvisoReporte(long id, long reporteId, String codigo, String estado, Instant fecha) {}
