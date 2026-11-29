package pe.arequipa.accesible.infrastructure.whatsapp;

import pe.arequipa.accesible.application.usecase.ReportesUseCase.FotoContenido;

public interface WhatsAppMensajeria {
    FotoContenido foto(String referencia);
    void responder(String destinatario, String texto);
}
