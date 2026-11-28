package pe.arequipa.accesible.domain.model;

import java.math.BigDecimal;
import java.util.UUID;

public final class WhatsApp {
    private WhatsApp() {}

    public enum Tipo { TEXTO, CODIGO, FOTO, UBICACION, OTRO }
    public enum Paso { TIPO, FOTO, UBICACION, DISTRITO, SEVERIDAD, REFERENCIA, DESCRIPCION, CONFIRMACION }

    public record Entrada(String id, String remitente, Tipo tipo, String contenido,
            BigDecimal latitud, BigDecimal longitud) {}

    public record Borrador(UUID solicitud, UUID ciudadano, Paso paso, Long tipoBarrera, String foto,
            BigDecimal latitud, BigDecimal longitud, Long distrito, Severidad severidad, String referencia,
            String descripcion) {
        public static Borrador nuevo(UUID ciudadano) {
            return new Borrador(UUID.randomUUID(), ciudadano, Paso.TIPO, null, null, null, null,
                    null, null, null, null);
        }
        public Borrador conTipo(long tipo) {
            return new Borrador(solicitud, ciudadano, Paso.FOTO, tipo, null, null, null, null, null, null, null);
        }
        public Borrador conFoto(String mediaId) {
            return new Borrador(solicitud, ciudadano, Paso.UBICACION, tipoBarrera, mediaId,
                    null, null, null, null, null, null);
        }
        public Borrador conUbicacion(BigDecimal lat, BigDecimal lon) {
            return new Borrador(solicitud, ciudadano, Paso.DISTRITO, tipoBarrera, foto, lat, lon,
                    null, null, null, null);
        }
        public Borrador conDistrito(long elegido) {
            return new Borrador(solicitud, ciudadano, Paso.SEVERIDAD, tipoBarrera, foto, latitud, longitud,
                    elegido, null, null, null);
        }
        public Borrador conSeveridad(Severidad elegida) {
            return new Borrador(solicitud, ciudadano, Paso.REFERENCIA, tipoBarrera, foto, latitud, longitud,
                    distrito, elegida, null, null);
        }
        public Borrador conReferencia(String elegida) {
            return new Borrador(solicitud, ciudadano, Paso.DESCRIPCION, tipoBarrera, foto, latitud, longitud,
                    distrito, severidad, elegida, null);
        }
        public Borrador conDescripcion(String elegida) {
            return new Borrador(solicitud, ciudadano, Paso.CONFIRMACION, tipoBarrera, foto, latitud, longitud,
                    distrito, severidad, referencia, elegida);
        }
        public CrearReporte reporte() {
            return new CrearReporte(tipoBarrera, severidad, descripcion, distrito, referencia, latitud, longitud);
        }
    }

    public record Salida(Borrador borrador, String respuesta) {}
}
