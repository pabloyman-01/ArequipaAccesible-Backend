package pe.arequipa.accesible.infrastructure.whatsapp;

import com.fasterxml.jackson.databind.JsonNode;
import java.net.URI;
import java.util.Base64;
import java.util.Locale;

/** Referencia transitoria de una foto cifrada enviada por WhatsApp. */
public record WasenderFoto(String url, String mediaKey, String mime, long longitud) {
    public static WasenderFoto desde(JsonNode imagen) {
        String link = imagen.path("url").asText();
        String ruta = imagen.path("directPath").asText();
        if ((link.isBlank() || link.startsWith("https://a.whatsapp.net/")) && ruta.length() <= 2048
                && ruta.startsWith("/") && !ruta.startsWith("//")) {
            link = "https://mmg.whatsapp.net" + ruta;
        }
        return new WasenderFoto(link, imagen.path("mediaKey").asText(), imagen.path("mimetype").asText(),
                imagen.path("fileLength").asLong(-1));
    }

    URI uri() {
        if (url == null || url.length() > 2072) throw new IllegalArgumentException("URL de foto inválida");
        URI uri = URI.create(url);
        String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(Locale.ROOT);
        if (!"https".equalsIgnoreCase(uri.getScheme()) || !host.endsWith(".whatsapp.net")
                || uri.getUserInfo() != null || (uri.getPort() != -1 && uri.getPort() != 443)
                || uri.getFragment() != null) {
            throw new IllegalArgumentException("Origen de foto inválido");
        }
        return uri;
    }

    byte[] clave() {
        if (mediaKey == null || !mediaKey.matches("[A-Za-z0-9+/_-]{43}=?")) {
            throw new IllegalArgumentException("Clave de foto inválida");
        }
        var clave = Base64.getDecoder().decode(mediaKey.replace('-', '+').replace('_', '/'));
        if (clave.length != 32) throw new IllegalArgumentException("Clave de foto inválida");
        return clave;
    }

    public boolean valida() {
        if (!("image/jpeg".equals(mime) || "image/png".equals(mime))) return false;
        try {
            uri();
            clave();
            return true;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }
}
