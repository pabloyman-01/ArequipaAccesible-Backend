# Chatbot de WhatsApp para Arequipa Accesible

El piloto HU04 puede usar WasenderAPI o WhatsApp Cloud API de Meta. Atiende conversaciones iniciadas por el ciudadano y registra los reportes en su cuenta de Arequipa Accesible.

## Flujo del ciudadano

1. Abre **Mi cuenta** en la web y genera un código de WhatsApp. Pulsa **Abrir chat en WhatsApp** y pega allí el código. Vence en 10 minutos y se consume al abrir un borrador.
2. Elige el tipo de barrera del catálogo, envía una foto JPG o PNG de hasta 5 MB y comparte la ubicación desde **Adjuntar → Ubicación**.
3. Indica el distrito, la severidad, una referencia y la descripción. El bot muestra un resumen para que puedas revisarlo.
4. Escribe **CONFIRMAR** para registrar el reporte o **CANCELAR** para descartar el borrador. Al registrar, el bot devuelve el código `ARQ-AAAA-NNNNNN` y el estado inicial **RECIBIDO**. El seguimiento se hace en **Mis Reportes**.

El borrador vence tras 30 minutos de inactividad. La ubicación debe estar en el área configurada del piloto. La foto queda en el mismo bucket privado que usa la web y los reportes del chat se crean sin publicación automática en el mapa.

## Implementación

- Angular muestra **Reportar por WhatsApp** en **Mi cuenta** cuando el backend habilita el canal. La emisión del código requiere un JWT de ciudadano activo y se devuelve con `Cache-Control: no-store`.
- El webhook de Meta valida el desafío y el HMAC-SHA256 sobre los bytes originales. El webhook de WasenderAPI compara `X-Webhook-Signature` con el secreto de la sesión. Los eventos admitidos se guardan en PostgreSQL antes de devolver 200.
- WasenderAPI solo encola mensajes de chats directos cuando hay un borrador activo, un código válido o una solicitud explícita con `REPORTAR`. Descarga la evidencia cifrada desde WhatsApp y verifica su integridad antes de descifrarla en el backend.
- El procesador usa el ID del mensaje para descartar entregas repetidas. La solicitud del borrador identifica la creación del reporte, incluso si hace falta procesar de nuevo una confirmación cuyo reporte ya se guardó. Si el proveedor devuelve un fallo, el reporte sigue visible en la web.
- La migración V9 mantiene el canal de origen y agrega tablas privadas para códigos, borradores y mensajes. El código solo se guarda como hash. Al terminar el envío se purga su texto y remitente. Los IDs de mensajes se retienen ocho días para reconocer reintentos de entrega.
- El flujo reutiliza `ReportesUseCase`, el catálogo activo, el límite de reportes por ciudadano, la validación de imágenes y el almacenamiento privado. Los cambios de V9 se prueban con Flyway y PostgreSQL desechable.

## Activación del piloto

Aplica V9 con Flyway en la base de desarrollo, ejecuta `ops/configure-runtime-role.sql` para el rol de aplicación y configura el bucket privado y el área piloto. El backend debe recibir webhooks en una URL HTTPS. Configura `WHATSAPP_FRONTEND_URL` con el origen HTTPS del frontend y `WHATSAPP_PUBLIC_NUMBER` con el número vinculado, incluido el prefijo internacional.

### WasenderAPI

1. En **WhatsApp Sessions** abre o crea la sesión del número. Desde el teléfono, abre **Dispositivos vinculados → Vincular un dispositivo** y escanea el QR que muestra el panel. Comprueba que el estado sea **Connected**.
2. Coloca la clave de esa sesión en `WASENDER_API_KEY` y el secreto de su webhook en `WASENDER_WEBHOOK_SECRET`. Carga estos valores en el entorno del backend. Los dos valores se muestran en la configuración de la sesión.
3. Selecciona `WHATSAPP_PROVEEDOR=wasender` y habilita `WHATSAPP_HABILITADO=true` cuando el entorno tenga las variables. En la sesión de WasenderAPI configura la URL `https://<backend-de-prueba>/api/whatsapp/wasender/webhook` y activa **Personal Message Received** (`messages-personal.received`).
4. Desde otro teléfono, envía **REPORTAR** para recibir instrucciones o pega el código emitido en **Mi cuenta**. Ejecuta los escenarios de aceptación.

[Vincular la sesión](https://www.wasenderapi.com/api-docs/getting-started/getting-started-with-wasenderapi) · [Configurar el webhook](https://app.wasenderapi.com/api-docs/webhooks/webhook-setup/)

### Meta Cloud API

1. En Meta for Developers agrega **WhatsApp** a la app. En **WhatsApp → API Setup**, selecciona el número de prueba de Meta o registra el número de WhatsApp Business del piloto. Para el número de prueba, agrega y verifica el teléfono receptor de la prueba en el panel de Meta.
2. Identifica el **Phone Number ID** y la versión de Graph de la app. Prepara un token con permiso `whatsapp_business_messaging`, el **App Secret** y un token aleatorio para verificar el webhook. El **Phone Number ID** es un identificador de Meta distinto del número que abre el ciudadano.
3. Usa un backend y un frontend de prueba, con sus ramas de integración y una base de desarrollo. Aplica V9 con Flyway, ejecuta `ops/configure-runtime-role.sql` para el rol de aplicación y configura el bucket privado y el área piloto.
4. Configura las variables del servidor según `.env.example`. En Render, guárdalas en **Environment** del backend. `WHATSAPP_FRONTEND_URL` debe ser el origen HTTPS del frontend de prueba y `WHATSAPP_PUBLIC_NUMBER` el número del piloto con su prefijo internacional. Guarda `WHATSAPP_ACCESS_TOKEN`, `WHATSAPP_APP_SECRET` y `WHATSAPP_VERIFY_TOKEN` como secretos. Habilita `WHATSAPP_HABILITADO=true` cuando el entorno tenga todas las variables.
5. En **WhatsApp → Configuration**, registra el callback `https://<backend-de-prueba>/api/whatsapp/webhook` con el mismo token de verificación y suscribe el campo `messages`. Si la app usa una cuenta empresarial propia, verifica también que la app está suscrita a esa cuenta en Meta.
6. Abre **Mi cuenta** en el frontend de prueba, inicia el chat con el número del piloto y ejecuta los escenarios siguientes. Confirma que puedes abrir tu reporte desde **Mis Reportes**.

[Guía de WhatsApp Cloud API de Meta](https://developers.facebook.com/documentation/business-messaging/whatsapp/overview/) · [Verificación y firma de webhooks](https://developers.facebook.com/docs/graph-api/webhooks/getting-started/)

## Escenarios de aceptación

| Escenario | Resultado esperado |
| --- | --- |
| Envío completo con foto y ubicación del área piloto | El chat devuelve un código ARQ y **RECIBIDO**. El mismo código aparece en **Mis Reportes** del titular. |
| Código vencido o ya consumido | El chat ofrece volver a **Mi cuenta** para emitir otro código. |
| Foto inválida, ubicación fuera del área o cancelación | El chat pide corregir el dato o descarta el borrador. La base conserva únicamente los reportes confirmados. |
| El proveedor entrega dos veces la misma confirmación | Se conserva un solo reporte, una sola foto y una sola respuesta que devuelve el código. |

Para la evidencia con datos reales, captura el final del chat con el código ARQ y el estado **RECIBIDO**, y la fila con ese mismo código en **Mis Reportes**. Oculta el código temporal de vinculación, el teléfono y cualquier dato personal en las capturas.

## Después del piloto

HU06 requiere verificar el destinatario y su consentimiento para recibir avisos. El cambio de estado ya registra un historial. La siguiente etapa puede escribir un aviso en una bandeja de salida en la misma transacción de la transición, con una clave única por cambio y canal. El remitente procesa la bandeja fuera de esa transacción, registra el resultado y usa una plantilla utility aprobada para avisos por WhatsApp fuera de la ventana de conversación, con correo transaccional como alternativa.

El flujo guiado cubre HU04. La extracción por lenguaje natural de HU-IA03 es una etapa opcional que debe conservar la revisión del ciudadano antes del envío.
