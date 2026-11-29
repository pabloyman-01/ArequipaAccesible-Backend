package pe.arequipa.accesible.infrastructure.whatsapp;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.Arrays;
import java.util.Map;
import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import pe.arequipa.accesible.application.usecase.ReportesUseCase.FotoContenido;
import pe.arequipa.accesible.domain.model.ImagenValidada;
import pe.arequipa.accesible.domain.model.ReporteException;
import pe.arequipa.accesible.infrastructure.http.CuerpoHttpLimitado;
import static pe.arequipa.accesible.domain.model.ReporteException.Motivo.*;

public final class WasenderWhatsAppClient implements WhatsAppMensajeria {
    private static final URI ENVIAR = URI.create("https://www.wasenderapi.com/api/send-message");
    private static final byte[] CONTEXTO_IMAGEN = "WhatsApp Image Keys".getBytes(StandardCharsets.US_ASCII);
    private static final int MAC_BYTES = 10;
    private static final int BLOQUE_AES = 16;
    private static final int MAX_CIFRADO = ImagenValidada.MAX_BYTES + BLOQUE_AES + MAC_BYTES;
    private final HttpClient http;
    private final ObjectMapper json;
    private final String claveSesion;

    public WasenderWhatsAppClient(HttpClient http, ObjectMapper json, String claveSesion) {
        this.http = http;
        this.json = json;
        this.claveSesion = claveSesion;
    }

    @Override
    public void responder(String destinatario, String texto) {
        if (!destinatario.matches("[1-9][0-9]{6,14}") || texto.length() > 4096) {
            throw new ReporteException(STORAGE_NO_DISPONIBLE);
        }
        try {
            var cuerpo = json.writeValueAsBytes(Map.of("to", "+" + destinatario, "text", texto));
            var respuesta = enviar(HttpRequest.newBuilder(ENVIAR)
                    .timeout(Duration.ofSeconds(8)).header("Authorization", "Bearer " + claveSesion)
                    .header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofByteArray(cuerpo))
                    .build(), 64 * 1024);
            verificarRespuesta(respuesta);
            var resultado = json.readTree(respuesta.body());
            if (resultado == null || !resultado.path("success").asBoolean()
                    || resultado.path("data").path("msgId").asText().isBlank()) {
                throw new ReporteException(STORAGE_NO_DISPONIBLE);
            }
        } catch (IOException e) {
            throw new ReporteException(STORAGE_NO_DISPONIBLE);
        }
    }

    @Override
    public FotoContenido foto(String referencia) {
        WasenderFoto foto;
        try {
            foto = json.readValue(referencia, WasenderFoto.class);
        } catch (IOException | IllegalArgumentException e) {
            throw new ReporteException(FOTO_INVALIDA);
        }
        if (foto == null || !foto.valida()) throw new ReporteException(FOTO_INVALIDA);
        if (foto.longitud() > ImagenValidada.MAX_BYTES) throw new ReporteException(FOTO_GRANDE);

        // La foto se descarga cifrada. La clave de sesión solo se envía al API de mensajes.
        var respuesta = enviar(HttpRequest.newBuilder(foto.uri()).timeout(Duration.ofSeconds(12))
                .header("Origin", "https://web.whatsapp.com").GET().build(), MAX_CIFRADO);
        if (respuesta.statusCode() == 404 || respuesta.statusCode() == 410) throw new ReporteException(FOTO_INVALIDA);
        verificarRespuesta(respuesta);
        var bytes = descifrar(respuesta.body(), foto.clave());
        if (bytes.length > ImagenValidada.MAX_BYTES) throw new ReporteException(FOTO_GRANDE);
        return new FotoContenido(foto.mime(), bytes);
    }

    static byte[] descifrar(byte[] archivo, byte[] mediaKey) {
        int finCifrado = archivo.length - MAC_BYTES;
        if (mediaKey.length != 32 || finCifrado < BLOQUE_AES || finCifrado % BLOQUE_AES != 0) {
            throw new ReporteException(FOTO_INVALIDA);
        }
        try {
            var claves = clavesImagen(mediaKey);
            var iv = Arrays.copyOfRange(claves, 0, BLOQUE_AES);
            var verificador = hmac(Arrays.copyOfRange(claves, 48, 80));
            verificador.update(iv);
            verificador.update(archivo, 0, finCifrado);
            if (!MessageDigest.isEqual(Arrays.copyOf(verificador.doFinal(), MAC_BYTES),
                    Arrays.copyOfRange(archivo, finCifrado, archivo.length))) {
                throw new ReporteException(FOTO_INVALIDA);
            }
            var cifrador = Cipher.getInstance("AES/CBC/PKCS5Padding");
            cifrador.init(Cipher.DECRYPT_MODE, new SecretKeySpec(Arrays.copyOfRange(claves, 16, 48), "AES"),
                    new IvParameterSpec(iv));
            return cifrador.doFinal(archivo, 0, finCifrado);
        } catch (GeneralSecurityException e) {
            throw new ReporteException(FOTO_INVALIDA);
        }
    }

    private static byte[] clavesImagen(byte[] mediaKey) throws GeneralSecurityException {
        // HKDF-SHA256 con sal vacía e info «WhatsApp Image Keys». Solo se requieren los primeros 80 bytes.
        var expandir = hmac(hmac(new byte[32]).doFinal(mediaKey));
        var claves = new byte[96];
        byte[] anterior = new byte[0];
        for (int bloque = 1; bloque <= 3; bloque++) {
            expandir.update(anterior);
            expandir.update(CONTEXTO_IMAGEN);
            anterior = expandir.doFinal(new byte[]{(byte) bloque});
            System.arraycopy(anterior, 0, claves, (bloque - 1) * 32, 32);
        }
        return claves;
    }

    private static Mac hmac(byte[] clave) throws GeneralSecurityException {
        var mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(clave, "HmacSHA256"));
        return mac;
    }

    private HttpResponse<byte[]> enviar(HttpRequest solicitud, int limite) {
        try {
            return http.send(solicitud, info -> new CuerpoHttpLimitado(limite));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ReporteException(STORAGE_NO_DISPONIBLE);
        } catch (IOException e) {
            if (limite == MAX_CIFRADO && (e instanceof CuerpoHttpLimitado.LimiteExcedido
                    || e.getCause() instanceof CuerpoHttpLimitado.LimiteExcedido)) {
                throw new ReporteException(FOTO_GRANDE);
            }
            throw new ReporteException(STORAGE_NO_DISPONIBLE);
        }
    }

    private static void verificarRespuesta(HttpResponse<?> respuesta) {
        if (respuesta.statusCode() < 200 || respuesta.statusCode() >= 300) {
            throw new ReporteException(STORAGE_NO_DISPONIBLE);
        }
    }
}
