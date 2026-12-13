BEGIN;

DO $$
BEGIN
    IF to_regclass('device') IS NOT NULL AND NOT EXISTS (
        SELECT 1 FROM pg_attribute
        WHERE attrelid = to_regclass('device') AND attname = 'device_id'
          AND atttypid = 'varchar'::regtype AND NOT attisdropped
    ) THEN
        RAISE EXCEPTION 'The existing device table is incompatible with the MQTT device schema'
            USING HINT = 'Use a separate database initialized with migrations 01 through 03, or migrate the legacy hardware_id schema first.';
    END IF;
END $$;

CREATE TABLE IF NOT EXISTS device (
    device_id VARCHAR(32) PRIMARY KEY CHECK (device_id ~ '^[A-Za-z0-9_-]{1,32}$'),
    display_name VARCHAR(100) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    mqtt_session VARCHAR(36),
    last_status_received_at TIMESTAMPTZ,
    online BOOLEAN NOT NULL DEFAULT FALSE,
    pump BOOLEAN,
    water BOOLEAN,
    mode VARCHAR(20),
    stop_reason VARCHAR(30),
    remaining_seconds INTEGER
);

CREATE TABLE IF NOT EXISTS device_command (
    command_id VARCHAR(36) PRIMARY KEY,
    device_id VARCHAR(32) NOT NULL REFERENCES device (device_id),
    action VARCHAR(20) NOT NULL,
    duration_seconds INTEGER,
    source VARCHAR(20) NOT NULL,
    schedule_id BIGINT,
    state VARCHAR(25) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL,
    attempts INTEGER NOT NULL DEFAULT 0,
    first_sent_at TIMESTAMPTZ,
    next_attempt_at TIMESTAMPTZ NOT NULL,
    acknowledged_at TIMESTAMPTZ,
    code VARCHAR(40),
    message VARCHAR(255),
    ack_pump BOOLEAN,
    ack_water BOOLEAN,
    ack_mode VARCHAR(20)
);

CREATE INDEX IF NOT EXISTS idx_device_command_dispatch
    ON device_command (next_attempt_at) WHERE state IN ('PENDING', 'PUBLISHED');
CREATE INDEX IF NOT EXISTS idx_device_command_device_created
    ON device_command (device_id, created_at DESC);
CREATE UNIQUE INDEX IF NOT EXISTS uq_device_command_in_flight
    ON device_command (device_id) WHERE state IN ('PENDING', 'PUBLISHED');

ALTER TABLE sensor_reading ADD COLUMN IF NOT EXISTS device_id VARCHAR(32) REFERENCES device (device_id);
ALTER TABLE watering_schedule ADD COLUMN IF NOT EXISTS device_id VARCHAR(32) REFERENCES device (device_id);
ALTER TABLE watering_log ADD COLUMN IF NOT EXISTS device_id VARCHAR(32) REFERENCES device (device_id);
ALTER TABLE watering_log ADD COLUMN IF NOT EXISTS command_id VARCHAR(36) REFERENCES device_command (command_id);
ALTER TABLE notification ADD COLUMN IF NOT EXISTS device_id VARCHAR(32) REFERENCES device (device_id);

DROP INDEX IF EXISTS uq_watering_log_single_running;
CREATE UNIQUE INDEX IF NOT EXISTS uq_watering_log_device_running
    ON watering_log (device_id) WHERE status = 'RUNNING' AND device_id IS NOT NULL;
CREATE UNIQUE INDEX IF NOT EXISTS uq_watering_log_command
    ON watering_log (command_id) WHERE command_id IS NOT NULL;
CREATE INDEX IF NOT EXISTS idx_sensor_reading_device_recorded
    ON sensor_reading (device_id, recorded_at DESC, entry_id DESC);
CREATE INDEX IF NOT EXISTS idx_watering_schedule_device_day
    ON watering_schedule (device_id, day_of_week);
CREATE INDEX IF NOT EXISTS idx_watering_log_device_started
    ON watering_log (device_id, started_at DESC);
CREATE INDEX IF NOT EXISTS idx_notification_device_created
    ON notification (device_id, created_at DESC);

-- Use a DB sequence for all new samples. Time-based IDs from previous runs
-- remain valid. Serialize initialization with inserts during the migration.
LOCK TABLE sensor_reading IN SHARE ROW EXCLUSIVE MODE;
CREATE SEQUENCE IF NOT EXISTS sensor_reading_entry_id_seq OWNED BY sensor_reading.entry_id;
SELECT setval('sensor_reading_entry_id_seq', GREATEST(
    COALESCE((SELECT MAX(entry_id) FROM sensor_reading), 0),
    (SELECT last_value FROM sensor_reading_entry_id_seq)
));
ALTER TABLE sensor_reading ALTER COLUMN entry_id SET DEFAULT nextval('sensor_reading_entry_id_seq');

COMMIT;
