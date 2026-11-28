package pe.arequipa.accesible.infrastructure.http;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Flow;

/** Aplica el límite mientras llegan los bytes, incluso si el servidor omite Content-Length. */
public final class CuerpoHttpLimitado implements HttpResponse.BodySubscriber<byte[]> {
    public static final class LimiteExcedido extends IOException {}

    private final int max;
    private final ByteArrayOutputStream contenido = new ByteArrayOutputStream();
    private final CompletableFuture<byte[]> resultado = new CompletableFuture<>();
    private Flow.Subscription suscripcion;

    public CuerpoHttpLimitado(int max) {
        this.max = max;
    }

    @Override public CompletionStage<byte[]> getBody() { return resultado; }
    @Override public void onSubscribe(Flow.Subscription nueva) {
        suscripcion = nueva;
        nueva.request(1);
    }
    @Override public void onNext(List<ByteBuffer> buffers) {
        for (var buffer : buffers) {
            if (buffer.remaining() > max - contenido.size()) {
                suscripcion.cancel();
                resultado.completeExceptionally(new LimiteExcedido());
                return;
            }
            var bytes = new byte[buffer.remaining()];
            buffer.get(bytes);
            contenido.writeBytes(bytes);
        }
        suscripcion.request(1);
    }
    @Override public void onError(Throwable e) { resultado.completeExceptionally(e); }
    @Override public void onComplete() { resultado.complete(contenido.toByteArray()); }
}
