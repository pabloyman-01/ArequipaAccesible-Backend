package pe.arequipa.accesible.infrastructure.persistence;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import pe.arequipa.accesible.application.usecase.WhatsAppUseCase;
import pe.arequipa.accesible.domain.model.WhatsApp.Borrador;
import pe.arequipa.accesible.domain.model.WhatsApp.Entrada;
import pe.arequipa.accesible.domain.model.WhatsApp.Tipo;
import pe.arequipa.accesible.domain.port.out.WhatsAppCodigoPort;

@Repository
@ConditionalOnProperty(name = "app.whatsapp.habilitado", havingValue = "true")
public class JdbcWhatsAppStore implements WhatsAppCodigoPort {
    private final JdbcTemplate db;
    private final ObjectMapper json;

    public JdbcWhatsAppStore(JdbcTemplate db, ObjectMapper json) {
        this.db = db;
        this.json = json;
    }

    @Override
    public void emitir(UUID ciudadano, String hash, Instant vence) {
        db.update("""
                INSERT INTO accesible.whatsapp_codigo(ciudadano_id,codigo_hash,vence_en) VALUES (?,?,?)
                ON CONFLICT (ciudadano_id) DO UPDATE
                  SET codigo_hash=excluded.codigo_hash, vence_en=excluded.vence_en
                """, ciudadano, hash, Timestamp.from(vence));
    }

    @Override
    public Optional<UUID> canjear(String hash) {
        return db.query("""
                DELETE FROM accesible.whatsapp_codigo WHERE codigo_hash=? AND vence_en>clock_timestamp()
                RETURNING ciudadano_id
                """, (r, n) -> r.getObject(1, UUID.class), hash).stream().findFirst();
    }

    @Transactional
    public void almacenar(List<Entrada> entradas) {
        for (var entrada : entradas) {
            db.update("""
                    INSERT INTO accesible.whatsapp_mensaje(id,remitente,entrada) VALUES (?,?,cast(? as jsonb))
                    ON CONFLICT (id) DO NOTHING
                    """, entrada.id(), entrada.remitente(), escribir(entrada));
        }
    }

    public void almacenarPrivado(Entrada entrada, boolean inicioSolicitado) {
        String hash = entrada.tipo() == Tipo.CODIGO ? entrada.contenido() : null;
        db.update("""
                INSERT INTO accesible.whatsapp_mensaje(id,remitente,entrada)
                SELECT ?,?,cast(? as jsonb)
                WHERE ? OR EXISTS (
                    SELECT 1 FROM accesible.whatsapp_borrador WHERE remitente=? AND vence_en>clock_timestamp()
                ) OR EXISTS (
                    SELECT 1 FROM accesible.whatsapp_codigo WHERE codigo_hash=? AND vence_en>clock_timestamp()
                )
                ON CONFLICT (id) DO NOTHING
                """, entrada.id(), entrada.remitente(), escribir(entrada), inicioSolicitado, entrada.remitente(), hash);
    }

    @Transactional
    public boolean procesarSiguiente(WhatsAppUseCase bot) {
        var pendientes = db.query("""
                SELECT entrada::text FROM accesible.whatsapp_mensaje m
                WHERE m.estado='NUEVO' AND NOT EXISTS (
                    SELECT 1 FROM accesible.whatsapp_mensaje anterior
                    WHERE anterior.estado='NUEVO' AND anterior.remitente=m.remitente AND anterior.orden<m.orden
                )
                ORDER BY m.orden LIMIT 1 FOR UPDATE SKIP LOCKED
                """, (r, n) -> leer(r.getString(1), Entrada.class));
        if (pendientes.isEmpty()) return false;
        var entrada = pendientes.getFirst();
        var borrador = db.query("""
                SELECT datos::text FROM accesible.whatsapp_borrador WHERE remitente=? AND vence_en>clock_timestamp()
                """, (r, n) -> leer(r.getString(1), Borrador.class), entrada.remitente())
                .stream().findFirst().orElse(null);
        var salida = bot.responder(entrada, borrador);
        if (salida.borrador() == null) {
            db.update("DELETE FROM accesible.whatsapp_borrador WHERE remitente=?", entrada.remitente());
        } else {
            db.update("""
                    INSERT INTO accesible.whatsapp_borrador(remitente,datos,vence_en)
                    VALUES (?,cast(? as jsonb),clock_timestamp()+interval '30 minutes')
                    ON CONFLICT (remitente) DO UPDATE SET datos=excluded.datos, vence_en=excluded.vence_en
                    """, entrada.remitente(), escribir(salida.borrador()));
        }
        db.update("""
                UPDATE accesible.whatsapp_mensaje SET entrada=NULL, respuesta=?, estado='LISTO',
                    cambiado_en=clock_timestamp() WHERE id=?
                """, salida.respuesta(), entrada.id());
        return true;
    }

    public record Envio(String id, String remitente, String texto) {}

    public Optional<Envio> tomarRespuesta() {
        return db.query("""
                UPDATE accesible.whatsapp_mensaje SET estado='ENVIANDO', cambiado_en=clock_timestamp()
                WHERE id=(
                    SELECT id FROM accesible.whatsapp_mensaje m
                    WHERE m.estado='LISTO' AND NOT EXISTS (
                        SELECT 1 FROM accesible.whatsapp_mensaje anterior WHERE anterior.remitente=m.remitente
                        AND anterior.estado IN ('LISTO','ENVIANDO') AND anterior.orden<m.orden
                    )
                    ORDER BY m.orden LIMIT 1 FOR UPDATE SKIP LOCKED
                )
                RETURNING id, remitente, respuesta
                """, (r, n) -> new Envio(r.getString(1), r.getString(2), r.getString(3))).stream().findFirst();
    }

    public void terminar(Envio envio, boolean entregadoAMeta) {
        db.update("""
                UPDATE accesible.whatsapp_mensaje SET remitente=NULL, respuesta=NULL, estado=?,
                    cambiado_en=clock_timestamp() WHERE id=? AND estado='ENVIANDO'
                """, entregadoAMeta ? "ENVIADO" : "FALLIDO", envio.id());
    }

    @Transactional
    public void limpiar() {
        db.update("DELETE FROM accesible.whatsapp_codigo WHERE vence_en<=clock_timestamp()");
        db.update("DELETE FROM accesible.whatsapp_borrador WHERE vence_en<=clock_timestamp()");
        db.update("""
                UPDATE accesible.whatsapp_mensaje SET remitente=NULL, entrada=NULL, respuesta=NULL,
                    estado='FALLIDO', cambiado_en=clock_timestamp()
                WHERE (estado='ENVIANDO' AND cambiado_en<clock_timestamp()-interval '2 minutes')
                    OR (estado IN ('NUEVO','LISTO') AND recibido_en<clock_timestamp()-interval '30 minutes')
                """);
        db.update("DELETE FROM accesible.whatsapp_mensaje WHERE recibido_en<clock_timestamp()-interval '8 days'");
    }

    private String escribir(Object value) {
        try {
            return json.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("No se pudo codificar la conversación.");
        }
    }

    private <T> T leer(String value, Class<T> tipo) {
        try {
            return json.readValue(value, tipo);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("No se pudo leer la conversación.");
        }
    }
}
