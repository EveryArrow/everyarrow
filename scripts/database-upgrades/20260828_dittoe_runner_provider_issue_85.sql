\set ON_ERROR_STOP on

DO $migration$
BEGIN
    IF to_regclass('pipeline.pipeline_metadata_status') IS NULL THEN
        RAISE EXCEPTION 'Required table pipeline.pipeline_metadata_status does not exist';
    END IF;
END
$migration$;

UPDATE pipeline.pipeline_metadata_status
SET instance_provider = CASE upper(instance_provider)
    WHEN 'LOCAL' THEN 'DOCKER'
    WHEN 'AWS' THEN 'EC2'
END
WHERE upper(instance_provider) IN ('LOCAL', 'AWS');

DO $migration$
BEGIN
    IF NOT EXISTS (
        SELECT 1
        FROM pg_constraint
        WHERE conrelid = 'pipeline.pipeline_metadata_status'::regclass
          AND conname = 'pipeline_metadata_status_instance_provider_check'
    ) THEN
        ALTER TABLE pipeline.pipeline_metadata_status
            ADD CONSTRAINT pipeline_metadata_status_instance_provider_check
            CHECK (instance_provider IS NULL OR instance_provider IN ('DOCKER', 'EC2'));
    END IF;
END
$migration$;
