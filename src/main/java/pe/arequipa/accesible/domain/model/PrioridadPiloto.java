package pe.arequipa.accesible.domain.model;

import java.time.Instant;

public record PrioridadPiloto(long reporteId, String codigo, Datos datos, double probabilidad,
                             Severidad nivelSugerido, Severidad nivelAplicado) {
    public record Datos(Tipo tipo, boolean zonaSensible, int flujoPeatonal, Severidad correccion) {}
    public enum Tipo { VEREDA_DANADA, SIN_RAMPA, RAMPA_DETERIORADA, OBSTACULO, DESNIVEL }
    public record Factores(long id, String codigo, Instant creado, long cercanos, Datos datos) {}

    public static PrioridadPiloto calcular(Factores factores, long dias) {
        var d = factores.datos();
        // Logistic regression from the report's synthetic dataset and stratified split (seed 42).
        double logit = -7.8140875553 - 0.348375064604 * d.tipo().ordinal()
                + 0.376656627575 * Math.min(factores.cercanos(), 15)
                + 0.0381753136339 * Math.clamp(dias, 0, 90)
                + 2.5309395775 * (d.zonaSensible() ? 1 : 0)
                + 0.677207796994 * d.flujoPeatonal();
        double probabilidad = 1 / (1 + Math.exp(-logit));
        var sugerido = probabilidad >= 0.70 ? Severidad.ALTA
                : probabilidad >= 0.40 ? Severidad.MEDIA : Severidad.BAJA;
        return new PrioridadPiloto(factores.id(), factores.codigo(), d, probabilidad, sugerido,
                d.correccion() == null ? sugerido : d.correccion());
    }
}
