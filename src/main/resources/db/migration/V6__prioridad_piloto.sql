CREATE TABLE reporte_prioridad (
    reporte_id bigint PRIMARY KEY REFERENCES reportes(id),
    tipo varchar(24) NOT NULL CHECK (tipo IN ('VEREDA_DANADA','SIN_RAMPA','RAMPA_DETERIORADA','OBSTACULO','DESNIVEL')),
    zona_sensible boolean NOT NULL,
    flujo_peatonal smallint NOT NULL CHECK (flujo_peatonal BETWEEN 1 AND 5),
    correccion varchar(5) CHECK (correccion IN ('BAJA','MEDIA','ALTA')),
    actor_id uuid NOT NULL REFERENCES usuarios(id),
    actualizado_en timestamptz NOT NULL DEFAULT clock_timestamp()
);
ALTER TABLE reporte_prioridad ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON reporte_prioridad FROM PUBLIC;
CREATE INDEX reportes_cercanos_abiertos_idx ON reportes(latitud, longitud)
    WHERE estado NOT IN ('ATENDIDO', 'RECHAZADO');
