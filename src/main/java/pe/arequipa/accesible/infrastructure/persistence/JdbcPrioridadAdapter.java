package pe.arequipa.accesible.infrastructure.persistence;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import pe.arequipa.accesible.domain.model.AdministracionException;
import pe.arequipa.accesible.domain.model.PrioridadPiloto.Datos;
import pe.arequipa.accesible.domain.model.PrioridadPiloto.Factores;
import pe.arequipa.accesible.domain.model.PrioridadPiloto.Tipo;
import pe.arequipa.accesible.domain.model.Severidad;
import pe.arequipa.accesible.domain.port.out.PrioridadRepositoryPort;

@Repository
@Transactional(readOnly = true)
public class JdbcPrioridadAdapter implements PrioridadRepositoryPort {
    // Discard distant rows through latitude first, then check the actual radius.
    private static final String FACTORES = """
            SELECT r.id, r.codigo, r.fecha_creacion, p.tipo, p.zona_sensible, p.flujo_peatonal, p.correccion,
                (SELECT count(*) FROM accesible.reportes cercano
                 WHERE cercano.id <> r.id AND cercano.estado NOT IN ('ATENDIDO', 'RECHAZADO')
                   AND cercano.latitud BETWEEN r.latitud - 0.00091 AND r.latitud + 0.00091
                   AND abs(cercano.longitud - r.longitud) <= 0.00091 / greatest(cos(radians(r.latitud)), 0.000001)
                   AND 12742000 * asin(least(1, sqrt(
                     sin(radians(cercano.latitud - r.latitud) / 2)^2
                     + cos(radians(r.latitud)) * cos(radians(cercano.latitud))
                       * sin(radians(cercano.longitud - r.longitud) / 2)^2
                   ))) <= 100) AS cercanos
            FROM accesible.reportes r
            LEFT JOIN accesible.reporte_prioridad p ON p.reporte_id=r.id
            WHERE r.estado NOT IN ('ATENDIDO', 'RECHAZADO')
            """;

    private final JdbcTemplate jdbc;

    public JdbcPrioridadAdapter(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<Factores> factores(long id) {
        return jdbc.query(FACTORES + " AND r.id=?", this::mapear, id).stream().findFirst();
    }

    @Override
    public List<Factores> bandeja() {
        return jdbc.query(FACTORES + " AND p.reporte_id IS NOT NULL ORDER BY r.id DESC LIMIT 200", this::mapear);
    }

    @Override @Transactional
    public Factores guardar(long id, Datos datos, UUID actor) {
        jdbc.queryForObject("SELECT set_config('app.actor_id', ?, true)", String.class, actor.toString());
        var administrador = jdbc.queryForList("""
                SELECT u.id FROM accesible.usuarios u
                WHERE u.id=? AND u.estado_cuenta='ACTIVA' AND EXISTS (
                    SELECT 1 FROM accesible.usuario_roles ur JOIN accesible.roles r ON r.id=ur.rol_id
                    WHERE ur.usuario_id=u.id AND r.codigo='ADMINISTRADOR'
                ) FOR SHARE
                """, UUID.class, actor);
        if (administrador.isEmpty()) throw new AdministracionException(AdministracionException.Motivo.SIN_PERMISO);
        var abierto = jdbc.queryForList("""
                SELECT id FROM accesible.reportes
                WHERE id=? AND estado NOT IN ('ATENDIDO', 'RECHAZADO') FOR SHARE
                """, Long.class, id);
        if (abierto.isEmpty()) throw new AdministracionException(AdministracionException.Motivo.NO_ENCONTRADO);
        jdbc.update("""
                INSERT INTO accesible.reporte_prioridad(reporte_id,tipo,zona_sensible,flujo_peatonal,correccion,actor_id)
                VALUES(?,?,?,?,?,?)
                ON CONFLICT (reporte_id) DO UPDATE SET
                    tipo=excluded.tipo, zona_sensible=excluded.zona_sensible,
                    flujo_peatonal=excluded.flujo_peatonal, correccion=excluded.correccion,
                    actor_id=excluded.actor_id, actualizado_en=clock_timestamp()
                """, id, datos.tipo().name(), datos.zonaSensible(), datos.flujoPeatonal(),
                datos.correccion() == null ? null : datos.correccion().name(), actor);
        return factores(id).orElseThrow();
    }

    private Factores mapear(ResultSet r, int fila) throws SQLException {
        String tipo = r.getString("tipo");
        String correccion = r.getString("correccion");
        var datos = tipo == null ? null : new Datos(Tipo.valueOf(tipo), r.getBoolean("zona_sensible"),
                r.getInt("flujo_peatonal"), correccion == null ? null : Severidad.valueOf(correccion));
        return new Factores(r.getLong("id"), r.getString("codigo"),
                r.getObject("fecha_creacion", OffsetDateTime.class).toInstant(), r.getLong("cercanos"), datos);
    }
}
