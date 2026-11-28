package pe.arequipa.accesible.infrastructure.persistence;

import jakarta.persistence.*;
import java.time.*;
import java.util.*;
import java.util.function.Consumer;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import pe.arequipa.accesible.domain.model.*;
import pe.arequipa.accesible.domain.port.out.ReporteRepositoryPort;
import static pe.arequipa.accesible.domain.model.ReporteException.Motivo.*;

@Repository
@Transactional
public class JpaReporteAdapter implements ReporteRepositoryPort {
    @PersistenceContext EntityManager em;
    @Override @Transactional(readOnly=true)
    public void validarCatalogos(CrearReporte d) { catalogos(d,false); }
    private void catalogos(CrearReporte d, boolean bloquear) {
        String lock = ""; // Catalogues are read-only for the runtime role; rechecked inside create's transaction.
        if (em.createNativeQuery("SELECT id FROM accesible.distritos WHERE activo AND id=:id"+lock)
                .setParameter("id",d.distritoId()).getResultList().isEmpty()
                || em.createNativeQuery("SELECT id FROM accesible.tipos_barrera WHERE activo AND id=:id"+lock)
                .setParameter("id",d.tipoBarreraId()).getResultList().isEmpty()) throw new ReporteException(INVALIDO);
    }
    private void ciudadanoActivo(UUID id) {
        var estado = em.createNativeQuery("SELECT estado_cuenta FROM accesible.usuarios WHERE id=:id FOR SHARE")
                .setParameter("id",id).getResultList();
        var roles = em.createNativeQuery("""
            SELECT r.codigo FROM accesible.usuario_roles ur JOIN accesible.roles r ON r.id=ur.rol_id
            WHERE ur.usuario_id=:id AND r.codigo='CIUDADANO'
            """).setParameter("id",id).getResultList();
        if (estado.isEmpty() || !"ACTIVA".equals(estado.getFirst()) || roles.isEmpty()) throw new ReporteException(SIN_PERMISO);
    }
    @Override public UUID reservarCarga(UUID actor, String key, int limite) {
        ciudadanoActivo(actor);
        Number count = (Number)em.createNativeQuery("""
            INSERT INTO accesible.reporte_limites(usuario_id,ventana,solicitudes)
            VALUES (:id,date_trunc('minute',now()),1)
            ON CONFLICT(usuario_id) DO UPDATE SET ventana=excluded.ventana,
              solicitudes=CASE WHEN reporte_limites.ventana=excluded.ventana THEN reporte_limites.solicitudes+1 ELSE 1 END
            RETURNING solicitudes
            """).setParameter("id",actor).getSingleResult();
        if (count.intValue() > limite) throw new ReporteException(LIMITE_EXCEDIDO);
        UUID id = UUID.randomUUID();
        em.createNativeQuery("INSERT INTO accesible.archivo_cargas(id,object_key) VALUES (:id,:key)")
                .setParameter("id",id).setParameter("key",key).executeUpdate();
        return id;
    }
    @Override public Reporte crear(CrearReporte d, UUID actor, UUID carga, ImagenValidada imagen, Instant fecha) {
        return crear(d, actor, null, carga, imagen, fecha, null);
    }

    @Override
    public Reporte crearAsistido(CrearReporte d, UUID actor, String codigoHash, UUID carga, ImagenValidada imagen, Instant fecha) {
        return crear(d, actor, codigoHash, carga, imagen, fecha, null);
    }

    @Override @Transactional(readOnly=true)
    public Optional<Reporte> buscarWhatsApp(UUID solicitud, UUID actor) {
        return em.createQuery("""
                SELECT r FROM ReporteEntity r WHERE r.whatsappSolicitudId=:solicitud AND r.ciudadanoId=:actor
                """, ReporteEntity.class).setParameter("solicitud",solicitud).setParameter("actor",actor)
                .getResultList().stream().findFirst().map(this::map);
    }

    @Override public Reporte crearWhatsApp(CrearReporte d, UUID actor, UUID solicitud, UUID carga,
            ImagenValidada imagen, Instant fecha) {
        // Serializa el mismo envío incluso si dos entregas alcanzan esta transacción.
        em.createNativeQuery("SELECT 1 FROM pg_advisory_xact_lock(hashtextextended(:solicitud,42))")
                .setParameter("solicitud","whatsapp:"+solicitud).getSingleResult();
        if (buscarWhatsApp(solicitud, actor).isPresent()) throw new ReporteException(CONFLICTO);
        contexto(actor);
        return crear(d, actor, null, carga, imagen, fecha, solicitud);
    }

    private Reporte crear(CrearReporte d, UUID actor, String codigoHash, UUID carga, ImagenValidada imagen,
            Instant fecha, UUID solicitudWhatsApp) {
        var keys = em.createNativeQuery("SELECT object_key FROM accesible.archivo_cargas WHERE id=:id FOR UPDATE")
                .setParameter("id",carga).getResultList();
        if (keys.isEmpty()) throw new ReporteException(CONFLICTO);
        ciudadanoActivo(actor);
        UUID titular = codigoHash == null ? actor : consumirAutorizacion(codigoHash, actor);
        catalogos(d,true);
        int anio = fecha.atZone(ZoneId.of("America/Lima")).getYear();
        var secuencia = em.createNativeQuery("""
            INSERT INTO accesible.contadores_reporte(anio,ultimo) VALUES (:anio,1)
            ON CONFLICT(anio) DO UPDATE SET ultimo=contadores_reporte.ultimo+1
            WHERE contadores_reporte.ultimo < 999999 RETURNING ultimo
            """).setParameter("anio",anio).getResultList();
        if (secuencia.isEmpty()) throw new ReporteException(CONFLICTO);
        var r = new ReporteEntity();
        r.codigo = "ARQ-%04d-%06d".formatted(anio,((Number)secuencia.getFirst()).longValue());
        r.ciudadanoId=titular; r.tipoBarreraId=d.tipoBarreraId(); r.distritoId=d.distritoId();
        r.severidad=d.severidadDeclarada().name(); r.descripcion=d.descripcion().strip(); r.direccion=d.direccionReferencia().strip();
        r.latitud=d.latitud(); r.longitud=d.longitud(); r.estado="RECIBIDO"; r.creado=fecha; r.actualizado=fecha;
        r.canal=solicitudWhatsApp==null?"WEB":"WHATSAPP";
        r.whatsappSolicitudId=solicitudWhatsApp;
        em.persist(r);
        if (d.publicarEnMapa()) guardarPublicacion(r.id, actor, true);
        var f = new FotoEntity();
        f.reporteId=r.id; f.objectKey=keys.getFirst().toString(); f.mime=imagen.mimeType();
        f.tamano=imagen.contenido().length; f.clase="EVIDENCIA"; f.creado=fecha;
        em.persist(f);
        em.createNativeQuery("""
            INSERT INTO accesible.historial_estados(reporte_id,estado_nuevo,actor_id,fecha_cambio)
            VALUES (:id,'RECIBIDO',:actor,:fecha)
            """).setParameter("id",r.id).setParameter("actor",actor).setParameter("fecha",fecha).executeUpdate();
        em.createNativeQuery("""
            INSERT INTO accesible.auditoria(actor_id,accion,entidad,entidad_id)
            VALUES (:actor,'CREAR_REPORTE','reportes',:id)
            """).setParameter("actor",actor).setParameter("id",r.id.toString()).executeUpdate();
        em.createNativeQuery("DELETE FROM accesible.archivo_cargas WHERE id=:id").setParameter("id",carga).executeUpdate();
        em.flush();
        return map(r);
    }
    @Override
    public void emitirAutorizacion(UUID titular, String codigoHash, Instant vence) {
        ciudadanoActivo(titular);
        contexto(titular);
        em.createNativeQuery("""
                INSERT INTO accesible.autorizacion_reporte(titular_id,codigo_hash,vence_en)
                VALUES (:titular,:hash,:vence)
                ON CONFLICT (titular_id) DO UPDATE SET codigo_hash=excluded.codigo_hash, vence_en=excluded.vence_en,
                    consumido_por=NULL, consumido_en=NULL
                """).setParameter("titular", titular).setParameter("hash", codigoHash)
                .setParameter("vence", vence).executeUpdate();
    }

    @Override
    public void revocarAutorizacion(UUID titular, Instant ahora) {
        ciudadanoActivo(titular);
        contexto(titular);
        em.createNativeQuery("""
                UPDATE accesible.autorizacion_reporte SET vence_en=:ahora
                WHERE titular_id=:titular AND consumido_en IS NULL AND vence_en>:ahora
                """).setParameter("titular", titular).setParameter("ahora", ahora).executeUpdate();
    }

    @Override @Transactional(readOnly=true)
    public boolean tieneAutorizacion(String codigoHash, UUID asistente) {
        return (boolean) em.createNativeQuery("""
                SELECT EXISTS (SELECT 1 FROM accesible.autorizacion_reporte
                    WHERE codigo_hash=:hash AND titular_id<>:asistente AND consumido_en IS NULL
                        AND vence_en>clock_timestamp())
                """).setParameter("hash", codigoHash).setParameter("asistente", asistente).getSingleResult();
    }

    private UUID consumirAutorizacion(String codigoHash, UUID asistente) {
        contexto(asistente);
        var filas = em.createNativeQuery("""
                UPDATE accesible.autorizacion_reporte SET consumido_por=:asistente,consumido_en=clock_timestamp()
                WHERE codigo_hash=:hash AND titular_id<>:asistente AND consumido_en IS NULL
                    AND vence_en>clock_timestamp()
                RETURNING titular_id
                """).setParameter("hash", codigoHash).setParameter("asistente", asistente).getResultList();
        if (filas.isEmpty()) throw new ReporteException(AUTORIZACION_INVALIDA);
        UUID titular = (UUID) filas.getFirst();
        ciudadanoActivo(titular);
        return titular;
    }

    private void contexto(UUID actor) {
        em.createNativeQuery("SELECT set_config('app.actor_id', :actor, true)")
                .setParameter("actor", actor.toString()).getSingleResult();
    }

    @Override @Transactional(readOnly=true)
    public Optional<Reporte> buscar(long id, UUID actor, boolean admin) {
        return em.createQuery("SELECT r FROM ReporteEntity r WHERE r.id=:id AND (r.ciudadanoId=:actor OR :admin=true)",ReporteEntity.class)
                .setParameter("id",id).setParameter("actor",actor).setParameter("admin",admin).getResultStream().findFirst().map(this::map);
    }
    private Reporte map(ReporteEntity r) {
        var fotos = em.createQuery("SELECT f FROM FotoEntity f WHERE f.reporteId=:id ORDER BY f.id",FotoEntity.class)
                .setParameter("id",r.id).getResultList().stream()
                .map(f -> new Reporte.Foto(f.id,f.objectKey,f.mime,f.tamano)).toList();
        return new Reporte(r.id,r.codigo,r.ciudadanoId,r.tipoBarreraId,r.distritoId,Severidad.valueOf(r.severidad),
                r.descripcion,r.direccion,r.latitud,r.longitud,r.estado,r.creado,publicado(r.id),fotos);
    }
    @Override @Transactional(readOnly=true)
    public Optional<List<CambioEstadoReporte>> historial(long id, UUID actor, boolean admin) {
        // Distinguish an authorized report with no history from a missing/foreign report.
        // Do not call buscar: history does not need photo metadata or Storage.
        var autorizado=em.createQuery("SELECT r.id FROM ReporteEntity r WHERE r.id=:id AND (r.ciudadanoId=:actor OR :admin=true)",Long.class)
                .setParameter("id",id).setParameter("actor",actor).setParameter("admin",admin).getResultList();
        if (autorizado.isEmpty()) return Optional.empty();
        var cambios=em.createQuery("""
            SELECT new pe.arequipa.accesible.domain.model.CambioEstadoReporte(
                h.id,h.estadoAnterior,h.estadoNuevo,h.fechaCambio,h.motivo)
            FROM HistorialEstadoEntity h, ReporteEntity r
            WHERE h.reporteId=r.id AND r.id=:id AND (r.ciudadanoId=:actor OR :admin=true)
            ORDER BY h.fechaCambio ASC,h.id ASC
            """,CambioEstadoReporte.class)
                .setParameter("id",id).setParameter("actor",actor).setParameter("admin",admin).getResultList();
        return Optional.of(cambios);
    }
    @Override @Transactional(readOnly=true)
    public List<ResumenReporte> listarPropios(UUID actor, ConsultaReportes filtro) {
        return listar(Objects.requireNonNull(actor),filtro);
    }
    @Override @Transactional(readOnly=true)
    public List<ResumenReporte> listarAdministracion(UUID ciudadano, ConsultaReportes filtro) {
        return listar(ciudadano,filtro);
    }
    private List<ResumenReporte> listar(UUID actor, ConsultaReportes filtro) {
        // Own-list callers supply a non-null owner; only the administrative use case may omit it.
        StringBuilder where=new StringBuilder(" WHERE 1=1");
        Map<String,Object> parametros=new LinkedHashMap<>();
        if (actor!=null) { where.append(" AND r.ciudadanoId=:actor");parametros.put("actor",actor); }
        if (filtro.estado()!=null) { where.append(" AND r.estado=:estado"); parametros.put("estado",filtro.estado().name()); }
        if (filtro.severidadDeclarada()!=null) { where.append(" AND r.severidad=:severidad"); parametros.put("severidad",filtro.severidadDeclarada().name()); }
        if (filtro.tipoBarreraId()!=null) { where.append(" AND r.tipoBarreraId=:tipo"); parametros.put("tipo",filtro.tipoBarreraId()); }
        if (filtro.distritoId()!=null) { where.append(" AND r.distritoId=:distrito"); parametros.put("distrito",filtro.distritoId()); }
        if (filtro.codigo()!=null) { where.append(" AND r.codigo=:codigo"); parametros.put("codigo",filtro.codigo()); }
        if (filtro.desde()!=null) { where.append(" AND r.creado>=:desde"); parametros.put("desde",filtro.desdeInclusivo()); }
        if (filtro.hasta()!=null) { where.append(" AND r.creado<:hasta"); parametros.put("hasta",filtro.hastaExclusivo()); }
        if (filtro.cursor()!=null) {
            // Explicit upper bound lets the existing date index start at the cursor.
            where.append(" AND r.creado<=:fechaCursor AND (r.creado<:fechaCursor OR r.id<:idCursor)");
            parametros.put("fechaCursor",filtro.cursor().fecha()); parametros.put("idCursor",filtro.cursor().id());
        }
        var query=em.createQuery("""
            SELECT new pe.arequipa.accesible.domain.model.ResumenReporte(
                r.id,r.codigo,r.tipoBarreraId,r.distritoId,r.severidad,r.descripcion,r.direccion,r.estado,r.creado)
            FROM ReporteEntity r
            """+where+" ORDER BY r.creado DESC,r.id DESC",ResumenReporte.class);
        parametros.forEach(query::setParameter);
        // One extra row establishes hayMas; no count query or per-report photo fetch.
        return query.setMaxResults(filtro.limite()+1).getResultList();
    }
    @Override @Transactional(readOnly=true)
    public List<PuntoMapa> mapa(EstadoReporte estado, Long tipoBarreraId) {
        var query = em.createNativeQuery("""
                SELECT t.id, t.nombre, r.estado, round(r.latitud, 3), round(r.longitud, 3), count(*)
                FROM accesible.reporte_publicacion p
                JOIN accesible.reportes r ON r.id=p.reporte_id
                JOIN accesible.tipos_barrera t ON t.id=r.tipo_barrera_id
                WHERE p.publicada
                  AND (CAST(:estado AS text) IS NULL OR r.estado=:estado)
                  AND (CAST(:tipo AS bigint) IS NULL OR t.id=:tipo)
                GROUP BY t.id, t.nombre, r.estado, round(r.latitud, 3), round(r.longitud, 3)
                ORDER BY max(r.id) DESC
                LIMIT 501
                """).setParameter("estado", estado == null ? null : estado.name()).setParameter("tipo", tipoBarreraId);
        List<?> filas = query.getResultList();
        return filas.stream().map(fila -> {
            var r = (Object[]) fila;
            return new PuntoMapa(((Number) r[0]).longValue(), (String) r[1], (String) r[2],
                    (java.math.BigDecimal) r[3], (java.math.BigDecimal) r[4], ((Number) r[5]).longValue());
        }).toList();
    }

    @Override @Transactional(readOnly=true)
    public List<AvisoReporte> avisos(UUID ciudadano) {
        return em.createQuery("""
                SELECT new pe.arequipa.accesible.domain.model.AvisoReporte(h.id, r.id, r.codigo,
                       h.estadoNuevo, h.fechaCambio)
                FROM HistorialEstadoEntity h JOIN ReporteEntity r ON r.id=h.reporteId
                WHERE r.ciudadanoId=:ciudadano AND h.estadoAnterior IS NOT NULL
                ORDER BY h.fechaCambio DESC, h.id DESC
                """, AvisoReporte.class).setParameter("ciudadano", ciudadano).setMaxResults(50).getResultList();
    }

    @Override
    public boolean cambiarPublicacion(long reporteId, UUID actor, boolean publicada) {
        ciudadanoActivo(actor);
        return guardarPublicacion(reporteId, actor, publicada);
    }

    private boolean guardarPublicacion(long reporteId, UUID actor, boolean publicada) {
        contexto(actor);
        return em.createNativeQuery("""
                INSERT INTO accesible.reporte_publicacion(reporte_id, publicada)
                SELECT id, :publicada FROM accesible.reportes WHERE id=:id AND ciudadano_id=:actor
                ON CONFLICT (reporte_id) DO UPDATE SET publicada=excluded.publicada
                """).setParameter("publicada", publicada).setParameter("id", reporteId)
                .setParameter("actor", actor).executeUpdate() != 0;
    }

    private boolean publicado(long reporteId) {
        return (boolean) em.createNativeQuery("""
                SELECT EXISTS (SELECT 1 FROM accesible.reporte_publicacion WHERE reporte_id=:id AND publicada)
                """).setParameter("id", reporteId).getSingleResult();
    }

    @Override public void limpiarCarga(UUID carga, boolean inmediata, Consumer<String> eliminar) {
        String expired = inmediata ? "" : " AND limpiar_despues <= now()";
        var rows = em.createNativeQuery("SELECT object_key FROM accesible.archivo_cargas WHERE id=:id"+expired+" FOR UPDATE")
                .setParameter("id",carga).getResultList();
        if (rows.isEmpty()) return;
        String key = rows.getFirst().toString();
        Number referencias = (Number)em.createNativeQuery("SELECT count(*) FROM accesible.reporte_fotos WHERE object_key=:key")
                .setParameter("key",key).getSingleResult();
        if (referencias.intValue()==0) {
            try { eliminar.accept(key); }
            catch (RuntimeException e) {
                em.createNativeQuery("""
                    UPDATE accesible.archivo_cargas SET intentos=intentos+1,
                    limpiar_despues=now()+interval '15 minutes' WHERE id=:id
                    """).setParameter("id",carga).executeUpdate();
                return;
            }
        }
        em.createNativeQuery("DELETE FROM accesible.archivo_cargas WHERE id=:id").setParameter("id",carga).executeUpdate();
    }
    @Override @Transactional(readOnly=true)
    public List<UUID> cargasVencidas() {
        List<?> rows = em.createNativeQuery("SELECT id FROM accesible.archivo_cargas WHERE limpiar_despues<=now() ORDER BY limpiar_despues LIMIT 20").getResultList();
        return rows.stream().map(id -> UUID.fromString(id.toString())).toList();
    }
    @Override @Transactional(readOnly=true)
    public List<Catalogo> distritos() { return catalogo("SELECT id,NULL,nombre,NULL FROM accesible.distritos WHERE activo ORDER BY nombre"); }
    @Override @Transactional(readOnly=true)
    public List<Catalogo> tiposBarrera() { return catalogo("SELECT id,codigo,nombre,descripcion FROM accesible.tipos_barrera WHERE activo ORDER BY codigo"); }
    private List<Catalogo> catalogo(String sql) {
        List<?> rows = em.createNativeQuery(sql).getResultList();
        return rows.stream().map(row -> { var a=(Object[])row; return new Catalogo(((Number)a[0]).longValue(),(String)a[1],(String)a[2],(String)a[3]); }).toList();
    }
}
