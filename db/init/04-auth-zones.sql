BEGIN;

CREATE TABLE IF NOT EXISTS app_user (
    id BIGSERIAL PRIMARY KEY,
    email VARCHAR(254) NOT NULL,
    password_hash VARCHAR(60) NOT NULL,
    display_name VARCHAR(100) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL
);
CREATE UNIQUE INDEX IF NOT EXISTS uq_app_user_email ON app_user (lower(email));

CREATE TABLE IF NOT EXISTS device (
    id BIGSERIAL PRIMARY KEY,
    hardware_id VARCHAR(18) NOT NULL UNIQUE,
    owner_id BIGINT REFERENCES app_user(id),
    display_name VARCHAR(100),
    last_ip VARCHAR(15),
    last_seen_at TIMESTAMPTZ,
    claimed_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL,
    UNIQUE (id, owner_id)
);
CREATE INDEX IF NOT EXISTS idx_device_owner ON device (owner_id);

CREATE TABLE IF NOT EXISTS zone (
    id BIGSERIAL PRIMARY KEY,
    owner_id BIGINT NOT NULL REFERENCES app_user(id),
    name VARCHAR(100) NOT NULL,
    device_id BIGINT NOT NULL UNIQUE,
    latitude DOUBLE PRECISION CHECK (latitude BETWEEN -90 AND 90),
    longitude DOUBLE PRECISION CHECK (longitude BETWEEN -180 AND 180),
    note VARCHAR(500),
    created_at TIMESTAMPTZ NOT NULL,
    UNIQUE (id, owner_id),
    FOREIGN KEY (device_id, owner_id) REFERENCES device (id, owner_id)
);
CREATE INDEX IF NOT EXISTS idx_zone_owner ON zone (owner_id);

-- The first application removes legacy rows with no known owner. Reapplication preserves scoped data.
DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = current_schema() AND table_name = 'sensor_reading' AND column_name = 'device_id'
    ) THEN
        TRUNCATE sensor_reading, watering_schedule_skip, watering_schedule, watering_log, notification;
    END IF;
END $$;

ALTER TABLE sensor_reading ADD COLUMN IF NOT EXISTS device_id BIGINT NOT NULL REFERENCES device(id);
ALTER TABLE watering_schedule ADD COLUMN IF NOT EXISTS zone_id BIGINT NOT NULL REFERENCES zone(id) ON DELETE CASCADE;
ALTER TABLE watering_log ADD COLUMN IF NOT EXISTS zone_id BIGINT NOT NULL REFERENCES zone(id) ON DELETE CASCADE;
ALTER TABLE notification ADD COLUMN IF NOT EXISTS user_id BIGINT NOT NULL REFERENCES app_user(id);
ALTER TABLE notification ADD COLUMN IF NOT EXISTS zone_id BIGINT;
DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conrelid = 'notification'::regclass AND conname = 'fk_notification_zone_owner'
    ) THEN
        ALTER TABLE notification ADD CONSTRAINT fk_notification_zone_owner
            FOREIGN KEY (zone_id, user_id) REFERENCES zone(id, owner_id) ON DELETE CASCADE;
    END IF;
END $$;

DROP INDEX IF EXISTS idx_sensor_reading_recorded_at;
DROP INDEX IF EXISTS idx_watering_schedule_day;
DROP INDEX IF EXISTS idx_watering_log_started_at;
DROP INDEX IF EXISTS idx_notification_created_at;
DROP INDEX IF EXISTS uq_watering_log_single_running;

CREATE INDEX IF NOT EXISTS idx_sensor_reading_device_time ON sensor_reading (device_id, recorded_at DESC);
CREATE INDEX IF NOT EXISTS idx_watering_schedule_zone_day ON watering_schedule (zone_id, day_of_week);
CREATE INDEX IF NOT EXISTS idx_watering_log_zone_time ON watering_log (zone_id, started_at DESC);
CREATE UNIQUE INDEX IF NOT EXISTS uq_watering_log_zone_running ON watering_log (zone_id) WHERE status = 'RUNNING';
CREATE INDEX IF NOT EXISTS idx_notification_user_time ON notification (user_id, created_at DESC);
CREATE UNIQUE INDEX IF NOT EXISTS uq_notification_unread
    ON notification (user_id, zone_id, type) NULLS NOT DISTINCT WHERE read_at IS NULL;

COMMIT;
