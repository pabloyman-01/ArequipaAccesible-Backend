CREATE TABLE reporte_publicacion (
    reporte_id bigint PRIMARY KEY REFERENCES reportes(id),
    publicada boolean NOT NULL
);
ALTER TABLE reporte_publicacion ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON reporte_publicacion FROM PUBLIC;
CREATE INDEX reporte_publicacion_activa_idx ON reporte_publicacion(reporte_id) WHERE publicada;
