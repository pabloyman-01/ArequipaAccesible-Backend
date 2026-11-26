CREATE TABLE areas_municipales (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    codigo varchar(40) NOT NULL UNIQUE CHECK (length(trim(codigo)) > 0),
    nombre varchar(120) NOT NULL CHECK (length(trim(nombre)) > 0),
    activa boolean NOT NULL DEFAULT true
);
CREATE TABLE reporte_asignacion (
    reporte_id bigint PRIMARY KEY REFERENCES reportes(id),
    area_id bigint NOT NULL REFERENCES areas_municipales(id),
    actor_id uuid NOT NULL REFERENCES usuarios(id),
    asignado_en timestamptz NOT NULL
);
ALTER TABLE areas_municipales ENABLE ROW LEVEL SECURITY;
ALTER TABLE reporte_asignacion ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON areas_municipales, reporte_asignacion FROM PUBLIC;
