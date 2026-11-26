CREATE TABLE autorizacion_reporte (
    titular_id uuid PRIMARY KEY REFERENCES usuarios(id),
    codigo_hash char(64) NOT NULL UNIQUE CHECK (codigo_hash ~ '^[a-f0-9]{64}$'),
    vence_en timestamptz NOT NULL,
    consumido_por uuid REFERENCES usuarios(id),
    consumido_en timestamptz,
    CHECK ((consumido_por IS NULL) = (consumido_en IS NULL)),
    CHECK (consumido_por IS DISTINCT FROM titular_id)
);
ALTER TABLE autorizacion_reporte ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON autorizacion_reporte FROM PUBLIC;
