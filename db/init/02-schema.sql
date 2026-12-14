
ALTER TABLE sensor_reading ADD COLUMN IF NOT EXISTS water_status SMALLINT;

CREATE TABLE IF NOT EXISTS watering_schedule (
    id                BIGSERIAL PRIMARY KEY,
    day_of_week       INTEGER     NOT NULL CHECK (day_of_week BETWEEN 1 AND 7),
    start_time        TIME        NOT NULL,
    duration_seconds  INTEGER     NOT NULL CHECK (duration_seconds > 0),
    enabled           BOOLEAN     NOT NULL DEFAULT TRUE,
    last_triggered_on DATE,
    created_at        TIMESTAMPTZ NOT NULL,
    updated_at        TIMESTAMPTZ NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_watering_schedule_day
    ON watering_schedule (day_of_week);

CREATE TABLE IF NOT EXISTS watering_schedule_skip (
    id          BIGSERIAL PRIMARY KEY,
    schedule_id BIGINT NOT NULL REFERENCES watering_schedule (id) ON DELETE CASCADE,
    skip_date   DATE   NOT NULL,
    CONSTRAINT uq_watering_schedule_skip UNIQUE (schedule_id, skip_date)
);

CREATE TABLE IF NOT EXISTS watering_log (
    id                         BIGSERIAL PRIMARY KEY,
    source                     VARCHAR(20) NOT NULL,
    schedule_id                BIGINT REFERENCES watering_schedule (id) ON DELETE SET NULL,
    status                     VARCHAR(20) NOT NULL,
    requested_duration_seconds INTEGER,
    started_at                 TIMESTAMPTZ NOT NULL,
    ended_at                   TIMESTAMPTZ,
    actual_duration_seconds    INTEGER,
    stop_reason                VARCHAR(30),
    restore_mode               VARCHAR(20),
    message                    VARCHAR(255)
);

CREATE INDEX IF NOT EXISTS idx_watering_log_started_at
    ON watering_log (started_at DESC);

CREATE UNIQUE INDEX IF NOT EXISTS uq_watering_log_single_running
    ON watering_log ((1)) WHERE status = 'RUNNING';

CREATE TABLE IF NOT EXISTS notification (
    id         BIGSERIAL PRIMARY KEY,
    type       VARCHAR(30)  NOT NULL,
    message    VARCHAR(255) NOT NULL,
    created_at TIMESTAMPTZ  NOT NULL,
    read_at    TIMESTAMPTZ
);

CREATE INDEX IF NOT EXISTS idx_notification_created_at
    ON notification (created_at DESC);
