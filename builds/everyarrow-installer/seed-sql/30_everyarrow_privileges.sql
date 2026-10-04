\set ON_ERROR_STOP on

-- EveryArrow database ownership and runtime access policy.
-- This script is intentionally idempotent. The installer runs it for both
-- first-time initialization and existing Docker volumes.

BEGIN;

DO $administrator$
BEGIN
    IF NOT EXISTS (
        SELECT 1
        FROM pg_roles
        WHERE rolname = current_user
          AND rolsuper
    ) THEN
        RAISE EXCEPTION 'EveryArrow privilege installation must run as the PostgreSQL administrator';
    END IF;
END
$administrator$;

DO $retire_legacy_users$
DECLARE
    legacy_user text;
BEGIN
    FOREACH legacy_user IN ARRAY ARRAY[
        'ea_database_owner',
        'ea_registry_runtime',
        'ea_identity_sync',
        'ea_demo'
    ]
    LOOP
        IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = legacy_user) THEN
            EXECUTE format('ALTER ROLE %I NOLOGIN', legacy_user);
            EXECUTE format('REVOKE ALL PRIVILEGES ON DATABASE %I FROM %I', current_database(), legacy_user);
        END IF;
    END LOOP;
END
$retire_legacy_users$;

DO $roles$
DECLARE
    v_role text;
BEGIN
    FOREACH v_role IN ARRAY ARRAY[
        'ea_runtime',
        'ea_demo_runtime'
    ]
    LOOP
        IF NOT EXISTS (
            SELECT 1
            FROM pg_roles
            WHERE rolname = v_role
        ) THEN
            EXECUTE format('CREATE ROLE %I', v_role);
        END IF;
    END LOOP;
END
$roles$;

ALTER ROLE ea_runtime
    NOSUPERUSER NOCREATEDB NOCREATEROLE NOREPLICATION NOBYPASSRLS;
ALTER ROLE ea_demo_runtime
    NOSUPERUSER NOCREATEDB NOCREATEROLE NOREPLICATION NOBYPASSRLS;

DO $ownership$
DECLARE
    v_object record;
BEGIN
    EXECUTE format(
        'ALTER DATABASE %I OWNER TO %I',
        current_database(), current_user
    );

    FOR v_object IN
        SELECT nspname
        FROM pg_namespace
        WHERE nspname = ANY (ARRAY[
            'app_security',
            'connector',
            'console',
            'event_manager',
            'perch',
            'pipeline'
        ])
    LOOP
        EXECUTE format(
            'ALTER SCHEMA %I OWNER TO %I',
            v_object.nspname, current_user
        );
    END LOOP;

    FOR v_object IN
        SELECT
            namespace.nspname AS schema_name,
            object.relname AS object_name,
            object.relkind
        FROM pg_class AS object
        JOIN pg_namespace AS namespace
          ON namespace.oid = object.relnamespace
        WHERE namespace.nspname = ANY (ARRAY[
            'app_security',
            'connector',
            'console',
            'event_manager',
            'perch',
            'pipeline'
        ])
          AND object.relkind IN ('r', 'p', 'S', 'v', 'm', 'f')
    LOOP
        EXECUTE format(
            CASE v_object.relkind
                WHEN 'S' THEN 'ALTER SEQUENCE %I.%I OWNER TO %I'
                WHEN 'v' THEN 'ALTER VIEW %I.%I OWNER TO %I'
                WHEN 'm' THEN 'ALTER MATERIALIZED VIEW %I.%I OWNER TO %I'
                WHEN 'f' THEN 'ALTER FOREIGN TABLE %I.%I OWNER TO %I'
                ELSE 'ALTER TABLE %I.%I OWNER TO %I'
            END,
            v_object.schema_name,
            v_object.object_name, current_user
        );
    END LOOP;

    FOR v_object IN
        SELECT
            procedure.oid,
            procedure.prokind
        FROM pg_proc AS procedure
        JOIN pg_namespace AS namespace
          ON namespace.oid = procedure.pronamespace
        WHERE namespace.nspname = ANY (ARRAY[
            'app_security',
            'connector',
            'console',
            'event_manager',
            'perch',
            'pipeline'
        ])
    LOOP
        EXECUTE format(
            CASE v_object.prokind
                WHEN 'p' THEN 'ALTER PROCEDURE %s OWNER TO %I'
                WHEN 'a' THEN 'ALTER AGGREGATE %s OWNER TO %I'
                ELSE 'ALTER FUNCTION %s OWNER TO %I'
            END,
            v_object.oid::regprocedure, current_user
        );
    END LOOP;

    FOR v_object IN
        SELECT
            namespace.nspname AS schema_name,
            type.typname AS type_name,
            type.typtype
        FROM pg_type AS type
        JOIN pg_namespace AS namespace
          ON namespace.oid = type.typnamespace
        WHERE namespace.nspname = ANY (ARRAY[
            'app_security',
            'connector',
            'console',
            'event_manager',
            'perch',
            'pipeline',
            'public'
        ])
          AND type.typtype IN ('d', 'e')
    LOOP
        EXECUTE format(
            CASE v_object.typtype
                WHEN 'd' THEN 'ALTER DOMAIN %I.%I OWNER TO %I'
                ELSE 'ALTER TYPE %I.%I OWNER TO %I'
            END,
            v_object.schema_name,
            v_object.type_name, current_user
        );
    END LOOP;
END
$ownership$;

DO $database_access$
BEGIN
    EXECUTE format(
        'REVOKE ALL PRIVILEGES ON DATABASE %I FROM PUBLIC',
        current_database()
    );
    EXECUTE format(
        'REVOKE ALL PRIVILEGES ON DATABASE %I FROM ea_runtime, ea_demo_runtime',
        current_database()
    );
    EXECUTE format(
        'GRANT CONNECT ON DATABASE %I TO ea_runtime',
        current_database()
    );
END
$database_access$;

REVOKE CREATE ON SCHEMA public FROM PUBLIC;

REVOKE ALL PRIVILEGES
    ON SCHEMA app_security, connector, console, event_manager, perch, pipeline
    FROM PUBLIC, ea_runtime, ea_demo_runtime;

REVOKE ALL PRIVILEGES
    ON ALL TABLES IN SCHEMA app_security, connector, console, event_manager, perch, pipeline
    FROM PUBLIC, ea_runtime, ea_demo_runtime;
REVOKE ALL PRIVILEGES
    ON ALL SEQUENCES IN SCHEMA app_security, connector, console, event_manager, perch, pipeline
    FROM PUBLIC, ea_runtime, ea_demo_runtime;
REVOKE ALL PRIVILEGES
    ON ALL FUNCTIONS IN SCHEMA app_security, connector, console, event_manager, perch, pipeline
    FROM PUBLIC, ea_runtime, ea_demo_runtime;

GRANT USAGE
    ON SCHEMA app_security, connector, console, event_manager, perch, pipeline
    TO ea_runtime;

-- A platform database service has one json/jsonb payload. These routines are
-- the registered application-data boundary granted to ea_runtime. Seed 87 separately
-- owns fixed, non-discoverable Security/Console routines in platform_runtime. Re-run this policy
-- after DDL/PostgresGenerator changes so new routines are reviewed explicitly.
DO $runtime_function_access$
DECLARE
    v_function record;
BEGIN
    FOR v_function IN
        SELECT DISTINCT
            procedure.oid::regprocedure AS function_identity,
            namespace.nspname AS schema_name
        FROM pg_proc AS procedure
        JOIN pg_namespace AS namespace
          ON namespace.oid = procedure.pronamespace
        WHERE namespace.nspname = ANY (ARRAY[
            'app_security',
            'connector',
            'console',
            'event_manager',
            'perch',
            'pipeline'
        ])
          AND procedure.prokind = 'f'
          AND procedure.pronargs = 1
          AND procedure.proargtypes[0] IN (
              'json'::regtype::oid,
              'jsonb'::regtype::oid
          )
    LOOP
        EXECUTE format(
            'ALTER FUNCTION %s SECURITY DEFINER',
            v_function.function_identity
        );
        EXECUTE format(
            'ALTER FUNCTION %s SET search_path TO %I, public',
            v_function.function_identity,
            v_function.schema_name
        );
        EXECUTE format(
            'GRANT EXECUTE ON FUNCTION %s TO ea_runtime',
            v_function.function_identity
        );
    END LOOP;
END
$runtime_function_access$;

GRANT USAGE ON SCHEMA event_manager TO ea_runtime;
GRANT EXECUTE
    ON FUNCTION event_manager.load_registry_surface(jsonb)
    TO ea_runtime;
GRANT EXECUTE
    ON FUNCTION event_manager.refresh_registry_surface(jsonb)
    TO ea_runtime;

GRANT USAGE ON SCHEMA app_security TO ea_runtime;
GRANT SELECT, UPDATE
    ON TABLE app_security.principal, app_security.principal_identity
    TO ea_runtime;

ALTER DEFAULT PRIVILEGES
    REVOKE EXECUTE ON FUNCTIONS FROM PUBLIC;
ALTER DEFAULT PRIVILEGES
    REVOKE ALL PRIVILEGES ON TABLES FROM PUBLIC;
ALTER DEFAULT PRIVILEGES
    REVOKE ALL PRIVILEGES ON SEQUENCES FROM PUBLIC;

ALTER DEFAULT PRIVILEGES
    IN SCHEMA app_security, connector, console, event_manager, perch, pipeline
    REVOKE ALL PRIVILEGES ON TABLES FROM ea_runtime;
ALTER DEFAULT PRIVILEGES
    IN SCHEMA app_security, connector, console, event_manager, perch, pipeline
    REVOKE ALL PRIVILEGES ON SEQUENCES FROM ea_runtime;
ALTER DEFAULT PRIVILEGES
    IN SCHEMA app_security, connector, console, event_manager, perch, pipeline
    REVOKE EXECUTE ON FUNCTIONS FROM ea_runtime;

DO $creator_defaults$
BEGIN
    EXECUTE format(
        'ALTER DEFAULT PRIVILEGES FOR ROLE %I REVOKE EXECUTE ON FUNCTIONS FROM PUBLIC',
        current_user
    );
END
$creator_defaults$;

DO $verify$
BEGIN
    IF EXISTS (
        SELECT 1
        FROM pg_roles
        WHERE rolname IN (
            'ea_runtime',
            'ea_demo_runtime'
        )
          AND (
              rolsuper
              OR rolcreatedb
              OR rolcreaterole
              OR rolreplication
              OR rolbypassrls
          )
    ) THEN
        RAISE EXCEPTION 'EveryArrow database roles have forbidden PostgreSQL attributes';
    END IF;

    IF EXISTS (
        SELECT 1
        FROM pg_proc AS procedure
        JOIN pg_namespace AS namespace
          ON namespace.oid = procedure.pronamespace
        CROSS JOIN LATERAL aclexplode(
            COALESCE(
                procedure.proacl,
                acldefault('f', procedure.proowner)
            )
        ) AS privilege
        WHERE namespace.nspname = ANY (ARRAY[
            'app_security',
            'connector',
            'console',
            'event_manager',
            'perch',
            'pipeline'
        ])
          AND privilege.grantee = 0
          AND privilege.privilege_type = 'EXECUTE'
    ) THEN
        RAISE EXCEPTION 'PUBLIC retains EXECUTE on an EveryArrow function';
    END IF;

    IF EXISTS (
        SELECT 1
        FROM pg_class AS object
        JOIN pg_namespace AS namespace
          ON namespace.oid = object.relnamespace
        WHERE namespace.nspname = ANY (ARRAY[
            'app_security',
            'connector',
            'console',
            'event_manager',
            'perch',
            'pipeline'
        ])
          AND object.relkind IN ('r', 'p', 'v', 'm', 'f')
          AND NOT (
              namespace.nspname = 'app_security'
              AND object.relname IN ('principal', 'principal_identity')
          )
          AND (
              has_table_privilege('ea_runtime', object.oid, 'SELECT')
              OR has_table_privilege('ea_runtime', object.oid, 'INSERT')
              OR has_table_privilege('ea_runtime', object.oid, 'UPDATE')
              OR has_table_privilege('ea_runtime', object.oid, 'DELETE')
          )
    ) THEN
        RAISE EXCEPTION 'ea_runtime retains unauthorized direct access to an EveryArrow relation';
    END IF;

    IF EXISTS (
        SELECT 1
        FROM pg_class AS sequence
        JOIN pg_namespace AS namespace
          ON namespace.oid = sequence.relnamespace
        WHERE namespace.nspname = ANY (ARRAY[
            'app_security',
            'connector',
            'console',
            'event_manager',
            'perch',
            'pipeline'
        ])
          AND sequence.relkind = 'S'
          AND (
              has_sequence_privilege('ea_runtime', sequence.oid, 'USAGE')
              OR has_sequence_privilege('ea_runtime', sequence.oid, 'SELECT')
              OR has_sequence_privilege('ea_runtime', sequence.oid, 'UPDATE')
          )
    ) THEN
        RAISE EXCEPTION 'ea_runtime retains direct access to an EveryArrow sequence';
    END IF;

    IF EXISTS (
        SELECT 1
        FROM pg_proc AS procedure
        JOIN pg_namespace AS namespace
          ON namespace.oid = procedure.pronamespace
        WHERE namespace.nspname = ANY (ARRAY[
            'app_security',
            'connector',
            'console',
            'event_manager',
            'perch',
            'pipeline'
        ])
          AND has_function_privilege('ea_runtime', procedure.oid, 'EXECUTE')
          AND NOT (
              procedure.prokind = 'f'
              AND procedure.pronargs = 1
              AND procedure.proargtypes[0] IN (
                  'json'::regtype::oid,
                  'jsonb'::regtype::oid
              )
          )
    ) THEN
        RAISE EXCEPTION 'ea_runtime can execute a non-service EveryArrow function';
    END IF;

    IF EXISTS (
        SELECT 1
        FROM pg_proc AS procedure
        JOIN pg_namespace AS namespace
          ON namespace.oid = procedure.pronamespace
        WHERE namespace.nspname = ANY (ARRAY[
            'app_security',
            'connector',
            'console',
            'event_manager',
            'perch',
            'pipeline'
        ])
          AND procedure.prokind = 'f'
          AND procedure.pronargs = 1
          AND procedure.proargtypes[0] IN (
              'json'::regtype::oid,
              'jsonb'::regtype::oid
          )
          AND (
              namespace.nspname,
              procedure.proname
          ) NOT IN (
              ('event_manager', 'load_registry_surface'),
              ('event_manager', 'refresh_registry_surface')
          )
          AND (
              NOT has_function_privilege('ea_runtime', procedure.oid, 'EXECUTE')
              OR NOT procedure.prosecdef
              OR NOT EXISTS (
                  SELECT 1
                  FROM unnest(COALESCE(procedure.proconfig, ARRAY[]::text[])) AS setting
                  WHERE setting LIKE 'search_path=%'
              )
          )
    ) THEN
        RAISE EXCEPTION 'An ea_runtime service function is not hardened';
    END IF;

    IF EXISTS (
        SELECT 1
        FROM pg_class AS object
        JOIN pg_namespace AS namespace
          ON namespace.oid = object.relnamespace
        JOIN pg_roles AS owner
          ON owner.oid = object.relowner
        WHERE namespace.nspname = ANY (ARRAY[
            'app_security',
            'connector',
            'console',
            'event_manager',
            'perch',
            'pipeline'
        ])
          AND object.relkind IN ('r', 'p', 'S', 'v', 'm', 'f')
          AND owner.rolname <> current_user
    ) THEN
        RAISE EXCEPTION 'An EveryArrow relation is not owned by the installation administrator';
    END IF;

    IF EXISTS (
        SELECT 1
        FROM pg_proc AS procedure
        JOIN pg_namespace AS namespace
          ON namespace.oid = procedure.pronamespace
        JOIN pg_roles AS owner
          ON owner.oid = procedure.proowner
        WHERE namespace.nspname = ANY (ARRAY[
            'app_security',
            'connector',
            'console',
            'event_manager',
            'perch',
            'pipeline'
        ])
          AND owner.rolname <> current_user
    ) THEN
        RAISE EXCEPTION 'An EveryArrow routine is not owned by the installation administrator';
    END IF;
END
$verify$;

-- Managed non-secret configuration is the narrow JDBC snapshot/transaction exception.
-- Reapply after the broad revoke above on existing Docker volumes.
DO $configuration_access$
BEGIN
 IF to_regclass('event_manager.configuration_definition') IS NOT NULL THEN
  GRANT SELECT ON event_manager.configuration_definition TO ea_runtime;
  GRANT SELECT,INSERT,UPDATE ON event_manager.configuration_value,event_manager.configuration_revision TO ea_runtime;
  GRANT SELECT,INSERT ON event_manager.configuration_audit TO ea_runtime;
  GRANT USAGE,SELECT ON SEQUENCE event_manager.configuration_audit_id_seq TO ea_runtime;
 END IF;
END
$configuration_access$;
COMMIT;
