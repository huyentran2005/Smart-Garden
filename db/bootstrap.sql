SELECT pg_advisory_lock(hashtext(current_database()), hashtext('smartgarden_mqtt bootstrap'));
CREATE SCHEMA IF NOT EXISTS smartgarden_mqtt;
SET search_path TO smartgarden_mqtt;

-- Migration 02 installs a per-database constraint that migration 04 replaces with a per-device one.
SELECT to_regclass('device_command') IS NULL AS needs_mqtt_schema \gset
\if :needs_mqtt_schema
    \ir base/01-schema.sql
    \ir base/02-schema.sql
    \ir base/03-preserve-watering-history.sql
    \ir backend/04-mqtt-devices.sql
\endif

SELECT EXISTS (
    SELECT 1 FROM pg_attribute
    WHERE attrelid = to_regclass('app_user') AND attname = 'id'
      AND atttypid = 'uuid'::regtype AND NOT attisdropped
) AS needs_bigint_ids \gset
\if :needs_bigint_ids
    \ir backend/06-convert-uuid-ids-to-bigint.sql
\endif

SELECT to_regclass('garden_device_assignment') IS NULL OR NOT EXISTS (
    SELECT 1 FROM pg_attribute
    WHERE attrelid = to_regclass('watering_schedule') AND attname = 'archived_garden_id'
      AND atttypid = 'bigint'::regtype AND NOT attisdropped
) AS needs_gardens_schema \gset
\if :needs_gardens_schema
    \ir backend/05-users-and-gardens.sql
\endif

SELECT pg_advisory_unlock(hashtext(current_database()), hashtext('smartgarden_mqtt bootstrap'));
