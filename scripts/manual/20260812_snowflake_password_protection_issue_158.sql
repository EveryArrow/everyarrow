BEGIN;

UPDATE connector.supported_server_properties
SET is_protected = true
WHERE supported_server_id = (
        SELECT id
        FROM connector.supported_servers
        WHERE name = 'Snowflake'
    )
  AND property_key = 'password'
  AND is_protected IS DISTINCT FROM true;

DO $migration$
BEGIN
    IF NOT EXISTS (
        SELECT 1
        FROM connector.supported_server_properties property
        JOIN connector.supported_servers server
          ON server.id = property.supported_server_id
        WHERE server.name = 'Snowflake'
          AND property.property_key = 'password'
          AND property.is_protected = true
    ) THEN
        RAISE EXCEPTION 'Snowflake password property must be registered as protected';
    END IF;
END
$migration$;

COMMIT;
