CREATE TABLE IF NOT EXISTS sensor_reading (
    entry_id      BIGINT PRIMARY KEY,
    recorded_at   TIMESTAMPTZ NOT NULL,
    temp          DOUBLE PRECISION,
    air_humidity  DOUBLE PRECISION,
    soil          DOUBLE PRECISION,
    light         DOUBLE PRECISION,
    pump_status   SMALLINT 
);

CREATE INDEX IF NOT EXISTS idx_sensor_reading_recorded_at
    ON sensor_reading (recorded_at DESC);