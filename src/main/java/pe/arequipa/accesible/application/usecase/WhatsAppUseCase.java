package pe.arequipa.accesible.application.usecase;

import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.stream.Collectors;
import pe.arequipa.accesible.domain.model.Reporte;
import pe.arequipa.accesible.domain.model.ReporteException;
import pe.arequipa.accesible.domain.model.Rol;
import pe.arequipa.accesible.domain.model.Severidad;
import pe.arequipa.accesible.domain.model.WhatsApp.*;
import pe.arequipa.accesible.domain.port.out.ReporteRepositoryPort;
import pe.arequipa.accesible.domain.port.out.ReporteRepositoryPort.Catalogo;
import pe.arequipa.accesible.domain.port.out.UsuarioRepositoryPort;
import pe.arequipa.accesible.domain.port.out.WhatsAppCodigoPort;

public final class WhatsAppUseCase {
    private final UsuarioRepositoryPort usuarios;
    private final ReporteRepositoryPort catalogos;
    private final WhatsAppCodigoPort codigos;
    private final ReportesUseCase reportes;
    private final Registro registro;
    private final Clock clock;
    private final String urlCuenta;

    @FunctionalInterface
    public interface Registro {
        Reporte confirmar(Borrador borrador);
    }

    public WhatsAppUseCase(UsuarioRepositoryPort usuarios, ReporteRepositoryPort catalogos, WhatsAppCodigoPort codigos,
            ReportesUseCase reportes, Registro registro, Clock clock, String urlCuenta) {
        this.usuarios = usuarios;
        this.catalogos = catalogos;
        this.codigos = codigos;
        this.reportes = reportes;
        this.registro = registro;
        this.clock = clock;
        this.urlCuenta = urlCuenta;
    }

    public record Codigo(String codigo, Instant venceEn) {}

    public static Entrada entradaTexto(String id, String remitente, String texto) {
        var limpio = texto.replace("\u0000", "").strip();
        if (limpio.matches("(?i)[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}")) {
            return new Entrada(id, remitente, Tipo.CODIGO, hash(limpio.toLowerCase(Locale.ROOT)), null, null);
        }
        if (limpio.length() > 3000) return new Entrada(id, remitente, Tipo.OTRO, null, null, null);
        return new Entrada(id, remitente, Tipo.TEXTO, limpio, null, null);
    }

    public Codigo emitir(UUID ciudadano) {
        if (usuarios.buscar(ciudadano).filter(u -> u.activo() && u.roles().contains(Rol.CIUDADANO)).isEmpty()) {
            throw new ReporteException(ReporteException.Motivo.SIN_PERMISO);
        }
        var codigo = UUID.randomUUID().toString();
        var vence = clock.instant().plus(Duration.ofMinutes(10));
        codigos.emitir(ciudadano, hash(codigo), vence);
        return new Codigo(codigo, vence);
    }

    public Salida responder(Entrada entrada, Borrador borrador) {
        String texto = entrada.tipo() == Tipo.TEXTO && entrada.contenido() != null ? entrada.contenido().strip() : "";
        String comando = texto.toUpperCase(Locale.ROOT);
        if (comando.equals("CANCELAR")) {
            return new Salida(null, "Solicitud cancelada. Si ya enviaste un reporte, puedes verlo en Mis Reportes.");
        }
        if (borrador == null) return iniciar(entrada);

        return switch (borrador.paso()) {
            case TIPO -> elegirTipo(borrador, texto);
            case FOTO -> entrada.tipo() == Tipo.FOTO && entrada.contenido() != null
                    ? new Salida(borrador.conFoto(entrada.contenido()),
                            "Comparte la ubicación de la barrera con Adjuntar → Ubicación.")
                    : new Salida(borrador, "Envía una foto de la barrera en JPG o PNG de hasta 5 MB.");
            case UBICACION -> elegirUbicacion(borrador, entrada);
            case DISTRITO -> elegirDistrito(borrador, texto);
            case SEVERIDAD -> elegirSeveridad(borrador, comando);
            case REFERENCIA -> texto.isEmpty() || texto.length() > 500
                    ? new Salida(borrador, "Escribe la dirección o una referencia de hasta 500 caracteres.")
                    : new Salida(borrador.conReferencia(texto), "Describe la barrera y cómo afecta el paso.");
            case DESCRIPCION -> descripcion(borrador, texto);
            case CONFIRMACION -> comando.equals("CONFIRMAR") ? confirmar(borrador)
                    : new Salida(borrador, "Escribe CONFIRMAR para enviar o CANCELAR para descartar el borrador.");
        };
    }

    private Salida iniciar(Entrada entrada) {
        if (entrada.tipo() == Tipo.CODIGO) {
            var ciudadano = codigos.canjear(entrada.contenido());
            if (ciudadano.isPresent()) {
                return new Salida(Borrador.nuevo(ciudadano.get()),
                        menu("Elige el tipo de barrera enviando su número.", catalogos.tiposBarrera()));
            }
            return new Salida(null, "El código venció o ya se usó. Genera uno nuevo en Mi cuenta: " + urlCuenta);
        }
        return new Salida(null, "Hola, soy el asistente de Arequipa Accesible. Para iniciar un reporte, genera "
                + "el código de WhatsApp en Mi cuenta y pégalo aquí: " + urlCuenta);
    }

    private Salida elegirTipo(Borrador borrador, String texto) {
        var tipos = catalogos.tiposBarrera();
        var elegido = elegir(tipos, texto);
        return elegido == null
                ? new Salida(borrador, menu("Elige el tipo de barrera enviando su número.", tipos))
                : new Salida(borrador.conTipo(elegido.id()), "Envía una foto de la barrera en JPG o PNG de hasta 5 MB.");
    }

    private Salida elegirUbicacion(Borrador borrador, Entrada entrada) {
        if (entrada.tipo() != Tipo.UBICACION || entrada.latitud() == null || entrada.longitud() == null) {
            return new Salida(borrador, "Comparte la ubicación con Adjuntar → Ubicación.");
        }
        try {
            reportes.validarUbicacion(entrada.latitud(), entrada.longitud());
        } catch (ReporteException e) {
            if (e.motivo() != ReporteException.Motivo.INVALIDO) throw e;
            return new Salida(borrador, "La ubicación está fuera de la zona piloto. Comparte otra ubicación.");
        }
        return new Salida(borrador.conUbicacion(entrada.latitud().setScale(7, RoundingMode.HALF_UP),
                entrada.longitud().setScale(7, RoundingMode.HALF_UP)),
                menu("¿En qué distrito está? Envía el número.", catalogos.distritos()));
    }

    private Salida elegirDistrito(Borrador borrador, String texto) {
        var distritos = catalogos.distritos();
        var elegido = elegir(distritos, texto);
        return elegido == null
                ? new Salida(borrador, menu("¿En qué distrito está? Envía el número.", distritos))
                : new Salida(borrador.conDistrito(elegido.id()), "Indica la severidad: 1 Baja, 2 Media, 3 Alta.");
    }

    private Salida elegirSeveridad(Borrador borrador, String texto) {
        var severidad = switch (texto) {
            case "1", "BAJA" -> Severidad.BAJA;
            case "2", "MEDIA" -> Severidad.MEDIA;
            case "3", "ALTA" -> Severidad.ALTA;
            default -> null;
        };
        return severidad == null ? new Salida(borrador, "Indica la severidad: 1 Baja, 2 Media, 3 Alta.")
                : new Salida(borrador.conSeveridad(severidad), "Escribe la dirección o una referencia cercana.");
    }

    private Salida descripcion(Borrador borrador, String texto) {
        if (texto.isEmpty() || texto.length() > 3000) {
            return new Salida(borrador, "Escribe una descripción de hasta 3000 caracteres.");
        }
        return new Salida(borrador.conDescripcion(texto), "Revisa tu reporte\nTipo: "
                + nombre(catalogos.tiposBarrera(), borrador.tipoBarrera()) + "\nDistrito: "
                + nombre(catalogos.distritos(), borrador.distrito()) + "\nSeveridad: "
                + borrador.severidad().name() + "\nReferencia: " + borrador.referencia()
                + "\nDescripción: " + texto + "\nFoto y ubicación adjuntas."
                + "\nEscribe CONFIRMAR para enviar o CANCELAR para descartar.");
    }

    private Salida confirmar(Borrador borrador) {
        try {
            var reporte = registro.confirmar(borrador);
            return new Salida(null, "Reporte " + reporte.codigo()
                    + " registrado. Estado inicial: RECIBIDO. Puedes seguirlo en Mis Reportes.");
        } catch (ReporteException e) {
            return switch (e.motivo()) {
                case FOTO_INVALIDA, FOTO_GRANDE ->
                    new Salida(borrador.conTipo(borrador.tipoBarrera()), "Envía otra foto JPG o PNG de hasta 5 MB.");
                case SIN_PERMISO, INVALIDO ->
                    new Salida(null, "No se pudo registrar con esos datos. Genera un nuevo código en Mi cuenta: " + urlCuenta);
                case LIMITE_EXCEDIDO ->
                    new Salida(borrador, "Alcanzaste el límite de envíos. Espera un minuto y escribe CONFIRMAR.");
                default -> new Salida(borrador, "El reporte no se pudo confirmar ahora. Escribe CONFIRMAR para reintentar.");
            };
        }
    }

    private static Catalogo elegir(List<Catalogo> opciones, String texto) {
        return opciones.stream().filter(opcion -> Long.toString(opcion.id()).equals(texto)).findFirst().orElse(null);
    }

    private static String nombre(List<Catalogo> opciones, long id) {
        var elegido = elegir(opciones, Long.toString(id));
        return elegido == null ? Long.toString(id) : elegido.nombre();
    }

    private static String menu(String encabezado, List<Catalogo> opciones) {
        if (opciones.isEmpty()) return "El catálogo no está disponible. Reintenta en unos minutos.";
        return encabezado + "\n" + opciones.stream().map(c -> c.id() + ". " + c.nombre())
                .collect(Collectors.joining("\n"));
    }

    private static String hash(String codigo) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(codigo.getBytes(StandardCharsets.US_ASCII)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
