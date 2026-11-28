ALTER TABLE reportes DROP CONSTRAINT reportes_canal_check;
ALTER TABLE reportes ADD COLUMN whatsapp_solicitud_id uuid UNIQUE;
ALTER TABLE reportes ADD CONSTRAINT reportes_canal_check CHECK (
    (canal = 'WEB' AND whatsapp_solicitud_id IS NULL) OR
    (canal = 'WHATSAPP' AND whatsapp_solicitud_id IS NOT NULL)
);

CREATE TABLE whatsapp_codigo (
    ciudadano_id uuid PRIMARY KEY REFERENCES usuarios(id),
    codigo_hash char(64) NOT NULL UNIQUE,
    vence_en timestamptz NOT NULL
);
CREATE INDEX whatsapp_codigo_vencimiento_idx ON whatsapp_codigo(vence_en);

CREATE TABLE whatsapp_borrador (
    remitente varchar(15) PRIMARY KEY,
    datos jsonb NOT NULL,
    vence_en timestamptz NOT NULL
);
CREATE INDEX whatsapp_borrador_vencimiento_idx ON whatsapp_borrador(vence_en);

CREATE TABLE whatsapp_mensaje (
    id varchar(255) PRIMARY KEY,
    orden bigint GENERATED ALWAYS AS IDENTITY UNIQUE,
    remitente varchar(15),
    entrada jsonb,
    respuesta text,
    estado varchar(10) NOT NULL DEFAULT 'NUEVO'
        CHECK (estado IN ('NUEVO','LISTO','ENVIANDO','ENVIADO','FALLIDO')),
    recibido_en timestamptz NOT NULL DEFAULT clock_timestamp(),
    cambiado_en timestamptz NOT NULL DEFAULT clock_timestamp()
);
CREATE INDEX whatsapp_mensaje_trabajo_idx ON whatsapp_mensaje(estado, orden)
    WHERE estado IN ('NUEVO','LISTO','ENVIANDO');
CREATE INDEX whatsapp_mensaje_remitente_idx ON whatsapp_mensaje(remitente, orden)
    WHERE estado IN ('NUEVO','LISTO','ENVIANDO');
CREATE INDEX whatsapp_mensaje_retencion_idx ON whatsapp_mensaje(recibido_en);

ALTER TABLE whatsapp_codigo ENABLE ROW LEVEL SECURITY;
ALTER TABLE whatsapp_borrador ENABLE ROW LEVEL SECURITY;
ALTER TABLE whatsapp_mensaje ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON whatsapp_codigo, whatsapp_borrador, whatsapp_mensaje FROM PUBLIC;
DO $privilegios$
DECLARE cliente text;
BEGIN
    FOREACH cliente IN ARRAY ARRAY['anon', 'authenticated'] LOOP
        IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = cliente) THEN
            EXECUTE format(
                'REVOKE ALL ON whatsapp_codigo, whatsapp_borrador, whatsapp_mensaje FROM %I', cliente
            );
        END IF;
    END LOOP;
END $privilegios$;
