package pe.arequipa.accesible.domain.port.out;

import java.time.Instant;
import java.util.*;
import java.util.function.Consumer;
import pe.arequipa.accesible.domain.model.*;

public interface ReporteRepositoryPort {
    void validarCatalogos(CrearReporte datos);
    UUID reservarCarga(UUID actor, String objectKey, int limitePorMinuto);
    Reporte crear(CrearReporte datos, UUID actor, UUID carga, ImagenValidada imagen, Instant fecha);
    Optional<Reporte> buscarWhatsApp(UUID solicitud, UUID actor);
    Reporte crearWhatsApp(CrearReporte datos, UUID actor, UUID solicitud, UUID carga, ImagenValidada imagen, Instant fecha);
    void emitirAutorizacion(UUID titular, String codigoHash, Instant vence);
    void revocarAutorizacion(UUID titular, Instant ahora);
    boolean tieneAutorizacion(String codigoHash, UUID asistente);
    Reporte crearAsistido(CrearReporte datos, UUID asistente, String codigoHash, UUID carga, ImagenValidada imagen, Instant fecha);
    Optional<Reporte> buscar(long id, UUID actor, boolean administrador);
    Optional<List<CambioEstadoReporte>> historial(long id, UUID actor, boolean administrador);
    List<ResumenReporte> listarPropios(UUID actor, ConsultaReportes consulta);
    List<ResumenReporte> listarAdministracion(UUID ciudadano, ConsultaReportes consulta);
    List<PuntoMapa> mapa(EstadoReporte estado, Long tipoBarreraId);
    List<AvisoReporte> avisos(UUID ciudadano);
    boolean cambiarPublicacion(long reporteId, UUID actor, boolean publicada);
    void limpiarCarga(UUID carga, boolean inmediata, Consumer<String> eliminar);
    List<UUID> cargasVencidas();
    record Catalogo(long id, String codigo, String nombre, String descripcion) {}
    List<Catalogo> distritos();
    List<Catalogo> tiposBarrera();
}
