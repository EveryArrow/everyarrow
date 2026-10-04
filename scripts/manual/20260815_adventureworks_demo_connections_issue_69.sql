DO $$
DECLARE
    next_property_id integer;
BEGIN
    UPDATE connector.supported_server_properties
    SET display_name = 'Object Prefix',
        default_value = NULL,
        is_required = false,
        order_id = 6,
        is_protected = false
    WHERE supported_server_id = 19
      AND property_key = 's3Prefix';

    IF NOT FOUND THEN
        SELECT GREATEST(COALESCE(MAX(id), 0) + 1, 76)
        INTO next_property_id
        FROM connector.supported_server_properties;

        INSERT INTO connector.supported_server_properties (
            id, supported_server_id, property_key, display_name,
            default_value, is_required, order_id, is_protected
        ) VALUES (
            next_property_id, 19, 's3Prefix', 'Object Prefix',
            NULL, false, 6, false
        );
    END IF;

    UPDATE connector.supported_server_properties
    SET display_name = 'Session Token',
        default_value = NULL,
        is_required = false,
        order_id = 3,
        is_protected = true
    WHERE supported_server_id = 19
      AND property_key = 's3SessionToken';

    IF NOT FOUND THEN
        SELECT GREATEST(COALESCE(MAX(id), 0) + 1, 77)
        INTO next_property_id
        FROM connector.supported_server_properties;

        INSERT INTO connector.supported_server_properties (
            id, supported_server_id, property_key, display_name,
            default_value, is_required, order_id, is_protected
        ) VALUES (
            next_property_id, 19, 's3SessionToken', 'Session Token',
            NULL, false, 3, true
        );
    END IF;
END
$$;

UPDATE connector.customer_server
SET name = 'AdventureWorks PostgreSQL Source',
    updated_at = now()
WHERE id = 900001
  AND name = 'Demo PostgreSQL Source';
