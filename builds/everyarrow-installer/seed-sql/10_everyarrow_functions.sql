--
-- PostgreSQL database dump
--

\restrict JItLLTGbenAcuzGYK25iAtv5E4sJEudjrj2mcaWTuBzh7V97E4BdN0A6mpWmnFs

-- Dumped from database version 17.8
-- Dumped by pg_dump version 17.8

SET statement_timeout = 0;
SET lock_timeout = 0;
SET idle_in_transaction_session_timeout = 0;
SET client_encoding = 'UTF8';
SET standard_conforming_strings = on;
SELECT pg_catalog.set_config('search_path', '', false);
SET check_function_bodies = false;
SET xmloption = content;
SET client_min_messages = warning;
SET row_security = off;

--
-- Name: api_key_create(json); Type: FUNCTION; Schema: app_security; Owner: -
--

CREATE FUNCTION app_security.api_key_create(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'app_security', 'public'
    AS $$
DECLARE
    v_principal json;
    v_principal_id uuid;
    v_customer_id uuid;
    v_credential_id uuid := COALESCE(NULLIF(p_data->>'id', '')::uuid, gen_random_uuid());
    v_key_prefix text := NULLIF(btrim(p_data->>'key_prefix'), '');
    v_key_hash text := NULLIF(btrim(p_data->>'key_hash'), '');
    v_result json;
BEGIN
    IF v_key_prefix IS NULL OR v_key_hash IS NULL THEN
        RETURN json_build_object('status', 'error', 'message', 'key_prefix and key_hash are required');
    END IF;

    v_principal := app_security.resolve_principal(p_data);
    v_principal_id := NULLIF(v_principal->>'principal_id', '')::uuid;
    v_customer_id := COALESCE(NULLIF(p_data->>'customer_id', '')::uuid, NULLIF(v_principal->>'customer_id', '')::uuid);

    IF v_principal_id IS NULL THEN
        RETURN json_build_object('status', 'error', 'message', 'Active principal was not found');
    END IF;

    INSERT INTO app_security.principal_credential (
        id,
        principal_id,
        credential_type,
        credential_provider,
        credential_subject,
        name,
        key_prefix,
        key_hash,
        customer_id,
        created_at,
        updated_at,
        created_by_id,
        last_updated_by_id,
        is_active_row,
        source_reference
    ) VALUES (
        v_credential_id,
        v_principal_id,
        'api_key',
        'app_security.principal_credential',
        v_credential_id::text,
        p_data->>'name',
        v_key_prefix,
        v_key_hash,
        v_customer_id,
        COALESCE(NULLIF(p_data->>'created_at', '')::timestamptz, now()),
        COALESCE(NULLIF(p_data->>'updated_at', '')::timestamptz, now()),
        COALESCE(NULLIF(p_data->>'created_by_id', '')::uuid, v_principal_id),
        COALESCE(NULLIF(p_data->>'last_updated_by_id', '')::uuid, v_principal_id),
        true,
        'security.access_control.api_key_create'
    )
    RETURNING json_build_object(
        'id', id,
        'principal_id', principal_id,
        'credential_type', credential_type,
        'credential_subject', credential_subject,
        'name', name,
        'key_prefix', key_prefix,
        'customer_id', customer_id,
        'created_at', created_at,
        'updated_at', updated_at,
        'is_active_row', is_active_row
    )
    INTO v_result;

    RETURN v_result;
EXCEPTION
    WHEN OTHERS THEN
        RETURN json_build_object('status', 'error', 'message', SQLERRM);
END;
$$;


--
-- Name: api_key_delete(json); Type: FUNCTION; Schema: app_security; Owner: -
--

CREATE FUNCTION app_security.api_key_delete(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'app_security', 'public'
    AS $$
DECLARE
    v_id uuid := NULLIF(p_data->>'id', '')::uuid;
BEGIN
    UPDATE app_security.principal_credential
    SET is_active_row = false,
        updated_at = now(),
        last_updated_by_id = COALESCE(NULLIF(p_data->>'last_updated_by_id', '')::uuid, last_updated_by_id)
    WHERE id = v_id
      AND credential_type = 'api_key';

    RETURN json_build_object('status', 'success', 'message', 'Credential soft-deleted successfully');
END;
$$;


--
-- Name: api_key_list_by_principal(json); Type: FUNCTION; Schema: app_security; Owner: -
--

CREATE FUNCTION app_security.api_key_list_by_principal(params json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'app_security', 'public'
    AS $$
DECLARE
    v_principal json := app_security.resolve_principal(params);
    v_principal_id uuid := NULLIF(v_principal->>'principal_id', '')::uuid;
    v_result json;
BEGIN
    SELECT COALESCE(json_agg(row_to_json(key_row)), '[]'::json)
    INTO v_result
    FROM (
        SELECT id, principal_id, credential_type, name, key_prefix, customer_id, source_reference,
               created_at, updated_at, is_active_row
        FROM app_security.principal_credential
        WHERE principal_id = v_principal_id
          AND credential_type = 'api_key'
          AND is_active_row
        ORDER BY created_at DESC
    ) AS key_row;

    RETURN v_result;
END;
$$;


--
-- Name: api_key_select_by_hash(json); Type: FUNCTION; Schema: app_security; Owner: -
--

CREATE FUNCTION app_security.api_key_select_by_hash(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'app_security', 'public'
    AS $$
DECLARE
    v_key_hash text := COALESCE(NULLIF(btrim(p_data->>'key_hash'), ''), NULLIF(btrim(p_data->>'hash'), ''));
    v_result json;
BEGIN
    SELECT row_to_json(credential_row)
    INTO v_result
    FROM (
        SELECT
            credential.id,
            credential.principal_id,
            credential.credential_type,
            credential.credential_subject,
            credential.name,
            credential.key_prefix,
            credential.customer_id,
            credential.created_at,
            credential.updated_at,
            credential.created_by_id,
            credential.last_updated_by_id,
            credential.is_active_row,
            credential.email,
            credential.display_name
        FROM app_security.active_api_key_principal AS credential
        WHERE credential.key_hash = v_key_hash
        ORDER BY credential.created_at DESC NULLS LAST, credential.id
        LIMIT 1
    ) AS credential_row;

    RETURN COALESCE(v_result, '{}'::json);
END;
$$;


--
-- Name: authorize_service_call(json); Type: FUNCTION; Schema: app_security; Owner: -
--

CREATE FUNCTION app_security.authorize_service_call(p_params json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'app_security', 'public'
    AS $$
DECLARE
    v_service_type text := NULLIF(btrim(p_params->>'service_type'), '');
    v_secured_item text := NULLIF(btrim(p_params->>'secured_item'), '');
    v_capability_name text := app_security.runtime_capability_name(
        COALESCE(NULLIF(btrim(p_params->>'secured_item'), ''), NULLIF(btrim(p_params->>'service_type'), ''))
    );
    v_console_id uuid := NULLIF(p_params->>'console_id', '')::uuid;
    v_customer_id uuid := NULLIF(p_params->>'customer_id_hint', '')::uuid;
    v_credential json := COALESCE(p_params->'credential', '{}'::json);
    v_principal json;
    v_principal_id uuid;
    v_client_id uuid;
    v_customer_principal_id uuid;
    v_authenticated boolean := false;
    v_authorized boolean := false;
    v_everyarrow_admin boolean := false;
BEGIN
    v_principal := app_security.resolve_principal(json_build_object(
        'principal_id', COALESCE(v_credential->>'principal_id', p_params->>'principal_id'),
        'auth_provider_id', v_credential->>'auth_provider_id',
        'email', v_credential->>'email',
        'key_hash', COALESCE(v_credential->>'key_hash', v_credential->>'hash')
    ));
    v_principal_id := NULLIF(v_principal->>'principal_id', '')::uuid;
    v_client_id := NULLIF(v_principal->>'client_id', '')::uuid;
    v_customer_id := COALESCE(v_customer_id, NULLIF(v_principal->>'customer_id', '')::uuid);
    v_customer_principal_id := NULLIF(v_principal->>'customer_principal_id', '')::uuid;
    v_authenticated := v_principal_id IS NOT NULL;

    IF v_customer_principal_id IS NULL AND v_customer_id IS NOT NULL THEN
        SELECT customer.principal_id
        INTO v_customer_principal_id
        FROM app_security.customer AS customer
        WHERE customer.id = v_customer_id
          AND customer.is_active_row
        LIMIT 1;
    END IF;

    IF v_authenticated THEN
        SELECT EXISTS (
            SELECT 1
            FROM app_security.active_everyarrow_admin_assignment AS admin_assignment
            WHERE admin_assignment.principal_id = v_principal_id
        )
        INTO v_everyarrow_admin;
    END IF;

    IF v_everyarrow_admin THEN
        v_authorized := true;
    ELSIF v_authenticated THEN
        SELECT EXISTS (
            SELECT 1
            FROM app_security.effective_principal_capability AS grant_row
            WHERE grant_row.principal_id = v_principal_id
              AND (
                    grant_row.scope_kind = 'PLATFORM'
                 OR v_console_id IS NULL
                 OR grant_row.console_id IS NULL
                 OR grant_row.console_id = v_console_id
                  )
              AND (
                    grant_row.scope_kind IN ('PLATFORM', 'GLOBAL')
                 OR v_customer_id IS NULL
                 OR grant_row.customer_id IS NULL
                 OR grant_row.customer_id = v_customer_id
                  )
              AND (
                    grant_row.capability_name = v_capability_name
                 OR grant_row.source_secured_item = v_secured_item
                 OR grant_row.capability_name = v_service_type
                 OR grant_row.capability_name = app_security.capability_namespace(v_capability_name) || '.*'
                 OR grant_row.capability_name = 'service.*'
                 OR grant_row.capability_name = 'service_call.*'
                  )
        )
        INTO v_authorized;
    END IF;

    RETURN json_build_object(
        'authenticated', v_authenticated,
        'authorized', v_authorized,
        'value', v_authorized,
        'principal_id', v_principal_id,
        'client_id', v_client_id,
        'customer_id', v_customer_id,
        'customer_principal_id', v_customer_principal_id,
        'console_id', v_console_id,
        'capability_name', v_capability_name,
        'everyarrow_admin', v_everyarrow_admin
    );
END;
$$;


--
-- Name: capability_delete(json); Type: FUNCTION; Schema: app_security; Owner: -
--

CREATE FUNCTION app_security.capability_delete(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'app_security', 'public'
    AS $$
   DECLARE
       v_data JSON;
   BEGIN
       -- Ensure the input is a JSON object
       IF json_typeof(p_data) <> 'object' THEN
           RETURN json_build_object('status', 'error', 'message', 'Input must be a JSON object.');
       END IF;

       UPDATE capability
       SET is_active_row = false
       WHERE capability.id = (p_data->>'id')::uuid;

       RETURN json_build_object('status', 'success', 'message', 'Record soft-deleted successfully');
   EXCEPTION
       WHEN OTHERS THEN
            RETURN json_build_object('status', 'error', 'message', SQLERRM);
   END;
   $$;


--
-- Name: FUNCTION capability_delete(p_data json); Type: COMMENT; Schema: app_security; Owner: -
--

COMMENT ON FUNCTION app_security.capability_delete(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"app_security","function":"capability_delete","sourceHash":"4cfc31c35896ad642608669d218f4b3632236e8694e41aa61e3d536bbbc8ba18","storedDefinitionHash":"19d50216dac7b357ef1bd88778b032b6a0e3e36c80e4e0875f9ffc29c0caf034","algorithm":"sha256:norm-v1"}';


--
-- Name: capability_insert(json); Type: FUNCTION; Schema: app_security; Owner: -
--

CREATE FUNCTION app_security.capability_insert(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'app_security', 'public'
    AS $$
   DECLARE
       v_rows JSON;
       v_count INT;
   BEGIN
       -- Wrap input in an array if it's not already an array.
       IF json_typeof(p_data) <> 'array' THEN
           v_rows := json_build_array(p_data);
       ELSE
           v_rows := p_data;
       END IF;

       -- Check maximum number of rows.
       SELECT json_array_length(v_rows) INTO v_count;
       IF v_count > 1000 THEN
           RETURN json_build_object('status', 'error', 'message', 'Maximum 1000 rows allowed.');
       END IF;

       -- Perform set-based insert using json_to_recordset.
       INSERT INTO "capability" ("id", "console_id", "capability_name", "capability_namespace", "source_secured_object_type_name", "source_secured_item", "scope", "description", "created_at", "updated_at", "created_by_id", "last_updated_by_id", "is_active_row", "source_secured_object_type_id")
       SELECT x."id", x."console_id", x."capability_name", x."capability_namespace", x."source_secured_object_type_name", x."source_secured_item", x."scope", x."description", x."created_at", x."updated_at", x."created_by_id", x."last_updated_by_id", x."is_active_row", x."source_secured_object_type_id"
       FROM json_to_recordset(v_rows) AS x("id" uuid, "console_id" uuid, "capability_name" text, "capability_namespace" text, "source_secured_object_type_name" varchar, "source_secured_item" varchar, "scope" text, "description" text, "created_at" timestamptz, "updated_at" timestamptz, "created_by_id" uuid, "last_updated_by_id" uuid, "is_active_row" bool, "source_secured_object_type_id" uuid);

       RETURN json_build_object('status', 'success', 'message', 'Rows inserted successfully');
   EXCEPTION
       WHEN OTHERS THEN
            RETURN json_build_object('status', 'error', 'message', SQLERRM);
   END;
   $$;


--
-- Name: FUNCTION capability_insert(p_data json); Type: COMMENT; Schema: app_security; Owner: -
--

COMMENT ON FUNCTION app_security.capability_insert(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"app_security","function":"capability_insert","sourceHash":"c32f17f5f5357158eab92c2b976a5327a897bc32c3c7c2a47901749cb9ef8872","storedDefinitionHash":"51eb4ad1327cc5f1bc79f0c1bac98ac92fc18621dc2cc9053f1eb31b88e25bf1","algorithm":"sha256:norm-v1"}';


--
-- Name: capability_namespace(text); Type: FUNCTION; Schema: app_security; Owner: -
--

CREATE FUNCTION app_security.capability_namespace(p_capability_name text) RETURNS text
    LANGUAGE sql IMMUTABLE
    AS $$
    SELECT split_part(p_capability_name, '.', 1)
$$;


--
-- Name: capability_select_one(json); Type: FUNCTION; Schema: app_security; Owner: -
--

CREATE FUNCTION app_security.capability_select_one(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'app_security', 'public'
    AS $$
DECLARE
   result JSON;
BEGIN
   SELECT row_to_json(t) INTO result
   FROM (
       SELECT "id", "console_id", "capability_name", "capability_namespace", "source_secured_object_type_name", "source_secured_item", "scope", "description", "created_at", "updated_at", "created_by_id", "last_updated_by_id", "is_active_row", "source_secured_object_type_id"
       FROM capability
       WHERE capability."id" = (p_data->>'id')::uuid
   ) t;
   RETURN result;
EXCEPTION
   WHEN OTHERS THEN
        RETURN json_build_object('status', 'error', 'message', SQLERRM);
END;
$$;


--
-- Name: FUNCTION capability_select_one(p_data json); Type: COMMENT; Schema: app_security; Owner: -
--

COMMENT ON FUNCTION app_security.capability_select_one(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"app_security","function":"capability_select_one","sourceHash":"df71d377b157ebdd188d57d715ba36808838b27ed9f2139ae6e12e4b0b5f7d46","storedDefinitionHash":"1cfe37688b69a0797af924d1c684205d4721c1474644450050bf626fe8883731","algorithm":"sha256:norm-v1"}';


--
-- Name: capability_update(json); Type: FUNCTION; Schema: app_security; Owner: -
--

CREATE FUNCTION app_security.capability_update(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'app_security', 'public'
    AS $$
   DECLARE
       v_data JSON;
       v_count INT;
   BEGIN
       IF json_typeof(p_data) <> 'array' THEN
           v_data := json_build_array(p_data);
       ELSE
           v_data := p_data;
       END IF;

       SELECT json_array_length(v_data) INTO v_count;
       IF v_count > 10 THEN
           RETURN json_build_object('status', 'error', 'message', 'Maximum 10 rows allowed.');
       END IF;

       UPDATE capability
       SET console_id = x.console_id, capability_name = x.capability_name, capability_namespace = x.capability_namespace, source_secured_object_type_name = x.source_secured_object_type_name, source_secured_item = x.source_secured_item, scope = x.scope, description = x.description, created_at = x.created_at, updated_at = x.updated_at, created_by_id = x.created_by_id, last_updated_by_id = x.last_updated_by_id, is_active_row = x.is_active_row, source_secured_object_type_id = x.source_secured_object_type_id
       FROM json_to_recordset(v_data) AS x(id uuid, console_id uuid, capability_name text, capability_namespace text, source_secured_object_type_name varchar, source_secured_item varchar, scope text, description text, created_at timestamptz, updated_at timestamptz, created_by_id uuid, last_updated_by_id uuid, is_active_row bool, source_secured_object_type_id uuid)
       WHERE capability.id = x.id;



       RETURN json_build_object('status', 'success', 'message', 'Record updated successfully');
   EXCEPTION
       WHEN OTHERS THEN
            RETURN json_build_object('status', 'error', 'message', SQLERRM);
   END;
   $$;


--
-- Name: FUNCTION capability_update(p_data json); Type: COMMENT; Schema: app_security; Owner: -
--

COMMENT ON FUNCTION app_security.capability_update(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"app_security","function":"capability_update","sourceHash":"8760977861d0b67501fb724be7a78f99406ac3dbb717d98b8112e674dbe0a0ea","storedDefinitionHash":"22f8e8a079f9cb822232afa0a355deda72616138f63fe535fbe37f5425d6d676","algorithm":"sha256:norm-v1"}';


--
-- Name: check_api_key_access(json); Type: FUNCTION; Schema: app_security; Owner: -
--

CREATE FUNCTION app_security.check_api_key_access(p_params json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'app_security', 'public'
    AS $$
BEGIN
    RETURN app_security.authorize_service_call(json_build_object(
        'service_type', p_params->>'service_type',
        'secured_item', p_params->>'secured_item',
        'console_id', p_params->>'console_id',
        'customer_id_hint', p_params->>'customer_id_hint',
        'credential', json_build_object(
            'credential_kind', 'api_key',
            'key_hash', COALESCE(p_params->>'key_hash', p_params->>'hash')
        )
    ));
END;
$$;


--
-- Name: check_everyarrow_admin_access(json); Type: FUNCTION; Schema: app_security; Owner: -
--

CREATE FUNCTION app_security.check_everyarrow_admin_access(p_params json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'app_security', 'public'
    AS $$
DECLARE
    v_principal json;
    v_principal_id uuid;
    v_client_id uuid;
    v_is_admin boolean := false;
BEGIN
    v_principal := app_security.resolve_principal(p_params);
    v_principal_id := NULLIF(v_principal->>'principal_id', '')::uuid;
    v_client_id := NULLIF(v_principal->>'client_id', '')::uuid;

    IF v_principal_id IS NOT NULL THEN
        SELECT EXISTS (
            SELECT 1
            FROM app_security.active_everyarrow_admin_assignment AS admin_assignment
            WHERE admin_assignment.principal_id = v_principal_id
        )
        INTO v_is_admin;
    END IF;

    RETURN json_build_object(
        'authenticated', v_principal_id IS NOT NULL,
        'authorized', v_is_admin,
        'value', v_is_admin,
        'everyarrow_admin', v_is_admin,
        'principal_id', v_principal_id,
        'client_id', v_client_id,
        'customer_id', v_principal->>'customer_id'
    );
END;
$$;


--
-- Name: check_user_access(json); Type: FUNCTION; Schema: app_security; Owner: -
--

CREATE FUNCTION app_security.check_user_access(p_params json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'app_security', 'public'
    AS $$
BEGIN
    RETURN app_security.authorize_service_call(json_build_object(
        'service_type', p_params->>'service_type',
        'secured_item', p_params->>'secured_item',
        'console_id', p_params->>'console_id',
        'customer_id_hint', p_params->>'customer_id_hint',
        'credential', json_build_object(
            'credential_kind', 'ux_session',
            'principal_id', p_params->>'principal_id',
            'auth_provider_id', p_params->>'auth_provider_id',
            'email', p_params->>'email'
        )
    ));
END;
$$;


--
-- Name: client_delete(json); Type: FUNCTION; Schema: app_security; Owner: -
--

CREATE FUNCTION app_security.client_delete(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'app_security', 'public'
    AS $$
   DECLARE
       v_data JSON;
   BEGIN
       -- Ensure the input is a JSON object
       IF json_typeof(p_data) <> 'object' THEN
           RETURN json_build_object('status', 'error', 'message', 'Input must be a JSON object.');
       END IF;

       UPDATE client
       SET is_active_row = false
       WHERE client.id = (p_data->>'id')::uuid;

       RETURN json_build_object('status', 'success', 'message', 'Record soft-deleted successfully');
   EXCEPTION
       WHEN OTHERS THEN
            RETURN json_build_object('status', 'error', 'message', SQLERRM);
   END;
   $$;


--
-- Name: FUNCTION client_delete(p_data json); Type: COMMENT; Schema: app_security; Owner: -
--

COMMENT ON FUNCTION app_security.client_delete(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"app_security","function":"client_delete","sourceHash":"3152fb36d8e63f7376e6cb62d849ed0033864e45cc092b13998ab29e660d015a","storedDefinitionHash":"ffd99094dad736610f96c4dfe594a807d1b7ffca9c6fe2aacfdcff88dfb61eeb","algorithm":"sha256:norm-v1"}';


--
-- Name: client_insert(json); Type: FUNCTION; Schema: app_security; Owner: -
--

CREATE FUNCTION app_security.client_insert(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'app_security', 'public'
    AS $$
   DECLARE
       v_rows JSON;
       v_count INT;
   BEGIN
       -- Wrap input in an array if it's not already an array.
       IF json_typeof(p_data) <> 'array' THEN
           v_rows := json_build_array(p_data);
       ELSE
           v_rows := p_data;
       END IF;

       -- Check maximum number of rows.
       SELECT json_array_length(v_rows) INTO v_count;
       IF v_count > 1000 THEN
           RETURN json_build_object('status', 'error', 'message', 'Maximum 1000 rows allowed.');
       END IF;

       -- Perform set-based insert using json_to_recordset.
       INSERT INTO "client" ("id", "client_name", "email", "company_name", "contact_number", "has_onboarded", "created_at", "updated_at", "is_active_row")
       SELECT x."id", x."client_name", x."email", x."company_name", x."contact_number", x."has_onboarded", x."created_at", x."updated_at", x."is_active_row"
       FROM json_to_recordset(v_rows) AS x("id" uuid, "client_name" varchar, "email" varchar, "company_name" varchar, "contact_number" varchar, "has_onboarded" bool, "created_at" timestamptz, "updated_at" timestamptz, "is_active_row" bool);

       RETURN json_build_object('status', 'success', 'message', 'Rows inserted successfully');
   EXCEPTION
       WHEN OTHERS THEN
            RETURN json_build_object('status', 'error', 'message', SQLERRM);
   END;
   $$;


--
-- Name: FUNCTION client_insert(p_data json); Type: COMMENT; Schema: app_security; Owner: -
--

COMMENT ON FUNCTION app_security.client_insert(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"app_security","function":"client_insert","sourceHash":"7def652fcb76c0294dcb8341722e50ff609a57c172da9c456f0bf35c235b4a03","storedDefinitionHash":"39552bcb2b7ddb03c0f67d3d9dd0aa1ab250eb24c91a89ac29d853e0d890e0be","algorithm":"sha256:norm-v1"}';


--
-- Name: client_select_one(json); Type: FUNCTION; Schema: app_security; Owner: -
--

CREATE FUNCTION app_security.client_select_one(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'app_security', 'public'
    AS $$
DECLARE
   result JSON;
BEGIN
   SELECT row_to_json(t) INTO result
   FROM (
       SELECT "id", "client_name", "email", "company_name", "contact_number", "has_onboarded", "created_at", "updated_at", "is_active_row"
       FROM client
       WHERE client."id" = (p_data->>'id')::uuid
   ) t;
   RETURN result;
EXCEPTION
   WHEN OTHERS THEN
        RETURN json_build_object('status', 'error', 'message', SQLERRM);
END;
$$;


--
-- Name: FUNCTION client_select_one(p_data json); Type: COMMENT; Schema: app_security; Owner: -
--

COMMENT ON FUNCTION app_security.client_select_one(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"app_security","function":"client_select_one","sourceHash":"fea98541a2734e2853e2c100721547187b1684f688df6d833905105e0fd11017","storedDefinitionHash":"fa22b77952ee96e7c89efc478fe7c16ff241deeec3f8da9740fb3219ee8ddf87","algorithm":"sha256:norm-v1"}';


--
-- Name: client_update(json); Type: FUNCTION; Schema: app_security; Owner: -
--

CREATE FUNCTION app_security.client_update(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'app_security', 'public'
    AS $$
   DECLARE
       v_data JSON;
       v_count INT;
   BEGIN
       IF json_typeof(p_data) <> 'array' THEN
           v_data := json_build_array(p_data);
       ELSE
           v_data := p_data;
       END IF;

       SELECT json_array_length(v_data) INTO v_count;
       IF v_count > 10 THEN
           RETURN json_build_object('status', 'error', 'message', 'Maximum 10 rows allowed.');
       END IF;

       UPDATE client
       SET client_name = x.client_name, email = x.email, company_name = x.company_name, contact_number = x.contact_number, has_onboarded = x.has_onboarded, created_at = x.created_at, updated_at = x.updated_at, is_active_row = x.is_active_row
       FROM json_to_recordset(v_data) AS x(id uuid, client_name varchar, email varchar, company_name varchar, contact_number varchar, has_onboarded bool, created_at timestamptz, updated_at timestamptz, is_active_row bool)
       WHERE client.id = x.id;



       RETURN json_build_object('status', 'success', 'message', 'Record updated successfully');
   EXCEPTION
       WHEN OTHERS THEN
            RETURN json_build_object('status', 'error', 'message', SQLERRM);
   END;
   $$;


--
-- Name: FUNCTION client_update(p_data json); Type: COMMENT; Schema: app_security; Owner: -
--

COMMENT ON FUNCTION app_security.client_update(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"app_security","function":"client_update","sourceHash":"f316c6077fbf95d0d72abbfed5ed1050542b80f22d372fbd54e49edc2a261805","storedDefinitionHash":"af2efa51ae3fe9add79f49718b3bcf3cd9883b637b77a7ae26dca0fcb15b133e","algorithm":"sha256:norm-v1"}';


--
-- Name: customer_create(json); Type: FUNCTION; Schema: app_security; Owner: -
--

CREATE FUNCTION app_security.customer_create(payload json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'app_security', 'public'
    AS $$
DECLARE
    v_client_id uuid := NULLIF(payload->>'client_id', '')::uuid;
    v_customer_id uuid := COALESCE(NULLIF(payload->>'customer_id', '')::uuid, NULLIF(payload->>'id', '')::uuid, gen_random_uuid());
    v_customer_principal_id uuid := COALESCE(NULLIF(payload->>'principal_id', '')::uuid, gen_random_uuid());
    v_signup_principal_id uuid := NULLIF(payload->>'signup_principal_id', '')::uuid;
    v_billing_template_id uuid;
    v_billing_role_id uuid := gen_random_uuid();
    v_billing_assignment_id uuid := gen_random_uuid();
    v_existing_customer_id uuid;
    v_existing_customer_principal_id uuid;
    v_existing_billing_role_id uuid;
    v_existing_billing_assignment_id uuid;
BEGIN
    IF v_client_id IS NULL OR NOT EXISTS (
        SELECT 1 FROM app_security.client WHERE id = v_client_id AND is_active_row
    ) THEN
        RETURN json_build_object('status', 'error', 'message', 'Valid client_id is required');
    END IF;

    IF v_signup_principal_id IS NULL OR NOT EXISTS (
        SELECT 1
        FROM app_security.principal
        WHERE id = v_signup_principal_id
          AND is_active_row
          AND is_human
          AND principal_type <> 'customer'
    ) THEN
        RETURN json_build_object(
            'status', 'error',
            'message', 'An active authenticated human signup principal is required'
        );
    END IF;

    SELECT id
    INTO v_billing_template_id
    FROM app_security.role_template
    WHERE template_key = 'BILLING_MANAGER'
      AND is_active_row;

    IF v_billing_template_id IS NULL THEN
        RETURN json_build_object('status', 'error', 'message', 'Billing Manager template is unavailable');
    END IF;

    IF (
        SELECT count(*)
        FROM app_security.capability
        WHERE is_active_row
          AND capability_name IN (
              'event_manager.api.execution_credit_status',
              'event_manager.api.execution_usage_summary'
          )
    ) <> 2 THEN
        RETURN json_build_object('status', 'error', 'message', 'Billing Manager capabilities are unavailable');
    END IF;

    -- Serialize retries for the same authenticated signup principal. The
    -- principal's active Billing Manager assignment is the idempotency anchor.
    PERFORM pg_advisory_xact_lock(hashtextextended(v_signup_principal_id::text, 36));

    SELECT assignment.customer_id,
           customer.principal_id,
           role_row.id,
           assignment.id
    INTO v_existing_customer_id,
         v_existing_customer_principal_id,
         v_existing_billing_role_id,
         v_existing_billing_assignment_id
    FROM app_security.principal_role_assignment AS assignment
    JOIN app_security.role AS role_row
      ON role_row.id = assignment.role_id
     AND role_row.is_active_row
    JOIN app_security.customer AS customer
      ON customer.id = assignment.customer_id
     AND customer.is_active_row
    WHERE assignment.principal_id = v_signup_principal_id
      AND assignment.is_active_row
      AND role_row.role_template_id = v_billing_template_id
      AND role_row.built_in_role_key = 'BILLING_MANAGER'
    ORDER BY assignment.created_at
    LIMIT 1;

    IF v_existing_customer_id IS NOT NULL THEN
        RETURN json_build_object(
            'status', 'success',
            'customer_id', v_existing_customer_id,
            'principal_id', v_existing_customer_principal_id,
            'signup_principal_id', v_signup_principal_id,
            'billing_manager_role_id', v_existing_billing_role_id,
            'billing_manager_assignment_id', v_existing_billing_assignment_id,
            'already_exists', true
        );
    END IF;

    INSERT INTO app_security.principal (
        id,
        principal_type,
        display_name,
        home_customer_id,
        email,
        auth_provider,
        auth_provider_subject,
        job_title,
        created_at,
        updated_at,
        is_active_row,
        is_human,
        is_internal,
        source_reference
    ) VALUES (
        v_customer_principal_id,
        'customer',
        COALESCE(payload->>'display_name', payload->>'customer_name'),
        NULL,
        payload->>'email',
        NULL,
        NULL,
        NULL,
        now(),
        now(),
        true,
        false,
        false,
        'security.access_control.customer_create'
    );

    INSERT INTO app_security.customer (
        id,
        principal_id,
        client_id,
        customer_name,
        email,
        company_name,
        contact_number,
        created_at,
        updated_at,
        is_active_row,
        has_onboarded
    ) VALUES (
        v_customer_id,
        v_customer_principal_id,
        v_client_id,
        payload->>'customer_name',
        payload->>'email',
        payload->>'company_name',
        payload->>'contact_number',
        now(),
        now(),
        true,
        false
    );

    UPDATE app_security.principal
    SET home_customer_id = v_customer_id,
        updated_at = now()
    WHERE id = v_customer_principal_id;

    UPDATE app_security.principal
    SET home_customer_id = v_customer_id,
        updated_at = now()
    WHERE id = v_signup_principal_id
      AND home_customer_id IS NULL;

    INSERT INTO app_security.role (
        id,
        role_name,
        role_description,
        created_at,
        updated_at,
        created_by_id,
        last_updated_by_id,
        is_active_row,
        scope,
        customer_id,
        role_template_id,
        is_system_role,
        is_assignable_in_ux,
        is_mutable_in_ux,
        role_origin,
        built_in_role_key
    ) VALUES (
        v_billing_role_id,
        'Billing Manager',
        'Read-only execution-credit status and usage access for the customer billing owner.',
        now(),
        now(),
        v_signup_principal_id,
        v_signup_principal_id,
        true,
        'CUSTOMER',
        v_customer_id,
        v_billing_template_id,
        true,
        true,
        false,
        'BUILT_IN',
        'BILLING_MANAGER'
    );

    INSERT INTO app_security.role_capability_mapping (
        id,
        role_id,
        customer_id,
        capability_id,
        source_secured_item,
        created_at,
        updated_at,
        created_by_id,
        last_updated_by_id,
        is_active_row
    )
    SELECT gen_random_uuid(),
           v_billing_role_id,
           v_customer_id,
           capability.id,
           capability.capability_name,
           now(),
           now(),
           v_signup_principal_id,
           v_signup_principal_id,
           true
    FROM app_security.capability AS capability
    WHERE capability.is_active_row
      AND capability.capability_name IN (
          'event_manager.api.execution_credit_status',
          'event_manager.api.execution_usage_summary'
      );

    INSERT INTO app_security.principal_role_assignment (
        id,
        principal_id,
        role_id,
        customer_id,
        scope_kind,
        created_at,
        updated_at,
        created_by_id,
        last_updated_by_id,
        is_active_row,
        source_reference
    ) VALUES (
        v_billing_assignment_id,
        v_signup_principal_id,
        v_billing_role_id,
        v_customer_id,
        'CUSTOMER',
        now(),
        now(),
        v_signup_principal_id,
        v_signup_principal_id,
        true,
        'signup:billing_manager'
    );

    RETURN json_build_object(
        'status', 'success',
        'customer_id', v_customer_id,
        'principal_id', v_customer_principal_id,
        'signup_principal_id', v_signup_principal_id,
        'billing_manager_role_id', v_billing_role_id,
        'billing_manager_assignment_id', v_billing_assignment_id,
        'already_exists', false
    );
END;
$$;


--
-- Name: customer_delete(json); Type: FUNCTION; Schema: app_security; Owner: -
--

CREATE FUNCTION app_security.customer_delete(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'app_security', 'public'
    AS $$
   DECLARE
       v_data JSON;
   BEGIN
       -- Ensure the input is a JSON object
       IF json_typeof(p_data) <> 'object' THEN
           RETURN json_build_object('status', 'error', 'message', 'Input must be a JSON object.');
       END IF;

       UPDATE customer
       SET is_active_row = false
       WHERE customer.id = (p_data->>'id')::uuid;

       RETURN json_build_object('status', 'success', 'message', 'Record soft-deleted successfully');
   EXCEPTION
       WHEN OTHERS THEN
            RETURN json_build_object('status', 'error', 'message', SQLERRM);
   END;
   $$;


--
-- Name: FUNCTION customer_delete(p_data json); Type: COMMENT; Schema: app_security; Owner: -
--

COMMENT ON FUNCTION app_security.customer_delete(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"app_security","function":"customer_delete","sourceHash":"4a1816b3b68a83d5581d787c265ef64c76b223d0fd7d507b948640160e00e2a3","storedDefinitionHash":"6620a901a873719ed3ad410999c59f941514f8e7efc437cc552592574f4e5a0c","algorithm":"sha256:norm-v1"}';


--
-- Name: customer_has_onboarded(json); Type: FUNCTION; Schema: app_security; Owner: -
--

CREATE FUNCTION app_security.customer_has_onboarded(params json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'app_security', 'public'
    AS $$
DECLARE
    v_customer json;
    v_customer_id uuid := NULLIF(params->>'customer_id', '')::uuid;
BEGIN
    IF v_customer_id IS NULL THEN
        v_customer := app_security.resolve_customer_scope(params);
        v_customer_id := NULLIF(v_customer->>'customer_id', '')::uuid;
    END IF;

    RETURN COALESCE((
        SELECT json_build_object('has_onboarded', COALESCE(customer.has_onboarded, false))
        FROM app_security.customer AS customer
        WHERE customer.id = v_customer_id
        LIMIT 1
    ), json_build_object('has_onboarded', false));
END;
$$;


--
-- Name: customer_insert(json); Type: FUNCTION; Schema: app_security; Owner: -
--

CREATE FUNCTION app_security.customer_insert(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'app_security', 'public'
    AS $$
   DECLARE
       v_rows JSON;
       v_count INT;
   BEGIN
       -- Wrap input in an array if it's not already an array.
       IF json_typeof(p_data) <> 'array' THEN
           v_rows := json_build_array(p_data);
       ELSE
           v_rows := p_data;
       END IF;

       -- Check maximum number of rows.
       SELECT json_array_length(v_rows) INTO v_count;
       IF v_count > 1000 THEN
           RETURN json_build_object('status', 'error', 'message', 'Maximum 1000 rows allowed.');
       END IF;

       -- Perform set-based insert using json_to_recordset.
       INSERT INTO "customer" ("id", "client_id", "customer_name", "email", "company_name", "contact_number", "created_at", "updated_at", "is_active_row", "has_onboarded", "principal_id")
       SELECT x."id", x."client_id", x."customer_name", x."email", x."company_name", x."contact_number", x."created_at", x."updated_at", x."is_active_row", x."has_onboarded", x."principal_id"
       FROM json_to_recordset(v_rows) AS x("id" uuid, "client_id" uuid, "customer_name" varchar, "email" varchar, "company_name" varchar, "contact_number" varchar, "created_at" timestamptz, "updated_at" timestamptz, "is_active_row" bool, "has_onboarded" bool, "principal_id" uuid);

       RETURN json_build_object('status', 'success', 'message', 'Rows inserted successfully');
   EXCEPTION
       WHEN OTHERS THEN
            RETURN json_build_object('status', 'error', 'message', SQLERRM);
   END;
   $$;


--
-- Name: FUNCTION customer_insert(p_data json); Type: COMMENT; Schema: app_security; Owner: -
--

COMMENT ON FUNCTION app_security.customer_insert(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"app_security","function":"customer_insert","sourceHash":"4248fbcaaa2f3a532d3730dfa5b691eb156c10e5d4ebee9c209595f5ed8a1773","storedDefinitionHash":"3ddf36f8758ab8f1b2ce9cde0db75a0ad62efdd81bc0f86f62ae381f75da1dcc","algorithm":"sha256:norm-v1"}';


--
-- Name: customer_select_by_client_id(json); Type: FUNCTION; Schema: app_security; Owner: -
--

CREATE FUNCTION app_security.customer_select_by_client_id(params json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'app_security', 'public'
    AS $$
DECLARE
   result JSON;
BEGIN
   SELECT json_agg(row_to_json(t)) INTO result
   FROM (
       SELECT "id", "client_id", "customer_name", "email", "company_name", "contact_number", "created_at", "updated_at", "is_active_row", "has_onboarded", "principal_id"
       FROM customer
       WHERE customer."client_id" = (params->>'client_id')::uuid AND customer."is_active_row" = true
   ) t;
   RETURN result;
EXCEPTION
   WHEN OTHERS THEN
        RETURN json_build_object('status','error','message',SQLERRM);
END;
$$;


--
-- Name: FUNCTION customer_select_by_client_id(params json); Type: COMMENT; Schema: app_security; Owner: -
--

COMMENT ON FUNCTION app_security.customer_select_by_client_id(params json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"app_security","function":"customer_select_by_client_id","sourceHash":"77ded6d251309beff8a9200024ddb0451b6b287d46cb73e609726832092e5d62","storedDefinitionHash":"aa70db4e06e631b32f772ced78aa1b4da6b0ab45f868f070a68e1312ca072aed","algorithm":"sha256:norm-v1"}';


--
-- Name: customer_select_by_principal_id(json); Type: FUNCTION; Schema: app_security; Owner: -
--

CREATE FUNCTION app_security.customer_select_by_principal_id(params json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'app_security', 'public'
    AS $$
DECLARE
   result JSON;
BEGIN
   SELECT json_agg(row_to_json(t)) INTO result
   FROM (
       SELECT "id", "client_id", "customer_name", "email", "company_name", "contact_number", "created_at", "updated_at", "is_active_row", "has_onboarded", "principal_id"
       FROM customer
       WHERE customer."principal_id" = (params->>'principal_id')::uuid AND customer."is_active_row" = true
   ) t;
   RETURN result;
EXCEPTION
   WHEN OTHERS THEN
        RETURN json_build_object('status','error','message',SQLERRM);
END;
$$;


--
-- Name: FUNCTION customer_select_by_principal_id(params json); Type: COMMENT; Schema: app_security; Owner: -
--

COMMENT ON FUNCTION app_security.customer_select_by_principal_id(params json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"app_security","function":"customer_select_by_principal_id","sourceHash":"a34f84ff2f4133169d635d29eff2114d44915ca5d6dfb750cf0dfd91ca702a0a","storedDefinitionHash":"5962959668d97728090466ba7d5ce8a7cde84825c7514743174b5ba6a73a203e","algorithm":"sha256:norm-v1"}';


--
-- Name: customer_select_one(json); Type: FUNCTION; Schema: app_security; Owner: -
--

CREATE FUNCTION app_security.customer_select_one(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'app_security', 'public'
    AS $$
DECLARE
   result JSON;
BEGIN
   SELECT row_to_json(t) INTO result
   FROM (
       SELECT "id", "client_id", "customer_name", "email", "company_name", "contact_number", "created_at", "updated_at", "is_active_row", "has_onboarded", "principal_id"
       FROM customer
       WHERE customer."id" = (p_data->>'id')::uuid
   ) t;
   RETURN result;
EXCEPTION
   WHEN OTHERS THEN
        RETURN json_build_object('status', 'error', 'message', SQLERRM);
END;
$$;


--
-- Name: FUNCTION customer_select_one(p_data json); Type: COMMENT; Schema: app_security; Owner: -
--

COMMENT ON FUNCTION app_security.customer_select_one(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"app_security","function":"customer_select_one","sourceHash":"0f92dd4a43118f4377d4790009dc5067f30dc1910230ac2da235335c08cd3e04","storedDefinitionHash":"7ff9c30d5f7f5c4c514a1c4f5411b5828c0461dc1e725aea2ea5195f3062e4a3","algorithm":"sha256:norm-v1"}';


--
-- Name: customer_update(json); Type: FUNCTION; Schema: app_security; Owner: -
--

CREATE FUNCTION app_security.customer_update(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'app_security', 'public'
    AS $$
   DECLARE
       v_data JSON;
       v_count INT;
   BEGIN
       IF json_typeof(p_data) <> 'array' THEN
           v_data := json_build_array(p_data);
       ELSE
           v_data := p_data;
       END IF;

       SELECT json_array_length(v_data) INTO v_count;
       IF v_count > 10 THEN
           RETURN json_build_object('status', 'error', 'message', 'Maximum 10 rows allowed.');
       END IF;

       UPDATE customer
       SET client_id = x.client_id, customer_name = x.customer_name, email = x.email, company_name = x.company_name, contact_number = x.contact_number, created_at = x.created_at, updated_at = x.updated_at, is_active_row = x.is_active_row, has_onboarded = x.has_onboarded, principal_id = x.principal_id
       FROM json_to_recordset(v_data) AS x(id uuid, client_id uuid, customer_name varchar, email varchar, company_name varchar, contact_number varchar, created_at timestamptz, updated_at timestamptz, is_active_row bool, has_onboarded bool, principal_id uuid)
       WHERE customer.id = x.id;



       RETURN json_build_object('status', 'success', 'message', 'Record updated successfully');
   EXCEPTION
       WHEN OTHERS THEN
            RETURN json_build_object('status', 'error', 'message', SQLERRM);
   END;
   $$;


--
-- Name: FUNCTION customer_update(p_data json); Type: COMMENT; Schema: app_security; Owner: -
--

COMMENT ON FUNCTION app_security.customer_update(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"app_security","function":"customer_update","sourceHash":"b7915bfaf147c776feb0e741168ed7ff28d62ca58d9ae53996ede4c38ae29de4","storedDefinitionHash":"d2bfaaf374afbff7bfbf4723da2999e8e1236a56aa44867b8bfcda808f854fad","algorithm":"sha256:norm-v1"}';


--
-- Name: enforce_role_assignment_policy(); Type: FUNCTION; Schema: app_security; Owner: -
--

CREATE FUNCTION app_security.enforce_role_assignment_policy() RETURNS trigger
    LANGUAGE plpgsql
    AS $$
DECLARE
    target_template_key text;
    active_admin_count integer;
    break_glass text;
BEGIN
    IF TG_OP = 'DELETE' THEN
        SELECT role_template.template_key
        INTO target_template_key
        FROM app_security.role AS role_row
        JOIN app_security.role_template AS role_template
          ON role_template.id = role_row.role_template_id
        WHERE role_row.id = OLD.role_id;

        IF target_template_key = 'EVERYARROW_ADMIN'
           AND OLD.is_active_row THEN
            break_glass := current_setting('app_security.allow_everyarrow_admin_break_glass', true);
            IF break_glass IS DISTINCT FROM 'true' THEN
                RAISE EXCEPTION 'EveryArrow Admin assignment cannot be deleted without break-glass override.';
            END IF;
        END IF;

        RETURN OLD;
    END IF;

    IF NEW.principal_id IS NULL THEN
        RAISE EXCEPTION 'principal_id is required for role assignment writes.';
    END IF;

    IF NEW.role_id IS NULL THEN
        RAISE EXCEPTION 'role_id is required for role assignment writes.';
    END IF;

    SELECT role_template.template_key
    INTO target_template_key
    FROM app_security.role AS role_row
    JOIN app_security.role_template AS role_template
      ON role_template.id = role_row.role_template_id
    WHERE role_row.id = NEW.role_id;

    IF TG_OP = 'UPDATE'
       AND OLD.is_active_row
       AND NOT COALESCE(NEW.is_active_row, false) THEN
        SELECT role_template.template_key
        INTO target_template_key
        FROM app_security.role AS role_row
        JOIN app_security.role_template AS role_template
          ON role_template.id = role_row.role_template_id
        WHERE role_row.id = OLD.role_id;

        IF target_template_key = 'EVERYARROW_ADMIN' THEN
            break_glass := current_setting('app_security.allow_everyarrow_admin_break_glass', true);
            IF break_glass IS DISTINCT FROM 'true' THEN
                RAISE EXCEPTION 'EveryArrow Admin assignment cannot be deactivated without break-glass override.';
            END IF;
        END IF;
    END IF;

    IF COALESCE(NEW.is_active_row, false)
       AND target_template_key = 'EVERYARROW_ADMIN' THEN
        SELECT count(*)::integer
        INTO active_admin_count
        FROM app_security.principal_role_assignment AS assignment
        JOIN app_security.role AS role_row
          ON role_row.id = assignment.role_id
        JOIN app_security.role_template AS role_template
          ON role_template.id = role_row.role_template_id
        WHERE role_template.template_key = 'EVERYARROW_ADMIN'
          AND assignment.is_active_row
          AND (TG_OP <> 'UPDATE' OR assignment.id <> NEW.id);

        IF active_admin_count > 0 THEN
            RAISE EXCEPTION 'Only one active EveryArrow Admin assignment is allowed.';
        END IF;
    END IF;

    RETURN NEW;
END;
$$;

CREATE FUNCTION app_security.enforce_billing_manager_assignment_limit() RETURNS trigger
    LANGUAGE plpgsql
    AS $$
BEGIN
    IF COALESCE(NEW.is_active_row, false)
       AND EXISTS (
           SELECT 1
           FROM app_security.role AS role_row
           WHERE role_row.id = NEW.role_id
             AND role_row.is_active_row
             AND role_row.built_in_role_key = 'BILLING_MANAGER'
       )
       AND EXISTS (
           SELECT 1
           FROM app_security.principal_role_assignment AS assignment
           WHERE assignment.role_id = NEW.role_id
             AND assignment.is_active_row
             AND (TG_OP <> 'UPDATE' OR assignment.id <> NEW.id)
       ) THEN
        RAISE EXCEPTION 'BILLING_MANAGER allows at most one active assignment.';
    END IF;

    RETURN NEW;
END;
$$;


--
-- Name: health_check(json); Type: FUNCTION; Schema: app_security; Owner: -
--

CREATE FUNCTION app_security.health_check(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'app_security', 'public'
    AS $$
BEGIN
    RETURN json_build_object(
        'status', 'success',
        'schema', 'app_security',
        'principal_count', (SELECT count(*) FROM app_security.principal WHERE is_active_row),
        'role_template_count', (SELECT count(*) FROM app_security.role_template WHERE is_active_row),
        'capability_count', (SELECT count(*) FROM app_security.capability WHERE is_active_row)
    );
END;
$$;


--
-- Name: normalized_capability_name(text, text); Type: FUNCTION; Schema: app_security; Owner: -
--

CREATE FUNCTION app_security.normalized_capability_name(p_secured_object_type_name text, p_secured_item text) RETURNS text
    LANGUAGE sql IMMUTABLE
    AS $$
    SELECT CASE
        WHEN p_secured_item IS NULL OR btrim(p_secured_item) = '' OR p_secured_item = '*'
            THEN lower(regexp_replace(p_secured_object_type_name, '[^a-zA-Z0-9]+', '_', 'g')) || '.*'
        WHEN p_secured_item LIKE 'perch_dev.perch.%'
            THEN 'perch.telemetry.' || substring(p_secured_item FROM length('perch_dev.perch.') + 1)
        WHEN p_secured_item LIKE 'security_dev.public.%'
            THEN 'security.access_control.' || substring(p_secured_item FROM length('security_dev.public.') + 1)
        WHEN p_secured_item LIKE 'everyarrow_development.public.%'
            THEN 'internal_compat.' || substring(p_secured_item FROM length('everyarrow_development.public.') + 1)
        WHEN p_secured_item LIKE 'everyarrow_development.tap.%'
            THEN 'connector.' || substring(p_secured_item FROM length('everyarrow_development.tap.') + 1)
        WHEN p_secured_item LIKE 'foundry.%'
            THEN 'event_manager.api.' || substring(p_secured_item FROM length('foundry.') + 1)
        WHEN p_secured_item LIKE 'plugin:%'
            THEN replace(p_secured_item, ':', '.')
        ELSE p_secured_item
    END
$$;


--
-- Name: principal_create(json); Type: FUNCTION; Schema: app_security; Owner: -
--

CREATE FUNCTION app_security.principal_create(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'app_security', 'public'
    AS $$
DECLARE
    v_principal_id uuid := COALESCE(NULLIF(p_data->>'principal_id', '')::uuid, NULLIF(p_data->>'id', '')::uuid, gen_random_uuid());
    v_principal_type text := COALESCE(NULLIF(p_data->>'principal_type', ''), 'human_user');
    v_customer_id uuid := NULLIF(p_data->>'customer_id', '')::uuid;
    v_auth_provider_subject text := COALESCE(NULLIF(p_data->>'auth_provider_subject', ''), NULLIF(p_data->>'auth_provider_id', ''));
    v_result json;
BEGIN
    INSERT INTO app_security.principal (
        id,
        principal_type,
        display_name,
        home_customer_id,
        email,
        auth_provider,
        auth_provider_subject,
        job_title,
        created_at,
        updated_at,
        is_active_row,
        is_human,
        is_internal,
        source_reference
    ) VALUES (
        v_principal_id,
        v_principal_type,
        COALESCE(p_data->>'display_name', p_data->>'name'),
        v_customer_id,
        p_data->>'email',
        COALESCE(NULLIF(p_data->>'auth_provider', ''), CASE WHEN v_principal_type = 'human_user' THEN 'keycloak' ELSE NULL END),
        v_auth_provider_subject,
        p_data->>'job_title',
        now(),
        now(),
        true,
        COALESCE(NULLIF(p_data->>'is_human', '')::boolean, v_principal_type = 'human_user'),
        COALESCE(NULLIF(p_data->>'is_internal', '')::boolean, false),
        'security.access_control.principal_create'
    )
    RETURNING json_build_object(
        'principal_id', id,
        'customer_id', home_customer_id,
        'email', email,
        'display_name', display_name,
        'is_active_row', is_active_row
    )
    INTO v_result;

    IF v_auth_provider_subject IS NOT NULL THEN
        INSERT INTO app_security.principal_identity (
            id,
            principal_id,
            identity_type,
            provider,
            provider_subject,
            email,
            username,
            created_at,
            updated_at,
            is_active_row,
            source_reference
        ) VALUES (
            gen_random_uuid(),
            v_principal_id,
            'keycloak_user',
            COALESCE(NULLIF(p_data->>'auth_provider', ''), 'keycloak'),
            v_auth_provider_subject,
            p_data->>'email',
            p_data->>'username',
            now(),
            now(),
            true,
            'security.access_control.principal_create'
        );
    END IF;

    RETURN v_result;
EXCEPTION
    WHEN OTHERS THEN
        RETURN json_build_object('status', 'error', 'message', SQLERRM);
END;
$$;


--
-- Name: principal_credential_delete(json); Type: FUNCTION; Schema: app_security; Owner: -
--

CREATE FUNCTION app_security.principal_credential_delete(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'app_security', 'public'
    AS $$
   DECLARE
       v_data JSON;
   BEGIN
       -- Ensure the input is a JSON object
       IF json_typeof(p_data) <> 'object' THEN
           RETURN json_build_object('status', 'error', 'message', 'Input must be a JSON object.');
       END IF;

       UPDATE principal_credential
       SET is_active_row = false
       WHERE principal_credential.id = (p_data->>'id')::uuid;

       RETURN json_build_object('status', 'success', 'message', 'Record soft-deleted successfully');
   EXCEPTION
       WHEN OTHERS THEN
            RETURN json_build_object('status', 'error', 'message', SQLERRM);
   END;
   $$;


--
-- Name: FUNCTION principal_credential_delete(p_data json); Type: COMMENT; Schema: app_security; Owner: -
--

COMMENT ON FUNCTION app_security.principal_credential_delete(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"app_security","function":"principal_credential_delete","sourceHash":"b82166c784bcb708ed387b6e277732404676e93d8292814839e9aa130490a7a5","storedDefinitionHash":"c318e88efe6e9e4648a189340085727f50e377a1127014a1f2888e60072f2fe1","algorithm":"sha256:norm-v1"}';


--
-- Name: principal_credential_insert(json); Type: FUNCTION; Schema: app_security; Owner: -
--

CREATE FUNCTION app_security.principal_credential_insert(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'app_security', 'public'
    AS $$
DECLARE
    v_rows json;
    v_count integer;
BEGIN
    v_rows := CASE WHEN json_typeof(p_data) = 'array' THEN p_data ELSE json_build_array(p_data) END;
    SELECT json_array_length(v_rows) INTO v_count;
    IF v_count > 1000 THEN
        RETURN json_build_object('status', 'error', 'message', 'Maximum 1000 rows allowed.');
    END IF;

    INSERT INTO app_security.principal_credential (
        id, principal_id, credential_type, credential_provider, credential_subject,
        name, key_prefix, key_hash, customer_id, expires_at, created_at, updated_at,
        created_by_id, last_updated_by_id, is_active_row, source_reference
    )
    SELECT
        x.id, x.principal_id, x.credential_type, x.credential_provider, x.credential_subject,
        x.name, x.key_prefix, x.key_hash, x.customer_id, x.expires_at, x.created_at, x.updated_at,
        x.created_by_id, x.last_updated_by_id, x.is_active_row, x.source_reference
    FROM json_to_recordset(v_rows) AS x(
        id uuid, principal_id uuid, credential_type text, credential_provider text,
        credential_subject text, name varchar, key_prefix text, key_hash varchar,
        customer_id uuid, expires_at timestamptz, created_at timestamptz,
        updated_at timestamptz, created_by_id uuid, last_updated_by_id uuid,
        is_active_row boolean, source_reference text
    );

    RETURN json_build_object('status', 'success', 'message', 'Rows inserted successfully');
EXCEPTION
    WHEN OTHERS THEN
        RETURN json_build_object('status', 'error', 'message', SQLERRM);
END;
$$;


--
-- Name: FUNCTION principal_credential_insert(p_data json); Type: COMMENT; Schema: app_security; Owner: -
--

COMMENT ON FUNCTION app_security.principal_credential_insert(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"app_security","function":"principal_credential_insert","sourceHash":"92cf05f150755279d2f102bd374ae41f64629338b06d11d0f6d23c5a664cc5b6","storedDefinitionHash":"cb48e9c1544ab9c8eaa4a87e7a9d0bb1b971b6d13f406d269e89cc45d8129222","algorithm":"sha256:norm-v1"}';


--
-- Name: principal_credential_select_by_customer_id(json); Type: FUNCTION; Schema: app_security; Owner: -
--

CREATE FUNCTION app_security.principal_credential_select_by_customer_id(params json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'app_security', 'public'
    AS $$
DECLARE
   result JSON;
BEGIN
   SELECT json_agg(row_to_json(t)) INTO result
   FROM (
       SELECT "id", "principal_id", "credential_type", "credential_provider", "credential_subject", "name", "key_prefix", "key_hash", "customer_id", "created_at", "updated_at", "created_by_id", "last_updated_by_id", "is_active_row", "source_reference"
       FROM principal_credential
       WHERE principal_credential."customer_id" = (params->>'customer_id')::uuid AND principal_credential."is_active_row" = true
   ) t;
   RETURN result;
EXCEPTION
   WHEN OTHERS THEN
        RETURN json_build_object('status','error','message',SQLERRM);
END;
$$;


--
-- Name: FUNCTION principal_credential_select_by_customer_id(params json); Type: COMMENT; Schema: app_security; Owner: -
--

COMMENT ON FUNCTION app_security.principal_credential_select_by_customer_id(params json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"app_security","function":"principal_credential_select_by_customer_id","sourceHash":"b0a5f6f5cb5ab892e037ef963ef4c9e11b274f732c75ccd98e338ea47b0de309","storedDefinitionHash":"3e1390033d5e6be084bd2f90681daa0b2d4d4b4ab21078c7aec98ba1f8798471","algorithm":"sha256:norm-v1"}';


--
-- Name: principal_credential_select_by_key_hash(json); Type: FUNCTION; Schema: app_security; Owner: -
--

CREATE FUNCTION app_security.principal_credential_select_by_key_hash(params json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'app_security', 'public'
    AS $$
DECLARE
   result JSON;
BEGIN
   SELECT json_agg(row_to_json(t)) INTO result
   FROM (
       SELECT "id", "principal_id", "credential_type", "credential_provider", "credential_subject", "name", "key_prefix", "key_hash", "customer_id", "created_at", "updated_at", "created_by_id", "last_updated_by_id", "is_active_row", "source_reference"
       FROM principal_credential
       WHERE principal_credential."key_hash" = (params->>'key_hash')::varchar AND principal_credential."is_active_row" = true
   ) t;
   RETURN result;
EXCEPTION
   WHEN OTHERS THEN
        RETURN json_build_object('status','error','message',SQLERRM);
END;
$$;


--
-- Name: FUNCTION principal_credential_select_by_key_hash(params json); Type: COMMENT; Schema: app_security; Owner: -
--

COMMENT ON FUNCTION app_security.principal_credential_select_by_key_hash(params json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"app_security","function":"principal_credential_select_by_key_hash","sourceHash":"0c186bf1ac6741b4d0aebcd8788e69d66743dcfd95566d92045e937041d7aeb9","storedDefinitionHash":"f9dd1cb22f41597cc3d1ef8c6c05a119586655416f70ed1970cab883e1784bb8","algorithm":"sha256:norm-v1"}';


--
-- Name: principal_credential_select_by_principal_id(json); Type: FUNCTION; Schema: app_security; Owner: -
--

CREATE FUNCTION app_security.principal_credential_select_by_principal_id(params json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'app_security', 'public'
    AS $$
DECLARE
   result JSON;
BEGIN
   SELECT json_agg(row_to_json(t)) INTO result
   FROM (
       SELECT "id", "principal_id", "credential_type", "credential_provider", "credential_subject", "name", "key_prefix", "key_hash", "customer_id", "created_at", "updated_at", "created_by_id", "last_updated_by_id", "is_active_row", "source_reference"
       FROM principal_credential
       WHERE principal_credential."principal_id" = (params->>'principal_id')::uuid AND principal_credential."is_active_row" = true
   ) t;
   RETURN result;
EXCEPTION
   WHEN OTHERS THEN
        RETURN json_build_object('status','error','message',SQLERRM);
END;
$$;


--
-- Name: FUNCTION principal_credential_select_by_principal_id(params json); Type: COMMENT; Schema: app_security; Owner: -
--

COMMENT ON FUNCTION app_security.principal_credential_select_by_principal_id(params json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"app_security","function":"principal_credential_select_by_principal_id","sourceHash":"26ccb9cffdb01dadaa16142c79866f6349ee58fdd3158883d9c6afc29cea3c31","storedDefinitionHash":"1568e0867ff4d10b798eb5d56d50b96502d4b4fb82e26e400371b1003147841d","algorithm":"sha256:norm-v1"}';


--
-- Name: principal_credential_select_by_principal_id_and_is_active_row(json); Type: FUNCTION; Schema: app_security; Owner: -
--

CREATE FUNCTION app_security.principal_credential_select_by_principal_id_and_is_active_row(params json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'app_security', 'public'
    AS $$
DECLARE
   result JSON;
BEGIN
   SELECT json_agg(row_to_json(t)) INTO result
   FROM (
       SELECT "id", "principal_id", "credential_type", "credential_provider", "credential_subject", "name", "key_prefix", "key_hash", "customer_id", "created_at", "updated_at", "created_by_id", "last_updated_by_id", "is_active_row", "source_reference"
       FROM principal_credential
       WHERE principal_credential."principal_id" = (params->>'principal_id')::uuid AND principal_credential."is_active_row" = (params->>'is_active_row')::bool
   ) t;
   RETURN result;
EXCEPTION
   WHEN OTHERS THEN
        RETURN json_build_object('status','error','message',SQLERRM);
END;
$$;


--
-- Name: principal_credential_select_one(json); Type: FUNCTION; Schema: app_security; Owner: -
--

CREATE FUNCTION app_security.principal_credential_select_one(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'app_security', 'public'
    AS $$
DECLARE
   result JSON;
BEGIN
   SELECT row_to_json(t) INTO result
   FROM (
       SELECT "id", "principal_id", "credential_type", "credential_provider", "credential_subject", "name", "key_prefix", "key_hash", "customer_id", "created_at", "updated_at", "created_by_id", "last_updated_by_id", "is_active_row", "source_reference"
       FROM principal_credential
       WHERE principal_credential."id" = (p_data->>'id')::uuid
   ) t;
   RETURN result;
EXCEPTION
   WHEN OTHERS THEN
        RETURN json_build_object('status', 'error', 'message', SQLERRM);
END;
$$;


--
-- Name: FUNCTION principal_credential_select_one(p_data json); Type: COMMENT; Schema: app_security; Owner: -
--

COMMENT ON FUNCTION app_security.principal_credential_select_one(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"app_security","function":"principal_credential_select_one","sourceHash":"b294b56331bb966b1299f744981e4875a05342f086a04298ed3b97ce3c5207e6","storedDefinitionHash":"63f4edda5cfa5d5a306a9aa1f564bd6db52fe1fa9f1fe690253a7e6e07ba7307","algorithm":"sha256:norm-v1"}';


--
-- Name: principal_credential_update(json); Type: FUNCTION; Schema: app_security; Owner: -
--

CREATE FUNCTION app_security.principal_credential_update(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'app_security', 'public'
    AS $$
   DECLARE
       v_data JSON;
       v_count INT;
   BEGIN
       IF json_typeof(p_data) <> 'array' THEN
           v_data := json_build_array(p_data);
       ELSE
           v_data := p_data;
       END IF;

       SELECT json_array_length(v_data) INTO v_count;
       IF v_count > 10 THEN
           RETURN json_build_object('status', 'error', 'message', 'Maximum 10 rows allowed.');
       END IF;

       UPDATE principal_credential
       SET principal_id = x.principal_id, credential_type = x.credential_type, credential_provider = x.credential_provider, credential_subject = x.credential_subject, name = x.name, key_prefix = x.key_prefix, key_hash = x.key_hash, customer_id = x.customer_id, created_at = x.created_at, updated_at = x.updated_at, created_by_id = x.created_by_id, last_updated_by_id = x.last_updated_by_id, is_active_row = x.is_active_row, source_reference = x.source_reference
       FROM json_to_recordset(v_data) AS x(id uuid, principal_id uuid, credential_type text, credential_provider text, credential_subject text, name varchar, key_prefix text, key_hash varchar, customer_id uuid, created_at timestamptz, updated_at timestamptz, created_by_id uuid, last_updated_by_id uuid, is_active_row bool, source_reference text)
       WHERE principal_credential.id = x.id;



       RETURN json_build_object('status', 'success', 'message', 'Record updated successfully');
   EXCEPTION
       WHEN OTHERS THEN
            RETURN json_build_object('status', 'error', 'message', SQLERRM);
   END;
   $$;


--
-- Name: FUNCTION principal_credential_update(p_data json); Type: COMMENT; Schema: app_security; Owner: -
--

COMMENT ON FUNCTION app_security.principal_credential_update(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"app_security","function":"principal_credential_update","sourceHash":"23ab9a0995e9b387b7f7eca3ecd2e43091f846709a2f38697268b4caf6cd6aaa","storedDefinitionHash":"5a3e232a71e67a4bb40ee2f382dba3c345931f0558943b6ec218b38e880a42a2","algorithm":"sha256:norm-v1"}';


--
-- Name: principal_delete(json); Type: FUNCTION; Schema: app_security; Owner: -
--

CREATE FUNCTION app_security.principal_delete(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'app_security', 'public'
    AS $$
DECLARE
    v_principal_id uuid := COALESCE(NULLIF(p_data->>'principal_id', '')::uuid, NULLIF(p_data->>'id', '')::uuid);
    v_source_reference text;
BEGIN
    IF v_principal_id IS NULL THEN
        RETURN json_build_object(
            'status', 'error',
            'code', 'PRINCIPAL_ID_REQUIRED',
            'message', 'A principal identifier is required.'
        );
    END IF;

    SELECT principal.source_reference
    INTO v_source_reference
    FROM app_security.principal AS principal
    WHERE principal.id = v_principal_id
      AND principal.is_active_row
    FOR UPDATE;

    IF NOT FOUND THEN
        RETURN json_build_object(
            'status', 'error',
            'code', 'PRINCIPAL_NOT_FOUND',
            'message', 'The active principal was not found.'
        );
    END IF;

    IF COALESCE(v_source_reference = ANY (ARRAY[
        'bootstrap:platform_customer',
        'bootstrap:event_manager_service_worker',
        'bootstrap:installation_owner'
    ]::text[]), false) THEN
        RETURN json_build_object(
            'status', 'error',
            'code', 'REQUIRED_INSTALLATION_PRINCIPAL',
            'message', 'This principal is required by the installation and cannot be deleted.'
        );
    END IF;

    UPDATE app_security.principal
    SET is_active_row = false,
        updated_at = now()
    WHERE id = v_principal_id;

    UPDATE app_security.principal_identity
    SET is_active_row = false,
        updated_at = now()
    WHERE principal_id = v_principal_id;

    UPDATE app_security.principal_credential
    SET is_active_row = false,
        updated_at = now()
    WHERE principal_id = v_principal_id;

    RETURN json_build_object('status', 'success', 'message', 'Principal soft-deleted successfully');
END;
$$;


--
-- Name: FUNCTION principal_delete(p_data json); Type: COMMENT; Schema: app_security; Owner: -
--

COMMENT ON FUNCTION app_security.principal_delete(p_data json) IS 'Soft-deletes an eligible principal and rejects installer-required bootstrap principals.';


--
-- Name: principal_identity_delete(json); Type: FUNCTION; Schema: app_security; Owner: -
--

CREATE FUNCTION app_security.principal_identity_delete(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'app_security', 'public'
    AS $$
   DECLARE
       v_data JSON;
   BEGIN
       -- Ensure the input is a JSON object
       IF json_typeof(p_data) <> 'object' THEN
           RETURN json_build_object('status', 'error', 'message', 'Input must be a JSON object.');
       END IF;

       UPDATE principal_identity
       SET is_active_row = false
       WHERE principal_identity.id = (p_data->>'id')::uuid;

       RETURN json_build_object('status', 'success', 'message', 'Record soft-deleted successfully');
   EXCEPTION
       WHEN OTHERS THEN
            RETURN json_build_object('status', 'error', 'message', SQLERRM);
   END;
   $$;


--
-- Name: FUNCTION principal_identity_delete(p_data json); Type: COMMENT; Schema: app_security; Owner: -
--

COMMENT ON FUNCTION app_security.principal_identity_delete(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"app_security","function":"principal_identity_delete","sourceHash":"01f81845e56402d65ee3492d23e33c38b6f0e3160b004941b56821d7b3186d6e","storedDefinitionHash":"af7b78c5cbca339b2579afa8af4e08b8781fc5426b945c574cd73ade372ae732","algorithm":"sha256:norm-v1"}';


--
-- Name: principal_identity_insert(json); Type: FUNCTION; Schema: app_security; Owner: -
--

CREATE FUNCTION app_security.principal_identity_insert(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'app_security', 'public'
    AS $$
   DECLARE
       v_rows JSON;
       v_count INT;
   BEGIN
       -- Wrap input in an array if it's not already an array.
       IF json_typeof(p_data) <> 'array' THEN
           v_rows := json_build_array(p_data);
       ELSE
           v_rows := p_data;
       END IF;

       -- Check maximum number of rows.
       SELECT json_array_length(v_rows) INTO v_count;
       IF v_count > 1000 THEN
           RETURN json_build_object('status', 'error', 'message', 'Maximum 1000 rows allowed.');
       END IF;

       -- Perform set-based insert using json_to_recordset.
       INSERT INTO "principal_identity" ("id", "principal_id", "identity_type", "provider", "provider_subject", "email", "username", "created_at", "updated_at", "is_active_row", "source_reference")
       SELECT x."id", x."principal_id", x."identity_type", x."provider", x."provider_subject", x."email", x."username", x."created_at", x."updated_at", x."is_active_row", x."source_reference"
       FROM json_to_recordset(v_rows) AS x("id" uuid, "principal_id" uuid, "identity_type" text, "provider" text, "provider_subject" varchar, "email" varchar, "username" text, "created_at" timestamptz, "updated_at" timestamptz, "is_active_row" bool, "source_reference" text);

       RETURN json_build_object('status', 'success', 'message', 'Rows inserted successfully');
   EXCEPTION
       WHEN OTHERS THEN
            RETURN json_build_object('status', 'error', 'message', SQLERRM);
   END;
   $$;


--
-- Name: FUNCTION principal_identity_insert(p_data json); Type: COMMENT; Schema: app_security; Owner: -
--

COMMENT ON FUNCTION app_security.principal_identity_insert(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"app_security","function":"principal_identity_insert","sourceHash":"7a07e7e4723c636d2e96aaa5a34a150c68a41b424eedc741aa3162a1c1fbfca5","storedDefinitionHash":"cf957a1694a3e153a01887f686897ef1bcc898051e6c0b0bb78e26cdd94ad527","algorithm":"sha256:norm-v1"}';


--
-- Name: principal_identity_select_by_principal_id(json); Type: FUNCTION; Schema: app_security; Owner: -
--

CREATE FUNCTION app_security.principal_identity_select_by_principal_id(params json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'app_security', 'public'
    AS $$
DECLARE
   result JSON;
BEGIN
   SELECT json_agg(row_to_json(t)) INTO result
   FROM (
       SELECT "id", "principal_id", "identity_type", "provider", "provider_subject", "email", "username", "created_at", "updated_at", "is_active_row", "source_reference"
       FROM principal_identity
       WHERE principal_identity."principal_id" = (params->>'principal_id')::uuid AND principal_identity."is_active_row" = true
   ) t;
   RETURN result;
EXCEPTION
   WHEN OTHERS THEN
        RETURN json_build_object('status','error','message',SQLERRM);
END;
$$;


--
-- Name: FUNCTION principal_identity_select_by_principal_id(params json); Type: COMMENT; Schema: app_security; Owner: -
--

COMMENT ON FUNCTION app_security.principal_identity_select_by_principal_id(params json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"app_security","function":"principal_identity_select_by_principal_id","sourceHash":"a2c7694f4871e38cfefa2bb94317408e17782f220cbef0ec4893af10c7a912c6","storedDefinitionHash":"99da77cdfb48b96c05dc56e7a58c1b2f808803a83d32fe2acebf41dc4bbeec4b","algorithm":"sha256:norm-v1"}';


--
-- Name: principal_identity_select_by_provider_and_provider_subject(json); Type: FUNCTION; Schema: app_security; Owner: -
--

CREATE FUNCTION app_security.principal_identity_select_by_provider_and_provider_subject(params json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'app_security', 'public'
    AS $$
DECLARE
   result JSON;
BEGIN
   SELECT json_agg(row_to_json(t)) INTO result
   FROM (
       SELECT "id", "principal_id", "identity_type", "provider", "provider_subject", "email", "username", "created_at", "updated_at", "is_active_row", "source_reference"
       FROM principal_identity
       WHERE principal_identity."provider" = (params->>'provider')::text AND principal_identity."provider_subject" = (params->>'provider_subject')::varchar
   ) t;
   RETURN result;
EXCEPTION
   WHEN OTHERS THEN
        RETURN json_build_object('status','error','message',SQLERRM);
END;
$$;


--
-- Name: principal_identity_select_one(json); Type: FUNCTION; Schema: app_security; Owner: -
--

CREATE FUNCTION app_security.principal_identity_select_one(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'app_security', 'public'
    AS $$
DECLARE
   result JSON;
BEGIN
   SELECT row_to_json(t) INTO result
   FROM (
       SELECT "id", "principal_id", "identity_type", "provider", "provider_subject", "email", "username", "created_at", "updated_at", "is_active_row", "source_reference"
       FROM principal_identity
       WHERE principal_identity."id" = (p_data->>'id')::uuid
   ) t;
   RETURN result;
EXCEPTION
   WHEN OTHERS THEN
        RETURN json_build_object('status', 'error', 'message', SQLERRM);
END;
$$;


--
-- Name: FUNCTION principal_identity_select_one(p_data json); Type: COMMENT; Schema: app_security; Owner: -
--

COMMENT ON FUNCTION app_security.principal_identity_select_one(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"app_security","function":"principal_identity_select_one","sourceHash":"489e9befc77a57b3a817a61154e2d8f196dc346fd0dd40a30d6fec7bf87ab69d","storedDefinitionHash":"ffe496b0a4f6366ad5467a3e61c2efeb2509bf9afca797ff6c29b0ad03b821ae","algorithm":"sha256:norm-v1"}';


--
-- Name: principal_identity_update(json); Type: FUNCTION; Schema: app_security; Owner: -
--

CREATE FUNCTION app_security.principal_identity_update(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'app_security', 'public'
    AS $$
   DECLARE
       v_data JSON;
       v_count INT;
   BEGIN
       IF json_typeof(p_data) <> 'array' THEN
           v_data := json_build_array(p_data);
       ELSE
           v_data := p_data;
       END IF;

       SELECT json_array_length(v_data) INTO v_count;
       IF v_count > 10 THEN
           RETURN json_build_object('status', 'error', 'message', 'Maximum 10 rows allowed.');
       END IF;

       UPDATE principal_identity
       SET principal_id = x.principal_id, identity_type = x.identity_type, provider = x.provider, provider_subject = x.provider_subject, email = x.email, username = x.username, created_at = x.created_at, updated_at = x.updated_at, is_active_row = x.is_active_row, source_reference = x.source_reference
       FROM json_to_recordset(v_data) AS x(id uuid, principal_id uuid, identity_type text, provider text, provider_subject varchar, email varchar, username text, created_at timestamptz, updated_at timestamptz, is_active_row bool, source_reference text)
       WHERE principal_identity.id = x.id;



       RETURN json_build_object('status', 'success', 'message', 'Record updated successfully');
   EXCEPTION
       WHEN OTHERS THEN
            RETURN json_build_object('status', 'error', 'message', SQLERRM);
   END;
   $$;


--
-- Name: FUNCTION principal_identity_update(p_data json); Type: COMMENT; Schema: app_security; Owner: -
--

COMMENT ON FUNCTION app_security.principal_identity_update(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"app_security","function":"principal_identity_update","sourceHash":"b0ae455aa605455b7bb0ebe8c235f039228504d99ea26f006a1031896880d144","storedDefinitionHash":"153db718abd4826394a17e7f536887af9320f8df451c50227ba3c204c8896097","algorithm":"sha256:norm-v1"}';


--
-- Name: principal_insert(json); Type: FUNCTION; Schema: app_security; Owner: -
--

CREATE FUNCTION app_security.principal_insert(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'app_security', 'public'
    AS $$
   DECLARE
       v_rows JSON;
       v_count INT;
   BEGIN
       -- Wrap input in an array if it's not already an array.
       IF json_typeof(p_data) <> 'array' THEN
           v_rows := json_build_array(p_data);
       ELSE
           v_rows := p_data;
       END IF;

       -- Check maximum number of rows.
       SELECT json_array_length(v_rows) INTO v_count;
       IF v_count > 1000 THEN
           RETURN json_build_object('status', 'error', 'message', 'Maximum 1000 rows allowed.');
       END IF;

       -- Perform set-based insert using json_to_recordset.
       INSERT INTO "principal" ("id", "principal_type", "display_name", "home_customer_id", "email", "auth_provider", "auth_provider_subject", "job_title", "created_at", "updated_at", "is_active_row", "is_human", "is_internal", "source_reference")
       SELECT x."id", x."principal_type", x."display_name", x."home_customer_id", x."email", x."auth_provider", x."auth_provider_subject", x."job_title", x."created_at", x."updated_at", x."is_active_row", x."is_human", x."is_internal", x."source_reference"
       FROM json_to_recordset(v_rows) AS x("id" uuid, "principal_type" text, "display_name" varchar, "home_customer_id" uuid, "email" varchar, "auth_provider" text, "auth_provider_subject" varchar, "job_title" varchar, "created_at" timestamptz, "updated_at" timestamptz, "is_active_row" bool, "is_human" bool, "is_internal" bool, "source_reference" text);

       RETURN json_build_object('status', 'success', 'message', 'Rows inserted successfully');
   EXCEPTION
       WHEN OTHERS THEN
            RETURN json_build_object('status', 'error', 'message', SQLERRM);
   END;
   $$;


--
-- Name: FUNCTION principal_insert(p_data json); Type: COMMENT; Schema: app_security; Owner: -
--

COMMENT ON FUNCTION app_security.principal_insert(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"app_security","function":"principal_insert","sourceHash":"9c21f752845e840ed6ad9a66bd02ac5ac837b53d273f75d2c31820f7230e3558","storedDefinitionHash":"d60729f08968b6ce473843cc6a02b2d135c26188cdeac374715e4cfe08af4baf","algorithm":"sha256:norm-v1"}';


--
-- Name: principal_role_assignment_delete(json); Type: FUNCTION; Schema: app_security; Owner: -
--

CREATE FUNCTION app_security.principal_role_assignment_delete(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'app_security', 'public'
    AS $$
DECLARE
    v_id uuid := COALESCE(NULLIF(p_data->>'assignment_id', '')::uuid, NULLIF(p_data->>'id', '')::uuid);
    v_template_key text;
BEGIN
    SELECT assignment.template_key
    INTO v_template_key
    FROM app_security.active_principal_role AS assignment
    WHERE assignment.assignment_id = v_id;

    IF v_template_key = 'EVERYARROW_ADMIN' THEN
        RETURN json_build_object('status', 'error', 'message', 'EveryArrow Admin assignment cannot be changed here');
    END IF;

    UPDATE app_security.principal_role_assignment
    SET is_active_row = false,
        updated_at = now(),
        last_updated_by_id = COALESCE(NULLIF(p_data->>'last_updated_by_id', '')::uuid, last_updated_by_id)
    WHERE id = v_id;

    RETURN json_build_object('status', 'success', 'message', 'Assignment soft-deleted successfully');
END;
$$;


--
-- Name: FUNCTION principal_role_assignment_delete(p_data json); Type: COMMENT; Schema: app_security; Owner: -
--

COMMENT ON FUNCTION app_security.principal_role_assignment_delete(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"app_security","function":"principal_role_assignment_delete","sourceHash":"a1d9cebe564c5fc5ef6655ca00f6e6591dccf7941a7c069b537ac755bd5f2727","storedDefinitionHash":"ac35aa1f37f331d330d0ebe32ba9c7284ffc8111f78ec67de73aac1aedb27a7f","algorithm":"sha256:norm-v1"}';


--
-- Name: principal_role_assignment_insert(json); Type: FUNCTION; Schema: app_security; Owner: -
--

CREATE FUNCTION app_security.principal_role_assignment_insert(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'app_security', 'public'
    AS $$
DECLARE
    v_id uuid := COALESCE(NULLIF(p_data->>'assignment_id', '')::uuid, NULLIF(p_data->>'id', '')::uuid, gen_random_uuid());
    v_principal_id uuid := NULLIF(p_data->>'principal_id', '')::uuid;
    v_role_id uuid := NULLIF(p_data->>'role_id', '')::uuid;
    v_role record;
    v_result json;
BEGIN
    IF v_principal_id IS NULL THEN
        RETURN json_build_object('status', 'error', 'message', 'principal_id is required');
    END IF;

    IF v_role_id IS NULL THEN
        RETURN json_build_object('status', 'error', 'message', 'role_id is required');
    END IF;

    SELECT role_row.*
    INTO v_role
    FROM app_security.active_role AS role_row
    WHERE role_row.role_id = v_role_id;

    IF NOT FOUND THEN
        RETURN json_build_object('status', 'error', 'message', 'Active role was not found');
    END IF;

    IF v_role.template_key = 'EVERYARROW_ADMIN' OR COALESCE(v_role.template_assignable_in_ux, true) = false THEN
        RETURN json_build_object('status', 'error', 'message', 'Role is not assignable through this function');
    END IF;

    INSERT INTO app_security.principal_role_assignment (
        id,
        principal_id,
        role_id,
        customer_id,
        console_id,
        scope_kind,
        resource_namespace,
        created_at,
        updated_at,
        created_by_id,
        last_updated_by_id,
        is_active_row,
        source_reference
    ) VALUES (
        v_id,
        v_principal_id,
        v_role_id,
        COALESCE(NULLIF(p_data->>'customer_id', '')::uuid, v_role.customer_id),
        COALESCE(NULLIF(p_data->>'console_id', '')::uuid, v_role.console_id),
        COALESCE(NULLIF(p_data->>'scope_kind', ''), v_role.scope, 'CUSTOMER'),
        NULLIF(p_data->>'resource_namespace', ''),
        now(),
        now(),
        NULLIF(p_data->>'created_by_id', '')::uuid,
        NULLIF(p_data->>'last_updated_by_id', '')::uuid,
        true,
        'security.access_control.principal_role_assignment_insert'
    )
    RETURNING row_to_json(principal_role_assignment) INTO v_result;

    RETURN v_result;
EXCEPTION
    WHEN OTHERS THEN
        RETURN json_build_object('status', 'error', 'message', SQLERRM);
END;
$$;


--
-- Name: FUNCTION principal_role_assignment_insert(p_data json); Type: COMMENT; Schema: app_security; Owner: -
--

COMMENT ON FUNCTION app_security.principal_role_assignment_insert(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"app_security","function":"principal_role_assignment_insert","sourceHash":"b64aba8b8537deb6592f987eb4af533b98f0114e220a27a4f5ebf22f97bad60d","storedDefinitionHash":"d70510b6fc7e4c728a8f3daab37a886158265f4b524db6fdb565e557b5bf9cc4","algorithm":"sha256:norm-v1"}';


--
-- Name: principal_role_assignment_select_by_customer_id(json); Type: FUNCTION; Schema: app_security; Owner: -
--

CREATE FUNCTION app_security.principal_role_assignment_select_by_customer_id(params json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'app_security', 'public'
    AS $$
DECLARE
   result JSON;
BEGIN
   SELECT json_agg(row_to_json(t)) INTO result
   FROM (
       SELECT "id", "principal_id", "role_id", "customer_id", "console_id", "scope_kind", "resource_namespace", "created_at", "updated_at", "created_by_id", "last_updated_by_id", "is_active_row", "source_reference"
       FROM principal_role_assignment
       WHERE principal_role_assignment."customer_id" = (params->>'customer_id')::uuid AND principal_role_assignment."is_active_row" = true
   ) t;
   RETURN result;
EXCEPTION
   WHEN OTHERS THEN
        RETURN json_build_object('status','error','message',SQLERRM);
END;
$$;


--
-- Name: FUNCTION principal_role_assignment_select_by_customer_id(params json); Type: COMMENT; Schema: app_security; Owner: -
--

COMMENT ON FUNCTION app_security.principal_role_assignment_select_by_customer_id(params json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"app_security","function":"principal_role_assignment_select_by_customer_id","sourceHash":"7f1a2deef77c740653f88721bec85e7223c43d5c29244754e1dce62be9527a9b","storedDefinitionHash":"798584ad151fbf9c4f43cfe821f8ccd13725e84bc280f1ac703394f365591d43","algorithm":"sha256:norm-v1"}';


--
-- Name: principal_role_assignment_select_by_principal(json); Type: FUNCTION; Schema: app_security; Owner: -
--

CREATE FUNCTION app_security.principal_role_assignment_select_by_principal(params json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'app_security', 'public'
    AS $$
DECLARE
    v_principal json;
    v_principal_id uuid;
    v_result json;
BEGIN
    v_principal := app_security.resolve_principal(params);
    v_principal_id := NULLIF(v_principal->>'principal_id', '')::uuid;

    SELECT COALESCE(json_agg(row_to_json(assignment_row)), '[]'::json)
    INTO v_result
    FROM (
        SELECT
            assignment.assignment_id,
            assignment.principal_id,
            assignment.role_id,
            assignment.customer_id,
            assignment.console_id,
            assignment.scope_kind,
            assignment.resource_namespace,
            assignment.created_at,
            assignment.updated_at,
            assignment.is_active_row,
            assignment.role_name,
            assignment.template_key,
            assignment.template_display_name
        FROM app_security.active_principal_role AS assignment
        WHERE assignment.principal_id = v_principal_id
        ORDER BY assignment.role_name
    ) AS assignment_row;

    RETURN v_result;
END;
$$;


--
-- Name: principal_role_assignment_select_by_principal_id(json); Type: FUNCTION; Schema: app_security; Owner: -
--

CREATE FUNCTION app_security.principal_role_assignment_select_by_principal_id(params json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'app_security', 'public'
    AS $$
DECLARE
   result JSON;
BEGIN
   SELECT json_agg(row_to_json(t)) INTO result
   FROM (
       SELECT "id", "principal_id", "role_id", "customer_id", "console_id", "scope_kind", "resource_namespace", "created_at", "updated_at", "created_by_id", "last_updated_by_id", "is_active_row", "source_reference"
       FROM principal_role_assignment
       WHERE principal_role_assignment."principal_id" = (params->>'principal_id')::uuid AND principal_role_assignment."is_active_row" = true
   ) t;
   RETURN result;
EXCEPTION
   WHEN OTHERS THEN
        RETURN json_build_object('status','error','message',SQLERRM);
END;
$$;


--
-- Name: FUNCTION principal_role_assignment_select_by_principal_id(params json); Type: COMMENT; Schema: app_security; Owner: -
--

COMMENT ON FUNCTION app_security.principal_role_assignment_select_by_principal_id(params json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"app_security","function":"principal_role_assignment_select_by_principal_id","sourceHash":"c8a5484cb0350ad3a7f9edd8f7de5807ebaeeab3ad63323768d3958750f67078","storedDefinitionHash":"6580f1a6a3327334dc0f8f3e63606080c8e56a91fb94b0960bbb0b5658581f0e","algorithm":"sha256:norm-v1"}';


--
-- Name: principal_role_assignment_select_by_principal_id_and_is_active_(json); Type: FUNCTION; Schema: app_security; Owner: -
--

CREATE FUNCTION app_security.principal_role_assignment_select_by_principal_id_and_is_active_(params json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'app_security', 'public'
    AS $$
DECLARE
   result JSON;
BEGIN
   SELECT json_agg(row_to_json(t)) INTO result
   FROM (
       SELECT "id", "principal_id", "role_id", "customer_id", "console_id", "scope_kind", "resource_namespace", "created_at", "updated_at", "created_by_id", "last_updated_by_id", "is_active_row", "source_reference"
       FROM principal_role_assignment
       WHERE principal_role_assignment."principal_id" = (params->>'principal_id')::uuid AND principal_role_assignment."is_active_row" = (params->>'is_active_row')::bool
   ) t;
   RETURN result;
EXCEPTION
   WHEN OTHERS THEN
        RETURN json_build_object('status','error','message',SQLERRM);
END;
$$;


--
-- Name: principal_role_assignment_select_by_role_id(json); Type: FUNCTION; Schema: app_security; Owner: -
--

CREATE FUNCTION app_security.principal_role_assignment_select_by_role_id(params json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'app_security', 'public'
    AS $$
DECLARE
   result JSON;
BEGIN
   SELECT json_agg(row_to_json(t)) INTO result
   FROM (
       SELECT "id", "principal_id", "role_id", "customer_id", "console_id", "scope_kind", "resource_namespace", "created_at", "updated_at", "created_by_id", "last_updated_by_id", "is_active_row", "source_reference"
       FROM principal_role_assignment
       WHERE principal_role_assignment."role_id" = (params->>'role_id')::uuid AND principal_role_assignment."is_active_row" = true
   ) t;
   RETURN result;
EXCEPTION
   WHEN OTHERS THEN
        RETURN json_build_object('status','error','message',SQLERRM);
END;
$$;


--
-- Name: FUNCTION principal_role_assignment_select_by_role_id(params json); Type: COMMENT; Schema: app_security; Owner: -
--

COMMENT ON FUNCTION app_security.principal_role_assignment_select_by_role_id(params json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"app_security","function":"principal_role_assignment_select_by_role_id","sourceHash":"a29e7fefe90df657a6c89485a46f2648de4ab1ccb6a841f32488f7e9e7c287fe","storedDefinitionHash":"37f89b40e49d4da697ec86a948e5bd43d9a9847d77f661ccf42cd10b7b1733ef","algorithm":"sha256:norm-v1"}';


--
-- Name: principal_role_assignment_select_one(json); Type: FUNCTION; Schema: app_security; Owner: -
--

CREATE FUNCTION app_security.principal_role_assignment_select_one(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'app_security', 'public'
    AS $$
DECLARE
   result JSON;
BEGIN
   SELECT row_to_json(t) INTO result
   FROM (
       SELECT "id", "principal_id", "role_id", "customer_id", "console_id", "scope_kind", "resource_namespace", "created_at", "updated_at", "created_by_id", "last_updated_by_id", "is_active_row", "source_reference"
       FROM principal_role_assignment
       WHERE principal_role_assignment."id" = (p_data->>'id')::uuid
   ) t;
   RETURN result;
EXCEPTION
   WHEN OTHERS THEN
        RETURN json_build_object('status', 'error', 'message', SQLERRM);
END;
$$;


--
-- Name: FUNCTION principal_role_assignment_select_one(p_data json); Type: COMMENT; Schema: app_security; Owner: -
--

COMMENT ON FUNCTION app_security.principal_role_assignment_select_one(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"app_security","function":"principal_role_assignment_select_one","sourceHash":"f72a7647eec2e5261dd580d4118d55299699c35e79a5487f2bf50e7063187121","storedDefinitionHash":"b07dbefec499eb746a91e115e176fa84611cbca406a1e8a36a6a007fba3f292b","algorithm":"sha256:norm-v1"}';


--
-- Name: principal_role_assignment_update(json); Type: FUNCTION; Schema: app_security; Owner: -
--

CREATE FUNCTION app_security.principal_role_assignment_update(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'app_security', 'public'
    AS $$
   DECLARE
       v_data JSON;
       v_count INT;
   BEGIN
       IF json_typeof(p_data) <> 'array' THEN
           v_data := json_build_array(p_data);
       ELSE
           v_data := p_data;
       END IF;

       SELECT json_array_length(v_data) INTO v_count;
       IF v_count > 10 THEN
           RETURN json_build_object('status', 'error', 'message', 'Maximum 10 rows allowed.');
       END IF;

       UPDATE principal_role_assignment
       SET principal_id = x.principal_id, role_id = x.role_id, customer_id = x.customer_id, console_id = x.console_id, scope_kind = x.scope_kind, resource_namespace = x.resource_namespace, created_at = x.created_at, updated_at = x.updated_at, created_by_id = x.created_by_id, last_updated_by_id = x.last_updated_by_id, is_active_row = x.is_active_row, source_reference = x.source_reference
       FROM json_to_recordset(v_data) AS x(id uuid, principal_id uuid, role_id uuid, customer_id uuid, console_id uuid, scope_kind text, resource_namespace text, created_at timestamptz, updated_at timestamptz, created_by_id uuid, last_updated_by_id uuid, is_active_row bool, source_reference text)
       WHERE principal_role_assignment.id = x.id;



       RETURN json_build_object('status', 'success', 'message', 'Record updated successfully');
   EXCEPTION
       WHEN OTHERS THEN
            RETURN json_build_object('status', 'error', 'message', SQLERRM);
   END;
   $$;


--
-- Name: FUNCTION principal_role_assignment_update(p_data json); Type: COMMENT; Schema: app_security; Owner: -
--

COMMENT ON FUNCTION app_security.principal_role_assignment_update(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"app_security","function":"principal_role_assignment_update","sourceHash":"00aa735f19394a0fc4050bcfbbdff15400d1806af9b6148ce7c0f9f2cbbb976a","storedDefinitionHash":"d59dbcd59030bdad5ce926bbfb1bcb9c9eb34d0cd4d91e072df0a28d9e9b63a9","algorithm":"sha256:norm-v1"}';


--
-- Name: principal_select_by_customer_id(json); Type: FUNCTION; Schema: app_security; Owner: -
--

CREATE FUNCTION app_security.principal_select_by_customer_id(params json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'app_security', 'public'
    AS $$
DECLARE
    v_customer json;
    v_customer_id uuid := NULLIF(params->>'customer_id', '')::uuid;
    v_result json;
BEGIN
    IF v_customer_id IS NULL THEN
        v_customer := app_security.resolve_customer_scope(params);
        v_customer_id := NULLIF(v_customer->>'customer_id', '')::uuid;
    END IF;

    SELECT COALESCE(json_agg(row_to_json(principal_row)), '[]'::json)
    INTO v_result
    FROM (
        SELECT
            principal.principal_id,
            principal.principal_type,
            principal.display_name,
            principal.customer_id,
            principal.customer_principal_id,
            principal.email,
            principal.auth_provider,
            principal.auth_provider_subject,
            principal.job_title,
            principal.created_at,
            principal.updated_at,
            principal.is_active_row,
            COALESCE(policy_principal.source_reference = ANY (ARRAY[
                'bootstrap:platform_customer',
                'bootstrap:event_manager_service_worker',
                'bootstrap:installation_owner'
            ]::text[]), false) AS is_bootstrap_principal,
            NOT COALESCE(policy_principal.source_reference = ANY (ARRAY[
                'bootstrap:platform_customer',
                'bootstrap:event_manager_service_worker',
                'bootstrap:installation_owner'
            ]::text[]), false) AS is_deletable
        FROM app_security.active_principal AS principal
        JOIN app_security.principal AS policy_principal
          ON policy_principal.id = principal.principal_id
        WHERE principal.customer_id = v_customer_id
        ORDER BY principal.email
    ) AS principal_row;

    RETURN v_result;
END;
$$;

COMMENT ON FUNCTION app_security.principal_select_by_customer_id(params json) IS 'Lists active customer principals with server-owned bootstrap and deletion policy fields.';


--
-- Name: principal_select_by_home_customer_id(json); Type: FUNCTION; Schema: app_security; Owner: -
--

CREATE FUNCTION app_security.principal_select_by_home_customer_id(params json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'app_security', 'public'
    AS $$
DECLARE
   result JSON;
BEGIN
   SELECT json_agg(row_to_json(t)) INTO result
   FROM (
       SELECT "id", "principal_type", "display_name", "home_customer_id", "email", "auth_provider", "auth_provider_subject", "job_title", "created_at", "updated_at", "is_active_row", "is_human", "is_internal", "source_reference"
       FROM principal
       WHERE principal."home_customer_id" = (params->>'home_customer_id')::uuid AND principal."is_active_row" = true
   ) t;
   RETURN result;
EXCEPTION
   WHEN OTHERS THEN
        RETURN json_build_object('status','error','message',SQLERRM);
END;
$$;


--
-- Name: FUNCTION principal_select_by_home_customer_id(params json); Type: COMMENT; Schema: app_security; Owner: -
--

COMMENT ON FUNCTION app_security.principal_select_by_home_customer_id(params json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"app_security","function":"principal_select_by_home_customer_id","sourceHash":"b19ed2bb5af7a223e706c778e6a0beff6dde6cf29a572b7b9b69c126c8e932bd","storedDefinitionHash":"26a97b187e928a2dc7fc9e55bfe98109caaedf48d855f04e9c503dbfbea7d7fc","algorithm":"sha256:norm-v1"}';


--
-- Name: principal_select_one(json); Type: FUNCTION; Schema: app_security; Owner: -
--

CREATE FUNCTION app_security.principal_select_one(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'app_security', 'public'
    AS $$
DECLARE
   result JSON;
BEGIN
   SELECT row_to_json(t) INTO result
   FROM (
       SELECT "id", "principal_type", "display_name", "home_customer_id", "email", "auth_provider", "auth_provider_subject", "job_title", "created_at", "updated_at", "is_active_row", "is_human", "is_internal", "source_reference"
       FROM principal
       WHERE principal."id" = (p_data->>'id')::uuid
   ) t;
   RETURN result;
EXCEPTION
   WHEN OTHERS THEN
        RETURN json_build_object('status', 'error', 'message', SQLERRM);
END;
$$;


--
-- Name: FUNCTION principal_select_one(p_data json); Type: COMMENT; Schema: app_security; Owner: -
--

COMMENT ON FUNCTION app_security.principal_select_one(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"app_security","function":"principal_select_one","sourceHash":"783d2d2c8a1c48304f55846d655e8a3b74d3affeed17d0c057850258ba6baefa","storedDefinitionHash":"b29dd179dc55f474a4c12c6017be3af44d6196cdda774b3e33a5a1febe6d4147","algorithm":"sha256:norm-v1"}';


--
-- Name: principal_update(json); Type: FUNCTION; Schema: app_security; Owner: -
--

CREATE FUNCTION app_security.principal_update(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'app_security', 'public'
    AS $$
DECLARE
    v_principal_id uuid := COALESCE(NULLIF(p_data->>'principal_id', '')::uuid, NULLIF(p_data->>'id', '')::uuid);
    v_result json;
BEGIN
    UPDATE app_security.principal AS principal
    SET display_name = COALESCE(p_data->>'display_name', p_data->>'name', principal.display_name),
        home_customer_id = COALESCE(NULLIF(p_data->>'customer_id', '')::uuid, principal.home_customer_id),
        email = COALESCE(p_data->>'email', principal.email),
        auth_provider_subject = COALESCE(p_data->>'auth_provider_subject', p_data->>'auth_provider_id', principal.auth_provider_subject),
        job_title = COALESCE(p_data->>'job_title', principal.job_title),
        updated_at = now(),
        is_active_row = COALESCE(NULLIF(p_data->>'is_active_row', '')::boolean, principal.is_active_row)
    WHERE principal.id = v_principal_id
    RETURNING json_build_object(
        'principal_id', id,
        'customer_id', home_customer_id,
        'email', email,
        'display_name', display_name,
        'is_active_row', is_active_row
    )
    INTO v_result;

    RETURN COALESCE(v_result, json_build_object('status', 'error', 'message', 'Principal not found'));
END;
$$;


--
-- Name: FUNCTION principal_update(p_data json); Type: COMMENT; Schema: app_security; Owner: -
--

COMMENT ON FUNCTION app_security.principal_update(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"app_security","function":"principal_update","sourceHash":"a574d5f6b7d68281d9fdfcd921c03df7f7adfc80f1e06e6f7476c4434aab9ba2","storedDefinitionHash":"eb3817feaa1411d84d91e144b59eaa15005830ed1fce61066c86e3af0b5e0181","algorithm":"sha256:norm-v1"}';


--
-- Name: resolve_customer_scope(json); Type: FUNCTION; Schema: app_security; Owner: -
--

CREATE FUNCTION app_security.resolve_customer_scope(params json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'app_security', 'public'
    AS $$
DECLARE
    v_customer_id uuid := NULLIF(params->>'customer_id', '')::uuid;
    v_client_id uuid := NULLIF(params->>'client_id', '')::uuid;
    v_customer_principal_id uuid;
    v_principal json;
BEGIN
    IF v_customer_id IS NULL THEN
        v_principal := app_security.resolve_principal(params);
        v_customer_id := NULLIF(v_principal->>'customer_id', '')::uuid;
        v_client_id := COALESCE(v_client_id, NULLIF(v_principal->>'client_id', '')::uuid);
        v_customer_principal_id := NULLIF(v_principal->>'customer_principal_id', '')::uuid;
    END IF;

    IF v_customer_id IS NULL THEN
        RETURN json_build_object(
            'status', 'not_found',
            'client_id', NULL,
            'customer_id', NULL,
            'customer_principal_id', NULL
        );
    END IF;

    IF v_client_id IS NULL OR v_customer_principal_id IS NULL THEN
        SELECT customer.client_id, customer.principal_id
        INTO v_client_id, v_customer_principal_id
        FROM app_security.customer AS customer
        WHERE customer.id = v_customer_id
          AND customer.is_active_row
        LIMIT 1;
    END IF;

    RETURN json_build_object(
        'status', 'success',
        'client_id', v_client_id,
        'customer_id', v_customer_id,
        'customer_principal_id', v_customer_principal_id
    );
END;
$$;


--
-- Name: resolve_principal(json); Type: FUNCTION; Schema: app_security; Owner: -
--

CREATE FUNCTION app_security.resolve_principal(params json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'app_security', 'public'
    AS $$
DECLARE
    v_principal_id uuid := NULLIF(params->>'principal_id', '')::uuid;
    v_auth_provider_id text := NULLIF(btrim(params->>'auth_provider_id'), '');
    v_email text := NULLIF(btrim(params->>'email'), '');
    v_key_hash text := COALESCE(NULLIF(btrim(params->>'key_hash'), ''), NULLIF(btrim(params->>'hash'), ''));
    v_result json;
BEGIN
    SELECT row_to_json(principal_row)
    INTO v_result
    FROM (
        SELECT
            principal.principal_id,
            principal.principal_type,
            principal.display_name,
            principal.customer_id,
            principal.customer_principal_id,
            principal.client_id,
            principal.email,
            principal.auth_provider,
            principal.auth_provider_subject,
            principal.is_human,
            principal.is_internal,
            principal.is_active_row
        FROM app_security.active_principal AS principal
        WHERE v_principal_id IS NOT NULL
          AND principal.principal_id = v_principal_id
        LIMIT 1
    ) AS principal_row;

    IF v_result IS NULL AND v_key_hash IS NOT NULL THEN
        SELECT row_to_json(principal_row)
        INTO v_result
        FROM (
            SELECT
                credential.principal_id,
                credential.principal_type,
                credential.display_name,
                credential.effective_customer_id AS customer_id,
                credential.customer_principal_id,
                credential.client_id,
                credential.email,
                credential.auth_provider,
                credential.auth_provider_subject,
                credential.is_human,
                credential.is_internal,
                credential.is_active_row
            FROM app_security.active_api_key_principal AS credential
            WHERE credential.key_hash = v_key_hash
            ORDER BY credential.created_at DESC NULLS LAST, credential.id
            LIMIT 1
        ) AS principal_row;
    END IF;

    IF v_result IS NULL AND v_auth_provider_id IS NOT NULL THEN
        SELECT row_to_json(principal_row)
        INTO v_result
        FROM (
            SELECT
                principal.principal_id,
                principal.principal_type,
                principal.display_name,
                principal.customer_id,
                principal.customer_principal_id,
                principal.client_id,
                principal.email,
                principal.auth_provider,
                principal.auth_provider_subject,
                principal.is_human,
                principal.is_internal,
                principal.is_active_row
            FROM app_security.active_principal_identity AS principal
            WHERE (
                    principal.auth_provider_subject = v_auth_provider_id
                 OR principal.provider_subject = v_auth_provider_id
                  )
            ORDER BY principal.created_at ASC NULLS LAST, principal.principal_id
            LIMIT 1
        ) AS principal_row;
    END IF;

    IF v_result IS NULL AND v_email IS NOT NULL THEN
        SELECT row_to_json(principal_row)
        INTO v_result
        FROM (
            SELECT
                principal.principal_id,
                principal.principal_type,
                principal.display_name,
                principal.customer_id,
                principal.customer_principal_id,
                principal.client_id,
                principal.email,
                principal.auth_provider,
                principal.auth_provider_subject,
                principal.is_human,
                principal.is_internal,
                principal.is_active_row
            FROM app_security.active_principal AS principal
            WHERE lower(principal.email) = lower(v_email)
            ORDER BY principal.created_at ASC NULLS LAST, principal.principal_id
            LIMIT 1
        ) AS principal_row;
    END IF;

    IF v_result IS NULL THEN
        RETURN json_build_object('authenticated', false, 'status', 'not_found');
    END IF;

    RETURN json_build_object(
        'authenticated', true,
        'status', 'success',
        'principal', v_result,
        'principal_id', v_result->>'principal_id',
        'customer_id', v_result->>'customer_id',
        'customer_principal_id', v_result->>'customer_principal_id',
        'client_id', v_result->>'client_id'
    );
END;
$$;


--
-- Name: role_capability_mapping_delete(json); Type: FUNCTION; Schema: app_security; Owner: -
--

CREATE FUNCTION app_security.role_capability_mapping_delete(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'app_security', 'public'
    AS $$
   DECLARE
       v_data JSON;
   BEGIN
       -- Ensure the input is a JSON object
       IF json_typeof(p_data) <> 'object' THEN
           RETURN json_build_object('status', 'error', 'message', 'Input must be a JSON object.');
       END IF;

       UPDATE role_capability_mapping
       SET is_active_row = false
       WHERE role_capability_mapping.id = (p_data->>'id')::uuid;

       RETURN json_build_object('status', 'success', 'message', 'Record soft-deleted successfully');
   EXCEPTION
       WHEN OTHERS THEN
            RETURN json_build_object('status', 'error', 'message', SQLERRM);
   END;
   $$;


--
-- Name: FUNCTION role_capability_mapping_delete(p_data json); Type: COMMENT; Schema: app_security; Owner: -
--

COMMENT ON FUNCTION app_security.role_capability_mapping_delete(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"app_security","function":"role_capability_mapping_delete","sourceHash":"e1902b30aa79a916faba9329174a9c12f008419b843a255f2e1ef30e0ff6ce59","storedDefinitionHash":"7058791311aab2c46ab7699e1460ad3bd9daa35ed6614518442fd4cbfc204860","algorithm":"sha256:norm-v1"}';


--
-- Name: role_capability_mapping_insert(json); Type: FUNCTION; Schema: app_security; Owner: -
--

CREATE FUNCTION app_security.role_capability_mapping_insert(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'app_security', 'public'
    AS $$
   DECLARE
       v_rows JSON;
       v_count INT;
   BEGIN
       -- Wrap input in an array if it's not already an array.
       IF json_typeof(p_data) <> 'array' THEN
           v_rows := json_build_array(p_data);
       ELSE
           v_rows := p_data;
       END IF;

       -- Check maximum number of rows.
       SELECT json_array_length(v_rows) INTO v_count;
       IF v_count > 1000 THEN
           RETURN json_build_object('status', 'error', 'message', 'Maximum 1000 rows allowed.');
       END IF;

       -- Perform set-based insert using json_to_recordset.
       INSERT INTO "role_capability_mapping" ("id", "role_id", "customer_id", "console_id", "capability_id", "source_secured_item", "source_secured_object_type_id", "created_at", "updated_at", "created_by_id", "last_updated_by_id", "is_active_row")
       SELECT x."id", x."role_id", x."customer_id", x."console_id", x."capability_id", x."source_secured_item", x."source_secured_object_type_id", x."created_at", x."updated_at", x."created_by_id", x."last_updated_by_id", x."is_active_row"
       FROM json_to_recordset(v_rows) AS x("id" uuid, "role_id" uuid, "customer_id" uuid, "console_id" uuid, "capability_id" uuid, "source_secured_item" varchar, "source_secured_object_type_id" uuid, "created_at" timestamptz, "updated_at" timestamptz, "created_by_id" uuid, "last_updated_by_id" uuid, "is_active_row" bool);

       RETURN json_build_object('status', 'success', 'message', 'Rows inserted successfully');
   EXCEPTION
       WHEN OTHERS THEN
            RETURN json_build_object('status', 'error', 'message', SQLERRM);
   END;
   $$;


--
-- Name: FUNCTION role_capability_mapping_insert(p_data json); Type: COMMENT; Schema: app_security; Owner: -
--

COMMENT ON FUNCTION app_security.role_capability_mapping_insert(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"app_security","function":"role_capability_mapping_insert","sourceHash":"d175eab7847d4d72176f1869b3639daefe3c62a5143cd2eae78608642e05ac9c","storedDefinitionHash":"66d090af9eda2b434b7a37c1f78ea7e55bd3d47409c5ff785282f844686f0bd5","algorithm":"sha256:norm-v1"}';


--
-- Name: role_capability_mapping_select_by_capability_id(json); Type: FUNCTION; Schema: app_security; Owner: -
--

CREATE FUNCTION app_security.role_capability_mapping_select_by_capability_id(params json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'app_security', 'public'
    AS $$
DECLARE
   result JSON;
BEGIN
   SELECT json_agg(row_to_json(t)) INTO result
   FROM (
       SELECT "id", "role_id", "customer_id", "console_id", "capability_id", "source_secured_item", "source_secured_object_type_id", "created_at", "updated_at", "created_by_id", "last_updated_by_id", "is_active_row"
       FROM role_capability_mapping
       WHERE role_capability_mapping."capability_id" = (params->>'capability_id')::uuid AND role_capability_mapping."is_active_row" = true
   ) t;
   RETURN result;
EXCEPTION
   WHEN OTHERS THEN
        RETURN json_build_object('status','error','message',SQLERRM);
END;
$$;


--
-- Name: FUNCTION role_capability_mapping_select_by_capability_id(params json); Type: COMMENT; Schema: app_security; Owner: -
--

COMMENT ON FUNCTION app_security.role_capability_mapping_select_by_capability_id(params json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"app_security","function":"role_capability_mapping_select_by_capability_id","sourceHash":"ed1063f88605c0218ceb1d0b4b7edc9a2ea83b1ca204272687bdd4c23eb0aad7","storedDefinitionHash":"174d0c3c2d36f0bd927f00d4f4cb84f42c64d623a194fc58301684177d3e8bd1","algorithm":"sha256:norm-v1"}';


--
-- Name: role_capability_mapping_select_by_customer_id(json); Type: FUNCTION; Schema: app_security; Owner: -
--

CREATE FUNCTION app_security.role_capability_mapping_select_by_customer_id(params json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'app_security', 'public'
    AS $$
DECLARE
   result JSON;
BEGIN
   SELECT json_agg(row_to_json(t)) INTO result
   FROM (
       SELECT "id", "role_id", "customer_id", "console_id", "capability_id", "source_secured_item", "source_secured_object_type_id", "created_at", "updated_at", "created_by_id", "last_updated_by_id", "is_active_row"
       FROM role_capability_mapping
       WHERE role_capability_mapping."customer_id" = (params->>'customer_id')::uuid AND role_capability_mapping."is_active_row" = true
   ) t;
   RETURN result;
EXCEPTION
   WHEN OTHERS THEN
        RETURN json_build_object('status','error','message',SQLERRM);
END;
$$;


--
-- Name: FUNCTION role_capability_mapping_select_by_customer_id(params json); Type: COMMENT; Schema: app_security; Owner: -
--

COMMENT ON FUNCTION app_security.role_capability_mapping_select_by_customer_id(params json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"app_security","function":"role_capability_mapping_select_by_customer_id","sourceHash":"04b5422afcaeef347b65e52a04dc7e22564a40898a8723c797a5380ec933cc5e","storedDefinitionHash":"64792df2094f5caf548f66fef82b8bc1f07120d8a580a18f4e2fd4effd1b00b4","algorithm":"sha256:norm-v1"}';


--
-- Name: role_capability_mapping_select_by_role_id(json); Type: FUNCTION; Schema: app_security; Owner: -
--

CREATE FUNCTION app_security.role_capability_mapping_select_by_role_id(params json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'app_security', 'public'
    AS $$
DECLARE
   result JSON;
BEGIN
   SELECT json_agg(row_to_json(t)) INTO result
   FROM (
       SELECT "id", "role_id", "customer_id", "console_id", "capability_id", "source_secured_item", "source_secured_object_type_id", "created_at", "updated_at", "created_by_id", "last_updated_by_id", "is_active_row"
       FROM role_capability_mapping
       WHERE role_capability_mapping."role_id" = (params->>'role_id')::uuid AND role_capability_mapping."is_active_row" = true
   ) t;
   RETURN result;
EXCEPTION
   WHEN OTHERS THEN
        RETURN json_build_object('status','error','message',SQLERRM);
END;
$$;


--
-- Name: FUNCTION role_capability_mapping_select_by_role_id(params json); Type: COMMENT; Schema: app_security; Owner: -
--

COMMENT ON FUNCTION app_security.role_capability_mapping_select_by_role_id(params json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"app_security","function":"role_capability_mapping_select_by_role_id","sourceHash":"e27a3ef5879901fcc1b7bb40c2aa0344832860a2d4d988184f7d27c9b104ac38","storedDefinitionHash":"a61650561dce971bf5b8908a8df07e6669109c6170993150c66c80e4dfe0bda5","algorithm":"sha256:norm-v1"}';


--
-- Name: role_capability_mapping_select_by_role_id_and_is_active_row(json); Type: FUNCTION; Schema: app_security; Owner: -
--

CREATE FUNCTION app_security.role_capability_mapping_select_by_role_id_and_is_active_row(params json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'app_security', 'public'
    AS $$
DECLARE
   result JSON;
BEGIN
   SELECT json_agg(row_to_json(t)) INTO result
   FROM (
       SELECT "id", "role_id", "customer_id", "console_id", "capability_id", "source_secured_item", "source_secured_object_type_id", "created_at", "updated_at", "created_by_id", "last_updated_by_id", "is_active_row"
       FROM role_capability_mapping
       WHERE role_capability_mapping."role_id" = (params->>'role_id')::uuid AND role_capability_mapping."is_active_row" = (params->>'is_active_row')::bool
   ) t;
   RETURN result;
EXCEPTION
   WHEN OTHERS THEN
        RETURN json_build_object('status','error','message',SQLERRM);
END;
$$;


--
-- Name: role_capability_mapping_select_one(json); Type: FUNCTION; Schema: app_security; Owner: -
--

CREATE FUNCTION app_security.role_capability_mapping_select_one(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'app_security', 'public'
    AS $$
DECLARE
   result JSON;
BEGIN
   SELECT row_to_json(t) INTO result
   FROM (
       SELECT "id", "role_id", "customer_id", "console_id", "capability_id", "source_secured_item", "source_secured_object_type_id", "created_at", "updated_at", "created_by_id", "last_updated_by_id", "is_active_row"
       FROM role_capability_mapping
       WHERE role_capability_mapping."id" = (p_data->>'id')::uuid
   ) t;
   RETURN result;
EXCEPTION
   WHEN OTHERS THEN
        RETURN json_build_object('status', 'error', 'message', SQLERRM);
END;
$$;


--
-- Name: FUNCTION role_capability_mapping_select_one(p_data json); Type: COMMENT; Schema: app_security; Owner: -
--

COMMENT ON FUNCTION app_security.role_capability_mapping_select_one(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"app_security","function":"role_capability_mapping_select_one","sourceHash":"2c251a3a747d0cb49bf9a4773137f08e44c1a3dd5772eba6e008cdc46df999ee","storedDefinitionHash":"d4eb847a94bf02752ef783dce685bb31ed29e9a794d0d3d8382222c2523b96b6","algorithm":"sha256:norm-v1"}';


--
-- Name: role_capability_mapping_update(json); Type: FUNCTION; Schema: app_security; Owner: -
--

CREATE FUNCTION app_security.role_capability_mapping_update(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'app_security', 'public'
    AS $$
   DECLARE
       v_data JSON;
       v_count INT;
   BEGIN
       IF json_typeof(p_data) <> 'array' THEN
           v_data := json_build_array(p_data);
       ELSE
           v_data := p_data;
       END IF;

       SELECT json_array_length(v_data) INTO v_count;
       IF v_count > 10 THEN
           RETURN json_build_object('status', 'error', 'message', 'Maximum 10 rows allowed.');
       END IF;

       UPDATE role_capability_mapping
       SET role_id = x.role_id, customer_id = x.customer_id, console_id = x.console_id, capability_id = x.capability_id, source_secured_item = x.source_secured_item, source_secured_object_type_id = x.source_secured_object_type_id, created_at = x.created_at, updated_at = x.updated_at, created_by_id = x.created_by_id, last_updated_by_id = x.last_updated_by_id, is_active_row = x.is_active_row
       FROM json_to_recordset(v_data) AS x(id uuid, role_id uuid, customer_id uuid, console_id uuid, capability_id uuid, source_secured_item varchar, source_secured_object_type_id uuid, created_at timestamptz, updated_at timestamptz, created_by_id uuid, last_updated_by_id uuid, is_active_row bool)
       WHERE role_capability_mapping.id = x.id;



       RETURN json_build_object('status', 'success', 'message', 'Record updated successfully');
   EXCEPTION
       WHEN OTHERS THEN
            RETURN json_build_object('status', 'error', 'message', SQLERRM);
   END;
   $$;


--
-- Name: FUNCTION role_capability_mapping_update(p_data json); Type: COMMENT; Schema: app_security; Owner: -
--

COMMENT ON FUNCTION app_security.role_capability_mapping_update(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"app_security","function":"role_capability_mapping_update","sourceHash":"cbb6d94773fa9822c4810992e5390176592898e83fc274d475e1b372a2f0d200","storedDefinitionHash":"d3aa63a0ca52959449be43b43ab56647cd4f177a23dac0603b2a3cd2d7366b4c","algorithm":"sha256:norm-v1"}';


--
-- Name: role_create(json); Type: FUNCTION; Schema: app_security; Owner: -
--

CREATE FUNCTION app_security.role_create(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'app_security', 'public'
    AS $$
DECLARE
    v_id uuid := COALESCE(NULLIF(p_data->>'role_id', '')::uuid, NULLIF(p_data->>'id', '')::uuid, gen_random_uuid());
    v_template_id uuid := NULLIF(p_data->>'role_template_id', '')::uuid;
    v_template_key text := NULLIF(p_data->>'template_key', '');
    v_customer_id uuid := NULLIF(p_data->>'customer_id', '')::uuid;
    v_template record;
    v_result json;
BEGIN
    SELECT *
    INTO v_template
    FROM app_security.role_template
    WHERE is_active_row
      AND ux_visible
      AND (
            (v_template_id IS NOT NULL AND id = v_template_id)
         OR (v_template_key IS NOT NULL AND template_key = v_template_key)
          )
    LIMIT 1;

    IF NOT FOUND THEN
        RETURN json_build_object('status', 'error', 'message', 'An active role template is required');
    END IF;

    IF v_template.template_key = 'EVERYARROW_ADMIN' THEN
        RETURN json_build_object('status', 'error', 'message', 'EveryArrow Admin role is system-managed');
    END IF;

    IF v_template.scope = 'CUSTOMER' AND v_customer_id IS NULL THEN
        RETURN json_build_object('status', 'error', 'message', 'Customer-scoped roles require customer_id');
    END IF;

    IF v_template.template_key = 'BILLING_MANAGER' AND EXISTS (
        SELECT 1
        FROM app_security.role AS existing
        WHERE existing.customer_id = v_customer_id
          AND existing.role_template_id = v_template.id
          AND existing.is_active_row
    ) THEN
        RETURN json_build_object('status', 'error', 'message', 'This customer already has a Billing Manager role');
    END IF;

    INSERT INTO app_security.role (
        id,
        console_id,
        role_name,
        role_description,
        created_at,
        updated_at,
        created_by_id,
        last_updated_by_id,
        is_active_row,
        scope,
        customer_id,
        role_template_id,
        is_system_role,
        is_assignable_in_ux,
        is_mutable_in_ux,
        role_origin,
        client_role_id,
        built_in_role_key
    ) VALUES (
        v_id,
        NULLIF(p_data->>'console_id', '')::uuid,
        CASE
            WHEN v_template.mutable_in_ux
                THEN COALESCE(NULLIF(p_data->>'role_name', ''), v_template.default_role_name)
            ELSE v_template.default_role_name
        END,
        CASE
            WHEN v_template.mutable_in_ux
                THEN COALESCE(p_data->>'role_description', v_template.description)
            ELSE v_template.description
        END,
        now(),
        now(),
        NULLIF(p_data->>'created_by_id', '')::uuid,
        NULLIF(p_data->>'last_updated_by_id', '')::uuid,
        true,
        v_template.scope,
        v_customer_id,
        v_template.id,
        v_template.system_managed AND NOT v_template.mutable_in_ux,
        v_template.assignable_in_ux,
        v_template.mutable_in_ux,
        CASE
            WHEN v_template.system_managed AND NOT v_template.mutable_in_ux THEN 'BUILT_IN'
            ELSE 'CLIENT'
        END,
        v_id,
        CASE
            WHEN v_template.system_managed AND NOT v_template.mutable_in_ux THEN v_template.template_key
            ELSE NULL
        END
    )
    RETURNING row_to_json(role) INTO v_result;

    RETURN v_result;
EXCEPTION
    WHEN OTHERS THEN
        RETURN json_build_object('status', 'error', 'message', SQLERRM);
END;
$$;


--
-- Name: role_delete(json); Type: FUNCTION; Schema: app_security; Owner: -
--

CREATE FUNCTION app_security.role_delete(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'app_security', 'public'
    AS $$
DECLARE
    v_id uuid := COALESCE(NULLIF(p_data->>'role_id', '')::uuid, NULLIF(p_data->>'id', '')::uuid);
BEGIN
    UPDATE app_security.role AS role_row
    SET is_active_row = false,
        updated_at = now()
    WHERE role_row.id = v_id
      AND COALESCE(role_row.is_mutable_in_ux, true)
      AND COALESCE(role_row.built_in_role_key, '') <> 'EVERYARROW_ADMIN';

    RETURN json_build_object('status', 'success', 'message', 'Role soft-deleted successfully');
END;
$$;


--
-- Name: FUNCTION role_delete(p_data json); Type: COMMENT; Schema: app_security; Owner: -
--

COMMENT ON FUNCTION app_security.role_delete(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"app_security","function":"role_delete","sourceHash":"de16418bbf5140910c9494076e94b6b48a1b5242bb9da9e034b6f0cb8e27b056","storedDefinitionHash":"df3a3debe2e0e87c9fdfa9adf2b354f7528559e374febe788efd1f634f51cadd","algorithm":"sha256:norm-v1"}';


--
-- Name: role_insert(json); Type: FUNCTION; Schema: app_security; Owner: -
--

CREATE FUNCTION app_security.role_insert(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'app_security', 'public'
    AS $$
   DECLARE
       v_rows JSON;
       v_count INT;
   BEGIN
       -- Wrap input in an array if it's not already an array.
       IF json_typeof(p_data) <> 'array' THEN
           v_rows := json_build_array(p_data);
       ELSE
           v_rows := p_data;
       END IF;

       -- Check maximum number of rows.
       SELECT json_array_length(v_rows) INTO v_count;
       IF v_count > 1000 THEN
           RETURN json_build_object('status', 'error', 'message', 'Maximum 1000 rows allowed.');
       END IF;

       -- Perform set-based insert using json_to_recordset.
       INSERT INTO "role" ("id", "console_id", "role_name", "role_description", "created_at", "updated_at", "created_by_id", "last_updated_by_id", "is_active_row", "scope", "customer_id", "role_template_id", "is_system_role", "is_assignable_in_ux", "is_mutable_in_ux", "role_origin", "client_role_id", "built_in_role_key")
       SELECT x."id", x."console_id", x."role_name", x."role_description", x."created_at", x."updated_at", x."created_by_id", x."last_updated_by_id", x."is_active_row", x."scope", x."customer_id", x."role_template_id", x."is_system_role", x."is_assignable_in_ux", x."is_mutable_in_ux", x."role_origin", x."client_role_id", x."built_in_role_key"
       FROM json_to_recordset(v_rows) AS x("id" uuid, "console_id" uuid, "role_name" varchar, "role_description" varchar, "created_at" timestamptz, "updated_at" timestamptz, "created_by_id" uuid, "last_updated_by_id" uuid, "is_active_row" bool, "scope" text, "customer_id" uuid, "role_template_id" uuid, "is_system_role" bool, "is_assignable_in_ux" bool, "is_mutable_in_ux" bool, "role_origin" text, "client_role_id" uuid, "built_in_role_key" text);

       RETURN json_build_object('status', 'success', 'message', 'Rows inserted successfully');
   EXCEPTION
       WHEN OTHERS THEN
            RETURN json_build_object('status', 'error', 'message', SQLERRM);
   END;
   $$;


--
-- Name: FUNCTION role_insert(p_data json); Type: COMMENT; Schema: app_security; Owner: -
--

COMMENT ON FUNCTION app_security.role_insert(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"app_security","function":"role_insert","sourceHash":"d32b2fb98440b68599ec147a56ad023be4f14209a02b459873e2373cf17c07e7","storedDefinitionHash":"de1b52fa10b9c94574b4912010e471863dcb8a4e2ffdf30ebfd3e5c5c16df0cc","algorithm":"sha256:norm-v1"}';


--
-- Name: role_select_by_customer_id(json); Type: FUNCTION; Schema: app_security; Owner: -
--

CREATE FUNCTION app_security.role_select_by_customer_id(params json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'app_security', 'public'
    AS $$
DECLARE
    v_customer json;
    v_customer_id uuid := NULLIF(params->>'customer_id', '')::uuid;
    v_result json;
BEGIN
    IF v_customer_id IS NULL THEN
        v_customer := app_security.resolve_customer_scope(params);
        v_customer_id := NULLIF(v_customer->>'customer_id', '')::uuid;
    END IF;

    SELECT COALESCE(json_agg(row_to_json(role_row)), '[]'::json)
    INTO v_result
    FROM (
        SELECT role_row.*,
               CASE
                   WHEN role_row.scope = 'GLOBAL' THEN 'All EveryArrow applications'
                   WHEN role_row.scope = 'CLIENT' THEN 'Customer account'
                   WHEN role_row.console_id = '608c54d7-34df-4d5c-ab8a-e08643193924'::uuid THEN 'DITTOE'
                   WHEN role_row.console_id = 'bb1cc80b-1e92-40fa-bff2-88b9021dc9bf'::uuid THEN 'Perch'
                   WHEN role_row.console_id = 'bde1c6d1-7bf6-465c-9333-e937eedb6464'::uuid THEN 'Foundry'
                   WHEN role_row.console_id = '1e485b1a-91a8-479c-9e82-a3f2671b86de'::uuid THEN 'BrowBot'
                   WHEN role_row.console_id = '61a6a1b3-5596-4f32-bb30-34329b97ba31'::uuid THEN 'Event Manager'
                   WHEN role_row.console_id = '6596d0c1-be27-49b9-adf8-70124b2cc4e6'::uuid THEN 'Marketing Dispatcher'
                   WHEN role_row.console_id = '8de68c52-9677-4ee0-9252-514e3cdec822'::uuid THEN 'JobSearch'
                   WHEN role_row.console_id IS NOT NULL THEN 'Application ' || left(role_row.console_id::text, 8)
                   ELSE initcap(lower(role_row.scope))
               END AS scope_target_name
        FROM app_security.active_role AS role_row
        WHERE role_row.role_name <> 'EveryArrow Admin'
          AND (role_row.customer_id IS NULL OR role_row.customer_id = v_customer_id)
        ORDER BY role_row.role_name, scope_target_name
    ) AS role_row;

    RETURN v_result;
END;
$$;


--
-- Name: FUNCTION role_select_by_customer_id(params json); Type: COMMENT; Schema: app_security; Owner: -
--

COMMENT ON FUNCTION app_security.role_select_by_customer_id(params json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"app_security","function":"role_select_by_customer_id","sourceHash":"b6e63060f1af4337b20c642a1ddfa9f5a2d92b61e52bf5815de3e3e7d0d0d3a3","storedDefinitionHash":"b54ae866f49d473348935dc217a0608cdae06608fb9a57be0a924d7e08a33372","algorithm":"sha256:norm-v1"}';


--
-- Name: role_select_by_role_template_id(json); Type: FUNCTION; Schema: app_security; Owner: -
--

CREATE FUNCTION app_security.role_select_by_role_template_id(params json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'app_security', 'public'
    AS $$
DECLARE
   result JSON;
BEGIN
   SELECT json_agg(row_to_json(t)) INTO result
   FROM (
       SELECT "id", "console_id", "role_name", "role_description", "created_at", "updated_at", "created_by_id", "last_updated_by_id", "is_active_row", "scope", "customer_id", "role_template_id", "is_system_role", "is_assignable_in_ux", "is_mutable_in_ux", "role_origin", "client_role_id", "built_in_role_key"
       FROM role
       WHERE role."role_template_id" = (params->>'role_template_id')::uuid AND role."is_active_row" = true
   ) t;
   RETURN result;
EXCEPTION
   WHEN OTHERS THEN
        RETURN json_build_object('status','error','message',SQLERRM);
END;
$$;


--
-- Name: FUNCTION role_select_by_role_template_id(params json); Type: COMMENT; Schema: app_security; Owner: -
--

COMMENT ON FUNCTION app_security.role_select_by_role_template_id(params json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"app_security","function":"role_select_by_role_template_id","sourceHash":"e71f439a025b6f46330b2bedf457d0daba7a525d9454d4be0bb55608a957b3a4","storedDefinitionHash":"c8bb024d0e20ae0c358a5f0e8c8ce4736978ac847fd0d5b55e47df65a3beb9fe","algorithm":"sha256:norm-v1"}';


--
-- Name: role_select_one(json); Type: FUNCTION; Schema: app_security; Owner: -
--

CREATE FUNCTION app_security.role_select_one(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'app_security', 'public'
    AS $$
DECLARE
   result JSON;
BEGIN
   SELECT row_to_json(t) INTO result
   FROM (
       SELECT "id", "console_id", "role_name", "role_description", "created_at", "updated_at", "created_by_id", "last_updated_by_id", "is_active_row", "scope", "customer_id", "role_template_id", "is_system_role", "is_assignable_in_ux", "is_mutable_in_ux", "role_origin", "client_role_id", "built_in_role_key"
       FROM role
       WHERE role."id" = (p_data->>'id')::uuid
   ) t;
   RETURN result;
EXCEPTION
   WHEN OTHERS THEN
        RETURN json_build_object('status', 'error', 'message', SQLERRM);
END;
$$;


--
-- Name: FUNCTION role_select_one(p_data json); Type: COMMENT; Schema: app_security; Owner: -
--

COMMENT ON FUNCTION app_security.role_select_one(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"app_security","function":"role_select_one","sourceHash":"cc9208e13ee4c4668f5e2e8d76282197e89db60bd2399fe8fd81a062600724be","storedDefinitionHash":"8957eb9b8ea015c4716a860312b4e5ff58ff8317a0f2a95a60b55aa59fbc1ee5","algorithm":"sha256:norm-v1"}';


--
-- Name: role_template_delete(json); Type: FUNCTION; Schema: app_security; Owner: -
--

CREATE FUNCTION app_security.role_template_delete(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'app_security', 'public'
    AS $$
   DECLARE
       v_data JSON;
   BEGIN
       -- Ensure the input is a JSON object
       IF json_typeof(p_data) <> 'object' THEN
           RETURN json_build_object('status', 'error', 'message', 'Input must be a JSON object.');
       END IF;

       UPDATE role_template
       SET is_active_row = false
       WHERE role_template.id = (p_data->>'id')::uuid;

       RETURN json_build_object('status', 'success', 'message', 'Record soft-deleted successfully');
   EXCEPTION
       WHEN OTHERS THEN
            RETURN json_build_object('status', 'error', 'message', SQLERRM);
   END;
   $$;


--
-- Name: FUNCTION role_template_delete(p_data json); Type: COMMENT; Schema: app_security; Owner: -
--

COMMENT ON FUNCTION app_security.role_template_delete(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"app_security","function":"role_template_delete","sourceHash":"d499758fe0d4ea656e4bdb56c3ca9515c06d89e46aa1abf906fa4bb38f2a7adb","storedDefinitionHash":"f3dd1d02b69d349f4597cc00043173e8b15a96a6f1148a0935a148416e551b76","algorithm":"sha256:norm-v1"}';


--
-- Name: role_template_insert(json); Type: FUNCTION; Schema: app_security; Owner: -
--

CREATE FUNCTION app_security.role_template_insert(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'app_security', 'public'
    AS $$
   DECLARE
       v_rows JSON;
       v_count INT;
   BEGIN
       -- Wrap input in an array if it's not already an array.
       IF json_typeof(p_data) <> 'array' THEN
           v_rows := json_build_array(p_data);
       ELSE
           v_rows := p_data;
       END IF;

       -- Check maximum number of rows.
       SELECT json_array_length(v_rows) INTO v_count;
       IF v_count > 1000 THEN
           RETURN json_build_object('status', 'error', 'message', 'Maximum 1000 rows allowed.');
       END IF;

       -- Perform set-based insert using json_to_recordset.
       INSERT INTO "role_template" ("id", "template_key", "display_name", "default_role_name", "scope", "description", "system_managed", "ux_visible", "assignable_in_ux", "mutable_in_ux", "max_active_assignments", "created_at", "updated_at", "is_active_row")
       SELECT COALESCE(x."id", (gen_random_uuid())::uuid), x."template_key", x."display_name", x."default_role_name", x."scope", x."description", COALESCE(x."system_managed", (false)::bool), COALESCE(x."ux_visible", (true)::bool), COALESCE(x."assignable_in_ux", (true)::bool), COALESCE(x."mutable_in_ux", (true)::bool), x."max_active_assignments", COALESCE(x."created_at", (now())::timestamptz), COALESCE(x."updated_at", (now())::timestamptz), COALESCE(x."is_active_row", (true)::bool)
       FROM json_to_recordset(v_rows) AS x("id" uuid, "template_key" text, "display_name" text, "default_role_name" text, "scope" text, "description" text, "system_managed" bool, "ux_visible" bool, "assignable_in_ux" bool, "mutable_in_ux" bool, "max_active_assignments" int4, "created_at" timestamptz, "updated_at" timestamptz, "is_active_row" bool);

       RETURN json_build_object('status', 'success', 'message', 'Rows inserted successfully');
   EXCEPTION
       WHEN OTHERS THEN
            RETURN json_build_object('status', 'error', 'message', SQLERRM);
   END;
   $$;


--
-- Name: FUNCTION role_template_insert(p_data json); Type: COMMENT; Schema: app_security; Owner: -
--

COMMENT ON FUNCTION app_security.role_template_insert(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"app_security","function":"role_template_insert","sourceHash":"3f7dadfd3a05bf7a74e64a9effe7c1dfa91e043deaefd952f4ed2cd86685f371","storedDefinitionHash":"bf9d1cd7a6a621037fd82a5fd6dc692f1f861c7deb3d185bc7b9438cd0c450aa","algorithm":"sha256:norm-v1"}';


--
-- Name: role_template_select_all(json); Type: FUNCTION; Schema: app_security; Owner: -
--

CREATE FUNCTION app_security.role_template_select_all(params json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'app_security', 'public'
    AS $$
DECLARE
    v_result json;
BEGIN
    SELECT COALESCE(json_agg(row_to_json(template_row)), '[]'::json)
    INTO v_result
    FROM (
        SELECT *
        FROM app_security.role_template
        WHERE is_active_row
        ORDER BY scope, display_name
    ) AS template_row;

    RETURN v_result;
END;
$$;


--
-- Name: role_template_select_by_template_key(json); Type: FUNCTION; Schema: app_security; Owner: -
--

CREATE FUNCTION app_security.role_template_select_by_template_key(params json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'app_security', 'public'
    AS $$
DECLARE
   result JSON;
BEGIN
   SELECT json_agg(row_to_json(t)) INTO result
   FROM (
       SELECT "id", "template_key", "display_name", "default_role_name", "scope", "description", "system_managed", "ux_visible", "assignable_in_ux", "mutable_in_ux", "max_active_assignments", "created_at", "updated_at", "is_active_row"
       FROM role_template
       WHERE role_template."template_key" = (params->>'template_key')::text AND role_template."is_active_row" = true
   ) t;
   RETURN result;
EXCEPTION
   WHEN OTHERS THEN
        RETURN json_build_object('status','error','message',SQLERRM);
END;
$$;


--
-- Name: FUNCTION role_template_select_by_template_key(params json); Type: COMMENT; Schema: app_security; Owner: -
--

COMMENT ON FUNCTION app_security.role_template_select_by_template_key(params json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"app_security","function":"role_template_select_by_template_key","sourceHash":"63ff3aa3e2758f65d6ca70f7e8178436fd0dabfd1605edb5ed6bd8ff2a5e68d0","storedDefinitionHash":"2eb74a74d154da0ce180d712c81aedbfd2f1ec9037537c1e5cc6a972222b05db","algorithm":"sha256:norm-v1"}';


--
-- Name: role_template_select_one(json); Type: FUNCTION; Schema: app_security; Owner: -
--

CREATE FUNCTION app_security.role_template_select_one(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'app_security', 'public'
    AS $$
DECLARE
   result JSON;
BEGIN
   SELECT row_to_json(t) INTO result
   FROM (
       SELECT "id", "template_key", "display_name", "default_role_name", "scope", "description", "system_managed", "ux_visible", "assignable_in_ux", "mutable_in_ux", "max_active_assignments", "created_at", "updated_at", "is_active_row"
       FROM role_template
       WHERE role_template."id" = (p_data->>'id')::uuid
   ) t;
   RETURN result;
EXCEPTION
   WHEN OTHERS THEN
        RETURN json_build_object('status', 'error', 'message', SQLERRM);
END;
$$;


--
-- Name: FUNCTION role_template_select_one(p_data json); Type: COMMENT; Schema: app_security; Owner: -
--

COMMENT ON FUNCTION app_security.role_template_select_one(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"app_security","function":"role_template_select_one","sourceHash":"f9c9af41123e82080b4c581b996a001694187a5ef1915dbca6c5bf9f95d796fb","storedDefinitionHash":"ec0f5502be5481f4ab5b689ef321bb47b0879d309893e2662d66831386f00368","algorithm":"sha256:norm-v1"}';


--
-- Name: role_template_update(json); Type: FUNCTION; Schema: app_security; Owner: -
--

CREATE FUNCTION app_security.role_template_update(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'app_security', 'public'
    AS $$
   DECLARE
       v_data JSON;
       v_count INT;
   BEGIN
       IF json_typeof(p_data) <> 'array' THEN
           v_data := json_build_array(p_data);
       ELSE
           v_data := p_data;
       END IF;

       SELECT json_array_length(v_data) INTO v_count;
       IF v_count > 10 THEN
           RETURN json_build_object('status', 'error', 'message', 'Maximum 10 rows allowed.');
       END IF;

       UPDATE role_template
       SET template_key = x.template_key, display_name = x.display_name, default_role_name = x.default_role_name, scope = x.scope, description = x.description, system_managed = x.system_managed, ux_visible = x.ux_visible, assignable_in_ux = x.assignable_in_ux, mutable_in_ux = x.mutable_in_ux, max_active_assignments = x.max_active_assignments, created_at = x.created_at, updated_at = x.updated_at, is_active_row = x.is_active_row
       FROM json_to_recordset(v_data) AS x(id uuid, template_key text, display_name text, default_role_name text, scope text, description text, system_managed bool, ux_visible bool, assignable_in_ux bool, mutable_in_ux bool, max_active_assignments int4, created_at timestamptz, updated_at timestamptz, is_active_row bool)
       WHERE role_template.id = x.id;



       RETURN json_build_object('status', 'success', 'message', 'Record updated successfully');
   EXCEPTION
       WHEN OTHERS THEN
            RETURN json_build_object('status', 'error', 'message', SQLERRM);
   END;
   $$;


--
-- Name: FUNCTION role_template_update(p_data json); Type: COMMENT; Schema: app_security; Owner: -
--

COMMENT ON FUNCTION app_security.role_template_update(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"app_security","function":"role_template_update","sourceHash":"7059a2cce5884523b6e63f73ede90d81aa9901074eb0b29b3b6625f9464cdc08","storedDefinitionHash":"337296c353792fa0d6d1ca5bb67aef6e3b454d6889c4129f5b1d29ec1b864051","algorithm":"sha256:norm-v1"}';


--
-- Name: role_update(json); Type: FUNCTION; Schema: app_security; Owner: -
--

CREATE FUNCTION app_security.role_update(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'app_security', 'public'
    AS $$
DECLARE
    v_id uuid := COALESCE(NULLIF(p_data->>'role_id', '')::uuid, NULLIF(p_data->>'id', '')::uuid);
    v_result json;
BEGIN
    UPDATE app_security.role AS role_row
    SET role_name = COALESCE(NULLIF(p_data->>'role_name', ''), role_row.role_name),
        role_description = COALESCE(p_data->>'role_description', role_row.role_description),
        scope = COALESCE(NULLIF(p_data->>'scope', ''), role_row.scope),
        updated_at = now(),
        last_updated_by_id = COALESCE(NULLIF(p_data->>'last_updated_by_id', '')::uuid, role_row.last_updated_by_id),
        is_active_row = COALESCE(NULLIF(p_data->>'is_active_row', '')::boolean, role_row.is_active_row)
    WHERE role_row.id = v_id
      AND COALESCE(role_row.is_mutable_in_ux, true)
      AND COALESCE(role_row.built_in_role_key, '') <> 'EVERYARROW_ADMIN'
    RETURNING row_to_json(role_row) INTO v_result;

    RETURN COALESCE(v_result, json_build_object('status', 'error', 'message', 'Role not found or is not mutable'));
END;
$$;


--
-- Name: FUNCTION role_update(p_data json); Type: COMMENT; Schema: app_security; Owner: -
--

COMMENT ON FUNCTION app_security.role_update(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"app_security","function":"role_update","sourceHash":"a46391d750445baf711529dbba3aacdd425a577d3e084e15ad434a10175587c6","storedDefinitionHash":"7e317f02dd29ae9c398d1146c0f09872c165b54bc9717427d9d1f19b379ebacd","algorithm":"sha256:norm-v1"}';


--
-- Name: runtime_capability_name(text); Type: FUNCTION; Schema: app_security; Owner: -
--

CREATE FUNCTION app_security.runtime_capability_name(p_secured_item text) RETURNS text
    LANGUAGE sql IMMUTABLE
    AS $$
    SELECT CASE
        WHEN p_secured_item IS NULL OR btrim(p_secured_item) = '' THEN NULL
        WHEN p_secured_item LIKE 'plugin:%' THEN replace(p_secured_item, ':', '.')
        ELSE p_secured_item
    END
$$;


--
-- Name: customer_server_delete(json); Type: FUNCTION; Schema: connector; Owner: -
--

CREATE FUNCTION connector.customer_server_delete(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'connector', 'public'
    AS $$
   DECLARE
       v_data JSON;
   BEGIN
       -- Ensure the input is a JSON object
       IF json_typeof(p_data) <> 'object' THEN
           RETURN json_build_object('status', 'error', 'message', 'Input must be a JSON object.');
       END IF;

       DELETE FROM customer_server
       WHERE customer_server.id = (p_data->>'id')::int4;

       RETURN json_build_object('status', 'success', 'message', 'Record deleted successfully');
   EXCEPTION
       WHEN OTHERS THEN
            RETURN json_build_object('status', 'error', 'message', SQLERRM);
   END;
   $$;


--
-- Name: FUNCTION customer_server_delete(p_data json); Type: COMMENT; Schema: connector; Owner: -
--

COMMENT ON FUNCTION connector.customer_server_delete(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"connector","function":"customer_server_delete","sourceHash":"4789f4c192314d2289b114a17d9914f41ae49984c030727b39d7711f52facbf9","storedDefinitionHash":"f03254cec52dbcc30316146819fa68c8ab2f4cfca1b5c4cd5139058a6eb38b0e","algorithm":"sha256:norm-v1"}';


--
-- Name: customer_server_insert(json); Type: FUNCTION; Schema: connector; Owner: -
--

CREATE FUNCTION connector.customer_server_insert(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'connector', 'public'
    AS $$
   DECLARE
       v_rows JSON;
       v_count INT;
   BEGIN
       -- Wrap input in an array if it's not already an array.
       IF json_typeof(p_data) <> 'array' THEN
           v_rows := json_build_array(p_data);
       ELSE
           v_rows := p_data;
       END IF;

       -- Check maximum number of rows.
       SELECT json_array_length(v_rows) INTO v_count;
       IF v_count > 1000 THEN
           RETURN json_build_object('status', 'error', 'message', 'Maximum 1000 rows allowed.');
       END IF;

       -- Perform set-based insert using json_to_recordset.
       INSERT INTO "customer_server" ("id", "created_at", "updated_at", "customer_id", "connection_properties", "supported_server_id", "name")
       SELECT x."id", x."created_at", x."updated_at", x."customer_id", x."connection_properties", x."supported_server_id", x."name"
       FROM json_to_recordset(v_rows) AS x("id" int4, "created_at" timestamp, "updated_at" timestamp, "customer_id" uuid, "connection_properties" jsonb, "supported_server_id" int4, "name" varchar);

       RETURN json_build_object('status', 'success', 'message', 'Rows inserted successfully');
   EXCEPTION
       WHEN OTHERS THEN
            RETURN json_build_object('status', 'error', 'message', SQLERRM);
   END;
   $$;


--
-- Name: FUNCTION customer_server_insert(p_data json); Type: COMMENT; Schema: connector; Owner: -
--

COMMENT ON FUNCTION connector.customer_server_insert(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"connector","function":"customer_server_insert","sourceHash":"44508064f9c6ef1b32dd7db1a0a4558635877f556872bfb1eda8a0424a23717b","storedDefinitionHash":"af5dd14cad9e83cfe9030c8a185c7b7a54791404de5d2792fba5ea0d78e91c0c","algorithm":"sha256:norm-v1"}';


--
-- Name: customer_server_select_one(json); Type: FUNCTION; Schema: connector; Owner: -
--

CREATE FUNCTION connector.customer_server_select_one(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'connector', 'public'
    AS $$
DECLARE
   result JSON;
BEGIN
   SELECT row_to_json(t) INTO result
   FROM (
       SELECT "id", "created_at", "updated_at", "customer_id", "connection_properties", "supported_server_id", "name"
       FROM customer_server
       WHERE customer_server."id" = (p_data->>'id')::int4
   ) t;
   RETURN result;
EXCEPTION
   WHEN OTHERS THEN
        RETURN json_build_object('status', 'error', 'message', SQLERRM);
END;
$$;


--
-- Name: FUNCTION customer_server_select_one(p_data json); Type: COMMENT; Schema: connector; Owner: -
--

COMMENT ON FUNCTION connector.customer_server_select_one(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"connector","function":"customer_server_select_one","sourceHash":"565f3cc76b2687ce970f9ebd07589cff9e2ca0b3b6da82e97f71f2c3f2963846","storedDefinitionHash":"184a6517e46d6fd46c40955fa91c1100038daad6b57993a7e1d184050e3fc934","algorithm":"sha256:norm-v1"}';


--
-- Name: customer_server_update(json); Type: FUNCTION; Schema: connector; Owner: -
--

CREATE FUNCTION connector.customer_server_update(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'connector', 'public'
    AS $$
   DECLARE
       v_data JSON;
       v_count INT;
   BEGIN
       IF json_typeof(p_data) <> 'array' THEN
           v_data := json_build_array(p_data);
       ELSE
           v_data := p_data;
       END IF;

       SELECT json_array_length(v_data) INTO v_count;
       IF v_count > 10 THEN
           RETURN json_build_object('status', 'error', 'message', 'Maximum 10 rows allowed.');
       END IF;

       UPDATE customer_server
       SET created_at = x.created_at, updated_at = x.updated_at, customer_id = x.customer_id, connection_properties = x.connection_properties, supported_server_id = x.supported_server_id, name = x.name
       FROM json_to_recordset(v_data) AS x(id int4, created_at timestamp, updated_at timestamp, customer_id uuid, connection_properties jsonb, supported_server_id int4, name varchar)
       WHERE customer_server.id = x.id;



       RETURN json_build_object('status', 'success', 'message', 'Record updated successfully');
   EXCEPTION
       WHEN OTHERS THEN
            RETURN json_build_object('status', 'error', 'message', SQLERRM);
   END;
   $$;


--
-- Name: FUNCTION customer_server_update(p_data json); Type: COMMENT; Schema: connector; Owner: -
--

COMMENT ON FUNCTION connector.customer_server_update(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"connector","function":"customer_server_update","sourceHash":"e062b6c8f5dbbf5f5dd6b39a101d1b1ef57792016e55ca08f0e7566f2fdc5988","storedDefinitionHash":"0989caf9c225cd032bbfb737c700ccf803c25845284c0465d94812d71ac157bc","algorithm":"sha256:norm-v1"}';


--
-- Console-facing customer server operations. These intentionally provide a
-- stable, customer-scoped contract instead of exposing generated table CRUD.
--

CREATE OR REPLACE FUNCTION connector.create_customer_server(params json)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = connector, public
AS $function$
DECLARE
    v_params jsonb := params::jsonb;
    v_id integer;
BEGIN
    IF NULLIF(v_params->>'customer_id', '') IS NULL THEN
        RETURN jsonb_build_object('status', 'error', 'message', 'customer_id is required');
    END IF;

    LOCK TABLE connector.customer_server IN SHARE ROW EXCLUSIVE MODE;
    SELECT COALESCE(MAX(id), 0) + 1 INTO v_id FROM connector.customer_server;

    INSERT INTO connector.customer_server (
        id,
        created_at,
        updated_at,
        customer_id,
        connection_properties,
        supported_server_id,
        name
    )
    VALUES (
        v_id,
        now(),
        now(),
        (v_params->>'customer_id')::uuid,
        COALESCE(v_params->'connection_properties', v_params->'connection_details', '{}'::jsonb),
        NULLIF(v_params->>'supported_server_id', '')::integer,
        COALESCE(NULLIF(v_params->>'name', ''), 'Connection')
    );

    RETURN jsonb_build_object('status', 'success', 'id', v_id);
EXCEPTION
    WHEN OTHERS THEN
        RETURN jsonb_build_object('status', 'error', 'message', SQLERRM);
END;
$function$;


-- Issue #43 immutable Foundry artifact persistence.

CREATE OR REPLACE FUNCTION event_manager.project_artifact_store(p_data json)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = event_manager, public
AS $function$
DECLARE
    v_project_id uuid := NULLIF(p_data->>'project_id', '')::uuid;
    v_surface_id uuid := NULLIF(p_data->>'surface_id', '')::uuid;
    v_customer_id uuid := NULLIF(p_data->>'customer_id', '')::uuid;
    v_artifact_type text := NULLIF(trim(p_data->>'artifact_type'), '');
    v_content jsonb := p_data::jsonb->'content';
    v_storage_reference text := NULLIF(trim(p_data->>'storage_reference'), '');
    v_content_sha256 text;
    v_version_number integer;
    v_existing event_manager.project_artifact%ROWTYPE;
    v_inserted event_manager.project_artifact%ROWTYPE;
BEGIN
    IF v_project_id IS NULL OR v_artifact_type IS NULL THEN
        RAISE EXCEPTION 'project_id and artifact_type are required';
    END IF;
    IF NOT (p_data::jsonb ? 'content') AND v_storage_reference IS NULL THEN
        RAISE EXCEPTION 'content or storage_reference is required';
    END IF;

    PERFORM 1
    FROM event_manager.project project_row
    WHERE project_row.id = v_project_id
      AND (v_customer_id IS NULL OR project_row.customer_id = v_customer_id)
    FOR UPDATE;
    IF NOT FOUND THEN
        RAISE EXCEPTION 'Foundry project not found or not owned by customer: %', v_project_id;
    END IF;

    IF v_surface_id IS NULL AND COALESCE(NULLIF(p_data->>'producer', ''), 'foundry-plugin') = 'foundry-plugin'
       AND v_artifact_type IN ('service_registry', 'postman_collection') THEN
        RAISE EXCEPTION 'surface_id is required for Foundry API artifacts';
    END IF;
    IF v_surface_id IS NOT NULL THEN
        PERFORM 1 FROM event_manager.foundry_project_profile
        WHERE project_id = v_project_id AND surface_id = v_surface_id FOR UPDATE;
        IF NOT FOUND THEN
            RAISE EXCEPTION 'Surface not found in project';
        END IF;
    END IF;
    v_content_sha256 := encode(
        sha256(convert_to(
            CASE
                WHEN p_data::jsonb ? 'content' THEN v_content::text
                ELSE to_jsonb(v_storage_reference)::text
            END,
            'UTF8'
        )),
        'hex'
    );

    SELECT artifact.*
    INTO v_existing
    FROM event_manager.project_artifact artifact
    WHERE artifact.project_id = v_project_id
      AND artifact.surface_id IS NOT DISTINCT FROM v_surface_id
      AND artifact.artifact_type = v_artifact_type
      AND artifact.content_sha256 = v_content_sha256;

    IF FOUND THEN
        RETURN jsonb_build_object(
            'id', v_existing.id,
            'project_id', v_existing.project_id,
            'surface_id', v_existing.surface_id,
            'artifact_type', v_existing.artifact_type,
            'version_number', v_existing.version_number,
            'content_sha256', v_existing.content_sha256,
            'reused', true
        );
    END IF;

    SELECT COALESCE(max(artifact.version_number), 0) + 1
    INTO v_version_number
    FROM event_manager.project_artifact artifact
    WHERE artifact.project_id = v_project_id
      AND artifact.surface_id IS NOT DISTINCT FROM v_surface_id
      AND artifact.artifact_type = v_artifact_type;

    INSERT INTO event_manager.project_artifact (
        id, project_id, surface_id, artifact_type, version_number, content_sha256,
        lifecycle_state, producer, provenance, metadata, storage_reference,
        content, created_at, updated_at
    ) VALUES (
        gen_random_uuid(),
        v_project_id,
        v_surface_id,
        v_artifact_type,
        v_version_number,
        v_content_sha256,
        COALESCE(NULLIF(p_data->>'lifecycle_state', ''), 'GENERATED'),
        COALESCE(NULLIF(p_data->>'producer', ''), 'foundry-plugin'),
        COALESCE(NULLIF(p_data->>'provenance', ''), 'GENERATED'),
        COALESCE(p_data::jsonb->'metadata', '{}'::jsonb),
        v_storage_reference,
        CASE WHEN p_data::jsonb ? 'content' THEN v_content ELSE NULL END,
        now(),
        now()
    )
    RETURNING * INTO v_inserted;

    RETURN jsonb_build_object(
        'id', v_inserted.id,
        'project_id', v_inserted.project_id,
        'surface_id', v_inserted.surface_id,
        'artifact_type', v_inserted.artifact_type,
        'version_number', v_inserted.version_number,
        'content_sha256', v_inserted.content_sha256,
        'reused', false
    );
END;
$function$;

-- Issue #42 authoritative DITTOE project-ownership contracts. These replace
-- earlier generated compatibility definitions with customer + project scope.

CREATE OR REPLACE FUNCTION pipeline.get_pipeline_metadata_project_scoped(params json)
RETURNS json
LANGUAGE plpgsql STABLE
AS $function$
DECLARE
    v_id uuid := NULLIF(params->>'id', '')::uuid;
    v_customer_id uuid := NULLIF(params->>'customer_id', '')::uuid;
    v_project_id uuid := NULLIF(params->>'project_id', '')::uuid;
    v_result json;
BEGIN
    IF v_id IS NULL OR v_customer_id IS NULL OR v_project_id IS NULL THEN
        RAISE EXCEPTION 'id, customer_id, and project_id are required';
    END IF;
    SELECT jsonb_build_object(
        'id', pm.id,
        'customer_id', pm.customer_id,
        'project_id', pm.project_id,
        'pipeline_metadata', CASE
        WHEN sss.id IS NULL OR tss.id IS NULL THEN pm.pipeline_metadata::jsonb
        ELSE jsonb_set(
            jsonb_set(
                pm.pipeline_metadata::jsonb,
                '{sourceResourceToProcess,server}',
                jsonb_build_object(
                    'id', scs.id,
                    'name', scs.name,
                    'type', sss.type,
                    'connectionDetails', COALESCE(scs.connection_properties, '{}'::jsonb)
                        || jsonb_build_object(
                            lower(sss.type) || 'Type',
                            regexp_replace(sss.name, '[^A-Za-z0-9]', '', 'g') || 'Server'
                        ),
                    'additionalProperties', '{}'::jsonb
                ),
                true
            ),
            '{targetResourceToProcess,server}',
            jsonb_build_object(
                'id', tcs.id,
                'name', tcs.name,
                'type', tss.type,
                'connectionDetails', COALESCE(tcs.connection_properties, '{}'::jsonb)
                    || jsonb_build_object(
                        lower(tss.type) || 'Type',
                        regexp_replace(tss.name, '[^A-Za-z0-9]', '', 'g') || 'Server'
                    ),
                'additionalProperties', '{}'::jsonb
            ),
            true
        ) END,
        'source_supported_server_id', sss.id,
        'target_supported_server_id', tss.id
    ) INTO v_result
    FROM pipeline.pipeline_metadata pm
    LEFT JOIN connector.customer_server scs ON pm.source_server_id = scs.id
    LEFT JOIN connector.customer_server tcs ON pm.target_server_id = tcs.id
    LEFT JOIN connector.supported_servers sss ON sss.id = scs.supported_server_id
    LEFT JOIN connector.supported_servers tss ON tss.id = tcs.supported_server_id
    WHERE pm.id = v_id
      AND pm.customer_id = v_customer_id
      AND pm.project_id = v_project_id;
    IF v_result IS NULL THEN
        RAISE EXCEPTION 'No PipelineMetadata found in the requested project';
    END IF;
    RETURN v_result;
END;
$function$;

CREATE OR REPLACE FUNCTION pipeline.get_pipeline_metadata_group_project_scoped(params json)
RETURNS jsonb
LANGUAGE plpgsql STABLE
AS $function$
DECLARE
    v_mode text := COALESCE(NULLIF(params->>'include_pipeline_metadata', ''), 'none');
    v_group_id uuid := NULLIF(params->>'id', '')::uuid;
    v_customer_id uuid := NULLIF(params->>'customer_id', '')::uuid;
    v_project_id uuid := NULLIF(params->>'project_id', '')::uuid;
    v_group jsonb;
    v_pipelines jsonb := '[]'::jsonb;
    v_dependencies jsonb := '[]'::jsonb;
BEGIN
    IF v_mode NOT IN ('none', 'names_only', 'full') THEN
        RAISE EXCEPTION 'Invalid include_pipeline_metadata value: %', v_mode;
    END IF;
    IF v_group_id IS NULL OR v_customer_id IS NULL OR v_project_id IS NULL THEN
        RAISE EXCEPTION 'id, customer_id, and project_id are required';
    END IF;
    SELECT jsonb_build_object(
        'id', g.id,
        'customer_id', g.customer_id,
        'project_id', g.project_id,
        'name', g.name,
        'description', g.description,
        'is_created_by_system', g.is_created_by_system,
        'instrument_unit_id', g.instrument_unit_id,
        'created_at', g.created_at,
        'updated_at', g.updated_at
    ) INTO v_group
    FROM pipeline.pipeline_metadata_group g
    WHERE g.id = v_group_id
      AND g.customer_id = v_customer_id
      AND g.project_id = v_project_id;
    IF v_group IS NULL THEN
        RETURN NULL;
    END IF;
    IF v_mode = 'none' THEN
        RETURN v_group;
    END IF;

    SELECT COALESCE(jsonb_agg(
        CASE WHEN v_mode = 'full'
            THEN (CASE WHEN sss.id IS NULL OR tss.id IS NULL
                THEN jsonb_set(pm.pipeline_metadata::jsonb, '{id}', to_jsonb(pm.id), true)
                ELSE jsonb_set(
                jsonb_set(
                    jsonb_set(
                        pm.pipeline_metadata::jsonb,
                        '{sourceResourceToProcess,server}',
                        jsonb_build_object(
                            'id', scs.id,
                            'name', scs.name,
                            'type', sss.type,
                            'connectionDetails', COALESCE(scs.connection_properties, '{}'::jsonb)
                                || jsonb_build_object(
                                    lower(sss.type) || 'Type',
                                    regexp_replace(sss.name, '[^A-Za-z0-9]', '', 'g') || 'Server'
                                ),
                            'additionalProperties', '{}'::jsonb
                        ),
                        true
                    ),
                    '{targetResourceToProcess,server}',
                    jsonb_build_object(
                        'id', tcs.id,
                        'name', tcs.name,
                        'type', tss.type,
                        'connectionDetails', COALESCE(tcs.connection_properties, '{}'::jsonb)
                            || jsonb_build_object(
                                lower(tss.type) || 'Type',
                                regexp_replace(tss.name, '[^A-Za-z0-9]', '', 'g') || 'Server'
                            ),
                        'additionalProperties', '{}'::jsonb
                    ),
                    true
                ),
                '{id}',
                to_jsonb(pm.id),
                true
            ) END) || jsonb_build_object('project_id', pm.project_id)
            ELSE jsonb_build_object('id', pm.id, 'name', pm.name, 'project_id', pm.project_id)
        END ORDER BY pm.name, pm.id
    ), '[]'::jsonb) INTO v_pipelines
    FROM pipeline.pipeline_metadata_group_mapping mapping
    JOIN pipeline.pipeline_metadata pm
      ON pm.id = mapping.id
     AND pm.project_id = mapping.project_id
    LEFT JOIN connector.customer_server scs ON pm.source_server_id = scs.id
    LEFT JOIN connector.customer_server tcs ON pm.target_server_id = tcs.id
    LEFT JOIN connector.supported_servers sss ON sss.id = scs.supported_server_id
    LEFT JOIN connector.supported_servers tss ON tss.id = tcs.supported_server_id
    WHERE mapping.group_id = v_group_id
      AND mapping.project_id = v_project_id
      AND COALESCE(mapping.is_deleted, false) = false;

    SELECT COALESCE(jsonb_agg(jsonb_build_object(
        'pipelineMetadataId', dependency.id,
        'dependentPipelineMetadataId', dependency.depends_on_id,
        'runOnErrors', dependency.run_on_errors
    ) ORDER BY dependency.updated_at DESC), '[]'::jsonb)
    INTO v_dependencies
    FROM pipeline.pipeline_metadata_dependency dependency
    WHERE dependency.group_id = v_group_id
      AND COALESCE(dependency.is_deleted, false) = false;

    RETURN v_group || jsonb_build_object(
        'pipelineMetadataList', v_pipelines,
        'dependencies', v_dependencies
    );
END;
$function$;

CREATE OR REPLACE FUNCTION pipeline.get_pipeline_metadata_group_instrument_unit_id_project_scoped(params json)
RETURNS json
LANGUAGE plpgsql STABLE
AS $function$
DECLARE
    v_result json;
BEGIN
    SELECT json_build_object(
        'instrument_unit_id', g.instrument_unit_id,
        'project_id', g.project_id
    ) INTO v_result
    FROM pipeline.pipeline_metadata_group g
    WHERE g.id = NULLIF(params->>'id', '')::uuid
      AND g.customer_id = NULLIF(params->>'customer_id', '')::uuid
      AND g.project_id = NULLIF(params->>'project_id', '')::uuid;
    RETURN COALESCE(v_result, '{}'::json);
END;
$function$;

CREATE OR REPLACE FUNCTION pipeline.get_pipeline_metadata_groups_schedules_project_scoped(params json)
RETURNS jsonb
LANGUAGE plpgsql STABLE
AS $function$
BEGIN
    RETURN (
        SELECT COALESCE(jsonb_agg(jsonb_build_object(
            'id', schedule.id,
            'group_id', schedule.pmdg_id,
            'customer_id', g.customer_id,
            'project_id', g.project_id,
            'frequency', schedule.frequency,
            'start_at', schedule.start_at,
            'end_at', schedule.end_at,
            'days_of_week', schedule.days_of_week,
            'day_of_month', schedule.day_of_month,
            'month', schedule.month,
            'status', schedule.status,
            'created_at', schedule.created_at,
            'updated_at', schedule.updated_at
        ) ORDER BY schedule.id), '[]'::jsonb)
        FROM pipeline.pipeline_metadata_group_schedule schedule
        JOIN pipeline.pipeline_metadata_group g ON g.id = schedule.pmdg_id
        WHERE (NULLIF(params->>'customer_id', '') IS NULL
               OR g.customer_id = (params->>'customer_id')::uuid)
          AND (NULLIF(params->>'project_id', '') IS NULL
               OR g.project_id = (params->>'project_id')::uuid)
    );
END;
$function$;


CREATE OR REPLACE FUNCTION connector.update_customer_server(params json)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = connector, public
AS $function$
DECLARE
    v_params jsonb := params::jsonb;
    v_id integer := NULLIF(v_params->>'id', '')::integer;
    v_updated boolean;
BEGIN
    IF v_id IS NULL OR NULLIF(v_params->>'customer_id', '') IS NULL THEN
        RETURN jsonb_build_object('status', 'error', 'message', 'id and customer_id are required');
    END IF;

    UPDATE connector.customer_server
    SET name = CASE WHEN v_params ? 'name' THEN NULLIF(v_params->>'name', '') ELSE name END,
        connection_properties = COALESCE(
            v_params->'connection_properties',
            v_params->'connection_details',
            connection_properties
        ),
        supported_server_id = CASE
            WHEN v_params ? 'supported_server_id'
                THEN NULLIF(v_params->>'supported_server_id', '')::integer
            ELSE supported_server_id
        END,
        updated_at = now()
    WHERE id = v_id
      AND customer_id = (v_params->>'customer_id')::uuid;

    v_updated := FOUND;
    IF NOT v_updated THEN
        RETURN jsonb_build_object('status', 'error', 'message', 'Connection not found');
    END IF;

    RETURN jsonb_build_object('status', 'success', 'id', v_id, 'updated', true);
EXCEPTION
    WHEN OTHERS THEN
        RETURN jsonb_build_object('status', 'error', 'message', SQLERRM);
END;
$function$;


CREATE OR REPLACE FUNCTION connector.delete_customer_server(params json)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = connector, public
AS $function$
DECLARE
    v_params jsonb := params::jsonb;
    v_id integer := NULLIF(v_params->>'id', '')::integer;
    v_deleted boolean;
BEGIN
    IF v_id IS NULL OR NULLIF(v_params->>'customer_id', '') IS NULL THEN
        RETURN jsonb_build_object('status', 'error', 'message', 'id and customer_id are required');
    END IF;

    DELETE FROM connector.customer_server
    WHERE id = v_id
      AND customer_id = (v_params->>'customer_id')::uuid;

    v_deleted := FOUND;
    IF NOT v_deleted THEN
        RETURN jsonb_build_object('status', 'error', 'message', 'Connection not found');
    END IF;

    RETURN jsonb_build_object('status', 'success', 'id', v_id, 'deleted', true);
EXCEPTION
    WHEN foreign_key_violation THEN
        RETURN jsonb_build_object(
            'status',
            'error',
            'message',
            'Connection is still used by a model or project and cannot be deleted'
        );
    WHEN OTHERS THEN
        RETURN jsonb_build_object('status', 'error', 'message', SQLERRM);
END;
$function$;


--
-- Name: server_strategies_delete(json); Type: FUNCTION; Schema: connector; Owner: -
--

CREATE FUNCTION connector.server_strategies_delete(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'connector', 'public'
    AS $$
   DECLARE
       v_data JSON;
   BEGIN
       -- Ensure the input is a JSON object
       IF json_typeof(p_data) <> 'object' THEN
           RETURN json_build_object('status', 'error', 'message', 'Input must be a JSON object.');
       END IF;

       DELETE FROM server_strategies
       WHERE server_strategies.id = (p_data->>'id')::int4;

       RETURN json_build_object('status', 'success', 'message', 'Record deleted successfully');
   EXCEPTION
       WHEN OTHERS THEN
            RETURN json_build_object('status', 'error', 'message', SQLERRM);
   END;
   $$;


--
-- Name: FUNCTION server_strategies_delete(p_data json); Type: COMMENT; Schema: connector; Owner: -
--

COMMENT ON FUNCTION connector.server_strategies_delete(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"connector","function":"server_strategies_delete","sourceHash":"4fd471f1976ebe9db6ef81f775d16651e27ad00b956bc63a2e37f2f9204a0213","storedDefinitionHash":"815eeb3d2f446ff2ebe1e7749d77245e3a2ed2686aceaff7d5eee895dd7fe729","algorithm":"sha256:norm-v1"}';


--
-- Name: server_strategies_insert(json); Type: FUNCTION; Schema: connector; Owner: -
--

CREATE FUNCTION connector.server_strategies_insert(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'connector', 'public'
    AS $$
   DECLARE
       v_rows JSON;
       v_count INT;
   BEGIN
       -- Wrap input in an array if it's not already an array.
       IF json_typeof(p_data) <> 'array' THEN
           v_rows := json_build_array(p_data);
       ELSE
           v_rows := p_data;
       END IF;

       -- Check maximum number of rows.
       SELECT json_array_length(v_rows) INTO v_count;
       IF v_count > 1000 THEN
           RETURN json_build_object('status', 'error', 'message', 'Maximum 1000 rows allowed.');
       END IF;

       -- Perform set-based insert using json_to_recordset.
       INSERT INTO "server_strategies" ("id", "supported_server_id", "name", "path", "type", "is_default")
       SELECT x."id", x."supported_server_id", x."name", x."path", x."type", x."is_default"
       FROM json_to_recordset(v_rows) AS x("id" int4, "supported_server_id" int4, "name" varchar, "path" varchar, "type" text, "is_default" bool);

       RETURN json_build_object('status', 'success', 'message', 'Rows inserted successfully');
   EXCEPTION
       WHEN OTHERS THEN
            RETURN json_build_object('status', 'error', 'message', SQLERRM);
   END;
   $$;


--
-- Name: FUNCTION server_strategies_insert(p_data json); Type: COMMENT; Schema: connector; Owner: -
--

COMMENT ON FUNCTION connector.server_strategies_insert(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"connector","function":"server_strategies_insert","sourceHash":"779510ce1de09dfbafa4c9dfd632b19fce981d3a71500ebb219cfe877dc26c1e","storedDefinitionHash":"a4178a81b54b720dea349b489032623f58289d2eeb028e51effa64076d92bd16","algorithm":"sha256:norm-v1"}';


--
-- Name: server_strategies_select_one(json); Type: FUNCTION; Schema: connector; Owner: -
--

CREATE FUNCTION connector.server_strategies_select_one(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'connector', 'public'
    AS $$
DECLARE
   result JSON;
BEGIN
   SELECT row_to_json(t) INTO result
   FROM (
       SELECT "id", "supported_server_id", "name", "path", "type", "is_default"
       FROM server_strategies
       WHERE server_strategies."id" = (p_data->>'id')::int4
   ) t;
   RETURN result;
EXCEPTION
   WHEN OTHERS THEN
        RETURN json_build_object('status', 'error', 'message', SQLERRM);
END;
$$;


--
-- Name: FUNCTION server_strategies_select_one(p_data json); Type: COMMENT; Schema: connector; Owner: -
--

COMMENT ON FUNCTION connector.server_strategies_select_one(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"connector","function":"server_strategies_select_one","sourceHash":"dcdd5d33e3f75402ef37945ea48a4413a25200fd579e9c8c47a77a8e2fa6672e","storedDefinitionHash":"033313e35db15891817283abb80b4b8cf95f848345b10bd6a9086e45939cf3f8","algorithm":"sha256:norm-v1"}';


--
-- Name: server_strategies_update(json); Type: FUNCTION; Schema: connector; Owner: -
--

CREATE FUNCTION connector.server_strategies_update(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'connector', 'public'
    AS $$
   DECLARE
       v_data JSON;
       v_count INT;
   BEGIN
       IF json_typeof(p_data) <> 'array' THEN
           v_data := json_build_array(p_data);
       ELSE
           v_data := p_data;
       END IF;

       SELECT json_array_length(v_data) INTO v_count;
       IF v_count > 10 THEN
           RETURN json_build_object('status', 'error', 'message', 'Maximum 10 rows allowed.');
       END IF;

       UPDATE server_strategies
       SET supported_server_id = x.supported_server_id, name = x.name, path = x.path, type = x.type, is_default = x.is_default
       FROM json_to_recordset(v_data) AS x(id int4, supported_server_id int4, name varchar, path varchar, type text, is_default bool)
       WHERE server_strategies.id = x.id;



       RETURN json_build_object('status', 'success', 'message', 'Record updated successfully');
   EXCEPTION
       WHEN OTHERS THEN
            RETURN json_build_object('status', 'error', 'message', SQLERRM);
   END;
   $$;


--
-- Name: FUNCTION server_strategies_update(p_data json); Type: COMMENT; Schema: connector; Owner: -
--

COMMENT ON FUNCTION connector.server_strategies_update(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"connector","function":"server_strategies_update","sourceHash":"def40c5e4758370f8142c15c3856bc8e063cc95534ec39a1c0e9fda7d3bd3be1","storedDefinitionHash":"8553e400009d27f876da786585e7901bd880891a2ff7787448b7b6235283ebe2","algorithm":"sha256:norm-v1"}';


--
-- Name: supported_server_properties_delete(json); Type: FUNCTION; Schema: connector; Owner: -
--

CREATE FUNCTION connector.supported_server_properties_delete(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'connector', 'public'
    AS $$
   DECLARE
       v_data JSON;
   BEGIN
       -- Ensure the input is a JSON object
       IF json_typeof(p_data) <> 'object' THEN
           RETURN json_build_object('status', 'error', 'message', 'Input must be a JSON object.');
       END IF;

       DELETE FROM supported_server_properties
       WHERE supported_server_properties.id = (p_data->>'id')::int4;

       RETURN json_build_object('status', 'success', 'message', 'Record deleted successfully');
   EXCEPTION
       WHEN OTHERS THEN
            RETURN json_build_object('status', 'error', 'message', SQLERRM);
   END;
   $$;


--
-- Name: FUNCTION supported_server_properties_delete(p_data json); Type: COMMENT; Schema: connector; Owner: -
--

COMMENT ON FUNCTION connector.supported_server_properties_delete(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"connector","function":"supported_server_properties_delete","sourceHash":"5d6797cc09dcdf3aa60bb9e94cdaccadcb710d3be401d0a4d79ff03943b7f7d0","storedDefinitionHash":"3a139746eac047c9d5f11ce0faaee89fb62cf0e5798c3356f78907f56cc40dac","algorithm":"sha256:norm-v1"}';


--
-- Name: supported_server_properties_insert(json); Type: FUNCTION; Schema: connector; Owner: -
--

CREATE FUNCTION connector.supported_server_properties_insert(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'connector', 'public'
    AS $$
   DECLARE
       v_rows JSON;
       v_count INT;
   BEGIN
       -- Wrap input in an array if it's not already an array.
       IF json_typeof(p_data) <> 'array' THEN
           v_rows := json_build_array(p_data);
       ELSE
           v_rows := p_data;
       END IF;

       -- Check maximum number of rows.
       SELECT json_array_length(v_rows) INTO v_count;
       IF v_count > 1000 THEN
           RETURN json_build_object('status', 'error', 'message', 'Maximum 1000 rows allowed.');
       END IF;

       -- Perform set-based insert using json_to_recordset.
       INSERT INTO "supported_server_properties" ("id", "supported_server_id", "property_key", "display_name", "default_value", "is_required", "order_id", "is_protected")
       SELECT x."id", x."supported_server_id", x."property_key", x."display_name", x."default_value", x."is_required", x."order_id", x."is_protected"
       FROM json_to_recordset(v_rows) AS x("id" int4, "supported_server_id" int4, "property_key" varchar, "display_name" varchar, "default_value" varchar, "is_required" bool, "order_id" int4, "is_protected" bool);

       RETURN json_build_object('status', 'success', 'message', 'Rows inserted successfully');
   EXCEPTION
       WHEN OTHERS THEN
            RETURN json_build_object('status', 'error', 'message', SQLERRM);
   END;
   $$;


--
-- Name: FUNCTION supported_server_properties_insert(p_data json); Type: COMMENT; Schema: connector; Owner: -
--

COMMENT ON FUNCTION connector.supported_server_properties_insert(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"connector","function":"supported_server_properties_insert","sourceHash":"c1bb6dc468a6cf9e5e7c31d506b75f3b2350f2b6c78b784ed5a9903482203744","storedDefinitionHash":"8e9accaeea86346be44036b316dc7b0a8ed9177560187859d943c2e8e7089e55","algorithm":"sha256:norm-v1"}';


--
-- Name: supported_server_properties_select_one(json); Type: FUNCTION; Schema: connector; Owner: -
--

CREATE FUNCTION connector.supported_server_properties_select_one(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'connector', 'public'
    AS $$
DECLARE
   result JSON;
BEGIN
   SELECT row_to_json(t) INTO result
   FROM (
       SELECT "id", "supported_server_id", "property_key", "display_name", "default_value", "is_required", "order_id", "is_protected"
       FROM supported_server_properties
       WHERE supported_server_properties."id" = (p_data->>'id')::int4
   ) t;
   RETURN result;
EXCEPTION
   WHEN OTHERS THEN
        RETURN json_build_object('status', 'error', 'message', SQLERRM);
END;
$$;


--
-- Name: FUNCTION supported_server_properties_select_one(p_data json); Type: COMMENT; Schema: connector; Owner: -
--

COMMENT ON FUNCTION connector.supported_server_properties_select_one(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"connector","function":"supported_server_properties_select_one","sourceHash":"3d3c522ee3b2d5d186547c13832d2c3c24ec010975d97c421d07788556bae654","storedDefinitionHash":"bc2abff0e74cbaaafc9478942b926578cb326d9ead2f868731185b89ffb2cc26","algorithm":"sha256:norm-v1"}';


--
-- Name: supported_server_properties_update(json); Type: FUNCTION; Schema: connector; Owner: -
--

CREATE FUNCTION connector.supported_server_properties_update(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'connector', 'public'
    AS $$
   DECLARE
       v_data JSON;
       v_count INT;
   BEGIN
       IF json_typeof(p_data) <> 'array' THEN
           v_data := json_build_array(p_data);
       ELSE
           v_data := p_data;
       END IF;

       SELECT json_array_length(v_data) INTO v_count;
       IF v_count > 10 THEN
           RETURN json_build_object('status', 'error', 'message', 'Maximum 10 rows allowed.');
       END IF;

       UPDATE supported_server_properties
       SET supported_server_id = x.supported_server_id, property_key = x.property_key, display_name = x.display_name, default_value = x.default_value, is_required = x.is_required, order_id = x.order_id, is_protected = x.is_protected
       FROM json_to_recordset(v_data) AS x(id int4, supported_server_id int4, property_key varchar, display_name varchar, default_value varchar, is_required bool, order_id int4, is_protected bool)
       WHERE supported_server_properties.id = x.id;



       RETURN json_build_object('status', 'success', 'message', 'Record updated successfully');
   EXCEPTION
       WHEN OTHERS THEN
            RETURN json_build_object('status', 'error', 'message', SQLERRM);
   END;
   $$;


--
-- Name: FUNCTION supported_server_properties_update(p_data json); Type: COMMENT; Schema: connector; Owner: -
--

COMMENT ON FUNCTION connector.supported_server_properties_update(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"connector","function":"supported_server_properties_update","sourceHash":"08f3a70d9449759bfdd376f199284f65c044c07ec5c20675011a077415b80bbe","storedDefinitionHash":"7cb30f2d500b7c409da62f8738f994f5fd552ac1e655d06bbaaa774c249de652","algorithm":"sha256:norm-v1"}';


--
-- Name: supported_servers_delete(json); Type: FUNCTION; Schema: connector; Owner: -
--

CREATE FUNCTION connector.supported_servers_delete(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'connector', 'public'
    AS $$
   DECLARE
       v_data JSON;
   BEGIN
       -- Ensure the input is a JSON object
       IF json_typeof(p_data) <> 'object' THEN
           RETURN json_build_object('status', 'error', 'message', 'Input must be a JSON object.');
       END IF;

       DELETE FROM supported_servers
       WHERE supported_servers.id = (p_data->>'id')::int4;

       RETURN json_build_object('status', 'success', 'message', 'Record deleted successfully');
   EXCEPTION
       WHEN OTHERS THEN
            RETURN json_build_object('status', 'error', 'message', SQLERRM);
   END;
   $$;


--
-- Name: FUNCTION supported_servers_delete(p_data json); Type: COMMENT; Schema: connector; Owner: -
--

COMMENT ON FUNCTION connector.supported_servers_delete(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"connector","function":"supported_servers_delete","sourceHash":"f545d7b41f05ca2495d99cbfd979b2ed11fd17c5d35230b7ad1fc79201e30d72","storedDefinitionHash":"972d8a89aad3be6951554ecc232abe080590b50651214e0a044b7bae92a0e678","algorithm":"sha256:norm-v1"}';


--
-- Name: supported_servers_insert(json); Type: FUNCTION; Schema: connector; Owner: -
--

CREATE FUNCTION connector.supported_servers_insert(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'connector', 'public'
    AS $$
   DECLARE
       v_rows JSON;
       v_count INT;
   BEGIN
       -- Wrap input in an array if it's not already an array.
       IF json_typeof(p_data) <> 'array' THEN
           v_rows := json_build_array(p_data);
       ELSE
           v_rows := p_data;
       END IF;

       -- Check maximum number of rows.
       SELECT json_array_length(v_rows) INTO v_count;
       IF v_count > 1000 THEN
           RETURN json_build_object('status', 'error', 'message', 'Maximum 1000 rows allowed.');
       END IF;

       -- Perform set-based insert using json_to_recordset.
       INSERT INTO "supported_servers" ("id", "name", "icon", "type", "show_in_console", "is_ready", "is_review_required", "is_source", "is_target")
       SELECT x."id", x."name", x."icon", x."type", x."show_in_console", x."is_ready", x."is_review_required", x."is_source", x."is_target"
       FROM json_to_recordset(v_rows) AS x("id" int4, "name" varchar, "icon" varchar, "type" text, "show_in_console" bool, "is_ready" bool, "is_review_required" bool, "is_source" bool, "is_target" bool);

       RETURN json_build_object('status', 'success', 'message', 'Rows inserted successfully');
   EXCEPTION
       WHEN OTHERS THEN
            RETURN json_build_object('status', 'error', 'message', SQLERRM);
   END;
   $$;


--
-- Name: FUNCTION supported_servers_insert(p_data json); Type: COMMENT; Schema: connector; Owner: -
--

COMMENT ON FUNCTION connector.supported_servers_insert(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"connector","function":"supported_servers_insert","sourceHash":"44507a3be3b3c4c2dd15befd3eccfb898b512d527270a40d6b3102ef35087dfe","storedDefinitionHash":"24a645968a41dbc9f890d74dc682375d5fe1c54af9b176a8299e25fa233979b2","algorithm":"sha256:norm-v1"}';


--
-- Name: supported_servers_select_one(json); Type: FUNCTION; Schema: connector; Owner: -
--

CREATE FUNCTION connector.supported_servers_select_one(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'connector', 'public'
    AS $$
DECLARE
   result JSON;
BEGIN
   SELECT row_to_json(t) INTO result
   FROM (
       SELECT "id", "name", "icon", "type", "show_in_console", "is_ready", "is_review_required", "is_source", "is_target"
       FROM supported_servers
       WHERE supported_servers."id" = (p_data->>'id')::int4
   ) t;
   RETURN result;
EXCEPTION
   WHEN OTHERS THEN
        RETURN json_build_object('status', 'error', 'message', SQLERRM);
END;
$$;


--
-- Name: FUNCTION supported_servers_select_one(p_data json); Type: COMMENT; Schema: connector; Owner: -
--

COMMENT ON FUNCTION connector.supported_servers_select_one(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"connector","function":"supported_servers_select_one","sourceHash":"626369fc1a7c6585333dcab27b0a459cf47fbf9ee81455d0ee893d911782ec20","storedDefinitionHash":"cb51a5138ff2a0836f495ecbcf816759f817ba12ad223c998286df6f9c5df40c","algorithm":"sha256:norm-v1"}';


--
-- Name: supported_servers_update(json); Type: FUNCTION; Schema: connector; Owner: -
--

CREATE FUNCTION connector.supported_servers_update(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'connector', 'public'
    AS $$
   DECLARE
       v_data JSON;
       v_count INT;
   BEGIN
       IF json_typeof(p_data) <> 'array' THEN
           v_data := json_build_array(p_data);
       ELSE
           v_data := p_data;
       END IF;

       SELECT json_array_length(v_data) INTO v_count;
       IF v_count > 10 THEN
           RETURN json_build_object('status', 'error', 'message', 'Maximum 10 rows allowed.');
       END IF;

       UPDATE supported_servers
       SET name = x.name, icon = x.icon, type = x.type, show_in_console = x.show_in_console, is_ready = x.is_ready, is_review_required = x.is_review_required, is_source = x.is_source, is_target = x.is_target
       FROM json_to_recordset(v_data) AS x(id int4, name varchar, icon varchar, type text, show_in_console bool, is_ready bool, is_review_required bool, is_source bool, is_target bool)
       WHERE supported_servers.id = x.id;



       RETURN json_build_object('status', 'success', 'message', 'Record updated successfully');
   EXCEPTION
       WHEN OTHERS THEN
            RETURN json_build_object('status', 'error', 'message', SQLERRM);
   END;
   $$;


--
-- Name: FUNCTION supported_servers_update(p_data json); Type: COMMENT; Schema: connector; Owner: -
--

COMMENT ON FUNCTION connector.supported_servers_update(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"connector","function":"supported_servers_update","sourceHash":"70e9c3cd1aab0d2be293a4849f28e8da8c65cb3d564c60eae9419b24cacc908c","storedDefinitionHash":"bc61a6cd83dcd1552b4895fa021957e4e99ae8847eebabd598e9fc88028fbeb0","algorithm":"sha256:norm-v1"}';


--
-- Name: code_template_delete(json); Type: FUNCTION; Schema: console; Owner: -
--

CREATE FUNCTION console.code_template_delete(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'console', 'public'
    AS $$
   DECLARE
       v_data JSON;
   BEGIN
       -- Ensure the input is a JSON object
       IF json_typeof(p_data) <> 'object' THEN
           RETURN json_build_object('status', 'error', 'message', 'Input must be a JSON object.');
       END IF;

       DELETE FROM code_template
       WHERE code_template.id = (p_data->>'id')::int4;

       RETURN json_build_object('status', 'success', 'message', 'Record deleted successfully');
   EXCEPTION
       WHEN OTHERS THEN
            RETURN json_build_object('status', 'error', 'message', SQLERRM);
   END;
   $$;


--
-- Name: FUNCTION code_template_delete(p_data json); Type: COMMENT; Schema: console; Owner: -
--

COMMENT ON FUNCTION console.code_template_delete(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"console","function":"code_template_delete","sourceHash":"ec680b0b0048bbe2af0db616f1532d91dffb7a465688bc20532d2541825b6fea","storedDefinitionHash":"f871ba97b2d9a45d02259fe2d06a99e6fedaafcfa657631ab2148e50900a9eaa","algorithm":"sha256:norm-v1"}';


--
-- Name: code_template_insert(json); Type: FUNCTION; Schema: console; Owner: -
--

CREATE FUNCTION console.code_template_insert(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'console', 'public'
    AS $$
   DECLARE
       v_rows JSON;
       v_count INT;
   BEGIN
       -- Wrap input in an array if it's not already an array.
       IF json_typeof(p_data) <> 'array' THEN
           v_rows := json_build_array(p_data);
       ELSE
           v_rows := p_data;
       END IF;

       -- Check maximum number of rows.
       SELECT json_array_length(v_rows) INTO v_count;
       IF v_count > 1000 THEN
           RETURN json_build_object('status', 'error', 'message', 'Maximum 1000 rows allowed.');
       END IF;

       -- Perform set-based insert using json_to_recordset.
       INSERT INTO "code_template" ("id", "name", "code", "created_by_id", "created_date", "last_updated_by_id", "last_updated_date", "required_fields")
       SELECT x."id", x."name", x."code", x."created_by_id", x."created_date", x."last_updated_by_id", x."last_updated_date", x."required_fields"
       FROM json_to_recordset(v_rows) AS x("id" int4, "name" varchar, "code" varchar, "created_by_id" uuid, "created_date" timestamp, "last_updated_by_id" uuid, "last_updated_date" timestamp, "required_fields" _text);

       RETURN json_build_object('status', 'success', 'message', 'Rows inserted successfully');
   EXCEPTION
       WHEN OTHERS THEN
            RETURN json_build_object('status', 'error', 'message', SQLERRM);
   END;
   $$;


--
-- Name: FUNCTION code_template_insert(p_data json); Type: COMMENT; Schema: console; Owner: -
--

COMMENT ON FUNCTION console.code_template_insert(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"console","function":"code_template_insert","sourceHash":"939e2bf34f369f36fdf35426ccb82c859df83e557049284b166c1c8e246dbb54","storedDefinitionHash":"af570254dd876191b4de5473e7d32df21fa2851948515955655ca4b373883420","algorithm":"sha256:norm-v1"}';


--
-- Name: code_template_select_one(json); Type: FUNCTION; Schema: console; Owner: -
--

CREATE FUNCTION console.code_template_select_one(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'console', 'public'
    AS $$
DECLARE
   result JSON;
BEGIN
   SELECT row_to_json(t) INTO result
   FROM (
       SELECT "id", "name", "code", "created_by_id", "created_date", "last_updated_by_id", "last_updated_date", "required_fields"
       FROM code_template
       WHERE code_template."id" = (p_data->>'id')::int4
   ) t;
   RETURN result;
EXCEPTION
   WHEN OTHERS THEN
        RETURN json_build_object('status', 'error', 'message', SQLERRM);
END;
$$;


--
-- Name: FUNCTION code_template_select_one(p_data json); Type: COMMENT; Schema: console; Owner: -
--

COMMENT ON FUNCTION console.code_template_select_one(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"console","function":"code_template_select_one","sourceHash":"29ce5def6f1c1fb6bf4553bfb1afb9cb74ae6cdebd812ccea0bb8a6401e83142","storedDefinitionHash":"82d87cb01fc48df72c20133e6c6a904bf871bb74bb5a4157d2779d1ceb77ba1a","algorithm":"sha256:norm-v1"}';


--
-- Name: code_template_update(json); Type: FUNCTION; Schema: console; Owner: -
--

CREATE FUNCTION console.code_template_update(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'console', 'public'
    AS $$
   DECLARE
       v_data JSON;
       v_count INT;
   BEGIN
       IF json_typeof(p_data) <> 'array' THEN
           v_data := json_build_array(p_data);
       ELSE
           v_data := p_data;
       END IF;

       SELECT json_array_length(v_data) INTO v_count;
       IF v_count > 10 THEN
           RETURN json_build_object('status', 'error', 'message', 'Maximum 10 rows allowed.');
       END IF;

       UPDATE code_template
       SET name = x.name, code = x.code, created_by_id = x.created_by_id, created_date = x.created_date, last_updated_by_id = x.last_updated_by_id, last_updated_date = x.last_updated_date, required_fields = x.required_fields
       FROM json_to_recordset(v_data) AS x(id int4, name varchar, code varchar, created_by_id uuid, created_date timestamp, last_updated_by_id uuid, last_updated_date timestamp, required_fields _text)
       WHERE code_template.id = x.id;



       RETURN json_build_object('status', 'success', 'message', 'Record updated successfully');
   EXCEPTION
       WHEN OTHERS THEN
            RETURN json_build_object('status', 'error', 'message', SQLERRM);
   END;
   $$;


--
-- Name: FUNCTION code_template_update(p_data json); Type: COMMENT; Schema: console; Owner: -
--

COMMENT ON FUNCTION console.code_template_update(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"console","function":"code_template_update","sourceHash":"3b37e5c942f74f0ccea3efd3088931f267b215610bfa14a573096a2363f61ef3","storedDefinitionHash":"91c0597920aba5f21d1cc196f74636d88e711f18ab32f57e7690d6bba5b53153","algorithm":"sha256:norm-v1"}';


--
-- Name: console_delete(json); Type: FUNCTION; Schema: console; Owner: -
--

CREATE FUNCTION console.console_delete(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'console', 'public'
    AS $$
   DECLARE
       v_data JSON;
   BEGIN
       -- Ensure the input is a JSON object
       IF json_typeof(p_data) <> 'object' THEN
           RETURN json_build_object('status', 'error', 'message', 'Input must be a JSON object.');
       END IF;

       UPDATE console
       SET is_active_row = false
       WHERE console.id = (p_data->>'id')::uuid;

       RETURN json_build_object('status', 'success', 'message', 'Record soft-deleted successfully');
   EXCEPTION
       WHEN OTHERS THEN
            RETURN json_build_object('status', 'error', 'message', SQLERRM);
   END;
   $$;


--
-- Name: FUNCTION console_delete(p_data json); Type: COMMENT; Schema: console; Owner: -
--

COMMENT ON FUNCTION console.console_delete(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"console","function":"console_delete","sourceHash":"4668f3cd943024df214035e14a48757458a8d5ae137457477958c6869c01909f","storedDefinitionHash":"68af8322086f8f90f325383895429f4c7ae33ac041657dbbbe48ba14c2c230a6","algorithm":"sha256:norm-v1"}';


--
-- Name: console_insert(json); Type: FUNCTION; Schema: console; Owner: -
--

CREATE FUNCTION console.console_insert(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'console', 'public'
    AS $$
   DECLARE
       v_rows JSON;
       v_count INT;
   BEGIN
       -- Wrap input in an array if it's not already an array.
       IF json_typeof(p_data) <> 'array' THEN
           v_rows := json_build_array(p_data);
       ELSE
           v_rows := p_data;
       END IF;

       -- Check maximum number of rows.
       SELECT json_array_length(v_rows) INTO v_count;
       IF v_count > 1000 THEN
           RETURN json_build_object('status', 'error', 'message', 'Maximum 1000 rows allowed.');
       END IF;

       -- Perform set-based insert using json_to_recordset.
       INSERT INTO "console" ("id", "application_key", "console_key", "console_name", "slug", "base_path", "default_route_path", "layout_config", "is_default", "created_at", "updated_at", "is_active_row")
       SELECT x."id", x."application_key", x."console_key", x."console_name", x."slug", x."base_path", x."default_route_path", x."layout_config", x."is_default", x."created_at", x."updated_at", x."is_active_row"
       FROM json_to_recordset(v_rows) AS x("id" uuid, "application_key" varchar, "console_key" varchar, "console_name" varchar, "slug" varchar, "base_path" varchar, "default_route_path" varchar, "layout_config" jsonb, "is_default" bool, "created_at" timestamptz, "updated_at" timestamptz, "is_active_row" bool);

       RETURN json_build_object('status', 'success', 'message', 'Rows inserted successfully');
   EXCEPTION
       WHEN OTHERS THEN
            RETURN json_build_object('status', 'error', 'message', SQLERRM);
   END;
   $$;


--
-- Name: FUNCTION console_insert(p_data json); Type: COMMENT; Schema: console; Owner: -
--

COMMENT ON FUNCTION console.console_insert(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"console","function":"console_insert","sourceHash":"e0294954262a88f03672361f59a74831f43733614594294b778cc1320c7f54c7","storedDefinitionHash":"8c1a69fcc30c035dba8d3495d2544556f09e4bea27684095f88fcb9edb2b7047","algorithm":"sha256:norm-v1"}';


--
-- Name: console_route_delete(json); Type: FUNCTION; Schema: console; Owner: -
--

CREATE FUNCTION console.console_route_delete(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'console', 'public'
    AS $$
   DECLARE
       v_data JSON;
   BEGIN
       -- Ensure the input is a JSON object
       IF json_typeof(p_data) <> 'object' THEN
           RETURN json_build_object('status', 'error', 'message', 'Input must be a JSON object.');
       END IF;

       UPDATE console_route
       SET is_active_row = false
       WHERE console_route.id = (p_data->>'id')::uuid;

       RETURN json_build_object('status', 'success', 'message', 'Record soft-deleted successfully');
   EXCEPTION
       WHEN OTHERS THEN
            RETURN json_build_object('status', 'error', 'message', SQLERRM);
   END;
   $$;


--
-- Name: FUNCTION console_route_delete(p_data json); Type: COMMENT; Schema: console; Owner: -
--

COMMENT ON FUNCTION console.console_route_delete(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"console","function":"console_route_delete","sourceHash":"dfabb9f6b9e4badbc988084113b0529ef49e8f8156960d8bd01b49ca38a99b39","storedDefinitionHash":"570ef6781488fbaf6723d77c9bf965c9c349c2d3d75cd513c2618bd95cd20310","algorithm":"sha256:norm-v1"}';


--
-- Name: console_route_insert(json); Type: FUNCTION; Schema: console; Owner: -
--

CREATE FUNCTION console.console_route_insert(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'console', 'public'
    AS $$
   DECLARE
       v_rows JSON;
       v_count INT;
   BEGIN
       -- Wrap input in an array if it's not already an array.
       IF json_typeof(p_data) <> 'array' THEN
           v_rows := json_build_array(p_data);
       ELSE
           v_rows := p_data;
       END IF;

       -- Check maximum number of rows.
       SELECT json_array_length(v_rows) INTO v_count;
       IF v_count > 1000 THEN
           RETURN json_build_object('status', 'error', 'message', 'Maximum 1000 rows allowed.');
       END IF;

       -- Perform set-based insert using json_to_recordset.
       INSERT INTO "console_route" ("id", "console_id", "route_key", "route_path", "component_key", "page_title", "capability_key", "is_default", "metadata", "created_at", "updated_at", "is_active_row")
       SELECT x."id", x."console_id", x."route_key", x."route_path", x."component_key", x."page_title", x."capability_key", x."is_default", x."metadata", x."created_at", x."updated_at", x."is_active_row"
       FROM json_to_recordset(v_rows) AS x("id" uuid, "console_id" uuid, "route_key" varchar, "route_path" varchar, "component_key" varchar, "page_title" varchar, "capability_key" varchar, "is_default" bool, "metadata" jsonb, "created_at" timestamptz, "updated_at" timestamptz, "is_active_row" bool);

       RETURN json_build_object('status', 'success', 'message', 'Rows inserted successfully');
   EXCEPTION
       WHEN OTHERS THEN
            RETURN json_build_object('status', 'error', 'message', SQLERRM);
   END;
   $$;


--
-- Name: FUNCTION console_route_insert(p_data json); Type: COMMENT; Schema: console; Owner: -
--

COMMENT ON FUNCTION console.console_route_insert(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"console","function":"console_route_insert","sourceHash":"98a1ef3e992f604f215a4d7bc52b498f3568dfac0f8d531fe4762b9eaf425bd1","storedDefinitionHash":"8d2faf0df07c3dc3b5ba861e48fb1ff50616f13849bac9a340196d308b89b04f","algorithm":"sha256:norm-v1"}';


--
-- Name: console_route_select_one(json); Type: FUNCTION; Schema: console; Owner: -
--

CREATE FUNCTION console.console_route_select_one(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'console', 'public'
    AS $$
DECLARE
   result JSON;
BEGIN
   SELECT row_to_json(t) INTO result
   FROM (
       SELECT "id", "console_id", "route_key", "route_path", "component_key", "page_title", "capability_key", "is_default", "metadata", "created_at", "updated_at", "is_active_row"
       FROM console_route
       WHERE console_route."id" = (p_data->>'id')::uuid
   ) t;
   RETURN result;
EXCEPTION
   WHEN OTHERS THEN
        RETURN json_build_object('status', 'error', 'message', SQLERRM);
END;
$$;


--
-- Name: FUNCTION console_route_select_one(p_data json); Type: COMMENT; Schema: console; Owner: -
--

COMMENT ON FUNCTION console.console_route_select_one(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"console","function":"console_route_select_one","sourceHash":"ca0bdda1bb8bfdb0a6acfc9a90ce3943cc463f7f6db80a1353f8e3a9ebab15d8","storedDefinitionHash":"983b2a043f379e62aad86949bf8c7783f2ebea0e4a7c837bf0b6a42f19e173ba","algorithm":"sha256:norm-v1"}';


--
-- Name: console_route_update(json); Type: FUNCTION; Schema: console; Owner: -
--

CREATE FUNCTION console.console_route_update(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'console', 'public'
    AS $$
   DECLARE
       v_data JSON;
       v_count INT;
   BEGIN
       IF json_typeof(p_data) <> 'array' THEN
           v_data := json_build_array(p_data);
       ELSE
           v_data := p_data;
       END IF;

       SELECT json_array_length(v_data) INTO v_count;
       IF v_count > 10 THEN
           RETURN json_build_object('status', 'error', 'message', 'Maximum 10 rows allowed.');
       END IF;

       UPDATE console_route
       SET console_id = x.console_id, route_key = x.route_key, route_path = x.route_path, component_key = x.component_key, page_title = x.page_title, capability_key = x.capability_key, is_default = x.is_default, metadata = x.metadata, created_at = x.created_at, updated_at = x.updated_at, is_active_row = x.is_active_row
       FROM json_to_recordset(v_data) AS x(id uuid, console_id uuid, route_key varchar, route_path varchar, component_key varchar, page_title varchar, capability_key varchar, is_default bool, metadata jsonb, created_at timestamptz, updated_at timestamptz, is_active_row bool)
       WHERE console_route.id = x.id;



       RETURN json_build_object('status', 'success', 'message', 'Record updated successfully');
   EXCEPTION
       WHEN OTHERS THEN
            RETURN json_build_object('status', 'error', 'message', SQLERRM);
   END;
   $$;


--
-- Name: FUNCTION console_route_update(p_data json); Type: COMMENT; Schema: console; Owner: -
--

COMMENT ON FUNCTION console.console_route_update(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"console","function":"console_route_update","sourceHash":"7e52c3075d44ed1992e1c036fc242712d1c1faa1a11231ed2d0397471431fcdf","storedDefinitionHash":"12b4063bc0dd7bf278c3a11673b21454453b985d594ed24a15d18347613a236c","algorithm":"sha256:norm-v1"}';


--
-- Name: console_select_one(json); Type: FUNCTION; Schema: console; Owner: -
--

CREATE FUNCTION console.console_select_one(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'console', 'public'
    AS $$
DECLARE
   result JSON;
BEGIN
   SELECT row_to_json(t) INTO result
   FROM (
       SELECT "id", "application_key", "console_key", "console_name", "slug", "base_path", "default_route_path", "layout_config", "is_default", "created_at", "updated_at", "is_active_row"
       FROM console
       WHERE console."id" = (p_data->>'id')::uuid
   ) t;
   RETURN result;
EXCEPTION
   WHEN OTHERS THEN
        RETURN json_build_object('status', 'error', 'message', SQLERRM);
END;
$$;


--
-- Name: FUNCTION console_select_one(p_data json); Type: COMMENT; Schema: console; Owner: -
--

COMMENT ON FUNCTION console.console_select_one(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"console","function":"console_select_one","sourceHash":"7a1093d60f18a070784ea6c7f52a48765d8215a3ed22666c671fef23895f21cd","storedDefinitionHash":"92e8367e9a8fe40b2163c45a815651c47fd89a21305a5609790d5b418fa5d545","algorithm":"sha256:norm-v1"}';


--
-- Name: console_update(json); Type: FUNCTION; Schema: console; Owner: -
--

CREATE FUNCTION console.console_update(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'console', 'public'
    AS $$
   DECLARE
       v_data JSON;
       v_count INT;
   BEGIN
       IF json_typeof(p_data) <> 'array' THEN
           v_data := json_build_array(p_data);
       ELSE
           v_data := p_data;
       END IF;

       SELECT json_array_length(v_data) INTO v_count;
       IF v_count > 10 THEN
           RETURN json_build_object('status', 'error', 'message', 'Maximum 10 rows allowed.');
       END IF;

       UPDATE console
       SET application_key = x.application_key, console_key = x.console_key, console_name = x.console_name, slug = x.slug, base_path = x.base_path, default_route_path = x.default_route_path, layout_config = x.layout_config, is_default = x.is_default, created_at = x.created_at, updated_at = x.updated_at, is_active_row = x.is_active_row
       FROM json_to_recordset(v_data) AS x(id uuid, application_key varchar, console_key varchar, console_name varchar, slug varchar, base_path varchar, default_route_path varchar, layout_config jsonb, is_default bool, created_at timestamptz, updated_at timestamptz, is_active_row bool)
       WHERE console.id = x.id;



       RETURN json_build_object('status', 'success', 'message', 'Record updated successfully');
   EXCEPTION
       WHEN OTHERS THEN
            RETURN json_build_object('status', 'error', 'message', SQLERRM);
   END;
   $$;


--
-- Name: FUNCTION console_update(p_data json); Type: COMMENT; Schema: console; Owner: -
--

COMMENT ON FUNCTION console.console_update(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"console","function":"console_update","sourceHash":"16e56290d7a0f2b05ce26d2408e795d8946866fb8b6fa09be925d79490ecbc32","storedDefinitionHash":"2819ef0048e2916a68a897e3b280660f0891fb0c9806db49e6c6acda81bf39df","algorithm":"sha256:norm-v1"}';


--
-- Name: console_user_delete(json); Type: FUNCTION; Schema: console; Owner: -
--

CREATE FUNCTION console.console_user_delete(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'console', 'public'
    AS $$
   DECLARE
       v_data JSON;
   BEGIN
       -- Ensure the input is a JSON object
       IF json_typeof(p_data) <> 'object' THEN
           RETURN json_build_object('status', 'error', 'message', 'Input must be a JSON object.');
       END IF;

       DELETE FROM console_user
       WHERE console_user.id = (p_data->>'id')::int4;

       RETURN json_build_object('status', 'success', 'message', 'Record deleted successfully');
   EXCEPTION
       WHEN OTHERS THEN
            RETURN json_build_object('status', 'error', 'message', SQLERRM);
   END;
   $$;


--
-- Name: FUNCTION console_user_delete(p_data json); Type: COMMENT; Schema: console; Owner: -
--

COMMENT ON FUNCTION console.console_user_delete(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"console","function":"console_user_delete","sourceHash":"585c2979bb6683b206500c807f4c4cd350d7c1be197460c990a0a10b17535650","storedDefinitionHash":"e54b3c56f45e1589f4fb17674aaf4169cf78ea55e23d2d79263be39c316b2dbf","algorithm":"sha256:norm-v1"}';


--
-- Name: console_user_insert(json); Type: FUNCTION; Schema: console; Owner: -
--

CREATE FUNCTION console.console_user_insert(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'console', 'public'
    AS $$
   DECLARE
       v_rows JSON;
       v_count INT;
   BEGIN
       -- Wrap input in an array if it's not already an array.
       IF json_typeof(p_data) <> 'array' THEN
           v_rows := json_build_array(p_data);
       ELSE
           v_rows := p_data;
       END IF;

       -- Check maximum number of rows.
       SELECT json_array_length(v_rows) INTO v_count;
       IF v_count > 1000 THEN
           RETURN json_build_object('status', 'error', 'message', 'Maximum 1000 rows allowed.');
       END IF;

       -- Perform set-based insert using json_to_recordset.
       INSERT INTO "console_user" ("id", "user_id", "console_id", "created_date", "cmd", "last_update_date", "last_visited_url")
       SELECT x."id", x."user_id", x."console_id", x."created_date", x."cmd", x."last_update_date", x."last_visited_url"
       FROM json_to_recordset(v_rows) AS x("id" int4, "user_id" varchar, "console_id" int4, "created_date" timestamp, "cmd" jsonb, "last_update_date" timestamp, "last_visited_url" varchar);

       RETURN json_build_object('status', 'success', 'message', 'Rows inserted successfully');
   EXCEPTION
       WHEN OTHERS THEN
            RETURN json_build_object('status', 'error', 'message', SQLERRM);
   END;
   $$;


--
-- Name: FUNCTION console_user_insert(p_data json); Type: COMMENT; Schema: console; Owner: -
--

COMMENT ON FUNCTION console.console_user_insert(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"console","function":"console_user_insert","sourceHash":"dc9811cc1016dbd6b53120aaf34b9c099ffbcba099d994fb33159d1c11050c38","storedDefinitionHash":"cd391b82207cd2ca7544095ab843df9c89b2f66481eb7e5167fe89f19a10c1fe","algorithm":"sha256:norm-v1"}';


--
-- Name: console_user_select_one(json); Type: FUNCTION; Schema: console; Owner: -
--

CREATE FUNCTION console.console_user_select_one(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'console', 'public'
    AS $$
DECLARE
   result JSON;
BEGIN
   SELECT row_to_json(t) INTO result
   FROM (
       SELECT "id", "user_id", "console_id", "created_date", "cmd", "last_update_date", "last_visited_url"
       FROM console_user
       WHERE console_user."id" = (p_data->>'id')::int4
   ) t;
   RETURN result;
EXCEPTION
   WHEN OTHERS THEN
        RETURN json_build_object('status', 'error', 'message', SQLERRM);
END;
$$;


--
-- Name: FUNCTION console_user_select_one(p_data json); Type: COMMENT; Schema: console; Owner: -
--

COMMENT ON FUNCTION console.console_user_select_one(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"console","function":"console_user_select_one","sourceHash":"afaec72b4c7f2d9c5a214fcd36c4bf034c29a65ded2dc8170a598acdec411839","storedDefinitionHash":"2197dd4a3b2e0c67ee21402257d0039a6a0390c849137c8caa565f76d4568827","algorithm":"sha256:norm-v1"}';


--
-- Name: console_user_update(json); Type: FUNCTION; Schema: console; Owner: -
--

CREATE FUNCTION console.console_user_update(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'console', 'public'
    AS $$
   DECLARE
       v_data JSON;
       v_count INT;
   BEGIN
       IF json_typeof(p_data) <> 'array' THEN
           v_data := json_build_array(p_data);
       ELSE
           v_data := p_data;
       END IF;

       SELECT json_array_length(v_data) INTO v_count;
       IF v_count > 10 THEN
           RETURN json_build_object('status', 'error', 'message', 'Maximum 10 rows allowed.');
       END IF;

       UPDATE console_user
       SET user_id = x.user_id, console_id = x.console_id, created_date = x.created_date, cmd = x.cmd, last_update_date = x.last_update_date, last_visited_url = x.last_visited_url
       FROM json_to_recordset(v_data) AS x(id int4, user_id varchar, console_id int4, created_date timestamp, cmd jsonb, last_update_date timestamp, last_visited_url varchar)
       WHERE console_user.id = x.id;



       RETURN json_build_object('status', 'success', 'message', 'Record updated successfully');
   EXCEPTION
       WHEN OTHERS THEN
            RETURN json_build_object('status', 'error', 'message', SQLERRM);
   END;
   $$;


--
-- Name: FUNCTION console_user_update(p_data json); Type: COMMENT; Schema: console; Owner: -
--

COMMENT ON FUNCTION console.console_user_update(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"console","function":"console_user_update","sourceHash":"a67eb32b6c7fabaf6b06b01090eaa25204b1720549693855820c41b4abebe743","storedDefinitionHash":"8de61cf74013ad7068f1b0bf900c9425a7c29eaa14d8f48cbfe71697f94b8a5f","algorithm":"sha256:norm-v1"}';


--
-- Name: console_zone_delete(json); Type: FUNCTION; Schema: console; Owner: -
--

CREATE FUNCTION console.console_zone_delete(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'console', 'public'
    AS $$
   DECLARE
       v_data JSON;
   BEGIN
       -- Ensure the input is a JSON object
       IF json_typeof(p_data) <> 'object' THEN
           RETURN json_build_object('status', 'error', 'message', 'Input must be a JSON object.');
       END IF;

       UPDATE console_zone
       SET is_active_row = false
       WHERE console_zone.id = (p_data->>'id')::uuid;

       RETURN json_build_object('status', 'success', 'message', 'Record soft-deleted successfully');
   EXCEPTION
       WHEN OTHERS THEN
            RETURN json_build_object('status', 'error', 'message', SQLERRM);
   END;
   $$;


--
-- Name: FUNCTION console_zone_delete(p_data json); Type: COMMENT; Schema: console; Owner: -
--

COMMENT ON FUNCTION console.console_zone_delete(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"console","function":"console_zone_delete","sourceHash":"4a565d7db8b0d753b6c13c11df8a74f85b9532510222295bb0230b74147879cf","storedDefinitionHash":"cffcc2550e12b6336f9d065ba11953711b5f61e30a414c5986fc86f36898385a","algorithm":"sha256:norm-v1"}';


--
-- Name: console_zone_insert(json); Type: FUNCTION; Schema: console; Owner: -
--

CREATE FUNCTION console.console_zone_insert(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'console', 'public'
    AS $$
   DECLARE
       v_rows JSON;
       v_count INT;
   BEGIN
       -- Wrap input in an array if it's not already an array.
       IF json_typeof(p_data) <> 'array' THEN
           v_rows := json_build_array(p_data);
       ELSE
           v_rows := p_data;
       END IF;

       -- Check maximum number of rows.
       SELECT json_array_length(v_rows) INTO v_count;
       IF v_count > 1000 THEN
           RETURN json_build_object('status', 'error', 'message', 'Maximum 1000 rows allowed.');
       END IF;

       -- Perform set-based insert using json_to_recordset.
       INSERT INTO "console_zone" ("id", "console_id", "zone_key", "zone_kind", "zone_name", "display_order", "is_required", "created_at", "updated_at", "is_active_row")
       SELECT x."id", x."console_id", x."zone_key", x."zone_kind", x."zone_name", x."display_order", x."is_required", x."created_at", x."updated_at", x."is_active_row"
       FROM json_to_recordset(v_rows) AS x("id" uuid, "console_id" uuid, "zone_key" varchar, "zone_kind" varchar, "zone_name" varchar, "display_order" int4, "is_required" bool, "created_at" timestamptz, "updated_at" timestamptz, "is_active_row" bool);

       RETURN json_build_object('status', 'success', 'message', 'Rows inserted successfully');
   EXCEPTION
       WHEN OTHERS THEN
            RETURN json_build_object('status', 'error', 'message', SQLERRM);
   END;
   $$;


--
-- Name: FUNCTION console_zone_insert(p_data json); Type: COMMENT; Schema: console; Owner: -
--

COMMENT ON FUNCTION console.console_zone_insert(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"console","function":"console_zone_insert","sourceHash":"2fc23911a506f1ecc5c6fdd652bcec27f5150740b6778037145c41a3f2f720f1","storedDefinitionHash":"da796da5f85a7c88fcbd9642b91273ef93d17cd63116c2d6c496097d660ed1ef","algorithm":"sha256:norm-v1"}';


--
-- Name: console_zone_select_one(json); Type: FUNCTION; Schema: console; Owner: -
--

CREATE FUNCTION console.console_zone_select_one(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'console', 'public'
    AS $$
DECLARE
   result JSON;
BEGIN
   SELECT row_to_json(t) INTO result
   FROM (
       SELECT "id", "console_id", "zone_key", "zone_kind", "zone_name", "display_order", "is_required", "created_at", "updated_at", "is_active_row"
       FROM console_zone
       WHERE console_zone."id" = (p_data->>'id')::uuid
   ) t;
   RETURN result;
EXCEPTION
   WHEN OTHERS THEN
        RETURN json_build_object('status', 'error', 'message', SQLERRM);
END;
$$;


--
-- Name: FUNCTION console_zone_select_one(p_data json); Type: COMMENT; Schema: console; Owner: -
--

COMMENT ON FUNCTION console.console_zone_select_one(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"console","function":"console_zone_select_one","sourceHash":"945e03dab33465a8304f2f72bbba04ac14950ed2047cb3ab91b0c2f934269b32","storedDefinitionHash":"46b41493977e8578517ef0f57521b8ea79325ba57563ceeb52a8dcf73a0d1b87","algorithm":"sha256:norm-v1"}';


--
-- Name: console_zone_update(json); Type: FUNCTION; Schema: console; Owner: -
--

CREATE FUNCTION console.console_zone_update(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'console', 'public'
    AS $$
   DECLARE
       v_data JSON;
       v_count INT;
   BEGIN
       IF json_typeof(p_data) <> 'array' THEN
           v_data := json_build_array(p_data);
       ELSE
           v_data := p_data;
       END IF;

       SELECT json_array_length(v_data) INTO v_count;
       IF v_count > 10 THEN
           RETURN json_build_object('status', 'error', 'message', 'Maximum 10 rows allowed.');
       END IF;

       UPDATE console_zone
       SET console_id = x.console_id, zone_key = x.zone_key, zone_kind = x.zone_kind, zone_name = x.zone_name, display_order = x.display_order, is_required = x.is_required, created_at = x.created_at, updated_at = x.updated_at, is_active_row = x.is_active_row
       FROM json_to_recordset(v_data) AS x(id uuid, console_id uuid, zone_key varchar, zone_kind varchar, zone_name varchar, display_order int4, is_required bool, created_at timestamptz, updated_at timestamptz, is_active_row bool)
       WHERE console_zone.id = x.id;



       RETURN json_build_object('status', 'success', 'message', 'Record updated successfully');
   EXCEPTION
       WHEN OTHERS THEN
            RETURN json_build_object('status', 'error', 'message', SQLERRM);
   END;
   $$;


--
-- Name: FUNCTION console_zone_update(p_data json); Type: COMMENT; Schema: console; Owner: -
--

COMMENT ON FUNCTION console.console_zone_update(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"console","function":"console_zone_update","sourceHash":"a13419a18aca41e365106e242aa02e6f2f785e3566c76b48b2e86ca7493c2003","storedDefinitionHash":"e1232f90730843817ad05dbd94bf231ab2fc9e0d6b3d03bab2ba3d6e09e3251f","algorithm":"sha256:norm-v1"}';


--
-- Name: ea_application_delete(json); Type: FUNCTION; Schema: console; Owner: -
--

CREATE FUNCTION console.ea_application_delete(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'console', 'public'
    AS $$
   DECLARE
       v_data JSON;
   BEGIN
       -- Ensure the input is a JSON object
       IF json_typeof(p_data) <> 'object' THEN
           RETURN json_build_object('status', 'error', 'message', 'Input must be a JSON object.');
       END IF;

       UPDATE ea_application
       SET is_active_row = false
       WHERE ea_application.id = (p_data->>'id')::uuid;

       RETURN json_build_object('status', 'success', 'message', 'Record soft-deleted successfully');
   EXCEPTION
       WHEN OTHERS THEN
            RETURN json_build_object('status', 'error', 'message', SQLERRM);
   END;
   $$;


--
-- Name: FUNCTION ea_application_delete(p_data json); Type: COMMENT; Schema: console; Owner: -
--

COMMENT ON FUNCTION console.ea_application_delete(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"console","function":"ea_application_delete","sourceHash":"d5f8fdb186b13798a85248e1855820a1c4a5586d9b53da82bdf744168a406d34","storedDefinitionHash":"187cef39439d06a083957f9e00a9cffdb12dd63dd1543fe7c8fc37e7f3d2dcbb","algorithm":"sha256:norm-v1"}';


--
-- Name: ea_application_insert(json); Type: FUNCTION; Schema: console; Owner: -
--

CREATE FUNCTION console.ea_application_insert(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'console', 'public'
    AS $$
   DECLARE
       v_rows JSON;
       v_count INT;
   BEGIN
       -- Wrap input in an array if it's not already an array.
       IF json_typeof(p_data) <> 'array' THEN
           v_rows := json_build_array(p_data);
       ELSE
           v_rows := p_data;
       END IF;

       -- Check maximum number of rows.
       SELECT json_array_length(v_rows) INTO v_count;
       IF v_count > 1000 THEN
           RETURN json_build_object('status', 'error', 'message', 'Maximum 1000 rows allowed.');
       END IF;

       -- Perform set-based insert using json_to_recordset.
       INSERT INTO "ea_application" ("id", "application_key", "display_name", "description", "default_console_key", "created_at", "updated_at", "is_active_row")
       SELECT x."id", x."application_key", x."display_name", x."description", x."default_console_key", x."created_at", x."updated_at", x."is_active_row"
       FROM json_to_recordset(v_rows) AS x("id" uuid, "application_key" varchar, "display_name" varchar, "description" text, "default_console_key" varchar, "created_at" timestamptz, "updated_at" timestamptz, "is_active_row" bool);

       RETURN json_build_object('status', 'success', 'message', 'Rows inserted successfully');
   EXCEPTION
       WHEN OTHERS THEN
            RETURN json_build_object('status', 'error', 'message', SQLERRM);
   END;
   $$;


--
-- Name: FUNCTION ea_application_insert(p_data json); Type: COMMENT; Schema: console; Owner: -
--

COMMENT ON FUNCTION console.ea_application_insert(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"console","function":"ea_application_insert","sourceHash":"f259c3440cb744e255b5a08fdb5321c13b14420744999932313bcd3cd169d7ff","storedDefinitionHash":"bc70855eea82617a758c75574c88f4db849168127cdeb6ae7d19556eb4647f22","algorithm":"sha256:norm-v1"}';


--
-- Name: ea_application_select_one(json); Type: FUNCTION; Schema: console; Owner: -
--

CREATE FUNCTION console.ea_application_select_one(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'console', 'public'
    AS $$
DECLARE
   result JSON;
BEGIN
   SELECT row_to_json(t) INTO result
   FROM (
       SELECT "id", "application_key", "display_name", "description", "default_console_key", "created_at", "updated_at", "is_active_row"
       FROM ea_application
       WHERE ea_application."id" = (p_data->>'id')::uuid
   ) t;
   RETURN result;
EXCEPTION
   WHEN OTHERS THEN
        RETURN json_build_object('status', 'error', 'message', SQLERRM);
END;
$$;


--
-- Name: FUNCTION ea_application_select_one(p_data json); Type: COMMENT; Schema: console; Owner: -
--

COMMENT ON FUNCTION console.ea_application_select_one(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"console","function":"ea_application_select_one","sourceHash":"e71bb3249bd54ec5b57b0b288b3ef14fd0da2770778ff65144d8c9fa314c646e","storedDefinitionHash":"1fbd10f2f5bdc7c4c9be3c430aed4ff4034556f0ee7734c47ac7ffe8bf86b8a1","algorithm":"sha256:norm-v1"}';


--
-- Name: ea_application_update(json); Type: FUNCTION; Schema: console; Owner: -
--

CREATE FUNCTION console.ea_application_update(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'console', 'public'
    AS $$
   DECLARE
       v_data JSON;
       v_count INT;
   BEGIN
       IF json_typeof(p_data) <> 'array' THEN
           v_data := json_build_array(p_data);
       ELSE
           v_data := p_data;
       END IF;

       SELECT json_array_length(v_data) INTO v_count;
       IF v_count > 10 THEN
           RETURN json_build_object('status', 'error', 'message', 'Maximum 10 rows allowed.');
       END IF;

       UPDATE ea_application
       SET application_key = x.application_key, display_name = x.display_name, description = x.description, default_console_key = x.default_console_key, created_at = x.created_at, updated_at = x.updated_at, is_active_row = x.is_active_row
       FROM json_to_recordset(v_data) AS x(id uuid, application_key varchar, display_name varchar, description text, default_console_key varchar, created_at timestamptz, updated_at timestamptz, is_active_row bool)
       WHERE ea_application.id = x.id;



       RETURN json_build_object('status', 'success', 'message', 'Record updated successfully');
   EXCEPTION
       WHEN OTHERS THEN
            RETURN json_build_object('status', 'error', 'message', SQLERRM);
   END;
   $$;


--
-- Name: FUNCTION ea_application_update(p_data json); Type: COMMENT; Schema: console; Owner: -
--

COMMENT ON FUNCTION console.ea_application_update(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"console","function":"ea_application_update","sourceHash":"56a9e1ce2298b93e1a3cd6887d9ef267a0b900377618bd9d39b5c2b85bf20915","storedDefinitionHash":"37786c2f525243b4df7f176e0b554bd45ec2320e20a2876fda5920d90004adc0","algorithm":"sha256:norm-v1"}';


--
-- Name: wizard_delete(json); Type: FUNCTION; Schema: console; Owner: -
--

CREATE FUNCTION console.wizard_delete(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'console', 'public'
    AS $$
   DECLARE
       v_data JSON;
   BEGIN
       -- Ensure the input is a JSON object
       IF json_typeof(p_data) <> 'object' THEN
           RETURN json_build_object('status', 'error', 'message', 'Input must be a JSON object.');
       END IF;

       DELETE FROM wizard
       WHERE wizard.id = (p_data->>'id')::int4;

       RETURN json_build_object('status', 'success', 'message', 'Record deleted successfully');
   EXCEPTION
       WHEN OTHERS THEN
            RETURN json_build_object('status', 'error', 'message', SQLERRM);
   END;
   $$;


--
-- Name: FUNCTION wizard_delete(p_data json); Type: COMMENT; Schema: console; Owner: -
--

COMMENT ON FUNCTION console.wizard_delete(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"console","function":"wizard_delete","sourceHash":"e5318032186a1f13e993182cf5b9e43a668aa4edb131517f7454de6563723b77","storedDefinitionHash":"0d4478f0194bc721e541c51d1d7f06dfe555aa6260417b93e32b25da94fdbe46","algorithm":"sha256:norm-v1"}';


--
-- Name: wizard_insert(json); Type: FUNCTION; Schema: console; Owner: -
--

CREATE FUNCTION console.wizard_insert(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'console', 'public'
    AS $$
   DECLARE
       v_rows JSON;
       v_count INT;
   BEGIN
       -- Wrap input in an array if it's not already an array.
       IF json_typeof(p_data) <> 'array' THEN
           v_rows := json_build_array(p_data);
       ELSE
           v_rows := p_data;
       END IF;

       -- Check maximum number of rows.
       SELECT json_array_length(v_rows) INTO v_count;
       IF v_count > 1000 THEN
           RETURN json_build_object('status', 'error', 'message', 'Maximum 1000 rows allowed.');
       END IF;

       -- Perform set-based insert using json_to_recordset.
       INSERT INTO "wizard" ("id", "config", "created_by_id", "created_date", "last_updated_by_id", "last_updated_date", "template_id")
       SELECT x."id", x."config", x."created_by_id", x."created_date", x."last_updated_by_id", x."last_updated_date", x."template_id"
       FROM json_to_recordset(v_rows) AS x("id" int4, "config" json, "created_by_id" uuid, "created_date" timestamp, "last_updated_by_id" uuid, "last_updated_date" timestamp, "template_id" int4);

       RETURN json_build_object('status', 'success', 'message', 'Rows inserted successfully');
   EXCEPTION
       WHEN OTHERS THEN
            RETURN json_build_object('status', 'error', 'message', SQLERRM);
   END;
   $$;


--
-- Name: FUNCTION wizard_insert(p_data json); Type: COMMENT; Schema: console; Owner: -
--

COMMENT ON FUNCTION console.wizard_insert(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"console","function":"wizard_insert","sourceHash":"70a2cce61ba00ff2d05dae8ab1aa302ad124f5a1836663cad18947edfd1187ba","storedDefinitionHash":"bdbed5c2fcb9ff03a7d046d855e373dfbc233871bd0010867f5521e4da8c3439","algorithm":"sha256:norm-v1"}';


--
-- Name: wizard_select_one(json); Type: FUNCTION; Schema: console; Owner: -
--

CREATE FUNCTION console.wizard_select_one(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'console', 'public'
    AS $$
DECLARE
   result JSON;
BEGIN
   SELECT row_to_json(t) INTO result
   FROM (
       SELECT "id", "config", "created_by_id", "created_date", "last_updated_by_id", "last_updated_date", "template_id"
       FROM wizard
       WHERE wizard."id" = (p_data->>'id')::int4
   ) t;
   RETURN result;
EXCEPTION
   WHEN OTHERS THEN
        RETURN json_build_object('status', 'error', 'message', SQLERRM);
END;
$$;


--
-- Name: FUNCTION wizard_select_one(p_data json); Type: COMMENT; Schema: console; Owner: -
--

COMMENT ON FUNCTION console.wizard_select_one(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"console","function":"wizard_select_one","sourceHash":"5d710f4158224db27edd42d75119a83913c308ec27352c3f50dea5f585455572","storedDefinitionHash":"4d2f38f3ff9969ca82b1bae3272c30d94264ae05e1e74b24dba24c3dbe6d590b","algorithm":"sha256:norm-v1"}';


--
-- Name: wizard_update(json); Type: FUNCTION; Schema: console; Owner: -
--

CREATE FUNCTION console.wizard_update(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'console', 'public'
    AS $$
   DECLARE
       v_data JSON;
       v_count INT;
   BEGIN
       IF json_typeof(p_data) <> 'array' THEN
           v_data := json_build_array(p_data);
       ELSE
           v_data := p_data;
       END IF;

       SELECT json_array_length(v_data) INTO v_count;
       IF v_count > 10 THEN
           RETURN json_build_object('status', 'error', 'message', 'Maximum 10 rows allowed.');
       END IF;

       UPDATE wizard
       SET config = x.config, created_by_id = x.created_by_id, created_date = x.created_date, last_updated_by_id = x.last_updated_by_id, last_updated_date = x.last_updated_date, template_id = x.template_id
       FROM json_to_recordset(v_data) AS x(id int4, config json, created_by_id uuid, created_date timestamp, last_updated_by_id uuid, last_updated_date timestamp, template_id int4)
       WHERE wizard.id = x.id;



       RETURN json_build_object('status', 'success', 'message', 'Record updated successfully');
   EXCEPTION
       WHEN OTHERS THEN
            RETURN json_build_object('status', 'error', 'message', SQLERRM);
   END;
   $$;


--
-- Name: FUNCTION wizard_update(p_data json); Type: COMMENT; Schema: console; Owner: -
--

COMMENT ON FUNCTION console.wizard_update(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"console","function":"wizard_update","sourceHash":"11b91d4cf4d339c2bbf2cda32f0eff27df6508a8a9e3eeed635692645c37e3cc","storedDefinitionHash":"81b893a51be38af1812e9126eb4aea010342a3612ed2df4410060b43c6665678","algorithm":"sha256:norm-v1"}';


--
-- Name: zone_item_capability_requirement_delete(json); Type: FUNCTION; Schema: console; Owner: -
--

CREATE FUNCTION console.zone_item_capability_requirement_delete(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'console', 'public'
    AS $$
   DECLARE
       v_data JSON;
   BEGIN
       -- Ensure the input is a JSON object
       IF json_typeof(p_data) <> 'object' THEN
           RETURN json_build_object('status', 'error', 'message', 'Input must be a JSON object.');
       END IF;

       UPDATE zone_item_capability_requirement
       SET is_active_row = false
       WHERE zone_item_capability_requirement.id = (p_data->>'id')::uuid;

       RETURN json_build_object('status', 'success', 'message', 'Record soft-deleted successfully');
   EXCEPTION
       WHEN OTHERS THEN
            RETURN json_build_object('status', 'error', 'message', SQLERRM);
   END;
   $$;


--
-- Name: FUNCTION zone_item_capability_requirement_delete(p_data json); Type: COMMENT; Schema: console; Owner: -
--

COMMENT ON FUNCTION console.zone_item_capability_requirement_delete(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"console","function":"zone_item_capability_requirement_delete","sourceHash":"3f40a8c48b1c313c8f0e60559d899c5dc4fa063d8f716dfd95a2f887f9cc161e","storedDefinitionHash":"815e55810071107c5e58d16d2cd3018870ee5ef3f816e5334732f47bd1fd0b39","algorithm":"sha256:norm-v1"}';


--
-- Name: zone_item_capability_requirement_insert(json); Type: FUNCTION; Schema: console; Owner: -
--

CREATE FUNCTION console.zone_item_capability_requirement_insert(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'console', 'public'
    AS $$
   DECLARE
       v_rows JSON;
       v_count INT;
   BEGIN
       -- Wrap input in an array if it's not already an array.
       IF json_typeof(p_data) <> 'array' THEN
           v_rows := json_build_array(p_data);
       ELSE
           v_rows := p_data;
       END IF;

       -- Check maximum number of rows.
       SELECT json_array_length(v_rows) INTO v_count;
       IF v_count > 1000 THEN
           RETURN json_build_object('status', 'error', 'message', 'Maximum 1000 rows allowed.');
       END IF;

       -- Perform set-based insert using json_to_recordset.
       INSERT INTO "zone_item_capability_requirement" ("id", "zone_item_id", "capability_key", "requirement_kind", "authorization_effect", "is_required", "metadata", "created_at", "updated_at", "is_active_row")
       SELECT x."id", x."zone_item_id", x."capability_key", x."requirement_kind", x."authorization_effect", x."is_required", x."metadata", x."created_at", x."updated_at", x."is_active_row"
       FROM json_to_recordset(v_rows) AS x("id" uuid, "zone_item_id" uuid, "capability_key" varchar, "requirement_kind" varchar, "authorization_effect" varchar, "is_required" bool, "metadata" jsonb, "created_at" timestamptz, "updated_at" timestamptz, "is_active_row" bool);

       RETURN json_build_object('status', 'success', 'message', 'Rows inserted successfully');
   EXCEPTION
       WHEN OTHERS THEN
            RETURN json_build_object('status', 'error', 'message', SQLERRM);
   END;
   $$;


--
-- Name: FUNCTION zone_item_capability_requirement_insert(p_data json); Type: COMMENT; Schema: console; Owner: -
--

COMMENT ON FUNCTION console.zone_item_capability_requirement_insert(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"console","function":"zone_item_capability_requirement_insert","sourceHash":"b75905f1fd9cfa61fe1a17287d17bd2671a81530d1998bcde719de389d753207","storedDefinitionHash":"cdd8325c71ab2f06c678230b5dadb53bd1c8b4c9bb439e995f480a664b51c9c4","algorithm":"sha256:norm-v1"}';


--
-- Name: zone_item_capability_requirement_select_one(json); Type: FUNCTION; Schema: console; Owner: -
--

CREATE FUNCTION console.zone_item_capability_requirement_select_one(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'console', 'public'
    AS $$
DECLARE
   result JSON;
BEGIN
   SELECT row_to_json(t) INTO result
   FROM (
       SELECT "id", "zone_item_id", "capability_key", "requirement_kind", "authorization_effect", "is_required", "metadata", "created_at", "updated_at", "is_active_row"
       FROM zone_item_capability_requirement
       WHERE zone_item_capability_requirement."id" = (p_data->>'id')::uuid
   ) t;
   RETURN result;
EXCEPTION
   WHEN OTHERS THEN
        RETURN json_build_object('status', 'error', 'message', SQLERRM);
END;
$$;


--
-- Name: FUNCTION zone_item_capability_requirement_select_one(p_data json); Type: COMMENT; Schema: console; Owner: -
--

COMMENT ON FUNCTION console.zone_item_capability_requirement_select_one(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"console","function":"zone_item_capability_requirement_select_one","sourceHash":"48c2a144d3bef98abd26a390976e4eb2d0a022493c00e7ee6c1d96d43dd0a44b","storedDefinitionHash":"d81a8099073d195ffa0c2ca621650679cda9ce7b39dfe96e7f5570d4b4c8577b","algorithm":"sha256:norm-v1"}';


--
-- Name: zone_item_capability_requirement_update(json); Type: FUNCTION; Schema: console; Owner: -
--

CREATE FUNCTION console.zone_item_capability_requirement_update(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'console', 'public'
    AS $$
   DECLARE
       v_data JSON;
       v_count INT;
   BEGIN
       IF json_typeof(p_data) <> 'array' THEN
           v_data := json_build_array(p_data);
       ELSE
           v_data := p_data;
       END IF;

       SELECT json_array_length(v_data) INTO v_count;
       IF v_count > 10 THEN
           RETURN json_build_object('status', 'error', 'message', 'Maximum 10 rows allowed.');
       END IF;

       UPDATE zone_item_capability_requirement
       SET zone_item_id = x.zone_item_id, capability_key = x.capability_key, requirement_kind = x.requirement_kind, authorization_effect = x.authorization_effect, is_required = x.is_required, metadata = x.metadata, created_at = x.created_at, updated_at = x.updated_at, is_active_row = x.is_active_row
       FROM json_to_recordset(v_data) AS x(id uuid, zone_item_id uuid, capability_key varchar, requirement_kind varchar, authorization_effect varchar, is_required bool, metadata jsonb, created_at timestamptz, updated_at timestamptz, is_active_row bool)
       WHERE zone_item_capability_requirement.id = x.id;



       RETURN json_build_object('status', 'success', 'message', 'Record updated successfully');
   EXCEPTION
       WHEN OTHERS THEN
            RETURN json_build_object('status', 'error', 'message', SQLERRM);
   END;
   $$;


--
-- Name: FUNCTION zone_item_capability_requirement_update(p_data json); Type: COMMENT; Schema: console; Owner: -
--

COMMENT ON FUNCTION console.zone_item_capability_requirement_update(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"console","function":"zone_item_capability_requirement_update","sourceHash":"2ed95aa378b5f935d3478791478b0cb7af2501076e74b686a05e88ea8b404c78","storedDefinitionHash":"5f95269aab37e25cea2223b7351b08e4891e0bdbf3cad560a4f795d1a6a02400","algorithm":"sha256:norm-v1"}';


--
-- Name: zone_item_delete(json); Type: FUNCTION; Schema: console; Owner: -
--

CREATE FUNCTION console.zone_item_delete(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'console', 'public'
    AS $$
   DECLARE
       v_data JSON;
   BEGIN
       -- Ensure the input is a JSON object
       IF json_typeof(p_data) <> 'object' THEN
           RETURN json_build_object('status', 'error', 'message', 'Input must be a JSON object.');
       END IF;

       UPDATE zone_item
       SET is_active_row = false
       WHERE zone_item.id = (p_data->>'id')::uuid;

       RETURN json_build_object('status', 'success', 'message', 'Record soft-deleted successfully');
   EXCEPTION
       WHEN OTHERS THEN
            RETURN json_build_object('status', 'error', 'message', SQLERRM);
   END;
   $$;


--
-- Name: FUNCTION zone_item_delete(p_data json); Type: COMMENT; Schema: console; Owner: -
--

COMMENT ON FUNCTION console.zone_item_delete(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"console","function":"zone_item_delete","sourceHash":"4da028baffb4347676e24b3816870a767e11117dbc3689cec391c32a507e45f5","storedDefinitionHash":"11ef9c0505472ac140a3e9f0ba975b51b24f57cf46ddefdbadc13a00d4392a05","algorithm":"sha256:norm-v1"}';


--
-- Name: zone_item_insert(json); Type: FUNCTION; Schema: console; Owner: -
--

CREATE FUNCTION console.zone_item_insert(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'console', 'public'
    AS $$
   DECLARE
       v_rows JSON;
       v_count INT;
   BEGIN
       -- Wrap input in an array if it's not already an array.
       IF json_typeof(p_data) <> 'array' THEN
           v_rows := json_build_array(p_data);
       ELSE
           v_rows := p_data;
       END IF;

       -- Check maximum number of rows.
       SELECT json_array_length(v_rows) INTO v_count;
       IF v_count > 1000 THEN
           RETURN json_build_object('status', 'error', 'message', 'Maximum 1000 rows allowed.');
       END IF;

       -- Perform set-based insert using json_to_recordset.
       INSERT INTO "zone_item" ("id", "console_zone_id", "parent_zone_item_id", "route_id", "zone_item_key", "item_kind", "display_name", "description", "capability_key", "icon_key", "component_key", "template_type", "signal_key", "align", "display_order", "is_auth_protected", "onboarding_required", "layout_override", "metadata", "created_at", "updated_at", "is_active_row")
       SELECT x."id", x."console_zone_id", x."parent_zone_item_id", x."route_id", x."zone_item_key", x."item_kind", x."display_name", x."description", x."capability_key", x."icon_key", x."component_key", x."template_type", x."signal_key", x."align", x."display_order", x."is_auth_protected", x."onboarding_required", x."layout_override", x."metadata", x."created_at", x."updated_at", x."is_active_row"
       FROM json_to_recordset(v_rows) AS x("id" uuid, "console_zone_id" uuid, "parent_zone_item_id" uuid, "route_id" uuid, "zone_item_key" varchar, "item_kind" varchar, "display_name" varchar, "description" text, "capability_key" varchar, "icon_key" varchar, "component_key" varchar, "template_type" int4, "signal_key" varchar, "align" varchar, "display_order" int4, "is_auth_protected" bool, "onboarding_required" bool, "layout_override" jsonb, "metadata" jsonb, "created_at" timestamptz, "updated_at" timestamptz, "is_active_row" bool);

       RETURN json_build_object('status', 'success', 'message', 'Rows inserted successfully');
   EXCEPTION
       WHEN OTHERS THEN
            RETURN json_build_object('status', 'error', 'message', SQLERRM);
   END;
   $$;


--
-- Name: FUNCTION zone_item_insert(p_data json); Type: COMMENT; Schema: console; Owner: -
--

COMMENT ON FUNCTION console.zone_item_insert(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"console","function":"zone_item_insert","sourceHash":"e963c90addc3536ba57a7805aef39da01ea41a76b24aacede7440c953d6ce034","storedDefinitionHash":"923505cb55700287440c5f1d025c6c35d64686fd2d583ceb1dbc331463d34fc5","algorithm":"sha256:norm-v1"}';


--
-- Name: zone_item_select_one(json); Type: FUNCTION; Schema: console; Owner: -
--

CREATE FUNCTION console.zone_item_select_one(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'console', 'public'
    AS $$
DECLARE
   result JSON;
BEGIN
   SELECT row_to_json(t) INTO result
   FROM (
       SELECT "id", "console_zone_id", "parent_zone_item_id", "route_id", "zone_item_key", "item_kind", "display_name", "description", "capability_key", "icon_key", "component_key", "template_type", "signal_key", "align", "display_order", "is_auth_protected", "onboarding_required", "layout_override", "metadata", "created_at", "updated_at", "is_active_row"
       FROM zone_item
       WHERE zone_item."id" = (p_data->>'id')::uuid
   ) t;
   RETURN result;
EXCEPTION
   WHEN OTHERS THEN
        RETURN json_build_object('status', 'error', 'message', SQLERRM);
END;
$$;


--
-- Name: FUNCTION zone_item_select_one(p_data json); Type: COMMENT; Schema: console; Owner: -
--

COMMENT ON FUNCTION console.zone_item_select_one(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"console","function":"zone_item_select_one","sourceHash":"8d150142914ecc856dd2168c09a3a6f114050959735d112d59b23bd1949decb1","storedDefinitionHash":"546e3b23e40be903347339e737917ff1ba4e3c56edad7c9c9ef597519adc37ef","algorithm":"sha256:norm-v1"}';


--
-- Name: zone_item_update(json); Type: FUNCTION; Schema: console; Owner: -
--

CREATE FUNCTION console.zone_item_update(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'console', 'public'
    AS $$
   DECLARE
       v_data JSON;
       v_count INT;
   BEGIN
       IF json_typeof(p_data) <> 'array' THEN
           v_data := json_build_array(p_data);
       ELSE
           v_data := p_data;
       END IF;

       SELECT json_array_length(v_data) INTO v_count;
       IF v_count > 10 THEN
           RETURN json_build_object('status', 'error', 'message', 'Maximum 10 rows allowed.');
       END IF;

       UPDATE zone_item
       SET console_zone_id = x.console_zone_id, parent_zone_item_id = x.parent_zone_item_id, route_id = x.route_id, zone_item_key = x.zone_item_key, item_kind = x.item_kind, display_name = x.display_name, description = x.description, capability_key = x.capability_key, icon_key = x.icon_key, component_key = x.component_key, template_type = x.template_type, signal_key = x.signal_key, align = x.align, display_order = x.display_order, is_auth_protected = x.is_auth_protected, onboarding_required = x.onboarding_required, layout_override = x.layout_override, metadata = x.metadata, created_at = x.created_at, updated_at = x.updated_at, is_active_row = x.is_active_row
       FROM json_to_recordset(v_data) AS x(id uuid, console_zone_id uuid, parent_zone_item_id uuid, route_id uuid, zone_item_key varchar, item_kind varchar, display_name varchar, description text, capability_key varchar, icon_key varchar, component_key varchar, template_type int4, signal_key varchar, align varchar, display_order int4, is_auth_protected bool, onboarding_required bool, layout_override jsonb, metadata jsonb, created_at timestamptz, updated_at timestamptz, is_active_row bool)
       WHERE zone_item.id = x.id;



       RETURN json_build_object('status', 'success', 'message', 'Record updated successfully');
   EXCEPTION
       WHEN OTHERS THEN
            RETURN json_build_object('status', 'error', 'message', SQLERRM);
   END;
   $$;


--
-- Name: FUNCTION zone_item_update(p_data json); Type: COMMENT; Schema: console; Owner: -
--

COMMENT ON FUNCTION console.zone_item_update(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"console","function":"zone_item_update","sourceHash":"df2c27d7a4e8e0aa142df386235b4a153f3c4058c15a4c3f520efdede029780c","storedDefinitionHash":"9d8a1182d908cbe4758cba7f07963e78105955d6597b835d710203fd68868c38","algorithm":"sha256:norm-v1"}';


--
-- Name: everyarrow_reset_log_delete(json); Type: FUNCTION; Schema: event_manager; Owner: -
--

CREATE FUNCTION event_manager.everyarrow_reset_log_delete(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'event_manager', 'public'
    AS $$
   DECLARE
       v_data JSON;
   BEGIN
       -- Ensure the input is a JSON object
       IF json_typeof(p_data) <> 'object' THEN
           RETURN json_build_object('status', 'error', 'message', 'Input must be a JSON object.');
       END IF;

       DELETE FROM everyarrow_reset_log
       WHERE everyarrow_reset_log.id = (p_data->>'id')::int8;

       RETURN json_build_object('status', 'success', 'message', 'Record deleted successfully');
   EXCEPTION
       WHEN OTHERS THEN
            RETURN json_build_object('status', 'error', 'message', SQLERRM);
   END;
   $$;


--
-- Name: FUNCTION everyarrow_reset_log_delete(p_data json); Type: COMMENT; Schema: event_manager; Owner: -
--

COMMENT ON FUNCTION event_manager.everyarrow_reset_log_delete(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"event_manager","function":"everyarrow_reset_log_delete","sourceHash":"bc692941b043b676943f41f0f6421ae79f1f6b6f0bcdd3efd1069bc3d86d1654","storedDefinitionHash":"5df66fda1e06c85f29e7bc5f107188fb4ab22681e18e94a735dd9347110e6f1e","algorithm":"sha256:norm-v1"}';


--
-- Name: everyarrow_reset_log_insert(json); Type: FUNCTION; Schema: event_manager; Owner: -
--

CREATE FUNCTION event_manager.everyarrow_reset_log_insert(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'event_manager', 'public'
    AS $$
   DECLARE
       v_rows JSON;
       v_count INT;
   BEGIN
       -- Wrap input in an array if it's not already an array.
       IF json_typeof(p_data) <> 'array' THEN
           v_rows := json_build_array(p_data);
       ELSE
           v_rows := p_data;
       END IF;

       -- Check maximum number of rows.
       SELECT json_array_length(v_rows) INTO v_count;
       IF v_count > 1000 THEN
           RETURN json_build_object('status', 'error', 'message', 'Maximum 1000 rows allowed.');
       END IF;

       -- Perform set-based insert using json_to_recordset.
       INSERT INTO "everyarrow_reset_log" ("reset_at", "reset_database", "confirmation_marker")
       SELECT COALESCE(x."reset_at", (now())::timestamptz), COALESCE(x."reset_database", (current_database())::text), x."confirmation_marker"
       FROM json_to_recordset(v_rows) AS x("reset_at" timestamptz, "reset_database" text, "confirmation_marker" text);

       RETURN json_build_object('status', 'success', 'message', 'Rows inserted successfully');
   EXCEPTION
       WHEN OTHERS THEN
            RETURN json_build_object('status', 'error', 'message', SQLERRM);
   END;
   $$;


--
-- Name: FUNCTION everyarrow_reset_log_insert(p_data json); Type: COMMENT; Schema: event_manager; Owner: -
--

COMMENT ON FUNCTION event_manager.everyarrow_reset_log_insert(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"event_manager","function":"everyarrow_reset_log_insert","sourceHash":"ebd0663040a6e7afdf9d8e1fcf7f8ff9ca5c306fae5241df1230610eee37398f","storedDefinitionHash":"56bd147cc41bf5f72e845b50bc2830f6e0cc8eb039e776e1fe9ca796843a1270","algorithm":"sha256:norm-v1"}';


--
-- Name: everyarrow_reset_log_select_one(json); Type: FUNCTION; Schema: event_manager; Owner: -
--

CREATE FUNCTION event_manager.everyarrow_reset_log_select_one(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'event_manager', 'public'
    AS $$
DECLARE
   result JSON;
BEGIN
   SELECT row_to_json(t) INTO result
   FROM (
       SELECT "id", "reset_at", "reset_database", "confirmation_marker"
       FROM everyarrow_reset_log
       WHERE everyarrow_reset_log."id" = (p_data->>'id')::int8
   ) t;
   RETURN result;
EXCEPTION
   WHEN OTHERS THEN
        RETURN json_build_object('status', 'error', 'message', SQLERRM);
END;
$$;


--
-- Name: FUNCTION everyarrow_reset_log_select_one(p_data json); Type: COMMENT; Schema: event_manager; Owner: -
--

COMMENT ON FUNCTION event_manager.everyarrow_reset_log_select_one(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"event_manager","function":"everyarrow_reset_log_select_one","sourceHash":"ffa23124138318e1f3b68a15b1b27a18f71131610dfea0e4865946ec6470b807","storedDefinitionHash":"214e127072b33e2d87042ab601bf0cf44e2128036138c6be16bb472027e46658","algorithm":"sha256:norm-v1"}';


--
-- Name: everyarrow_reset_log_update(json); Type: FUNCTION; Schema: event_manager; Owner: -
--

CREATE FUNCTION event_manager.everyarrow_reset_log_update(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'event_manager', 'public'
    AS $$
   DECLARE
       v_data JSON;
       v_count INT;
   BEGIN
       IF json_typeof(p_data) <> 'array' THEN
           v_data := json_build_array(p_data);
       ELSE
           v_data := p_data;
       END IF;

       SELECT json_array_length(v_data) INTO v_count;
       IF v_count > 10 THEN
           RETURN json_build_object('status', 'error', 'message', 'Maximum 10 rows allowed.');
       END IF;

       UPDATE everyarrow_reset_log
       SET reset_at = x.reset_at, reset_database = x.reset_database, confirmation_marker = x.confirmation_marker
       FROM json_to_recordset(v_data) AS x(id int8, reset_at timestamptz, reset_database text, confirmation_marker text)
       WHERE everyarrow_reset_log.id = x.id;



       RETURN json_build_object('status', 'success', 'message', 'Record updated successfully');
   EXCEPTION
       WHEN OTHERS THEN
            RETURN json_build_object('status', 'error', 'message', SQLERRM);
   END;
   $$;


--
-- Name: FUNCTION everyarrow_reset_log_update(p_data json); Type: COMMENT; Schema: event_manager; Owner: -
--

COMMENT ON FUNCTION event_manager.everyarrow_reset_log_update(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"event_manager","function":"everyarrow_reset_log_update","sourceHash":"59c9fbf7d57c3baf1154ca81b512013a569462a2ac61c4901e1da216095662bd","storedDefinitionHash":"88934810cfa810ddae992cbf678a05d3cc38f155b9049e23f2d2a6e4cf7e360a","algorithm":"sha256:norm-v1"}';


--
-- Name: inventory_known_tap_tables(bigint, text, text); Type: FUNCTION; Schema: event_manager; Owner: -
--

CREATE FUNCTION event_manager.inventory_known_tap_tables(p_run_id bigint, p_import_schema text, p_server_name text) RETURNS integer
    LANGUAGE plpgsql
    AS $$
DECLARE
    tap_table text;
    foreign_table_name text;
    imported_count integer := 0;
BEGIN
    FOREACH tap_table IN ARRAY ARRAY[
        'customer_server',
        'flyway_schema_history',
        'pipeline_metadata',
        'pipeline_metadata_dependency',
        'pipeline_metadata_group',
        'pipeline_metadata_group_mapping',
        'pipeline_metadata_group_notifications',
        'pipeline_metadata_group_schedule',
        'pipeline_metadata_status',
        'server_strategies',
        'supported_server_properties',
        'supported_servers'
    ]
    LOOP
        foreign_table_name := 'manual_' || tap_table;

        EXECUTE format(
            'CREATE FOREIGN TABLE %I.%I () SERVER %I OPTIONS (schema_name %L, table_name %L)',
            p_import_schema,
            foreign_table_name,
            p_server_name,
            'tap',
            tap_table
        );

        PERFORM event_manager.record_source_inventory_table(
            p_run_id,
            'everyarrow_development',
            'tap',
            tap_table,
            format('%I.%I', p_import_schema, foreign_table_name)::regclass
        );

        imported_count := imported_count + 1;
    END LOOP;

    RETURN imported_count;
END;
$$;


--
-- Name: model_delete(json); Type: FUNCTION; Schema: event_manager; Owner: -
--

CREATE FUNCTION event_manager.model_delete(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'event_manager', 'public'
    AS $$
   DECLARE
       v_data JSON;
   BEGIN
       -- Ensure the input is a JSON object
       IF json_typeof(p_data) <> 'object' THEN
           RETURN json_build_object('status', 'error', 'message', 'Input must be a JSON object.');
       END IF;

       UPDATE model
       SET is_active_row = false
       WHERE model.id = (p_data->>'id')::uuid;

       RETURN json_build_object('status', 'success', 'message', 'Record soft-deleted successfully');
   EXCEPTION
       WHEN OTHERS THEN
            RETURN json_build_object('status', 'error', 'message', SQLERRM);
   END;
   $$;


--
-- Name: FUNCTION model_delete(p_data json); Type: COMMENT; Schema: event_manager; Owner: -
--

COMMENT ON FUNCTION event_manager.model_delete(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"event_manager","function":"model_delete","sourceHash":"9b861c328423b90ffaea5bc57c01597abff72dd9fed624079e4bc3ba750530a2","storedDefinitionHash":"74347acbf8095f716a251cff87ed4b434b0b74b97eb831425652caa36e539a8e","algorithm":"sha256:norm-v1"}';


--
-- Name: model_insert(json); Type: FUNCTION; Schema: event_manager; Owner: -
--

CREATE FUNCTION event_manager.model_insert(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'event_manager', 'public'
    AS $$
   DECLARE
       v_rows JSON;
       v_count INT;
   BEGIN
       -- Wrap input in an array if it's not already an array.
       IF json_typeof(p_data) <> 'array' THEN
           v_rows := json_build_array(p_data);
       ELSE
           v_rows := p_data;
       END IF;

       -- Check maximum number of rows.
       SELECT json_array_length(v_rows) INTO v_count;
       IF v_count > 1000 THEN
           RETURN json_build_object('status', 'error', 'message', 'Maximum 1000 rows allowed.');
       END IF;

       -- Perform set-based insert using json_to_recordset.
       INSERT INTO "model" ("id", "customer_id", "customer_server_id", "name", "description", "dialect", "validation_status", "validation_error", "validated_at", "created_at", "updated_at", "is_active_row")
       SELECT COALESCE(x."id", (gen_random_uuid())::uuid), x."customer_id", x."customer_server_id", x."name", x."description", x."dialect", x."validation_status", x."validation_error", x."validated_at", COALESCE(x."created_at", (now())::timestamptz), COALESCE(x."updated_at", (now())::timestamptz), COALESCE(x."is_active_row", (true)::bool)
       FROM json_to_recordset(v_rows) AS x("id" uuid, "customer_id" uuid, "customer_server_id" int4, "name" text, "description" text, "dialect" text, "validation_status" text, "validation_error" text, "validated_at" timestamptz, "created_at" timestamptz, "updated_at" timestamptz, "is_active_row" bool);

       RETURN json_build_object('status', 'success', 'message', 'Rows inserted successfully');
   EXCEPTION
       WHEN OTHERS THEN
            RETURN json_build_object('status', 'error', 'message', SQLERRM);
   END;
   $$;


--
-- Name: FUNCTION model_insert(p_data json); Type: COMMENT; Schema: event_manager; Owner: -
--

COMMENT ON FUNCTION event_manager.model_insert(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"event_manager","function":"model_insert","sourceHash":"aa71ad3328af3409002c2733245fb5817aa9239214fcb8e31b6bfdc6c813969b","storedDefinitionHash":"bc76db1e06cee6ce02997dc15aabd990ea5b8e2d46d5d681103a4a2cb7d08c9b","algorithm":"sha256:norm-v1"}';


--
-- Name: model_select_one(json); Type: FUNCTION; Schema: event_manager; Owner: -
--

CREATE FUNCTION event_manager.model_select_one(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'event_manager', 'public'
    AS $$
DECLARE
   result JSON;
BEGIN
   SELECT row_to_json(t) INTO result
   FROM (
       SELECT "id", "customer_id", "customer_server_id", "name", "description", "dialect", "validation_status", "validation_error", "validated_at", "created_at", "updated_at", "is_active_row"
       FROM model
       WHERE model."id" = (p_data->>'id')::uuid
   ) t;
   RETURN result;
EXCEPTION
   WHEN OTHERS THEN
        RETURN json_build_object('status', 'error', 'message', SQLERRM);
END;
$$;


--
-- Name: FUNCTION model_select_one(p_data json); Type: COMMENT; Schema: event_manager; Owner: -
--

COMMENT ON FUNCTION event_manager.model_select_one(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"event_manager","function":"model_select_one","sourceHash":"81bc02c089720e2a76de5da023fa3607f24ab1e66dbbbeeccf7b349d9d754add","storedDefinitionHash":"16e321755692227e96b580b75aac2f6418d2c3f39dc14eb12f72faef98fe3403","algorithm":"sha256:norm-v1"}';


--
-- Name: model_update(json); Type: FUNCTION; Schema: event_manager; Owner: -
--

CREATE FUNCTION event_manager.model_update(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'event_manager', 'public'
    AS $$
   DECLARE
       v_data JSON;
       v_count INT;
   BEGIN
       IF json_typeof(p_data) <> 'array' THEN
           v_data := json_build_array(p_data);
       ELSE
           v_data := p_data;
       END IF;

       SELECT json_array_length(v_data) INTO v_count;
       IF v_count > 10 THEN
           RETURN json_build_object('status', 'error', 'message', 'Maximum 10 rows allowed.');
       END IF;

       UPDATE model
       SET customer_id = x.customer_id, customer_server_id = x.customer_server_id, name = x.name, description = x.description, dialect = x.dialect, validation_status = x.validation_status, validation_error = x.validation_error, validated_at = x.validated_at, created_at = x.created_at, updated_at = x.updated_at, is_active_row = x.is_active_row
       FROM json_to_recordset(v_data) AS x(id uuid, customer_id uuid, customer_server_id int4, name text, description text, dialect text, validation_status text, validation_error text, validated_at timestamptz, created_at timestamptz, updated_at timestamptz, is_active_row bool)
       WHERE model.id = x.id;



       RETURN json_build_object('status', 'success', 'message', 'Record updated successfully');
   EXCEPTION
       WHEN OTHERS THEN
            RETURN json_build_object('status', 'error', 'message', SQLERRM);
   END;
   $$;


--
-- Name: FUNCTION model_update(p_data json); Type: COMMENT; Schema: event_manager; Owner: -
--

COMMENT ON FUNCTION event_manager.model_update(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"event_manager","function":"model_update","sourceHash":"3b885b84dc877200f2c31564341b3e89c5b93ba8367745a1cb2059945710e88e","storedDefinitionHash":"6ee9c4790b44b219afed4af863ea1e0bcea583b543b9a670206c066dd1deba8e","algorithm":"sha256:norm-v1"}';


--
-- Name: model_version_delete(json); Type: FUNCTION; Schema: event_manager; Owner: -
--

CREATE FUNCTION event_manager.model_version_delete(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'event_manager', 'public'
    AS $$
   DECLARE
       v_data JSON;
   BEGIN
       -- Ensure the input is a JSON object
       IF json_typeof(p_data) <> 'object' THEN
           RETURN json_build_object('status', 'error', 'message', 'Input must be a JSON object.');
       END IF;

       UPDATE model_version
       SET is_active_row = false
       WHERE model_version.id = (p_data->>'id')::uuid;

       RETURN json_build_object('status', 'success', 'message', 'Record soft-deleted successfully');
   EXCEPTION
       WHEN OTHERS THEN
            RETURN json_build_object('status', 'error', 'message', SQLERRM);
   END;
   $$;


--
-- Name: FUNCTION model_version_delete(p_data json); Type: COMMENT; Schema: event_manager; Owner: -
--

COMMENT ON FUNCTION event_manager.model_version_delete(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"event_manager","function":"model_version_delete","sourceHash":"c8013818241393b5444128c55b8895b1325a0a952b4dc8556ee77624a8b3ce4f","storedDefinitionHash":"3b66e4b4cd1168b343a0e0d7448f002607ff2c76da47af481ea6865802dbf255","algorithm":"sha256:norm-v1"}';


--
-- Name: model_version_insert(json); Type: FUNCTION; Schema: event_manager; Owner: -
--

CREATE FUNCTION event_manager.model_version_insert(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'event_manager', 'public'
    AS $$
   DECLARE
       v_rows JSON;
       v_count INT;
   BEGIN
       -- Wrap input in an array if it's not already an array.
       IF json_typeof(p_data) <> 'array' THEN
           v_rows := json_build_array(p_data);
       ELSE
           v_rows := p_data;
       END IF;

       -- Check maximum number of rows.
       SELECT json_array_length(v_rows) INTO v_count;
       IF v_count > 1000 THEN
           RETURN json_build_object('status', 'error', 'message', 'Maximum 1000 rows allowed.');
       END IF;

       -- Perform set-based insert using json_to_recordset.
       INSERT INTO "model_version" ("id", "model_id", "version_number", "ddl_text", "field_metadata", "model_definition", "created_at", "updated_at", "is_active_row")
       SELECT COALESCE(x."id", (gen_random_uuid())::uuid), x."model_id", x."version_number", x."ddl_text", x."field_metadata", x."model_definition", COALESCE(x."created_at", (now())::timestamptz), COALESCE(x."updated_at", (now())::timestamptz), COALESCE(x."is_active_row", (true)::bool)
       FROM json_to_recordset(v_rows) AS x("id" uuid, "model_id" uuid, "version_number" int4, "ddl_text" text, "field_metadata" jsonb, "model_definition" jsonb, "created_at" timestamptz, "updated_at" timestamptz, "is_active_row" bool);

       RETURN json_build_object('status', 'success', 'message', 'Rows inserted successfully');
   EXCEPTION
       WHEN OTHERS THEN
            RETURN json_build_object('status', 'error', 'message', SQLERRM);
   END;
   $$;


--
-- Name: FUNCTION model_version_insert(p_data json); Type: COMMENT; Schema: event_manager; Owner: -
--

COMMENT ON FUNCTION event_manager.model_version_insert(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"event_manager","function":"model_version_insert","sourceHash":"f812c74836c3098c8104dae779e64e3550503d259c4d97457e4f21c1962a1e67","storedDefinitionHash":"787a75b0de160a7ed96a846b79d391669e2bac750d6397c2987a1bd20b567ab9","algorithm":"sha256:norm-v1"}';


--
-- Name: model_version_select_by_model_id(json); Type: FUNCTION; Schema: event_manager; Owner: -
--

CREATE FUNCTION event_manager.model_version_select_by_model_id(params json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'event_manager', 'public'
    AS $$
DECLARE
   result JSON;
BEGIN
   SELECT json_agg(row_to_json(t)) INTO result
   FROM (
       SELECT "id", "model_id", "version_number", "ddl_text", "field_metadata", "model_definition", "created_at", "updated_at", "is_active_row"
       FROM model_version
       WHERE model_version."model_id" = (params->>'model_id')::uuid AND model_version."is_active_row" = true
   ) t;
   RETURN result;
EXCEPTION
   WHEN OTHERS THEN
        RETURN json_build_object('status','error','message',SQLERRM);
END;
$$;


--
-- Name: FUNCTION model_version_select_by_model_id(params json); Type: COMMENT; Schema: event_manager; Owner: -
--

COMMENT ON FUNCTION event_manager.model_version_select_by_model_id(params json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"event_manager","function":"model_version_select_by_model_id","sourceHash":"e66354b48f839e8f93c001ce0a3757704b1f7c08363cbcbb5004e0d14923fc74","storedDefinitionHash":"bfec39bcdbcb21996c2a837710df159e98bf97b1ed67be7e4bd4f8614c077dda","algorithm":"sha256:norm-v1"}';


--
-- Name: model_version_select_one(json); Type: FUNCTION; Schema: event_manager; Owner: -
--

CREATE FUNCTION event_manager.model_version_select_one(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'event_manager', 'public'
    AS $$
DECLARE
   result JSON;
BEGIN
   SELECT row_to_json(t) INTO result
   FROM (
       SELECT "id", "model_id", "version_number", "ddl_text", "field_metadata", "model_definition", "created_at", "updated_at", "is_active_row"
       FROM model_version
       WHERE model_version."id" = (p_data->>'id')::uuid
   ) t;
   RETURN result;
EXCEPTION
   WHEN OTHERS THEN
        RETURN json_build_object('status', 'error', 'message', SQLERRM);
END;
$$;


--
-- Name: FUNCTION model_version_select_one(p_data json); Type: COMMENT; Schema: event_manager; Owner: -
--

COMMENT ON FUNCTION event_manager.model_version_select_one(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"event_manager","function":"model_version_select_one","sourceHash":"99c271ead551cdfd6457a8d9de1e82851425ef9cb4638322992f268b97d4adf6","storedDefinitionHash":"02d97855b4d1018c596f1e4c450122a0e3a4f1c33ec387ace1aa23454fca6982","algorithm":"sha256:norm-v1"}';


--
-- Name: model_version_update(json); Type: FUNCTION; Schema: event_manager; Owner: -
--

CREATE FUNCTION event_manager.model_version_update(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'event_manager', 'public'
    AS $$
   DECLARE
       v_data JSON;
       v_count INT;
   BEGIN
       IF json_typeof(p_data) <> 'array' THEN
           v_data := json_build_array(p_data);
       ELSE
           v_data := p_data;
       END IF;

       SELECT json_array_length(v_data) INTO v_count;
       IF v_count > 10 THEN
           RETURN json_build_object('status', 'error', 'message', 'Maximum 10 rows allowed.');
       END IF;

       UPDATE model_version
       SET model_id = x.model_id, version_number = x.version_number, ddl_text = x.ddl_text, field_metadata = x.field_metadata, model_definition = x.model_definition, created_at = x.created_at, updated_at = x.updated_at, is_active_row = x.is_active_row
       FROM json_to_recordset(v_data) AS x(id uuid, model_id uuid, version_number int4, ddl_text text, field_metadata jsonb, model_definition jsonb, created_at timestamptz, updated_at timestamptz, is_active_row bool)
       WHERE model_version.id = x.id;



       RETURN json_build_object('status', 'success', 'message', 'Record updated successfully');
   EXCEPTION
       WHEN OTHERS THEN
            RETURN json_build_object('status', 'error', 'message', SQLERRM);
   END;
   $$;


--
-- Name: FUNCTION model_version_update(p_data json); Type: COMMENT; Schema: event_manager; Owner: -
--

COMMENT ON FUNCTION event_manager.model_version_update(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"event_manager","function":"model_version_update","sourceHash":"43fddd825113a59f4ca2a85e4c23bc16f6da5faabec5539df55d24d637fd4020","storedDefinitionHash":"5ef571b5c23bf3c466a0200223d07531c186801ba9745ba6b9af734824d0a1ce","algorithm":"sha256:norm-v1"}';


--
-- Name: mvp_assert_inventory_ready(); Type: FUNCTION; Schema: event_manager; Owner: -
--

CREATE FUNCTION event_manager.mvp_assert_inventory_ready() RETURNS void
    LANGUAGE plpgsql
    AS $$
DECLARE
    open_count integer;
    open_detail text;
    missing_schema_count integer;
    missing_schema_detail text;
BEGIN
    IF to_regclass('event_manager.source_inventory_current') IS NULL THEN
        RAISE EXCEPTION 'Cannot populate: event_manager.source_inventory_current does not exist.'
            USING HINT = 'Run unified-console-source-inventory.local.sql first.';
    END IF;

    SELECT count(*)::integer,
           string_agg(
               format(
                   '%s.%s.%s -> %s',
                   source_database,
                   source_schema,
                   source_table,
                   suggested_decision
               ),
               chr(10)
               ORDER BY source_database, source_schema, source_table
           )
    INTO open_count, open_detail
    FROM event_manager.source_inventory_current
    WHERE suggested_decision IN (
        'count_failed',
        'question_empty',
        'review',
        'review_security_contract'
    );

    IF open_count > 0 THEN
        RAISE EXCEPTION 'Cannot populate: % source table decision(s) are still open.', open_count
            USING DETAIL = open_detail,
                  HINT = 'Run the latest unified-console-source-inventory-decision-updates.sql, then review any remaining open decisions.';
    END IF;

    IF to_regclass('event_manager.source_inventory_current_schema') IS NULL THEN
        RAISE EXCEPTION 'Cannot populate: event_manager.source_inventory_current_schema does not exist.'
            USING HINT = 'Run unified-console-source-inventory.local.sql first.';
    END IF;

    SELECT count(*)::integer,
           string_agg(
               format('%s.%s -> %s', source_database, source_schema, error_message),
               chr(10)
               ORDER BY source_database, source_schema
           )
    INTO missing_schema_count, missing_schema_detail
    FROM event_manager.source_inventory_current_schema
    WHERE import_status = 'import_failed'
      AND NOT (
          source_database = 'everyarrow_development'
          AND source_schema = 'model'
      );

    IF missing_schema_count > 0 THEN
        RAISE EXCEPTION 'Cannot populate: % required source schema import(s) failed.', missing_schema_count
            USING DETAIL = missing_schema_detail,
                  HINT = 'Fix inventory imports before populating the EveryArrow MVP.';
    END IF;
END;
$$;


--
-- Name: mvp_copy_all_foreign_tables(text, text); Type: FUNCTION; Schema: event_manager; Owner: -
--

CREATE FUNCTION event_manager.mvp_copy_all_foreign_tables(p_source_schema text, p_target_schema text) RETURNS void
    LANGUAGE plpgsql
    AS $$
DECLARE
    table_row record;
BEGIN
    FOR table_row IN
        SELECT class.relname AS table_name
        FROM pg_class AS class
        JOIN pg_namespace AS namespace
          ON namespace.oid = class.relnamespace
        WHERE namespace.nspname = p_source_schema
          AND class.relkind = 'f'
        ORDER BY class.relname
    LOOP
        PERFORM event_manager.mvp_copy_table(
            p_source_schema,
            table_row.table_name,
            p_target_schema,
            table_row.table_name
        );
    END LOOP;
END;
$$;


--
-- Name: mvp_copy_selected_tables(text, text, text[]); Type: FUNCTION; Schema: event_manager; Owner: -
--

CREATE FUNCTION event_manager.mvp_copy_selected_tables(p_source_schema text, p_target_schema text, p_tables text[]) RETURNS void
    LANGUAGE plpgsql
    AS $$
DECLARE
    table_name text;
BEGIN
    FOREACH table_name IN ARRAY p_tables
    LOOP
        PERFORM event_manager.mvp_copy_table(
            p_source_schema,
            table_name,
            p_target_schema,
            table_name
        );
    END LOOP;
END;
$$;


--
-- Name: mvp_copy_table(text, text, text, text); Type: FUNCTION; Schema: event_manager; Owner: -
--

CREATE FUNCTION event_manager.mvp_copy_table(p_source_schema text, p_source_table text, p_target_schema text, p_target_table text) RETURNS void
    LANGUAGE plpgsql
    AS $$
DECLARE
    source_relation regclass;
BEGIN
    source_relation := to_regclass(format('%I.%I', p_source_schema, p_source_table));
    IF source_relation IS NULL THEN
        RAISE EXCEPTION 'Missing source table %.%', p_source_schema, p_source_table;
    END IF;

    EXECUTE format('DROP TABLE IF EXISTS %I.%I CASCADE', p_target_schema, p_target_table);
    EXECUTE format(
        'CREATE TABLE %I.%I AS SELECT * FROM %s',
        p_target_schema,
        p_target_table,
        source_relation
    );
END;
$$;


--
-- Name: mvp_population_log_delete(json); Type: FUNCTION; Schema: event_manager; Owner: -
--

CREATE FUNCTION event_manager.mvp_population_log_delete(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'event_manager', 'public'
    AS $$
   DECLARE
       v_data JSON;
   BEGIN
       -- Ensure the input is a JSON object
       IF json_typeof(p_data) <> 'object' THEN
           RETURN json_build_object('status', 'error', 'message', 'Input must be a JSON object.');
       END IF;

       DELETE FROM mvp_population_log
       WHERE mvp_population_log.id = (p_data->>'id')::int8;

       RETURN json_build_object('status', 'success', 'message', 'Record deleted successfully');
   EXCEPTION
       WHEN OTHERS THEN
            RETURN json_build_object('status', 'error', 'message', SQLERRM);
   END;
   $$;


--
-- Name: FUNCTION mvp_population_log_delete(p_data json); Type: COMMENT; Schema: event_manager; Owner: -
--

COMMENT ON FUNCTION event_manager.mvp_population_log_delete(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"event_manager","function":"mvp_population_log_delete","sourceHash":"e9dc3d7d211a848fd22d3ead62a8ebb137f34b23639bdb0d06581c4a6dcc2129","storedDefinitionHash":"b48d8335bdb55799dee24f704c7447b86a44547b812dbc9e22573a0d2006c7fa","algorithm":"sha256:norm-v1"}';


--
-- Name: mvp_population_log_insert(json); Type: FUNCTION; Schema: event_manager; Owner: -
--

CREATE FUNCTION event_manager.mvp_population_log_insert(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'event_manager', 'public'
    AS $$
   DECLARE
       v_rows JSON;
       v_count INT;
   BEGIN
       -- Wrap input in an array if it's not already an array.
       IF json_typeof(p_data) <> 'array' THEN
           v_rows := json_build_array(p_data);
       ELSE
           v_rows := p_data;
       END IF;

       -- Check maximum number of rows.
       SELECT json_array_length(v_rows) INTO v_count;
       IF v_count > 1000 THEN
           RETURN json_build_object('status', 'error', 'message', 'Maximum 1000 rows allowed.');
       END IF;

       -- Perform set-based insert using json_to_recordset.
       INSERT INTO "mvp_population_log" ("populated_at", "population_key", "status", "notes")
       SELECT COALESCE(x."populated_at", (now())::timestamptz), x."population_key", x."status", x."notes"
       FROM json_to_recordset(v_rows) AS x("populated_at" timestamptz, "population_key" text, "status" text, "notes" text);

       RETURN json_build_object('status', 'success', 'message', 'Rows inserted successfully');
   EXCEPTION
       WHEN OTHERS THEN
            RETURN json_build_object('status', 'error', 'message', SQLERRM);
   END;
   $$;


--
-- Name: FUNCTION mvp_population_log_insert(p_data json); Type: COMMENT; Schema: event_manager; Owner: -
--

COMMENT ON FUNCTION event_manager.mvp_population_log_insert(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"event_manager","function":"mvp_population_log_insert","sourceHash":"cffee40d2313cc3252488bebb2a2be0229a1039c5c54bacf325544a096d14e70","storedDefinitionHash":"09f29d33814a985f477c3ebc64df2b3ed422f08261d377adbff5200b6db6eb41","algorithm":"sha256:norm-v1"}';


--
-- Name: mvp_population_log_select_one(json); Type: FUNCTION; Schema: event_manager; Owner: -
--

CREATE FUNCTION event_manager.mvp_population_log_select_one(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'event_manager', 'public'
    AS $$
DECLARE
   result JSON;
BEGIN
   SELECT row_to_json(t) INTO result
   FROM (
       SELECT "id", "populated_at", "population_key", "status", "notes"
       FROM mvp_population_log
       WHERE mvp_population_log."id" = (p_data->>'id')::int8
   ) t;
   RETURN result;
EXCEPTION
   WHEN OTHERS THEN
        RETURN json_build_object('status', 'error', 'message', SQLERRM);
END;
$$;


--
-- Name: FUNCTION mvp_population_log_select_one(p_data json); Type: COMMENT; Schema: event_manager; Owner: -
--

COMMENT ON FUNCTION event_manager.mvp_population_log_select_one(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"event_manager","function":"mvp_population_log_select_one","sourceHash":"28d620a829414f4a3c28eda112f2ff4e7a2a773266ab6eaedb399b1f9f08951e","storedDefinitionHash":"29107028058b9989ced23cfa008256bb6c8079d91f70a0b34449bc90bdc01b6d","algorithm":"sha256:norm-v1"}';


--
-- Name: mvp_population_log_update(json); Type: FUNCTION; Schema: event_manager; Owner: -
--

CREATE FUNCTION event_manager.mvp_population_log_update(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'event_manager', 'public'
    AS $$
   DECLARE
       v_data JSON;
       v_count INT;
   BEGIN
       IF json_typeof(p_data) <> 'array' THEN
           v_data := json_build_array(p_data);
       ELSE
           v_data := p_data;
       END IF;

       SELECT json_array_length(v_data) INTO v_count;
       IF v_count > 10 THEN
           RETURN json_build_object('status', 'error', 'message', 'Maximum 10 rows allowed.');
       END IF;

       UPDATE mvp_population_log
       SET populated_at = x.populated_at, population_key = x.population_key, status = x.status, notes = x.notes
       FROM json_to_recordset(v_data) AS x(id int8, populated_at timestamptz, population_key text, status text, notes text)
       WHERE mvp_population_log.id = x.id;



       RETURN json_build_object('status', 'success', 'message', 'Record updated successfully');
   EXCEPTION
       WHEN OTHERS THEN
            RETURN json_build_object('status', 'error', 'message', SQLERRM);
   END;
   $$;


--
-- Name: FUNCTION mvp_population_log_update(p_data json); Type: COMMENT; Schema: event_manager; Owner: -
--

COMMENT ON FUNCTION event_manager.mvp_population_log_update(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"event_manager","function":"mvp_population_log_update","sourceHash":"e074d947d8a6c30856726519f3e7a3f7afbdfa78517de225a6df2d84c3aa0712","storedDefinitionHash":"58f3aedee7101c4be2865022c90b31d12068320ba58720a14e41543633080f58","algorithm":"sha256:norm-v1"}';


--
-- Name: project_artifact_delete(json); Type: FUNCTION; Schema: event_manager; Owner: -
--

CREATE FUNCTION event_manager.project_artifact_delete(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'event_manager', 'public'
    AS $$
   DECLARE
       v_data JSON;
   BEGIN
       -- Ensure the input is a JSON object
       IF json_typeof(p_data) <> 'object' THEN
           RETURN json_build_object('status', 'error', 'message', 'Input must be a JSON object.');
       END IF;

       DELETE FROM project_artifact
       WHERE project_artifact.id = (p_data->>'id')::uuid;

       RETURN json_build_object('status', 'success', 'message', 'Record deleted successfully');
   EXCEPTION
       WHEN OTHERS THEN
            RETURN json_build_object('status', 'error', 'message', SQLERRM);
   END;
   $$;


--
-- Name: FUNCTION project_artifact_delete(p_data json); Type: COMMENT; Schema: event_manager; Owner: -
--

COMMENT ON FUNCTION event_manager.project_artifact_delete(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"event_manager","function":"project_artifact_delete","sourceHash":"3eb242f98d182393762a6cf608c83aec0e476668b2b9cf00ce5966a54d467749","storedDefinitionHash":"858709035ff0baf14fce46326466142fbbe778ae9a162595d890818a53b001d9","algorithm":"sha256:norm-v1"}';


--
-- Name: project_artifact_insert(json); Type: FUNCTION; Schema: event_manager; Owner: -
--

CREATE FUNCTION event_manager.project_artifact_insert(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'event_manager', 'public'
    AS $$
   DECLARE
       v_rows JSON;
       v_count INT;
   BEGIN
       -- Wrap input in an array if it's not already an array.
       IF json_typeof(p_data) <> 'array' THEN
           v_rows := json_build_array(p_data);
       ELSE
           v_rows := p_data;
       END IF;

       -- Check maximum number of rows.
       SELECT json_array_length(v_rows) INTO v_count;
       IF v_count > 1000 THEN
           RETURN json_build_object('status', 'error', 'message', 'Maximum 1000 rows allowed.');
       END IF;

       -- Perform set-based insert using json_to_recordset.
       INSERT INTO "project_artifact" ("id", "project_id", "artifact_type", "content", "created_at", "updated_at")
       SELECT x."id", x."project_id", x."artifact_type", x."content", x."created_at", x."updated_at"
       FROM json_to_recordset(v_rows) AS x("id" uuid, "project_id" uuid, "artifact_type" text, "content" jsonb, "created_at" timestamptz, "updated_at" timestamptz);

       RETURN json_build_object('status', 'success', 'message', 'Rows inserted successfully');
   EXCEPTION
       WHEN OTHERS THEN
            RETURN json_build_object('status', 'error', 'message', SQLERRM);
   END;
   $$;


--
-- Name: FUNCTION project_artifact_insert(p_data json); Type: COMMENT; Schema: event_manager; Owner: -
--

COMMENT ON FUNCTION event_manager.project_artifact_insert(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"event_manager","function":"project_artifact_insert","sourceHash":"65ac53f3fcf3113be415088810f60c134ca677c73d7c65cdc532745ff31188a8","storedDefinitionHash":"c8f8397ac435102da3fcde8093591ebfd846defea9aff25abc18a6f80a5bbeda","algorithm":"sha256:norm-v1"}';


--
-- Name: project_artifact_select_one(json); Type: FUNCTION; Schema: event_manager; Owner: -
--

CREATE FUNCTION event_manager.project_artifact_select_one(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'event_manager', 'public'
    AS $$
DECLARE
   result JSON;
BEGIN
   SELECT row_to_json(t) INTO result
   FROM (
       SELECT "id", "project_id", "artifact_type", "content", "created_at", "updated_at"
       FROM project_artifact
       WHERE project_artifact."id" = (p_data->>'id')::uuid
   ) t;
   RETURN result;
EXCEPTION
   WHEN OTHERS THEN
        RETURN json_build_object('status', 'error', 'message', SQLERRM);
END;
$$;


--
-- Name: FUNCTION project_artifact_select_one(p_data json); Type: COMMENT; Schema: event_manager; Owner: -
--

COMMENT ON FUNCTION event_manager.project_artifact_select_one(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"event_manager","function":"project_artifact_select_one","sourceHash":"1b8a90f5b932be63e3c5f655d22eefc78fed70bd919862b440a1f13666e6bea6","storedDefinitionHash":"09b81d71fbc7515e8fcd4ad4fcc506b6834a1630e31618b80526af2baa9d64b8","algorithm":"sha256:norm-v1"}';


--
-- Name: project_artifact_update(json); Type: FUNCTION; Schema: event_manager; Owner: -
--

CREATE FUNCTION event_manager.project_artifact_update(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'event_manager', 'public'
    AS $$
   DECLARE
       v_data JSON;
       v_count INT;
   BEGIN
       IF json_typeof(p_data) <> 'array' THEN
           v_data := json_build_array(p_data);
       ELSE
           v_data := p_data;
       END IF;

       SELECT json_array_length(v_data) INTO v_count;
       IF v_count > 10 THEN
           RETURN json_build_object('status', 'error', 'message', 'Maximum 10 rows allowed.');
       END IF;

       UPDATE project_artifact
       SET project_id = x.project_id, artifact_type = x.artifact_type, content = x.content, created_at = x.created_at, updated_at = x.updated_at
       FROM json_to_recordset(v_data) AS x(id uuid, project_id uuid, artifact_type text, content jsonb, created_at timestamptz, updated_at timestamptz)
       WHERE project_artifact.id = x.id;



       RETURN json_build_object('status', 'success', 'message', 'Record updated successfully');
   EXCEPTION
       WHEN OTHERS THEN
            RETURN json_build_object('status', 'error', 'message', SQLERRM);
   END;
   $$;


--
-- Name: FUNCTION project_artifact_update(p_data json); Type: COMMENT; Schema: event_manager; Owner: -
--

COMMENT ON FUNCTION event_manager.project_artifact_update(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"event_manager","function":"project_artifact_update","sourceHash":"fb6c67d3fa1e173836b35a1d631a4b413f4404969a2db3233ad12e7db14f36e8","storedDefinitionHash":"933c90c89435538638a201fc3105d81ddedb994bfa1c538135f9eeb85a80bd4b","algorithm":"sha256:norm-v1"}';


--
-- Name: project_protect_default(); Type: FUNCTION; Schema: event_manager; Owner: -
--

CREATE FUNCTION event_manager.project_protect_default() RETURNS trigger
    LANGUAGE plpgsql
    AS $$
BEGIN
    IF OLD.is_default AND TG_OP = 'DELETE' THEN
        RAISE EXCEPTION 'The default project cannot be deleted.';
    END IF;
    IF OLD.is_default AND (
        NOT NEW.is_default
        OR NEW.status <> 'ACTIVE'
        OR NEW.archived_at IS NOT NULL
    ) THEN
        RAISE EXCEPTION 'The default project must remain active and cannot be archived.';
    END IF;
    RETURN NEW;
END;
$$;


--
-- Name: project_resolve_default(json); Type: FUNCTION; Schema: event_manager; Owner: -
--

CREATE FUNCTION event_manager.project_resolve_default(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'event_manager', 'public'
    AS $$
DECLARE
    v_customer_id uuid := NULLIF(p_data->>'customer_id', '')::uuid;
    v_project event_manager.project%ROWTYPE;
BEGIN
    IF json_typeof(p_data) <> 'object' THEN
        RETURN json_build_object('status', 'error', 'message', 'Input must be a JSON object.');
    END IF;
    IF v_customer_id IS NULL THEN
        RETURN json_build_object('status', 'error', 'message', 'customer_id is required');
    END IF;

    PERFORM pg_advisory_xact_lock(hashtextextended(v_customer_id::text, 59));

    SELECT p.* INTO v_project
    FROM event_manager.project p
    WHERE p.customer_id = v_customer_id AND p.is_default
    LIMIT 1;

    IF v_project.id IS NULL THEN
        INSERT INTO event_manager.project (
            customer_id, name, description, status, is_default,
            created_at, updated_at
        ) VALUES (
            v_customer_id, 'Default Project', 'Default EveryArrow workspace.',
            'ACTIVE', true, now(), now()
        ) RETURNING * INTO v_project;
    END IF;

    RETURN row_to_json(v_project);
EXCEPTION
    WHEN OTHERS THEN
        RETURN json_build_object('status', 'error', 'message', SQLERRM);
END;
$$;


COMMENT ON FUNCTION event_manager.project_resolve_default(p_data json) IS 'Idempotently resolves the single active default project for an authenticated customer.';


DROP TRIGGER IF EXISTS project_protect_default_trigger ON event_manager.project;
CREATE TRIGGER project_protect_default_trigger
    BEFORE UPDATE OR DELETE ON event_manager.project
    FOR EACH ROW
    EXECUTE FUNCTION event_manager.project_protect_default();


--
-- Name: project_archive(json); Type: FUNCTION; Schema: event_manager; Owner: -
--

CREATE FUNCTION event_manager.project_archive(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'event_manager', 'public'
    AS $$
DECLARE
    v_id uuid := NULLIF(p_data->>'id', '')::uuid;
    v_customer_id uuid := NULLIF(p_data->>'customer_id', '')::uuid;
    v_actor_id uuid := NULLIF(p_data->>'principal_id', '')::uuid;
    v_result json;
BEGIN
    IF EXISTS (
        SELECT 1 FROM event_manager.project p
        WHERE p.id = v_id AND p.customer_id = v_customer_id AND p.is_default
    ) THEN
        RETURN json_build_object('status', 'error', 'message', 'The default project cannot be archived.');
    END IF;

    UPDATE event_manager.project AS project_row
    SET status = 'ARCHIVED',
        archived_at = COALESCE(project_row.archived_at, now()),
        archived_by_principal_id = COALESCE(project_row.archived_by_principal_id, v_actor_id),
        updated_at = now()
    WHERE project_row.id = v_id
      AND project_row.customer_id = v_customer_id
    RETURNING row_to_json(project_row) INTO v_result;

    RETURN COALESCE(v_result, json_build_object('status', 'error', 'message', 'Project not found'));
EXCEPTION
    WHEN OTHERS THEN
        RETURN json_build_object('status', 'error', 'message', SQLERRM);
END;
$$;


COMMENT ON FUNCTION event_manager.project_archive(p_data json) IS 'Archives a customer-scoped non-default project without deleting dependent resources.';


--
-- Name: project_delete(json); Type: FUNCTION; Schema: event_manager; Owner: -
--

CREATE FUNCTION event_manager.project_delete(p_data json) RETURNS json
    LANGUAGE sql SECURITY DEFINER
    SET search_path TO 'event_manager', 'public'
    AS $$
    SELECT event_manager.project_archive(p_data);
$$;


--
-- Name: FUNCTION project_delete(p_data json); Type: COMMENT; Schema: event_manager; Owner: -
--

COMMENT ON FUNCTION event_manager.project_delete(p_data json) IS 'Compatibility alias that safely archives a platform project.';


--
-- Name: project_endpoint_delete(json); Type: FUNCTION; Schema: event_manager; Owner: -
--

CREATE FUNCTION event_manager.project_endpoint_delete(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'event_manager', 'public'
    AS $$
   DECLARE
       v_data JSON;
   BEGIN
       -- Ensure the input is a JSON object
       IF json_typeof(p_data) <> 'object' THEN
           RETURN json_build_object('status', 'error', 'message', 'Input must be a JSON object.');
       END IF;

       DELETE FROM project_endpoint
       WHERE project_endpoint.id = (p_data->>'id')::uuid;

       RETURN json_build_object('status', 'success', 'message', 'Record deleted successfully');
   EXCEPTION
       WHEN OTHERS THEN
            RETURN json_build_object('status', 'error', 'message', SQLERRM);
   END;
   $$;


--
-- Name: FUNCTION project_endpoint_delete(p_data json); Type: COMMENT; Schema: event_manager; Owner: -
--

COMMENT ON FUNCTION event_manager.project_endpoint_delete(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"event_manager","function":"project_endpoint_delete","sourceHash":"eb6aa918729d134575d7e7df60a53e579ee8019bb5b1642926cab2be3ee768af","storedDefinitionHash":"e24df1a481f493585af6548c1f4856d17b302dbf16c0d6c9bae3c60b2061b3c2","algorithm":"sha256:norm-v1"}';


--
-- Name: project_endpoint_insert(json); Type: FUNCTION; Schema: event_manager; Owner: -
--

CREATE FUNCTION event_manager.project_endpoint_insert(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'event_manager', 'public'
    AS $$
   DECLARE
       v_rows JSON;
       v_count INT;
   BEGIN
       -- Wrap input in an array if it's not already an array.
       IF json_typeof(p_data) <> 'array' THEN
           v_rows := json_build_array(p_data);
       ELSE
           v_rows := p_data;
       END IF;

       -- Check maximum number of rows.
       SELECT json_array_length(v_rows) INTO v_count;
       IF v_count > 1000 THEN
           RETURN json_build_object('status', 'error', 'message', 'Maximum 1000 rows allowed.');
       END IF;

       -- Perform set-based insert using json_to_recordset.
       INSERT INTO "project_endpoint" ("id", "project_id", "service_type", "http_method", "route_path", "db_function", "schema_name", "description", "created_at")
       SELECT x."id", x."project_id", x."service_type", x."http_method", x."route_path", x."db_function", x."schema_name", x."description", x."created_at"
       FROM json_to_recordset(v_rows) AS x("id" uuid, "project_id" uuid, "service_type" text, "http_method" text, "route_path" text, "db_function" text, "schema_name" text, "description" text, "created_at" timestamptz);

       RETURN json_build_object('status', 'success', 'message', 'Rows inserted successfully');
   EXCEPTION
       WHEN OTHERS THEN
            RETURN json_build_object('status', 'error', 'message', SQLERRM);
   END;
   $$;


--
-- Name: FUNCTION project_endpoint_insert(p_data json); Type: COMMENT; Schema: event_manager; Owner: -
--

COMMENT ON FUNCTION event_manager.project_endpoint_insert(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"event_manager","function":"project_endpoint_insert","sourceHash":"b333b2c05b57543260aa2a3ff13a8e643277161b7c7c9ceabb6bc2889ee6318a","storedDefinitionHash":"ad58c1d4062fb962507f0dada3f6acc3ef3447fe6180eeda0414945b0f6c4099","algorithm":"sha256:norm-v1"}';


--
-- Name: project_endpoint_select_one(json); Type: FUNCTION; Schema: event_manager; Owner: -
--

CREATE FUNCTION event_manager.project_endpoint_select_one(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'event_manager', 'public'
    AS $$
DECLARE
   result JSON;
BEGIN
   SELECT row_to_json(t) INTO result
   FROM (
       SELECT "id", "project_id", "service_type", "http_method", "route_path", "db_function", "schema_name", "description", "created_at"
       FROM project_endpoint
       WHERE project_endpoint."id" = (p_data->>'id')::uuid
   ) t;
   RETURN result;
EXCEPTION
   WHEN OTHERS THEN
        RETURN json_build_object('status', 'error', 'message', SQLERRM);
END;
$$;


--
-- Name: FUNCTION project_endpoint_select_one(p_data json); Type: COMMENT; Schema: event_manager; Owner: -
--

COMMENT ON FUNCTION event_manager.project_endpoint_select_one(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"event_manager","function":"project_endpoint_select_one","sourceHash":"d8b4ea6db4e6d1eb0d195995c42f6e6b7eac740bd949ee02840cf1625489f855","storedDefinitionHash":"1091a1164c8dfa162eb33ba23ae193f51cb9b1c72910730b2cc7d5f322e8df7d","algorithm":"sha256:norm-v1"}';


--
-- Name: project_endpoint_update(json); Type: FUNCTION; Schema: event_manager; Owner: -
--

CREATE FUNCTION event_manager.project_endpoint_update(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'event_manager', 'public'
    AS $$
   DECLARE
       v_data JSON;
       v_count INT;
   BEGIN
       IF json_typeof(p_data) <> 'array' THEN
           v_data := json_build_array(p_data);
       ELSE
           v_data := p_data;
       END IF;

       SELECT json_array_length(v_data) INTO v_count;
       IF v_count > 10 THEN
           RETURN json_build_object('status', 'error', 'message', 'Maximum 10 rows allowed.');
       END IF;

       UPDATE project_endpoint
       SET project_id = x.project_id, service_type = x.service_type, http_method = x.http_method, route_path = x.route_path, db_function = x.db_function, schema_name = x.schema_name, description = x.description, created_at = x.created_at
       FROM json_to_recordset(v_data) AS x(id uuid, project_id uuid, service_type text, http_method text, route_path text, db_function text, schema_name text, description text, created_at timestamptz)
       WHERE project_endpoint.id = x.id;



       RETURN json_build_object('status', 'success', 'message', 'Record updated successfully');
   EXCEPTION
       WHEN OTHERS THEN
            RETURN json_build_object('status', 'error', 'message', SQLERRM);
   END;
   $$;


--
-- Name: FUNCTION project_endpoint_update(p_data json); Type: COMMENT; Schema: event_manager; Owner: -
--

COMMENT ON FUNCTION event_manager.project_endpoint_update(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"event_manager","function":"project_endpoint_update","sourceHash":"8686a171128741f70f678d6e124ef3a508f261fcd8c2de2a8eeeb22cf785b249","storedDefinitionHash":"50b24abefd395b85c4f9acadc037aa81bfeb75126abc8f2d286f2969618a50e3","algorithm":"sha256:norm-v1"}';


--
-- Name: project_insert(json); Type: FUNCTION; Schema: event_manager; Owner: -
--

CREATE FUNCTION event_manager.project_insert(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'event_manager', 'public'
    AS $$
DECLARE
    v_id uuid := COALESCE(NULLIF(p_data->>'id', '')::uuid, gen_random_uuid());
    v_customer_id uuid := NULLIF(p_data->>'customer_id', '')::uuid;
    v_name text := NULLIF(btrim(p_data->>'name'), '');
    v_result json;
BEGIN
    IF json_typeof(p_data) <> 'object' THEN
        RETURN json_build_object('status', 'error', 'message', 'Input must be a JSON object.');
    END IF;
    IF v_customer_id IS NULL THEN
        RETURN json_build_object('status', 'error', 'message', 'customer_id is required');
    END IF;
    IF v_name IS NULL THEN
        RETURN json_build_object('status', 'error', 'message', 'Project name is required');
    END IF;

    INSERT INTO event_manager.project (
        id, customer_id, name, description, status, created_at, updated_at
    ) VALUES (
        v_id, v_customer_id, v_name, NULLIF(btrim(p_data->>'description'), ''),
        'ACTIVE', now(), now()
    )
    RETURNING row_to_json(project) INTO v_result;

    RETURN v_result;
EXCEPTION
    WHEN OTHERS THEN
        RETURN json_build_object('status', 'error', 'message', SQLERRM);
END;
$$;


--
-- Name: FUNCTION project_insert(p_data json); Type: COMMENT; Schema: event_manager; Owner: -
--

COMMENT ON FUNCTION event_manager.project_insert(p_data json) IS 'Creates a product-neutral project in authenticated customer scope.';


--
-- Name: project_select_one(json); Type: FUNCTION; Schema: event_manager; Owner: -
--

CREATE FUNCTION event_manager.project_select_one(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'event_manager', 'public'
    AS $$
DECLARE
    v_id uuid := NULLIF(p_data->>'id', '')::uuid;
    v_customer_id uuid := NULLIF(p_data->>'customer_id', '')::uuid;
    v_result json;
BEGIN
    SELECT row_to_json(project_row)
    INTO v_result
    FROM event_manager.project AS project_row
    WHERE project_row.id = v_id
      AND project_row.customer_id = v_customer_id;

    RETURN COALESCE(v_result, json_build_object('status', 'error', 'message', 'Project not found'));
EXCEPTION
    WHEN OTHERS THEN
        RETURN json_build_object('status', 'error', 'message', SQLERRM);
END;
$$;


--
-- Name: FUNCTION project_select_one(p_data json); Type: COMMENT; Schema: event_manager; Owner: -
--

COMMENT ON FUNCTION event_manager.project_select_one(p_data json) IS 'Returns one customer-scoped platform project.';


--
-- Name: project_select_by_customer_id(json); Type: FUNCTION; Schema: event_manager; Owner: -
--

CREATE FUNCTION event_manager.project_select_by_customer_id(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'event_manager', 'public'
    AS $$
DECLARE
    v_customer_id uuid := NULLIF(p_data->>'customer_id', '')::uuid;
    v_include_archived boolean := COALESCE(NULLIF(p_data->>'include_archived', '')::boolean, false);
    v_result json;
BEGIN
    IF v_customer_id IS NULL THEN
        RETURN json_build_object('status', 'error', 'message', 'customer_id is required');
    END IF;

    SELECT COALESCE(json_agg(row_to_json(project_row) ORDER BY project_row.updated_at DESC), '[]'::json)
    INTO v_result
    FROM event_manager.project AS project_row
    WHERE project_row.customer_id = v_customer_id
      AND (v_include_archived OR project_row.status = 'ACTIVE');

    RETURN v_result;
END;
$$;


COMMENT ON FUNCTION event_manager.project_select_by_customer_id(p_data json) IS 'Lists active customer projects, optionally including archived projects.';


--
-- Name: project_update(json); Type: FUNCTION; Schema: event_manager; Owner: -
--

CREATE OR REPLACE FUNCTION event_manager.foundry_route_segment(value text) RETURNS text
LANGUAGE sql IMMUTABLE STRICT AS $$
    SELECT btrim(regexp_replace(lower(btrim(value)), '[^a-z0-9]+', '-', 'g'), '-');
$$;

CREATE OR REPLACE FUNCTION event_manager.foundry_rename(p_data json, p_scope text) RETURNS json
LANGUAGE plpgsql AS $$
DECLARE
    v_project_id uuid := COALESCE(NULLIF(p_data->>'project_id',''),NULLIF(p_data->>'id',''))::uuid;
    v_customer_id uuid := NULLIF(p_data->>'customer_id','')::uuid;
    v_surface_id uuid := NULLIF(p_data->>'surface_id','')::uuid;
    v_name text := NULLIF(btrim(p_data->>'name'),'');
    v_project_name text;
    v_old_name text;
    v_old_prefix text;
    v_new_prefix text;
    v_changes jsonb := '[]'::jsonb;
    v_result jsonb;
    v_has_surfaces boolean;
    v_row record;
BEGIN
    IF p_scope IS NULL OR p_scope NOT IN ('project','surface') OR v_name IS NULL THEN
        RAISE EXCEPTION USING ERRCODE='22023', MESSAGE='Enter a name containing letters or digits.';
    END IF;
    PERFORM pg_advisory_xact_lock(746321908113::bigint);
    SELECT name INTO v_project_name FROM event_manager.project
      WHERE id=v_project_id AND customer_id=v_customer_id AND status='ACTIVE' FOR UPDATE;
    IF NOT FOUND THEN RAISE EXCEPTION USING ERRCODE='22023', MESSAGE='Active project not found.'; END IF;
    SELECT EXISTS(SELECT 1 FROM event_manager.foundry_project_profile WHERE project_id=v_project_id) INTO v_has_surfaces;
    IF (p_scope='surface' OR v_has_surfaces) AND event_manager.foundry_route_segment(v_name)='' THEN
        RAISE EXCEPTION USING ERRCODE='22023', MESSAGE='Enter a name containing letters or digits.';
    END IF;
    v_old_name := v_project_name;
    IF p_scope='surface' THEN
        SELECT name INTO v_old_name FROM event_manager.foundry_project_profile
          WHERE project_id=v_project_id AND surface_id=v_surface_id FOR UPDATE;
        IF NOT FOUND THEN RAISE EXCEPTION USING ERRCODE='22023', MESSAGE='API surface not found.'; END IF;
        IF EXISTS(SELECT 1 FROM event_manager.foundry_project_profile WHERE project_id=v_project_id
            AND surface_id<>v_surface_id AND event_manager.foundry_route_segment(name)=event_manager.foundry_route_segment(v_name)) THEN
            RAISE EXCEPTION USING ERRCODE='22023', MESSAGE='API surface name conflicts with an existing route. Choose a different name.';
        END IF;
    ELSE
        IF v_has_surfaces AND EXISTS(SELECT 1 FROM event_manager.project p JOIN event_manager.foundry_project_profile fp ON fp.project_id=p.id
            WHERE p.id<>v_project_id AND p.status='ACTIVE'
            AND event_manager.foundry_route_segment(p.name)=event_manager.foundry_route_segment(v_name)) THEN
            RAISE EXCEPTION USING ERRCODE='22023', MESSAGE='Project name conflicts with an existing API route. Choose a different name.';
        END IF;
    END IF;
    IF event_manager.foundry_route_segment(v_old_name)<>event_manager.foundry_route_segment(v_name) THEN
        FOR v_row IN SELECT pe.http_method,pe.route_path,fp.name AS surface_name
            FROM event_manager.project_endpoint pe JOIN event_manager.foundry_project_profile fp
              ON fp.project_id=pe.project_id AND fp.surface_id=pe.surface_id
            WHERE pe.project_id=v_project_id AND (p_scope='project' OR pe.surface_id=v_surface_id)
            ORDER BY pe.id
        LOOP
            v_old_prefix := '/'||event_manager.foundry_route_segment(v_project_name)||'/'||event_manager.foundry_route_segment(v_row.surface_name);
            v_new_prefix := '/'||event_manager.foundry_route_segment(CASE WHEN p_scope='project' THEN v_name ELSE v_project_name END)
                ||'/'||event_manager.foundry_route_segment(CASE WHEN p_scope='surface' THEN v_name ELSE v_row.surface_name END);
            IF left(v_row.route_path,length(v_old_prefix)+1)<>v_old_prefix||'/' THEN
                RAISE EXCEPTION USING ERRCODE='22023', MESSAGE='Regenerate this API surface before renaming it again.';
            END IF;
            v_changes := v_changes || jsonb_build_array(jsonb_build_object('method',v_row.http_method,
                'old_url',v_row.route_path,'new_url',v_new_prefix||substr(v_row.route_path,length(v_old_prefix)+1)));
        END LOOP;
    END IF;
    v_result := jsonb_build_object('id',CASE WHEN p_scope='surface' THEN v_surface_id ELSE v_project_id END,
        'project_id',v_project_id,'surface_id',v_surface_id,'name',v_name,'old_name',v_old_name,
        'status','ACTIVE','route_changes',v_changes);
    IF COALESCE((p_data->>'preview')::boolean,false) THEN RETURN v_result::json; END IF;
    IF jsonb_array_length(v_changes)>0 AND
       (COALESCE((p_data->>'confirmed')::boolean,false) IS NOT TRUE
        OR p_data->>'expected_name' IS DISTINCT FROM v_old_name
        OR p_data::jsonb->'expected_route_changes' IS DISTINCT FROM v_changes) THEN
        RAISE EXCEPTION USING ERRCODE='22023', MESSAGE='Review the current route changes and confirm the rename.';
    END IF;
    IF p_scope='surface' THEN
        UPDATE event_manager.foundry_project_profile SET name=v_name,updated_at=now()
          WHERE project_id=v_project_id AND surface_id=v_surface_id;
    ELSE
        UPDATE event_manager.project SET name=v_name,updated_at=now() WHERE id=v_project_id;
    END IF;
    RETURN v_result::json;
END;
$$;

CREATE OR REPLACE FUNCTION event_manager.project_update(p_data json) RETURNS json
LANGUAGE plpgsql SECURITY DEFINER SET search_path TO event_manager,public AS $$
DECLARE
    v_id uuid := NULLIF(p_data->>'id','')::uuid;
    v_customer_id uuid := NULLIF(p_data->>'customer_id','')::uuid;
    v_result json;
    v_rename json;
BEGIN
    IF NULLIF(btrim(p_data->>'name'),'') IS NOT NULL THEN
        IF v_id IS NULL THEN RAISE EXCEPTION USING ERRCODE='22023', MESSAGE='Project id is required.'; END IF;
        v_rename := event_manager.foundry_rename(jsonb_set(p_data::jsonb,'{project_id}',to_jsonb(v_id))::json,'project');
        IF COALESCE((p_data->>'preview')::boolean,false) THEN RETURN v_rename; END IF;
    END IF;
    UPDATE event_manager.project SET
        description=CASE WHEN p_data::jsonb ? 'description' THEN NULLIF(btrim(p_data->>'description'),'') ELSE description END,
        updated_at=now()
      WHERE id=v_id AND customer_id=v_customer_id AND status='ACTIVE'
      RETURNING row_to_json(project) INTO v_result;
    RETURN COALESCE(v_result,json_build_object('status','error','message','Active project not found'));
EXCEPTION WHEN OTHERS THEN
    RETURN json_build_object('status','error','message',SQLERRM);
END;
$$;


--
-- Name: FUNCTION project_update(p_data json); Type: COMMENT; Schema: event_manager; Owner: -
--

COMMENT ON FUNCTION event_manager.project_update(p_data json) IS 'Updates operator-owned fields on an active customer project.';


--
-- Name: project_connection_select_by_project_id(json); Type: FUNCTION; Schema: event_manager; Owner: -
--

CREATE FUNCTION event_manager.project_connection_select_by_project_id(p_data json) RETURNS json
LANGUAGE plpgsql SECURITY DEFINER SET search_path = pg_catalog, event_manager, connector, pg_temp AS $$
DECLARE
    v_project_id uuid := NULLIF(p_data->>'project_id', '')::uuid;
    v_customer_id uuid := NULLIF(p_data->>'customer_id', '')::uuid;
    v_result json;
BEGIN
    IF NOT EXISTS (SELECT 1 FROM event_manager.project WHERE id=v_project_id AND customer_id=v_customer_id) THEN
        RETURN json_build_object('status','error','message','Project not found');
    END IF;
    WITH used_connections AS (
        SELECT customer_server_id AS id FROM event_manager.foundry_project_profile WHERE project_id=v_project_id
        UNION SELECT source_server_id FROM pipeline.pipeline_metadata WHERE project_id=v_project_id
        UNION SELECT target_server_id FROM pipeline.pipeline_metadata WHERE project_id=v_project_id
    )
    SELECT COALESCE(json_agg(json_build_object(
        'id', cs.id::text, 'project_id', v_project_id, 'customer_server_id', cs.id,
        'connection_name', cs.name, 'supported_server_id', cs.supported_server_id,
        'server_name', ss.name, 'server_type', ss.type, 'status', 'ACTIVE',
        'provenance', 'REUSED', 'created_at', cs.created_at, 'updated_at', cs.updated_at
    ) ORDER BY lower(cs.name),cs.id),'[]'::json) INTO v_result
    FROM used_connections used JOIN connector.customer_server cs ON cs.id=used.id
    JOIN connector.supported_servers ss ON ss.id=cs.supported_server_id
    WHERE cs.customer_id=v_customer_id;
    RETURN v_result;
END;
$$;


COMMENT ON FUNCTION event_manager.project_connection_select_by_project_id(p_data json) IS 'Lists connections used by customer-scoped project surfaces and pipelines without returning connection properties.';


--
-- Name: project_connection_associate(json); Type: FUNCTION; Schema: event_manager; Owner: -
--

CREATE FUNCTION event_manager.project_connection_associate(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'event_manager', 'connector', 'public'
    AS $$
DECLARE
    v_project_id uuid := NULLIF(p_data->>'project_id', '')::uuid;
    v_customer_server_id integer := NULLIF(p_data->>'customer_server_id', '')::integer;
    v_customer_id uuid := NULLIF(p_data->>'customer_id', '')::uuid;
    v_actor_id uuid := COALESCE(
        NULLIF(p_data#>>'{_security,principal_id}', '')::uuid,
        NULLIF(p_data->>'principal_id', '')::uuid,
        NULLIF(p_data->>'associated_by_principal_id', '')::uuid
    );
    v_association event_manager.project_connection%ROWTYPE;
BEGIN
    IF v_project_id IS NULL OR v_customer_server_id IS NULL OR v_customer_id IS NULL THEN
        RETURN json_build_object('status', 'error', 'message', 'project_id, customer_server_id, and customer_id are required');
    END IF;

    IF NOT EXISTS (
        SELECT 1 FROM event_manager.project p
        WHERE p.id = v_project_id
          AND p.customer_id = v_customer_id
          AND p.status = 'ACTIVE'
    ) THEN
        RETURN json_build_object('status', 'error', 'message', 'Active project not found');
    END IF;

    IF NOT EXISTS (
        SELECT 1 FROM connector.customer_server cs
        WHERE cs.id = v_customer_server_id
          AND cs.customer_id = v_customer_id
    ) THEN
        RETURN json_build_object('status', 'error', 'message', 'Connection not found');
    END IF;

    LOCK TABLE event_manager.project_connection IN SHARE ROW EXCLUSIVE MODE;

    SELECT pc.* INTO v_association
    FROM event_manager.project_connection pc
    WHERE pc.project_id = v_project_id
      AND pc.customer_server_id = v_customer_server_id
    ORDER BY pc.created_at DESC
    LIMIT 1
    FOR UPDATE;

    IF v_association.id IS NULL THEN
        INSERT INTO event_manager.project_connection (
            project_id, customer_server_id, status, provenance,
            associated_by_principal_id, created_at, updated_at
        ) VALUES (
            v_project_id, v_customer_server_id, 'ACTIVE', 'REUSED',
            v_actor_id, now(), now()
        ) RETURNING * INTO v_association;
    ELSIF v_association.status <> 'ACTIVE' THEN
        UPDATE event_manager.project_connection pc
        SET status = 'ACTIVE',
            provenance = 'REUSED',
            source_customer_server_id = NULL,
            associated_by_principal_id = v_actor_id,
            dissociated_by_principal_id = NULL,
            dissociated_at = NULL,
            updated_at = now()
        WHERE pc.id = v_association.id
        RETURNING * INTO v_association;
    END IF;

    RETURN json_build_object(
        'id', v_association.id,
        'project_id', v_association.project_id,
        'customer_server_id', v_association.customer_server_id,
        'status', v_association.status,
        'provenance', v_association.provenance,
        'created_at', v_association.created_at,
        'updated_at', v_association.updated_at
    );
EXCEPTION
    WHEN OTHERS THEN
        RETURN json_build_object('status', 'error', 'message', SQLERRM);
END;
$$;


COMMENT ON FUNCTION event_manager.project_connection_associate(p_data json) IS 'Associates an existing customer connection with an active project without copying its identity or secrets.';


--
-- Name: project_connection_dissociate(json); Type: FUNCTION; Schema: event_manager; Owner: -
--

CREATE FUNCTION event_manager.project_connection_dissociate(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'event_manager', 'public'
    AS $$
DECLARE
    v_id uuid := NULLIF(p_data->>'id', '')::uuid;
    v_customer_id uuid := NULLIF(p_data->>'customer_id', '')::uuid;
    v_actor_id uuid := COALESCE(
        NULLIF(p_data#>>'{_security,principal_id}', '')::uuid,
        NULLIF(p_data->>'principal_id', '')::uuid,
        NULLIF(p_data->>'dissociated_by_principal_id', '')::uuid
    );
    v_association event_manager.project_connection%ROWTYPE;
BEGIN
    IF v_id IS NULL OR v_customer_id IS NULL THEN
        RETURN json_build_object('status', 'error', 'message', 'id and customer_id are required');
    END IF;

    UPDATE event_manager.project_connection pc
    SET status = 'REMOVED',
        dissociated_by_principal_id = COALESCE(pc.dissociated_by_principal_id, v_actor_id),
        dissociated_at = COALESCE(pc.dissociated_at, now()),
        updated_at = now()
    FROM event_manager.project p
    WHERE pc.id = v_id
      AND p.id = pc.project_id
      AND p.customer_id = v_customer_id
      AND pc.status = 'ACTIVE'
    RETURNING pc.* INTO v_association;

    IF v_association.id IS NULL THEN
        RETURN json_build_object('status', 'error', 'message', 'Active project connection not found');
    END IF;

    RETURN json_build_object(
        'id', v_association.id,
        'project_id', v_association.project_id,
        'customer_server_id', v_association.customer_server_id,
        'status', v_association.status,
        'dissociated_at', v_association.dissociated_at
    );
EXCEPTION
    WHEN OTHERS THEN
        RETURN json_build_object('status', 'error', 'message', SQLERRM);
END;
$$;


COMMENT ON FUNCTION event_manager.project_connection_dissociate(p_data json) IS 'Soft-removes a project association without deleting the shared connection.';


--
-- Name: project_connection_copy(json); Type: FUNCTION; Schema: event_manager; Owner: -
--

CREATE FUNCTION event_manager.project_connection_copy(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'event_manager', 'connector', 'public'
    AS $$
DECLARE
    v_project_id uuid := NULLIF(p_data->>'project_id', '')::uuid;
    v_source_id integer := NULLIF(p_data->>'source_customer_server_id', '')::integer;
    v_customer_id uuid := NULLIF(p_data->>'customer_id', '')::uuid;
    v_actor_id uuid := COALESCE(
        NULLIF(p_data#>>'{_security,principal_id}', '')::uuid,
        NULLIF(p_data->>'principal_id', '')::uuid,
        NULLIF(p_data->>'associated_by_principal_id', '')::uuid
    );
    v_replacements jsonb := COALESCE(p_data::jsonb->'replacement_properties', '{}'::jsonb);
    v_source connector.customer_server%ROWTYPE;
    v_protected_keys text[] := ARRAY[]::text[];
    v_key text;
    v_new_connection_id integer;
BEGIN
    IF v_project_id IS NULL OR v_source_id IS NULL OR v_customer_id IS NULL THEN
        RETURN json_build_object('status', 'error', 'message', 'project_id, source_customer_server_id, and customer_id are required');
    END IF;
    IF jsonb_typeof(v_replacements) <> 'object' THEN
        RETURN json_build_object('status', 'error', 'message', 'replacement_properties must be a JSON object');
    END IF;
    IF COALESCE(NULLIF(p_data->>'protected_values_encrypted', '')::boolean, false) IS NOT TRUE THEN
        RETURN json_build_object('status', 'error', 'message', 'Protected replacements must be prepared by the Event Manager service');
    END IF;
    IF NOT EXISTS (
        SELECT 1 FROM event_manager.project p
        WHERE p.id = v_project_id
          AND p.customer_id = v_customer_id
          AND p.status = 'ACTIVE'
    ) THEN
        RETURN json_build_object('status', 'error', 'message', 'Active project not found');
    END IF;

    SELECT cs.* INTO v_source
    FROM connector.customer_server cs
    WHERE cs.id = v_source_id
      AND cs.customer_id = v_customer_id;
    IF v_source.id IS NULL THEN
        RETURN json_build_object('status', 'error', 'message', 'Source connection not found');
    END IF;

    SELECT COALESCE(array_agg(DISTINCT protected_key), ARRAY[]::text[])
    INTO v_protected_keys
    FROM (
        SELECT ssp.property_key::text AS protected_key
        FROM connector.supported_server_properties ssp
        WHERE ssp.supported_server_id = v_source.supported_server_id
          AND (ssp.is_protected OR lower(ssp.property_key) IN ('host', 'username', 'user', 'password'))
          AND (COALESCE(v_source.connection_properties, '{}'::jsonb) ? ssp.property_key OR ssp.is_required)
        UNION
        SELECT source_key
        FROM jsonb_object_keys(COALESCE(v_source.connection_properties, '{}'::jsonb)) AS source_key
        WHERE lower(source_key) IN ('host', 'username', 'user', 'password')
    ) protected;

    FOREACH v_key IN ARRAY v_protected_keys LOOP
        IF NOT (v_replacements ? v_key)
           OR v_replacements->v_key IS NULL
           OR v_replacements->v_key = 'null'::jsonb
           OR (jsonb_typeof(v_replacements->v_key) = 'string' AND btrim(v_replacements->>v_key) = '') THEN
            RETURN json_build_object('status', 'error', 'message', 'Explicit replacement is required for protected property: ' || v_key);
        END IF;
    END LOOP;

    FOR v_key IN SELECT jsonb_object_keys(v_replacements) LOOP
        IF NOT (v_key = ANY(v_protected_keys)) THEN
            RETURN json_build_object('status', 'error', 'message', 'replacement_properties may contain only protected properties: ' || v_key);
        END IF;
    END LOOP;

    LOCK TABLE connector.customer_server IN SHARE ROW EXCLUSIVE MODE;
    SELECT COALESCE(MAX(id), 0) + 1 INTO v_new_connection_id FROM connector.customer_server;

    INSERT INTO connector.customer_server (
        id, created_at, updated_at, customer_id,
        connection_properties, supported_server_id, name
    ) VALUES (
        v_new_connection_id, now(), now(), v_customer_id,
        (COALESCE(v_source.connection_properties, '{}'::jsonb) - v_protected_keys) || v_replacements,
        v_source.supported_server_id,
        COALESCE(NULLIF(btrim(p_data->>'name'), ''), COALESCE(v_source.name, 'Connection') || ' Copy')
    );

    RETURN json_build_object(
        'id', v_new_connection_id::text,
        'project_id', v_project_id,
        'customer_server_id', v_new_connection_id,
        'connection_name', COALESCE(NULLIF(btrim(p_data->>'name'), ''), COALESCE(v_source.name, 'Connection') || ' Copy'),
        'supported_server_id', v_source.supported_server_id,
        'status', 'ACTIVE',
        'provenance', 'COPIED',
        'source_customer_server_id', v_source_id
    );
EXCEPTION
    WHEN OTHERS THEN
        RETURN json_build_object('status', 'error', 'message', SQLERRM);
END;
$$;


COMMENT ON FUNCTION event_manager.project_connection_copy(p_data json) IS 'Creates a distinct shared connection using Event Manager-encrypted replacements; never returns connection properties.';


--
-- Name: record_source_inventory_table(bigint, text, text, text, regclass); Type: FUNCTION; Schema: event_manager; Owner: -
--

CREATE FUNCTION event_manager.record_source_inventory_table(p_run_id bigint, p_source_database text, p_source_schema text, p_source_table text, p_source_relation regclass) RETURNS void
    LANGUAGE plpgsql
    AS $$
DECLARE
    counted_rows bigint;
    count_status text := 'counted';
    count_error text;
    target_guess text;
BEGIN
    BEGIN
        EXECUTE format('SELECT count(*)::bigint FROM %s', p_source_relation)
            INTO counted_rows;
    EXCEPTION
        WHEN OTHERS THEN
            count_status := 'count_failed';
            count_error := SQLERRM;
            counted_rows := NULL;
    END;

    target_guess := event_manager.source_inventory_target_guess(
        p_source_database,
        p_source_schema,
        p_source_table
    );

    INSERT INTO event_manager.source_inventory_table (
        run_id,
        source_database,
        source_schema,
        source_table,
        row_count,
        count_status,
        target_schema_guess,
        suggested_decision,
        release_scope_guess,
        question,
        error_message
    ) VALUES (
        p_run_id,
        p_source_database,
        p_source_schema,
        p_source_table,
        counted_rows,
        count_status,
        target_guess,
        event_manager.source_inventory_suggested_decision(target_guess, counted_rows),
        event_manager.source_inventory_release_scope_guess(target_guess),
        event_manager.source_inventory_question(
            p_source_database,
            p_source_schema,
            p_source_table,
            target_guess,
            counted_rows
        ),
        count_error
    );
END;
$$;


--
-- Name: registry_functions_insert(json); Type: FUNCTION; Schema: event_manager; Owner: -
--

CREATE FUNCTION event_manager.registry_functions_insert(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'event_manager', 'public'
    AS $$
   DECLARE
       v_rows JSON;
       v_count INT;
   BEGIN
       -- Wrap input in an array if it's not already an array.
       IF json_typeof(p_data) <> 'array' THEN
           v_rows := json_build_array(p_data);
       ELSE
           v_rows := p_data;
       END IF;

       -- Check maximum number of rows.
       SELECT json_array_length(v_rows) INTO v_count;
       IF v_count > 1000 THEN
           RETURN json_build_object('status', 'error', 'message', 'Maximum 1000 rows allowed.');
       END IF;

       -- Perform set-based insert using json_to_recordset.
       INSERT INTO "registry_functions" ("service_type", "database_name", "schema_name", "table_name", "function_name", "function_type", "selector", "selector_columns", "json_type", "http_method", "route_path", "annotations", "description", "source", "is_active", "function_exists", "last_discovered_at", "updated_at", "created_at", "deactivated_at")
       SELECT x."service_type", x."database_name", x."schema_name", x."table_name", x."function_name", x."function_type", x."selector", COALESCE(x."selector_columns", ('[]'::jsonb)::jsonb), COALESCE(x."json_type", ('json'::text)::text), x."http_method", x."route_path", x."annotations", x."description", x."source", COALESCE(x."is_active", (true)::bool), COALESCE(x."function_exists", (false)::bool), x."last_discovered_at", COALESCE(x."updated_at", (now())::timestamptz), COALESCE(x."created_at", (now())::timestamptz), x."deactivated_at"
       FROM json_to_recordset(v_rows) AS x("service_type" text, "database_name" text, "schema_name" text, "table_name" text, "function_name" text, "function_type" text, "selector" text, "selector_columns" jsonb, "json_type" text, "http_method" text, "route_path" text, "annotations" jsonb, "description" text, "source" text, "is_active" bool, "function_exists" bool, "last_discovered_at" timestamptz, "updated_at" timestamptz, "created_at" timestamptz, "deactivated_at" timestamptz);

       RETURN json_build_object('status', 'success', 'message', 'Rows inserted successfully');
   EXCEPTION
       WHEN OTHERS THEN
            RETURN json_build_object('status', 'error', 'message', SQLERRM);
   END;
   $$;


--
-- Name: FUNCTION registry_functions_insert(p_data json); Type: COMMENT; Schema: event_manager; Owner: -
--

COMMENT ON FUNCTION event_manager.registry_functions_insert(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"event_manager","function":"registry_functions_insert","sourceHash":"f80007459a682a28ea61570a471457dea0bc9d57343394ea5202f0e4a9e4c7dd","storedDefinitionHash":"ff47e3e6f566a1ea2129b7537daf8b991e347f02d934ea429646b5614bf91b6a","algorithm":"sha256:norm-v1"}';


--
-- Name: registry_functions_select_one(json); Type: FUNCTION; Schema: event_manager; Owner: -
--

CREATE FUNCTION event_manager.registry_functions_select_one(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'event_manager', 'public'
    AS $$
DECLARE
   result JSON;
BEGIN
   SELECT row_to_json(t) INTO result
   FROM (
       SELECT "service_type", "database_name", "schema_name", "table_name", "function_name", "function_type", "selector", "selector_columns", "json_type", "http_method", "route_path", "annotations", "description", "source", "is_active", "function_exists", "last_discovered_at", "updated_at", "created_at", "deactivated_at"
       FROM registry_functions
       WHERE registry_functions."service_type" = (p_data->>'service_type')::text
   ) t;
   RETURN result;
EXCEPTION
   WHEN OTHERS THEN
        RETURN json_build_object('status', 'error', 'message', SQLERRM);
END;
$$;


--
-- Name: FUNCTION registry_functions_select_one(p_data json); Type: COMMENT; Schema: event_manager; Owner: -
--

COMMENT ON FUNCTION event_manager.registry_functions_select_one(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"event_manager","function":"registry_functions_select_one","sourceHash":"eb947b3c9373ae8014696524cfe2b1112fc5d5d595c73dee7d727676b79da35c","storedDefinitionHash":"04330fa49487cee77873fc5502749c7d945d0edc83cc993851ebd7eec819a88b","algorithm":"sha256:norm-v1"}';


--
-- Name: registry_functions_update(json); Type: FUNCTION; Schema: event_manager; Owner: -
--

CREATE FUNCTION event_manager.registry_functions_update(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'event_manager', 'public'
    AS $$
   DECLARE
       v_data JSON;
       v_count INT;
   BEGIN
       IF json_typeof(p_data) <> 'array' THEN
           v_data := json_build_array(p_data);
       ELSE
           v_data := p_data;
       END IF;

       SELECT json_array_length(v_data) INTO v_count;
       IF v_count > 10 THEN
           RETURN json_build_object('status', 'error', 'message', 'Maximum 10 rows allowed.');
       END IF;

       UPDATE registry_functions
       SET database_name = x.database_name, schema_name = x.schema_name, table_name = x.table_name, function_name = x.function_name, function_type = x.function_type, selector = x.selector, selector_columns = x.selector_columns, json_type = x.json_type, http_method = x.http_method, route_path = x.route_path, annotations = x.annotations, description = x.description, source = x.source, is_active = x.is_active, function_exists = x.function_exists, last_discovered_at = x.last_discovered_at, updated_at = x.updated_at, created_at = x.created_at, deactivated_at = x.deactivated_at
       FROM json_to_recordset(v_data) AS x(service_type text, database_name text, schema_name text, table_name text, function_name text, function_type text, selector text, selector_columns jsonb, json_type text, http_method text, route_path text, annotations jsonb, description text, source text, is_active bool, function_exists bool, last_discovered_at timestamptz, updated_at timestamptz, created_at timestamptz, deactivated_at timestamptz)
       WHERE registry_functions.service_type = x.service_type;



       RETURN json_build_object('status', 'success', 'message', 'Record updated successfully');
   EXCEPTION
       WHEN OTHERS THEN
            RETURN json_build_object('status', 'error', 'message', SQLERRM);
   END;
   $$;


--
-- Name: FUNCTION registry_functions_update(p_data json); Type: COMMENT; Schema: event_manager; Owner: -
--

COMMENT ON FUNCTION event_manager.registry_functions_update(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"event_manager","function":"registry_functions_update","sourceHash":"1bbfc499f04d9e8303fdbff312bbaf1fbe609dad2d51eb8c02b2d61c8f5d64c7","storedDefinitionHash":"1fe88544ab7468d346caa2ca3ae73ecc0a0407395258faa33b09a58bb964f783","algorithm":"sha256:norm-v1"}';


--
-- Name: registry_tables_insert(json); Type: FUNCTION; Schema: event_manager; Owner: -
--

CREATE FUNCTION event_manager.registry_tables_insert(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'event_manager', 'public'
    AS $$
   DECLARE
       v_rows JSON;
       v_count INT;
   BEGIN
       -- Wrap input in an array if it's not already an array.
       IF json_typeof(p_data) <> 'array' THEN
           v_rows := json_build_array(p_data);
       ELSE
           v_rows := p_data;
       END IF;

       -- Check maximum number of rows.
       SELECT json_array_length(v_rows) INTO v_count;
       IF v_count > 1000 THEN
           RETURN json_build_object('status', 'error', 'message', 'Maximum 1000 rows allowed.');
       END IF;

       -- Perform set-based insert using json_to_recordset.
       INSERT INTO "registry_tables" ("database_name", "schema_name", "table_name", "generate_insert", "generate_update", "generate_delete", "generate_select_one", "generate_select_by_fk", "generate_select_by_index", "is_delete_soft", "is_active", "description", "last_discovered_at", "updated_at", "created_at", "deactivated_at")
       SELECT x."database_name", x."schema_name", x."table_name", COALESCE(x."generate_insert", (true)::bool), COALESCE(x."generate_update", (true)::bool), COALESCE(x."generate_delete", (false)::bool), COALESCE(x."generate_select_one", (true)::bool), COALESCE(x."generate_select_by_fk", (true)::bool), COALESCE(x."generate_select_by_index", (true)::bool), COALESCE(x."is_delete_soft", (false)::bool), COALESCE(x."is_active", (true)::bool), x."description", x."last_discovered_at", COALESCE(x."updated_at", (now())::timestamptz), COALESCE(x."created_at", (now())::timestamptz), x."deactivated_at"
       FROM json_to_recordset(v_rows) AS x("database_name" text, "schema_name" text, "table_name" text, "generate_insert" bool, "generate_update" bool, "generate_delete" bool, "generate_select_one" bool, "generate_select_by_fk" bool, "generate_select_by_index" bool, "is_delete_soft" bool, "is_active" bool, "description" text, "last_discovered_at" timestamptz, "updated_at" timestamptz, "created_at" timestamptz, "deactivated_at" timestamptz);

       RETURN json_build_object('status', 'success', 'message', 'Rows inserted successfully');
   EXCEPTION
       WHEN OTHERS THEN
            RETURN json_build_object('status', 'error', 'message', SQLERRM);
   END;
   $$;


--
-- Name: FUNCTION registry_tables_insert(p_data json); Type: COMMENT; Schema: event_manager; Owner: -
--

COMMENT ON FUNCTION event_manager.registry_tables_insert(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"event_manager","function":"registry_tables_insert","sourceHash":"289d3a1bdca601d372c63a36f231d6de4f2377ff8a6b86320ba2d9eb56936cf6","storedDefinitionHash":"98bdc805c996b78668f9b01a4ecf04e690b4096c6db269485273cd12652a4a9e","algorithm":"sha256:norm-v1"}';


--
-- Name: registry_tables_select_one(json); Type: FUNCTION; Schema: event_manager; Owner: -
--

CREATE FUNCTION event_manager.registry_tables_select_one(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'event_manager', 'public'
    AS $$
DECLARE
   result JSON;
BEGIN
   SELECT row_to_json(t) INTO result
   FROM (
       SELECT "database_name", "schema_name", "table_name", "generate_insert", "generate_update", "generate_delete", "generate_select_one", "generate_select_by_fk", "generate_select_by_index", "is_delete_soft", "is_active", "description", "last_discovered_at", "updated_at", "created_at", "deactivated_at"
       FROM registry_tables
       WHERE registry_tables."database_name" = (p_data->>'database_name')::text
   ) t;
   RETURN result;
EXCEPTION
   WHEN OTHERS THEN
        RETURN json_build_object('status', 'error', 'message', SQLERRM);
END;
$$;


--
-- Name: FUNCTION registry_tables_select_one(p_data json); Type: COMMENT; Schema: event_manager; Owner: -
--

COMMENT ON FUNCTION event_manager.registry_tables_select_one(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"event_manager","function":"registry_tables_select_one","sourceHash":"bfd8badd059c19ac32e264361752c366fc36cff7c97c20bddbd22345716c9f28","storedDefinitionHash":"18adea448045abdbe7fe12d1a3f6fbbcb751926fde853537a068713701f46f8d","algorithm":"sha256:norm-v1"}';


--
-- Name: registry_tables_update(json); Type: FUNCTION; Schema: event_manager; Owner: -
--

CREATE FUNCTION event_manager.registry_tables_update(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'event_manager', 'public'
    AS $$
   DECLARE
       v_data JSON;
       v_count INT;
   BEGIN
       IF json_typeof(p_data) <> 'array' THEN
           v_data := json_build_array(p_data);
       ELSE
           v_data := p_data;
       END IF;

       SELECT json_array_length(v_data) INTO v_count;
       IF v_count > 10 THEN
           RETURN json_build_object('status', 'error', 'message', 'Maximum 10 rows allowed.');
       END IF;

       UPDATE registry_tables
       SET schema_name = x.schema_name, table_name = x.table_name, generate_insert = x.generate_insert, generate_update = x.generate_update, generate_delete = x.generate_delete, generate_select_one = x.generate_select_one, generate_select_by_fk = x.generate_select_by_fk, generate_select_by_index = x.generate_select_by_index, is_delete_soft = x.is_delete_soft, is_active = x.is_active, description = x.description, last_discovered_at = x.last_discovered_at, updated_at = x.updated_at, created_at = x.created_at, deactivated_at = x.deactivated_at
       FROM json_to_recordset(v_data) AS x(database_name text, schema_name text, table_name text, generate_insert bool, generate_update bool, generate_delete bool, generate_select_one bool, generate_select_by_fk bool, generate_select_by_index bool, is_delete_soft bool, is_active bool, description text, last_discovered_at timestamptz, updated_at timestamptz, created_at timestamptz, deactivated_at timestamptz)
       WHERE registry_tables.database_name = x.database_name;



       RETURN json_build_object('status', 'success', 'message', 'Record updated successfully');
   EXCEPTION
       WHEN OTHERS THEN
            RETURN json_build_object('status', 'error', 'message', SQLERRM);
   END;
   $$;


--
-- Name: FUNCTION registry_tables_update(p_data json); Type: COMMENT; Schema: event_manager; Owner: -
--

COMMENT ON FUNCTION event_manager.registry_tables_update(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"event_manager","function":"registry_tables_update","sourceHash":"f5393c475c7d2b09fd11839d9ed00c4ab30593f768acb8af7ed7df9784fb000f","storedDefinitionHash":"7a4ed8a1d4fd8b154ad6ddaca78cd116fe74c57f9048b2ed89e8e1f6025aebe9","algorithm":"sha256:norm-v1"}';


--
-- Name: schema_mapping_document_delete(json); Type: FUNCTION; Schema: event_manager; Owner: -
--

CREATE FUNCTION event_manager.schema_mapping_document_delete(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'event_manager', 'public'
    AS $$
   DECLARE
       v_data JSON;
   BEGIN
       -- Ensure the input is a JSON object
       IF json_typeof(p_data) <> 'object' THEN
           RETURN json_build_object('status', 'error', 'message', 'Input must be a JSON object.');
       END IF;

       DELETE FROM schema_mapping_document
       WHERE schema_mapping_document.mapping_key = (p_data->>'mapping_key')::text;

       RETURN json_build_object('status', 'success', 'message', 'Record deleted successfully');
   EXCEPTION
       WHEN OTHERS THEN
            RETURN json_build_object('status', 'error', 'message', SQLERRM);
   END;
   $$;


--
-- Name: FUNCTION schema_mapping_document_delete(p_data json); Type: COMMENT; Schema: event_manager; Owner: -
--

COMMENT ON FUNCTION event_manager.schema_mapping_document_delete(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"event_manager","function":"schema_mapping_document_delete","sourceHash":"3ebacc02089ddcf979b086338b6044b00741e9dc66070d7054ec4c0794c25a55","storedDefinitionHash":"28cfcfcd810fc6341033a0f2912aed3981fde51582ab1fed4fa25d6a4ae4483f","algorithm":"sha256:norm-v1"}';


--
-- Name: schema_mapping_document_insert(json); Type: FUNCTION; Schema: event_manager; Owner: -
--

CREATE FUNCTION event_manager.schema_mapping_document_insert(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'event_manager', 'public'
    AS $$
   DECLARE
       v_rows JSON;
       v_count INT;
   BEGIN
       -- Wrap input in an array if it's not already an array.
       IF json_typeof(p_data) <> 'array' THEN
           v_rows := json_build_array(p_data);
       ELSE
           v_rows := p_data;
       END IF;

       -- Check maximum number of rows.
       SELECT json_array_length(v_rows) INTO v_count;
       IF v_count > 1000 THEN
           RETURN json_build_object('status', 'error', 'message', 'Maximum 1000 rows allowed.');
       END IF;

       -- Perform set-based insert using json_to_recordset.
       INSERT INTO "schema_mapping_document" ("mapping_key", "mapping_name", "source_document_path", "source_commit", "target_database", "status", "notes", "created_at", "updated_at")
       SELECT x."mapping_key", x."mapping_name", x."source_document_path", x."source_commit", x."target_database", x."status", x."notes", COALESCE(x."created_at", (now())::timestamptz), COALESCE(x."updated_at", (now())::timestamptz)
       FROM json_to_recordset(v_rows) AS x("mapping_key" text, "mapping_name" text, "source_document_path" text, "source_commit" text, "target_database" text, "status" text, "notes" text, "created_at" timestamptz, "updated_at" timestamptz);

       RETURN json_build_object('status', 'success', 'message', 'Rows inserted successfully');
   EXCEPTION
       WHEN OTHERS THEN
            RETURN json_build_object('status', 'error', 'message', SQLERRM);
   END;
   $$;


--
-- Name: FUNCTION schema_mapping_document_insert(p_data json); Type: COMMENT; Schema: event_manager; Owner: -
--

COMMENT ON FUNCTION event_manager.schema_mapping_document_insert(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"event_manager","function":"schema_mapping_document_insert","sourceHash":"54c59726bb7d5279aa34b8a44e74bdbd1ba70167a410fa93c0f135e546f42d10","storedDefinitionHash":"411ce437d863dfe562288c3ab08289cfe0c7bc4e4f7b08db624e83f03c734b9d","algorithm":"sha256:norm-v1"}';


--
-- Name: schema_mapping_document_select_one(json); Type: FUNCTION; Schema: event_manager; Owner: -
--

CREATE FUNCTION event_manager.schema_mapping_document_select_one(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'event_manager', 'public'
    AS $$
DECLARE
   result JSON;
BEGIN
   SELECT row_to_json(t) INTO result
   FROM (
       SELECT "mapping_key", "mapping_name", "source_document_path", "source_commit", "target_database", "status", "notes", "created_at", "updated_at"
       FROM schema_mapping_document
       WHERE schema_mapping_document."mapping_key" = (p_data->>'mapping_key')::text
   ) t;
   RETURN result;
EXCEPTION
   WHEN OTHERS THEN
        RETURN json_build_object('status', 'error', 'message', SQLERRM);
END;
$$;


--
-- Name: FUNCTION schema_mapping_document_select_one(p_data json); Type: COMMENT; Schema: event_manager; Owner: -
--

COMMENT ON FUNCTION event_manager.schema_mapping_document_select_one(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"event_manager","function":"schema_mapping_document_select_one","sourceHash":"0a0eb6911f5949099c07cd27095cb79efc21cbffaa6802f1f6aa8bfa3ee5e0d6","storedDefinitionHash":"47f9abf4b4d3d548d9765a95c71deecfb185ec3a11ec49c7aafb2fd283fb4d47","algorithm":"sha256:norm-v1"}';


--
-- Name: schema_mapping_document_update(json); Type: FUNCTION; Schema: event_manager; Owner: -
--

CREATE FUNCTION event_manager.schema_mapping_document_update(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'event_manager', 'public'
    AS $$
   DECLARE
       v_data JSON;
       v_count INT;
   BEGIN
       IF json_typeof(p_data) <> 'array' THEN
           v_data := json_build_array(p_data);
       ELSE
           v_data := p_data;
       END IF;

       SELECT json_array_length(v_data) INTO v_count;
       IF v_count > 10 THEN
           RETURN json_build_object('status', 'error', 'message', 'Maximum 10 rows allowed.');
       END IF;

       UPDATE schema_mapping_document
       SET mapping_name = x.mapping_name, source_document_path = x.source_document_path, source_commit = x.source_commit, target_database = x.target_database, status = x.status, notes = x.notes, created_at = x.created_at, updated_at = x.updated_at
       FROM json_to_recordset(v_data) AS x(mapping_key text, mapping_name text, source_document_path text, source_commit text, target_database text, status text, notes text, created_at timestamptz, updated_at timestamptz)
       WHERE schema_mapping_document.mapping_key = x.mapping_key;



       RETURN json_build_object('status', 'success', 'message', 'Record updated successfully');
   EXCEPTION
       WHEN OTHERS THEN
            RETURN json_build_object('status', 'error', 'message', SQLERRM);
   END;
   $$;


--
-- Name: FUNCTION schema_mapping_document_update(p_data json); Type: COMMENT; Schema: event_manager; Owner: -
--

COMMENT ON FUNCTION event_manager.schema_mapping_document_update(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"event_manager","function":"schema_mapping_document_update","sourceHash":"cc8dd9c8afc3cd1cd96a4b1221c963769b496fee198643e0fc05d2414884fe16","storedDefinitionHash":"ee597dc7055d256dade8ca0104f4cd7a676b035b7de3683071292351a02845a5","algorithm":"sha256:norm-v1"}';


--
-- Name: schema_mapping_entry_delete(json); Type: FUNCTION; Schema: event_manager; Owner: -
--

CREATE FUNCTION event_manager.schema_mapping_entry_delete(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'event_manager', 'public'
    AS $$
   DECLARE
       v_data JSON;
   BEGIN
       -- Ensure the input is a JSON object
       IF json_typeof(p_data) <> 'object' THEN
           RETURN json_build_object('status', 'error', 'message', 'Input must be a JSON object.');
       END IF;

       DELETE FROM schema_mapping_entry
       WHERE schema_mapping_entry.mapping_key = (p_data->>'mapping_key')::text;

       RETURN json_build_object('status', 'success', 'message', 'Record deleted successfully');
   EXCEPTION
       WHEN OTHERS THEN
            RETURN json_build_object('status', 'error', 'message', SQLERRM);
   END;
   $$;


--
-- Name: FUNCTION schema_mapping_entry_delete(p_data json); Type: COMMENT; Schema: event_manager; Owner: -
--

COMMENT ON FUNCTION event_manager.schema_mapping_entry_delete(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"event_manager","function":"schema_mapping_entry_delete","sourceHash":"99be1a10d1664ba4c206a960253e8bf110355479fb9b24c006789c135db20095","storedDefinitionHash":"f79f5a6fb1fe83b46e86093967620e75ed564ecf5598e62cfc175f9f94dd6a4a","algorithm":"sha256:norm-v1"}';


--
-- Name: schema_mapping_entry_insert(json); Type: FUNCTION; Schema: event_manager; Owner: -
--

CREATE FUNCTION event_manager.schema_mapping_entry_insert(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'event_manager', 'public'
    AS $$
   DECLARE
       v_rows JSON;
       v_count INT;
   BEGIN
       -- Wrap input in an array if it's not already an array.
       IF json_typeof(p_data) <> 'array' THEN
           v_rows := json_build_array(p_data);
       ELSE
           v_rows := p_data;
       END IF;

       -- Check maximum number of rows.
       SELECT json_array_length(v_rows) INTO v_count;
       IF v_count > 1000 THEN
           RETURN json_build_object('status', 'error', 'message', 'Maximum 1000 rows allowed.');
       END IF;

       -- Perform set-based insert using json_to_recordset.
       INSERT INTO "schema_mapping_entry" ("mapping_key", "entry_key", "sort_order", "mapping_group", "mapping_type", "old_name", "new_name", "target_schema", "target_object", "decision", "notes", "created_at", "updated_at")
       SELECT x."mapping_key", x."entry_key", x."sort_order", x."mapping_group", x."mapping_type", x."old_name", x."new_name", x."target_schema", x."target_object", x."decision", x."notes", COALESCE(x."created_at", (now())::timestamptz), COALESCE(x."updated_at", (now())::timestamptz)
       FROM json_to_recordset(v_rows) AS x("mapping_key" text, "entry_key" text, "sort_order" int4, "mapping_group" text, "mapping_type" text, "old_name" text, "new_name" text, "target_schema" text, "target_object" text, "decision" text, "notes" text, "created_at" timestamptz, "updated_at" timestamptz);

       RETURN json_build_object('status', 'success', 'message', 'Rows inserted successfully');
   EXCEPTION
       WHEN OTHERS THEN
            RETURN json_build_object('status', 'error', 'message', SQLERRM);
   END;
   $$;


--
-- Name: FUNCTION schema_mapping_entry_insert(p_data json); Type: COMMENT; Schema: event_manager; Owner: -
--

COMMENT ON FUNCTION event_manager.schema_mapping_entry_insert(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"event_manager","function":"schema_mapping_entry_insert","sourceHash":"56985da8506e41b7977cd93b60eacdb78e45251a500cb0ccf9cdf5313563ec09","storedDefinitionHash":"e936a30a8c3f8b615e2efb3c7b7dd87a1e518b256e2ea33f7f55a349bb320836","algorithm":"sha256:norm-v1"}';


--
-- Name: schema_mapping_entry_select_by_mapping_key(json); Type: FUNCTION; Schema: event_manager; Owner: -
--

CREATE FUNCTION event_manager.schema_mapping_entry_select_by_mapping_key(params json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'event_manager', 'public'
    AS $$
DECLARE
   result JSON;
BEGIN
   SELECT json_agg(row_to_json(t)) INTO result
   FROM (
       SELECT "mapping_key", "entry_key", "sort_order", "mapping_group", "mapping_type", "old_name", "new_name", "target_schema", "target_object", "decision", "notes", "created_at", "updated_at"
       FROM schema_mapping_entry
       WHERE schema_mapping_entry."mapping_key" = (params->>'mapping_key')::text
   ) t;
   RETURN result;
EXCEPTION
   WHEN OTHERS THEN
        RETURN json_build_object('status','error','message',SQLERRM);
END;
$$;


--
-- Name: FUNCTION schema_mapping_entry_select_by_mapping_key(params json); Type: COMMENT; Schema: event_manager; Owner: -
--

COMMENT ON FUNCTION event_manager.schema_mapping_entry_select_by_mapping_key(params json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"event_manager","function":"schema_mapping_entry_select_by_mapping_key","sourceHash":"f4a447e8224763a9bd7af75bcf3c5bec7245e8e5c6975b5f1c4e4d8de6c34e1a","storedDefinitionHash":"269caa774587e49e320c229d4574cea91640eb643728f829deb69d7f3f23dcbc","algorithm":"sha256:norm-v1"}';


--
-- Name: schema_mapping_entry_select_one(json); Type: FUNCTION; Schema: event_manager; Owner: -
--

CREATE FUNCTION event_manager.schema_mapping_entry_select_one(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'event_manager', 'public'
    AS $$
DECLARE
   result JSON;
BEGIN
   SELECT row_to_json(t) INTO result
   FROM (
       SELECT "mapping_key", "entry_key", "sort_order", "mapping_group", "mapping_type", "old_name", "new_name", "target_schema", "target_object", "decision", "notes", "created_at", "updated_at"
       FROM schema_mapping_entry
       WHERE schema_mapping_entry."mapping_key" = (p_data->>'mapping_key')::text
   ) t;
   RETURN result;
EXCEPTION
   WHEN OTHERS THEN
        RETURN json_build_object('status', 'error', 'message', SQLERRM);
END;
$$;


--
-- Name: FUNCTION schema_mapping_entry_select_one(p_data json); Type: COMMENT; Schema: event_manager; Owner: -
--

COMMENT ON FUNCTION event_manager.schema_mapping_entry_select_one(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"event_manager","function":"schema_mapping_entry_select_one","sourceHash":"72160492170f7bdfa2c8bb2f3405498603fe4f8f3986b37c1b3e6508648bf6a3","storedDefinitionHash":"ede1cdcce6ab930c4936c4a996f3c60ba2c71960108f98f4b0967cc54ef95a3f","algorithm":"sha256:norm-v1"}';


--
-- Name: schema_mapping_entry_update(json); Type: FUNCTION; Schema: event_manager; Owner: -
--

CREATE FUNCTION event_manager.schema_mapping_entry_update(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'event_manager', 'public'
    AS $$
   DECLARE
       v_data JSON;
       v_count INT;
   BEGIN
       IF json_typeof(p_data) <> 'array' THEN
           v_data := json_build_array(p_data);
       ELSE
           v_data := p_data;
       END IF;

       SELECT json_array_length(v_data) INTO v_count;
       IF v_count > 10 THEN
           RETURN json_build_object('status', 'error', 'message', 'Maximum 10 rows allowed.');
       END IF;

       UPDATE schema_mapping_entry
       SET entry_key = x.entry_key, sort_order = x.sort_order, mapping_group = x.mapping_group, mapping_type = x.mapping_type, old_name = x.old_name, new_name = x.new_name, target_schema = x.target_schema, target_object = x.target_object, decision = x.decision, notes = x.notes, created_at = x.created_at, updated_at = x.updated_at
       FROM json_to_recordset(v_data) AS x(mapping_key text, entry_key text, sort_order int4, mapping_group text, mapping_type text, old_name text, new_name text, target_schema text, target_object text, decision text, notes text, created_at timestamptz, updated_at timestamptz)
       WHERE schema_mapping_entry.mapping_key = x.mapping_key;



       RETURN json_build_object('status', 'success', 'message', 'Record updated successfully');
   EXCEPTION
       WHEN OTHERS THEN
            RETURN json_build_object('status', 'error', 'message', SQLERRM);
   END;
   $$;


--
-- Name: FUNCTION schema_mapping_entry_update(p_data json); Type: COMMENT; Schema: event_manager; Owner: -
--

COMMENT ON FUNCTION event_manager.schema_mapping_entry_update(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"event_manager","function":"schema_mapping_entry_update","sourceHash":"628fd5a11ada47118fcd19f829971d3874b0a6410c2f8a78574c27e653f73873","storedDefinitionHash":"404c4f6c5b7959045ab55f79ed58c23637e769d2ab357cb63b5559fc7c77c85b","algorithm":"sha256:norm-v1"}';


--
-- Name: service_call_log_insert(json); Type: FUNCTION; Schema: event_manager; Owner: -
--

CREATE FUNCTION event_manager.service_call_log_insert(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'event_manager', 'public'
    AS $$
   DECLARE
       v_rows JSON;
       v_count INT;
   BEGIN
       -- Wrap input in an array if it's not already an array.
       IF json_typeof(p_data) <> 'array' THEN
           v_rows := json_build_array(p_data);
       ELSE
           v_rows := p_data;
       END IF;

       -- Check maximum number of rows.
       SELECT json_array_length(v_rows) INTO v_count;
       IF v_count > 1000 THEN
           RETURN json_build_object('status', 'error', 'message', 'Maximum 1000 rows allowed.');
       END IF;

       -- Perform set-based insert using json_to_recordset.
       INSERT INTO "service_call_log" ("id", "registry_owner", "source_id", "source_service_call_type_id", "params", "aws_event_id", "comments", "created_by_id", "created_date", "end_time", "error", "last_updated_by_id", "last_updated_date", "event_engine_guid")
       SELECT x."id", x."registry_owner", x."source_id", x."source_service_call_type_id", x."params", x."aws_event_id", x."comments", x."created_by_id", x."created_date", x."end_time", x."error", x."last_updated_by_id", x."last_updated_date", x."event_engine_guid"
       FROM json_to_recordset(v_rows) AS x("id" uuid, "registry_owner" text, "source_id" int4, "source_service_call_type_id" int4, "params" json, "aws_event_id" uuid, "comments" varchar, "created_by_id" text, "created_date" timestamp, "end_time" timestamp, "error" varchar, "last_updated_by_id" text, "last_updated_date" timestamp, "event_engine_guid" uuid);

       RETURN json_build_object('status', 'success', 'message', 'Rows inserted successfully');
   EXCEPTION
       WHEN OTHERS THEN
            RETURN json_build_object('status', 'error', 'message', SQLERRM);
   END;
   $$;


--
-- Name: FUNCTION service_call_log_insert(p_data json); Type: COMMENT; Schema: event_manager; Owner: -
--

COMMENT ON FUNCTION event_manager.service_call_log_insert(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"event_manager","function":"service_call_log_insert","sourceHash":"6b966511856edea2c3a1a648930f6aad29f8ef5afc75061096f3e7fc4b7c6f09","storedDefinitionHash":"ebb160b7e4dc3c174221375341fdeb51a50913706fa38c5384c5597640280545","algorithm":"sha256:norm-v1"}';


--
-- Name: service_call_log_select_by_created_date(json); Type: FUNCTION; Schema: event_manager; Owner: -
--

CREATE FUNCTION event_manager.service_call_log_select_by_created_date(params json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'event_manager', 'public'
    AS $$
DECLARE
   result JSON;
BEGIN
   SELECT json_agg(row_to_json(t)) INTO result
   FROM (
       SELECT "id", "registry_owner", "source_id", "source_service_call_type_id", "params", "aws_event_id", "comments", "created_by_id", "created_date", "end_time", "error", "last_updated_by_id", "last_updated_date", "event_engine_guid"
       FROM service_call_log
       WHERE service_call_log."created_date" = (params->>'created_date')::timestamp
   ) t;
   RETURN result;
EXCEPTION
   WHEN OTHERS THEN
        RETURN json_build_object('status','error','message',SQLERRM);
END;
$$;


--
-- Name: FUNCTION service_call_log_select_by_created_date(params json); Type: COMMENT; Schema: event_manager; Owner: -
--

COMMENT ON FUNCTION event_manager.service_call_log_select_by_created_date(params json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"event_manager","function":"service_call_log_select_by_created_date","sourceHash":"e1687ceef95c2d5948caf5794793440a8a7eec4ed2e1f17490d6c1c7e13fca0b","storedDefinitionHash":"a8dca5c0869be19658c7043b3c78b1f2c25e317105af89da7e1cf8072d9c7cf6","algorithm":"sha256:norm-v1"}';


--
-- Name: service_call_type_insert(json); Type: FUNCTION; Schema: event_manager; Owner: -
--

CREATE FUNCTION event_manager.service_call_type_insert(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'event_manager', 'public'
    AS $$
   DECLARE
       v_rows JSON;
       v_count INT;
   BEGIN
       -- Wrap input in an array if it's not already an array.
       IF json_typeof(p_data) <> 'array' THEN
           v_rows := json_build_array(p_data);
       ELSE
           v_rows := p_data;
       END IF;

       -- Check maximum number of rows.
       SELECT json_array_length(v_rows) INTO v_count;
       IF v_count > 1000 THEN
           RETURN json_build_object('status', 'error', 'message', 'Maximum 1000 rows allowed.');
       END IF;

       -- Perform set-based insert using json_to_recordset.
       INSERT INTO "service_call_type" ("id", "registry_owner", "source_id", "name", "comments", "created_by_id", "last_modified_by_id", "last_updated_date", "service_call_code", "console_id", "app_id", "is_auth_protected", "onboarding_required", "required_acr_level")
       SELECT x."id", x."registry_owner", x."source_id", x."name", x."comments", x."created_by_id", x."last_modified_by_id", x."last_updated_date", x."service_call_code", x."console_id", x."app_id", x."is_auth_protected", x."onboarding_required", x."required_acr_level"
       FROM json_to_recordset(v_rows) AS x("id" uuid, "registry_owner" text, "source_id" int4, "name" varchar, "comments" varchar, "created_by_id" text, "last_modified_by_id" text, "last_updated_date" timestamp, "service_call_code" text, "console_id" int4, "app_id" int4, "is_auth_protected" bool, "onboarding_required" bool, "required_acr_level" int4);

       RETURN json_build_object('status', 'success', 'message', 'Rows inserted successfully');
   EXCEPTION
       WHEN OTHERS THEN
            RETURN json_build_object('status', 'error', 'message', SQLERRM);
   END;
   $$;


--
-- Name: FUNCTION service_call_type_insert(p_data json); Type: COMMENT; Schema: event_manager; Owner: -
--

COMMENT ON FUNCTION event_manager.service_call_type_insert(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"event_manager","function":"service_call_type_insert","sourceHash":"8a4a1af1323014847001d80efa76acb39e6960ba68b101ff99aa4be064f066bf","storedDefinitionHash":"265f46b82db0b982754c7e0ab54f7d3214ec8b38b4b0d10830b0310333539ac0","algorithm":"sha256:norm-v1"}';


--
-- Name: source_inventory_question(text, text, text, text, bigint); Type: FUNCTION; Schema: event_manager; Owner: -
--

CREATE FUNCTION event_manager.source_inventory_question(p_source_database text, p_source_schema text, p_source_table text, p_target_schema_guess text, p_row_count bigint) RETURNS text
    LANGUAGE sql
    AS $$
    SELECT CASE
        WHEN p_row_count IS NULL THEN 'Count failed; inspect source permissions or table definition.'
        WHEN p_row_count = 0 AND p_target_schema_guess = 'model' THEN 'Model source has zero rows. Confirm whether models live elsewhere or whether model-backed features persist only generated artifacts.'
        WHEN p_target_schema_guess = 'app_security' THEN 'ea_security.access_control is the current service contract; security_dev.public is the legacy physical source being inventoried for app_security.'
        WHEN p_target_schema_guess = 'identity_provider' THEN 'Runtime-owned Keycloak identity-provider support. Keep separate from app_security authorization data.'
        WHEN p_target_schema_guess = 'telemetry' THEN 'Runtime-owned Perch telemetry support.'
        WHEN p_target_schema_guess = 'scheduler' THEN 'Runtime-owned Quartz scheduler persistence. Keep as server recovery support, not product domain data.'
        WHEN p_row_count = 0 THEN 'Source table has zero rows. Question why it is needed before carrying it into EveryArrow.'
        WHEN p_target_schema_guess = 'review' THEN 'No automatic target owner. Review current code, plugin JSON registry, or service registry usage.'
        ELSE NULL
    END
$$;


--
-- Name: source_inventory_release_scope_guess(text); Type: FUNCTION; Schema: event_manager; Owner: -
--

CREATE FUNCTION event_manager.source_inventory_release_scope_guess(p_target_schema_guess text) RETURNS text
    LANGUAGE sql
    AS $$
    SELECT CASE
        WHEN p_target_schema_guess IN ('app_security', 'identity_provider', 'telemetry', 'scheduler') THEN 'internal_runtime'
        WHEN p_target_schema_guess IN ('console', 'connector', 'event_manager', 'model', 'pipeline', 'registry') THEN 'product_runtime'
        ELSE 'review'
    END
$$;


--
-- Name: source_inventory_run_delete(json); Type: FUNCTION; Schema: event_manager; Owner: -
--

CREATE FUNCTION event_manager.source_inventory_run_delete(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'event_manager', 'public'
    AS $$
   DECLARE
       v_data JSON;
   BEGIN
       -- Ensure the input is a JSON object
       IF json_typeof(p_data) <> 'object' THEN
           RETURN json_build_object('status', 'error', 'message', 'Input must be a JSON object.');
       END IF;

       DELETE FROM source_inventory_run
       WHERE source_inventory_run.id = (p_data->>'id')::int8;

       RETURN json_build_object('status', 'success', 'message', 'Record deleted successfully');
   EXCEPTION
       WHEN OTHERS THEN
            RETURN json_build_object('status', 'error', 'message', SQLERRM);
   END;
   $$;


--
-- Name: FUNCTION source_inventory_run_delete(p_data json); Type: COMMENT; Schema: event_manager; Owner: -
--

COMMENT ON FUNCTION event_manager.source_inventory_run_delete(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"event_manager","function":"source_inventory_run_delete","sourceHash":"897e1920240634b5bf75a1bed76da8c67da1837f937db43c91a0259aa44a29f9","storedDefinitionHash":"2f3c3a8e91fd15633291321a78aaf281ce1334f076f599235cc78eacbff3c0f7","algorithm":"sha256:norm-v1"}';


--
-- Name: source_inventory_run_insert(json); Type: FUNCTION; Schema: event_manager; Owner: -
--

CREATE FUNCTION event_manager.source_inventory_run_insert(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'event_manager', 'public'
    AS $$
   DECLARE
       v_rows JSON;
       v_count INT;
   BEGIN
       -- Wrap input in an array if it's not already an array.
       IF json_typeof(p_data) <> 'array' THEN
           v_rows := json_build_array(p_data);
       ELSE
           v_rows := p_data;
       END IF;

       -- Check maximum number of rows.
       SELECT json_array_length(v_rows) INTO v_count;
       IF v_count > 1000 THEN
           RETURN json_build_object('status', 'error', 'message', 'Maximum 1000 rows allowed.');
       END IF;

       -- Perform set-based insert using json_to_recordset.
       INSERT INTO "source_inventory_run" ("inventory_key", "started_at", "completed_at", "status", "notes")
       SELECT COALESCE(x."inventory_key", ('unified-console-source-inventory-2026-06-05'::text)::text), COALESCE(x."started_at", (now())::timestamptz), x."completed_at", COALESCE(x."status", ('running'::text)::text), x."notes"
       FROM json_to_recordset(v_rows) AS x("inventory_key" text, "started_at" timestamptz, "completed_at" timestamptz, "status" text, "notes" text);

       RETURN json_build_object('status', 'success', 'message', 'Rows inserted successfully');
   EXCEPTION
       WHEN OTHERS THEN
            RETURN json_build_object('status', 'error', 'message', SQLERRM);
   END;
   $$;


--
-- Name: FUNCTION source_inventory_run_insert(p_data json); Type: COMMENT; Schema: event_manager; Owner: -
--

COMMENT ON FUNCTION event_manager.source_inventory_run_insert(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"event_manager","function":"source_inventory_run_insert","sourceHash":"ecc040fd9528cf64ecb0ed8cad017ed12178c64479ca0233341f83931481b6ca","storedDefinitionHash":"97c0d7d3f6c7ddcabc18f9db2a25cb39665e9984a3d5cd731982813a7ba2c2b6","algorithm":"sha256:norm-v1"}';


--
-- Name: source_inventory_run_select_one(json); Type: FUNCTION; Schema: event_manager; Owner: -
--

CREATE FUNCTION event_manager.source_inventory_run_select_one(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'event_manager', 'public'
    AS $$
DECLARE
   result JSON;
BEGIN
   SELECT row_to_json(t) INTO result
   FROM (
       SELECT "id", "inventory_key", "started_at", "completed_at", "status", "notes"
       FROM source_inventory_run
       WHERE source_inventory_run."id" = (p_data->>'id')::int8
   ) t;
   RETURN result;
EXCEPTION
   WHEN OTHERS THEN
        RETURN json_build_object('status', 'error', 'message', SQLERRM);
END;
$$;


--
-- Name: FUNCTION source_inventory_run_select_one(p_data json); Type: COMMENT; Schema: event_manager; Owner: -
--

COMMENT ON FUNCTION event_manager.source_inventory_run_select_one(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"event_manager","function":"source_inventory_run_select_one","sourceHash":"571cdfa944dfd3ef47e530a70e70ffbdafe83a6bcc1a93821e358d2590cc5112","storedDefinitionHash":"39430fc4b321383da03a662813bc6c307f1b009708dded94b048d5e23e6d8a06","algorithm":"sha256:norm-v1"}';


--
-- Name: source_inventory_run_update(json); Type: FUNCTION; Schema: event_manager; Owner: -
--

CREATE FUNCTION event_manager.source_inventory_run_update(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'event_manager', 'public'
    AS $$
   DECLARE
       v_data JSON;
       v_count INT;
   BEGIN
       IF json_typeof(p_data) <> 'array' THEN
           v_data := json_build_array(p_data);
       ELSE
           v_data := p_data;
       END IF;

       SELECT json_array_length(v_data) INTO v_count;
       IF v_count > 10 THEN
           RETURN json_build_object('status', 'error', 'message', 'Maximum 10 rows allowed.');
       END IF;

       UPDATE source_inventory_run
       SET inventory_key = x.inventory_key, started_at = x.started_at, completed_at = x.completed_at, status = x.status, notes = x.notes
       FROM json_to_recordset(v_data) AS x(id int8, inventory_key text, started_at timestamptz, completed_at timestamptz, status text, notes text)
       WHERE source_inventory_run.id = x.id;



       RETURN json_build_object('status', 'success', 'message', 'Record updated successfully');
   EXCEPTION
       WHEN OTHERS THEN
            RETURN json_build_object('status', 'error', 'message', SQLERRM);
   END;
   $$;


--
-- Name: FUNCTION source_inventory_run_update(p_data json); Type: COMMENT; Schema: event_manager; Owner: -
--

COMMENT ON FUNCTION event_manager.source_inventory_run_update(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"event_manager","function":"source_inventory_run_update","sourceHash":"b4e8495d3cd77486aa57c7f5d504bd812530546f862bd7ddea7beba4b7c18d74","storedDefinitionHash":"f6958406fdf87b1e871f3e09bd477966aa5125f3a8ca4ec3003f6fd9e34d43f1","algorithm":"sha256:norm-v1"}';


--
-- Name: source_inventory_schema_delete(json); Type: FUNCTION; Schema: event_manager; Owner: -
--

CREATE FUNCTION event_manager.source_inventory_schema_delete(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'event_manager', 'public'
    AS $$
   DECLARE
       v_data JSON;
   BEGIN
       -- Ensure the input is a JSON object
       IF json_typeof(p_data) <> 'object' THEN
           RETURN json_build_object('status', 'error', 'message', 'Input must be a JSON object.');
       END IF;

       DELETE FROM source_inventory_schema
       WHERE source_inventory_schema.run_id = (p_data->>'run_id')::int8;

       RETURN json_build_object('status', 'success', 'message', 'Record deleted successfully');
   EXCEPTION
       WHEN OTHERS THEN
            RETURN json_build_object('status', 'error', 'message', SQLERRM);
   END;
   $$;


--
-- Name: FUNCTION source_inventory_schema_delete(p_data json); Type: COMMENT; Schema: event_manager; Owner: -
--

COMMENT ON FUNCTION event_manager.source_inventory_schema_delete(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"event_manager","function":"source_inventory_schema_delete","sourceHash":"8b8f5893285cacf57e762ebcf1ba2841470531ae5597454837d6691247f17af6","storedDefinitionHash":"e38cd04b483de43fdf7ebbb7d167984356391e4a008e0a1a27a478f4f08d998c","algorithm":"sha256:norm-v1"}';


--
-- Name: source_inventory_schema_insert(json); Type: FUNCTION; Schema: event_manager; Owner: -
--

CREATE FUNCTION event_manager.source_inventory_schema_insert(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'event_manager', 'public'
    AS $$
   DECLARE
       v_rows JSON;
       v_count INT;
   BEGIN
       -- Wrap input in an array if it's not already an array.
       IF json_typeof(p_data) <> 'array' THEN
           v_rows := json_build_array(p_data);
       ELSE
           v_rows := p_data;
       END IF;

       -- Check maximum number of rows.
       SELECT json_array_length(v_rows) INTO v_count;
       IF v_count > 1000 THEN
           RETURN json_build_object('status', 'error', 'message', 'Maximum 1000 rows allowed.');
       END IF;

       -- Perform set-based insert using json_to_recordset.
       INSERT INTO "source_inventory_schema" ("run_id", "source_database", "source_schema", "imported_schema", "import_status", "imported_table_count", "error_message", "checked_at")
       SELECT x."run_id", x."source_database", x."source_schema", x."imported_schema", x."import_status", x."imported_table_count", x."error_message", COALESCE(x."checked_at", (now())::timestamptz)
       FROM json_to_recordset(v_rows) AS x("run_id" int8, "source_database" text, "source_schema" text, "imported_schema" text, "import_status" text, "imported_table_count" int4, "error_message" text, "checked_at" timestamptz);

       RETURN json_build_object('status', 'success', 'message', 'Rows inserted successfully');
   EXCEPTION
       WHEN OTHERS THEN
            RETURN json_build_object('status', 'error', 'message', SQLERRM);
   END;
   $$;


--
-- Name: FUNCTION source_inventory_schema_insert(p_data json); Type: COMMENT; Schema: event_manager; Owner: -
--

COMMENT ON FUNCTION event_manager.source_inventory_schema_insert(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"event_manager","function":"source_inventory_schema_insert","sourceHash":"d5bd22031ef0a24dcd94b194ebeb3d1b02eafc1bd4f1dc8e6aa4a8b4afe0948b","storedDefinitionHash":"373aba3891eb9e9ff6754ba0c8c9aa72a282bb1cdc4cf6cbcfb7d58ba475ceba","algorithm":"sha256:norm-v1"}';


--
-- Name: source_inventory_schema_select_by_run_id(json); Type: FUNCTION; Schema: event_manager; Owner: -
--

CREATE FUNCTION event_manager.source_inventory_schema_select_by_run_id(params json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'event_manager', 'public'
    AS $$
DECLARE
   result JSON;
BEGIN
   SELECT json_agg(row_to_json(t)) INTO result
   FROM (
       SELECT "run_id", "source_database", "source_schema", "imported_schema", "import_status", "imported_table_count", "error_message", "checked_at"
       FROM source_inventory_schema
       WHERE source_inventory_schema."run_id" = (params->>'run_id')::int8
   ) t;
   RETURN result;
EXCEPTION
   WHEN OTHERS THEN
        RETURN json_build_object('status','error','message',SQLERRM);
END;
$$;


--
-- Name: FUNCTION source_inventory_schema_select_by_run_id(params json); Type: COMMENT; Schema: event_manager; Owner: -
--

COMMENT ON FUNCTION event_manager.source_inventory_schema_select_by_run_id(params json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"event_manager","function":"source_inventory_schema_select_by_run_id","sourceHash":"5f7f9272b6cde8334e8a950a991d4dafccadd960b660a7b105fb3caa10622416","storedDefinitionHash":"b2903c98283df2501fc65501140787acc2e4e80b5ac52bf2b49556ad70df2e33","algorithm":"sha256:norm-v1"}';


--
-- Name: source_inventory_schema_select_one(json); Type: FUNCTION; Schema: event_manager; Owner: -
--

CREATE FUNCTION event_manager.source_inventory_schema_select_one(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'event_manager', 'public'
    AS $$
DECLARE
   result JSON;
BEGIN
   SELECT row_to_json(t) INTO result
   FROM (
       SELECT "run_id", "source_database", "source_schema", "imported_schema", "import_status", "imported_table_count", "error_message", "checked_at"
       FROM source_inventory_schema
       WHERE source_inventory_schema."run_id" = (p_data->>'run_id')::int8
   ) t;
   RETURN result;
EXCEPTION
   WHEN OTHERS THEN
        RETURN json_build_object('status', 'error', 'message', SQLERRM);
END;
$$;


--
-- Name: FUNCTION source_inventory_schema_select_one(p_data json); Type: COMMENT; Schema: event_manager; Owner: -
--

COMMENT ON FUNCTION event_manager.source_inventory_schema_select_one(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"event_manager","function":"source_inventory_schema_select_one","sourceHash":"584cf8b2c0f651feba9496e4d11339c0bdab3f70b5b00c98399bae837040344b","storedDefinitionHash":"bf93c3bce537fd66319b1f02cfbbd874e411f42a1d367fc9123093de080b32ef","algorithm":"sha256:norm-v1"}';


--
-- Name: source_inventory_schema_update(json); Type: FUNCTION; Schema: event_manager; Owner: -
--

CREATE FUNCTION event_manager.source_inventory_schema_update(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'event_manager', 'public'
    AS $$
   DECLARE
       v_data JSON;
       v_count INT;
   BEGIN
       IF json_typeof(p_data) <> 'array' THEN
           v_data := json_build_array(p_data);
       ELSE
           v_data := p_data;
       END IF;

       SELECT json_array_length(v_data) INTO v_count;
       IF v_count > 10 THEN
           RETURN json_build_object('status', 'error', 'message', 'Maximum 10 rows allowed.');
       END IF;

       UPDATE source_inventory_schema
       SET source_database = x.source_database, source_schema = x.source_schema, imported_schema = x.imported_schema, import_status = x.import_status, imported_table_count = x.imported_table_count, error_message = x.error_message, checked_at = x.checked_at
       FROM json_to_recordset(v_data) AS x(run_id int8, source_database text, source_schema text, imported_schema text, import_status text, imported_table_count int4, error_message text, checked_at timestamptz)
       WHERE source_inventory_schema.run_id = x.run_id;



       RETURN json_build_object('status', 'success', 'message', 'Record updated successfully');
   EXCEPTION
       WHEN OTHERS THEN
            RETURN json_build_object('status', 'error', 'message', SQLERRM);
   END;
   $$;


--
-- Name: FUNCTION source_inventory_schema_update(p_data json); Type: COMMENT; Schema: event_manager; Owner: -
--

COMMENT ON FUNCTION event_manager.source_inventory_schema_update(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"event_manager","function":"source_inventory_schema_update","sourceHash":"bce407235c902405f6b2454c098ba991970697bbd12bcd3f87e3488d1d99217d","storedDefinitionHash":"8b097172a6a3c92c26661e325ccd5ed56958165bd18a8510f4aae5ae60f616ac","algorithm":"sha256:norm-v1"}';


--
-- Name: source_inventory_suggested_decision(text, bigint); Type: FUNCTION; Schema: event_manager; Owner: -
--

CREATE FUNCTION event_manager.source_inventory_suggested_decision(p_target_schema_guess text, p_row_count bigint) RETURNS text
    LANGUAGE sql
    AS $$
    SELECT CASE
        WHEN p_row_count IS NULL THEN 'count_failed'
        WHEN p_target_schema_guess IN ('app_security', 'identity_provider', 'telemetry', 'scheduler') THEN 'keep_candidate'
        WHEN p_row_count = 0 THEN 'question_empty'
        WHEN p_target_schema_guess = 'review' THEN 'review'
        ELSE 'keep_candidate'
    END
$$;


--
-- Name: source_inventory_table_delete(json); Type: FUNCTION; Schema: event_manager; Owner: -
--

CREATE FUNCTION event_manager.source_inventory_table_delete(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'event_manager', 'public'
    AS $$
   DECLARE
       v_data JSON;
   BEGIN
       -- Ensure the input is a JSON object
       IF json_typeof(p_data) <> 'object' THEN
           RETURN json_build_object('status', 'error', 'message', 'Input must be a JSON object.');
       END IF;

       DELETE FROM source_inventory_table
       WHERE source_inventory_table.run_id = (p_data->>'run_id')::int8;

       RETURN json_build_object('status', 'success', 'message', 'Record deleted successfully');
   EXCEPTION
       WHEN OTHERS THEN
            RETURN json_build_object('status', 'error', 'message', SQLERRM);
   END;
   $$;


--
-- Name: FUNCTION source_inventory_table_delete(p_data json); Type: COMMENT; Schema: event_manager; Owner: -
--

COMMENT ON FUNCTION event_manager.source_inventory_table_delete(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"event_manager","function":"source_inventory_table_delete","sourceHash":"dc5a014c3cfaad269e7a0c378128d6bba81a195dd1f67cd9f6187d560d8d9c31","storedDefinitionHash":"94b04182515fce6618fee91ccad1c8b1c0bc46aa361dcd2c6c9b428e2382d2eb","algorithm":"sha256:norm-v1"}';


--
-- Name: source_inventory_table_insert(json); Type: FUNCTION; Schema: event_manager; Owner: -
--

CREATE FUNCTION event_manager.source_inventory_table_insert(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'event_manager', 'public'
    AS $$
   DECLARE
       v_rows JSON;
       v_count INT;
   BEGIN
       -- Wrap input in an array if it's not already an array.
       IF json_typeof(p_data) <> 'array' THEN
           v_rows := json_build_array(p_data);
       ELSE
           v_rows := p_data;
       END IF;

       -- Check maximum number of rows.
       SELECT json_array_length(v_rows) INTO v_count;
       IF v_count > 1000 THEN
           RETURN json_build_object('status', 'error', 'message', 'Maximum 1000 rows allowed.');
       END IF;

       -- Perform set-based insert using json_to_recordset.
       INSERT INTO "source_inventory_table" ("run_id", "source_database", "source_schema", "source_table", "row_count", "count_status", "target_schema_guess", "suggested_decision", "release_scope_guess", "question", "error_message", "counted_at")
       SELECT x."run_id", x."source_database", x."source_schema", x."source_table", x."row_count", x."count_status", x."target_schema_guess", x."suggested_decision", x."release_scope_guess", x."question", x."error_message", COALESCE(x."counted_at", (now())::timestamptz)
       FROM json_to_recordset(v_rows) AS x("run_id" int8, "source_database" text, "source_schema" text, "source_table" text, "row_count" int8, "count_status" text, "target_schema_guess" text, "suggested_decision" text, "release_scope_guess" text, "question" text, "error_message" text, "counted_at" timestamptz);

       RETURN json_build_object('status', 'success', 'message', 'Rows inserted successfully');
   EXCEPTION
       WHEN OTHERS THEN
            RETURN json_build_object('status', 'error', 'message', SQLERRM);
   END;
   $$;


--
-- Name: FUNCTION source_inventory_table_insert(p_data json); Type: COMMENT; Schema: event_manager; Owner: -
--

COMMENT ON FUNCTION event_manager.source_inventory_table_insert(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"event_manager","function":"source_inventory_table_insert","sourceHash":"37ff9613cf1d89e7fbb15883679f6846cd4142efb2939bf012dd6a145700ab9c","storedDefinitionHash":"e25eb93f3359c4e102435ea5d9804f8fa46ff4c4080a3cc9820f7d417eea6138","algorithm":"sha256:norm-v1"}';


--
-- Name: source_inventory_table_select_by_run_id(json); Type: FUNCTION; Schema: event_manager; Owner: -
--

CREATE FUNCTION event_manager.source_inventory_table_select_by_run_id(params json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'event_manager', 'public'
    AS $$
DECLARE
   result JSON;
BEGIN
   SELECT json_agg(row_to_json(t)) INTO result
   FROM (
       SELECT "run_id", "source_database", "source_schema", "source_table", "row_count", "count_status", "target_schema_guess", "suggested_decision", "release_scope_guess", "question", "error_message", "counted_at"
       FROM source_inventory_table
       WHERE source_inventory_table."run_id" = (params->>'run_id')::int8
   ) t;
   RETURN result;
EXCEPTION
   WHEN OTHERS THEN
        RETURN json_build_object('status','error','message',SQLERRM);
END;
$$;


--
-- Name: FUNCTION source_inventory_table_select_by_run_id(params json); Type: COMMENT; Schema: event_manager; Owner: -
--

COMMENT ON FUNCTION event_manager.source_inventory_table_select_by_run_id(params json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"event_manager","function":"source_inventory_table_select_by_run_id","sourceHash":"347645c109bb0148c35bc2d3095147fdef39fcc6761af85204f18d9e49733536","storedDefinitionHash":"4803072ba8e2c93478e0c6e5f1f9ee74a01462b12beb39dbe877d9555e7b98f8","algorithm":"sha256:norm-v1"}';


--
-- Name: source_inventory_table_select_one(json); Type: FUNCTION; Schema: event_manager; Owner: -
--

CREATE FUNCTION event_manager.source_inventory_table_select_one(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'event_manager', 'public'
    AS $$
DECLARE
   result JSON;
BEGIN
   SELECT row_to_json(t) INTO result
   FROM (
       SELECT "run_id", "source_database", "source_schema", "source_table", "row_count", "count_status", "target_schema_guess", "suggested_decision", "release_scope_guess", "question", "error_message", "counted_at"
       FROM source_inventory_table
       WHERE source_inventory_table."run_id" = (p_data->>'run_id')::int8
   ) t;
   RETURN result;
EXCEPTION
   WHEN OTHERS THEN
        RETURN json_build_object('status', 'error', 'message', SQLERRM);
END;
$$;


--
-- Name: FUNCTION source_inventory_table_select_one(p_data json); Type: COMMENT; Schema: event_manager; Owner: -
--

COMMENT ON FUNCTION event_manager.source_inventory_table_select_one(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"event_manager","function":"source_inventory_table_select_one","sourceHash":"a071be6ad01c11bb2f46d9cea74dac5ba4336762b2a83dc4812c34c806b415af","storedDefinitionHash":"405f12edf1091770040700cd91b5e5f6031404d5f0fb1362240a24e0e4142e2d","algorithm":"sha256:norm-v1"}';


--
-- Name: source_inventory_table_update(json); Type: FUNCTION; Schema: event_manager; Owner: -
--

CREATE FUNCTION event_manager.source_inventory_table_update(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'event_manager', 'public'
    AS $$
   DECLARE
       v_data JSON;
       v_count INT;
   BEGIN
       IF json_typeof(p_data) <> 'array' THEN
           v_data := json_build_array(p_data);
       ELSE
           v_data := p_data;
       END IF;

       SELECT json_array_length(v_data) INTO v_count;
       IF v_count > 10 THEN
           RETURN json_build_object('status', 'error', 'message', 'Maximum 10 rows allowed.');
       END IF;

       UPDATE source_inventory_table
       SET source_database = x.source_database, source_schema = x.source_schema, source_table = x.source_table, row_count = x.row_count, count_status = x.count_status, target_schema_guess = x.target_schema_guess, suggested_decision = x.suggested_decision, release_scope_guess = x.release_scope_guess, question = x.question, error_message = x.error_message, counted_at = x.counted_at
       FROM json_to_recordset(v_data) AS x(run_id int8, source_database text, source_schema text, source_table text, row_count int8, count_status text, target_schema_guess text, suggested_decision text, release_scope_guess text, question text, error_message text, counted_at timestamptz)
       WHERE source_inventory_table.run_id = x.run_id;



       RETURN json_build_object('status', 'success', 'message', 'Record updated successfully');
   EXCEPTION
       WHEN OTHERS THEN
            RETURN json_build_object('status', 'error', 'message', SQLERRM);
   END;
   $$;


--
-- Name: FUNCTION source_inventory_table_update(p_data json); Type: COMMENT; Schema: event_manager; Owner: -
--

COMMENT ON FUNCTION event_manager.source_inventory_table_update(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"event_manager","function":"source_inventory_table_update","sourceHash":"ba8eab0390ea2542129c8c6e4ba7210ebcaab8c430ceb09a0ccb7e275157cd0f","storedDefinitionHash":"d37d158006b3c0bcc54e77543c8290b7855db2986272946969814427216d9ed8","algorithm":"sha256:norm-v1"}';


--
-- Name: source_inventory_target_guess(text, text, text); Type: FUNCTION; Schema: event_manager; Owner: -
--

CREATE FUNCTION event_manager.source_inventory_target_guess(p_source_database text, p_source_schema text, p_source_table text) RETURNS text
    LANGUAGE sql
    AS $$
    SELECT CASE
        WHEN p_source_database = 'security_dev' THEN 'app_security'
        WHEN p_source_database = 'keycloak_db' THEN 'identity_provider'
        WHEN p_source_database = 'everyarrow_development' AND p_source_schema = 'scheduler' THEN 'scheduler'
        WHEN p_source_database = 'perch_dev' AND p_source_schema = 'perch' THEN 'telemetry'
        WHEN p_source_database = 'perch_dev' AND p_source_schema = 'public'
             AND p_source_table LIKE 'service_call%' THEN 'registry'
        WHEN p_source_database = 'everyarrow_development' AND p_source_schema = 'foundry' THEN 'event_manager'
        WHEN p_source_database = 'everyarrow_development' AND p_source_schema = 'model' THEN 'model'
        WHEN p_source_database = 'everyarrow_development'
             AND p_source_schema = 'tap'
             AND p_source_table IN (
                 'customer_server',
                 'supported_servers',
                 'supported_server_properties',
                 'server_strategies'
             ) THEN 'connector'
        WHEN p_source_database = 'everyarrow_development'
             AND p_source_schema = 'tap'
             AND p_source_table LIKE 'pipeline_metadata%' THEN 'pipeline'
        WHEN p_source_database = 'everyarrow_development' AND p_source_schema = 'ea_ux' THEN 'console'
        WHEN p_source_database = 'everyarrow_development' AND p_source_schema = 'public'
             AND p_source_table IN (
                 'console_user',
                 'wizard',
                 'code_template'
             ) THEN 'console'
        WHEN p_source_database = 'everyarrow_development' AND p_source_schema = 'public'
             AND p_source_table LIKE 'service_call%' THEN 'registry'
        ELSE 'review'
    END
$$;


--
-- Name: add_messages_to_job(json); Type: FUNCTION; Schema: perch; Owner: -
--

CREATE FUNCTION perch.add_messages_to_job(params json) RETURNS json
    LANGUAGE plpgsql
    AS $$
DECLARE
    var_execution_id uuid := cast(params->>'execution_id' as uuid);
    var_new_messages jsonb := cast(params->'messages' as jsonb);
BEGIN
    -- Check if the job execution exists
    IF NOT EXISTS (
        SELECT 1
        FROM perch.instrument_unit iu
        JOIN perch.instrument_execution ie ON ie.instrument_unit_id = iu.id
        WHERE ie.id = var_execution_id
        AND iu.type = 'j'
    ) THEN
        RAISE EXCEPTION 'No job execution found for the specified id %', var_execution_id;
    END IF;

    -- Update the custom_json_object, appending new messages to the existing array
    UPDATE perch.instrument_execution
    SET custom_json_object = jsonb_set(
                                COALESCE(custom_json_object::jsonb, '{}'::jsonb),
                                '{messages}',
                                COALESCE(
                                    (custom_json_object->'messages')::jsonb || var_new_messages,
                                    var_new_messages
                                )::jsonb,
                                true
                            )
    WHERE id = var_execution_id;

    -- Return a JSON object indicating success
    RETURN '{"success": true}';
END;
$$;


--
-- Name: add_messages_to_task(json); Type: FUNCTION; Schema: perch; Owner: -
--

CREATE FUNCTION perch.add_messages_to_task(params json) RETURNS json
    LANGUAGE plpgsql
    AS $$
DECLARE
    var_execution_id uuid := cast(params->>'execution_id' as uuid);
    var_new_messages jsonb := cast(params->'messages' as jsonb);
BEGIN
    -- Check if the task execution exists
    IF NOT EXISTS (
        SELECT 1
        FROM perch.instrument_unit iu
        JOIN perch.instrument_execution ie ON ie.instrument_unit_id = iu.id
        WHERE ie.id = var_execution_id
        AND iu.type = 't'
    ) THEN
        RAISE EXCEPTION 'No task execution found for the specified id %', var_execution_id;
    END IF;

    -- Update the custom_json_object, appending new messages to the existing array
    UPDATE perch.instrument_execution
    SET custom_json_object = jsonb_set(
                                COALESCE(custom_json_object::jsonb, '{}'::jsonb),
                                '{messages}',
                                COALESCE(
                                    (custom_json_object->'messages')::jsonb || var_new_messages,
                                    var_new_messages
                                )::jsonb,
                                true
                            )
    WHERE id = var_execution_id;

    -- Return a JSON object indicating success
    RETURN '{"success": true}';
END;
$$;


--
-- Name: add_statistics_to_job(json); Type: FUNCTION; Schema: perch; Owner: -
--

CREATE FUNCTION perch.add_statistics_to_job(params json) RETURNS json
    LANGUAGE plpgsql
    AS $$
DECLARE
    var_execution_id uuid := cast(params->>'execution_id' as uuid);
    var_new_statistics jsonb := cast(params->'statistics' as jsonb);
BEGIN
    -- Check if the job execution exists
    IF NOT EXISTS (
        SELECT 1
        FROM perch.instrument_unit iu
        JOIN perch.instrument_execution ie ON ie.instrument_unit_id = iu.id
        WHERE ie.id = var_execution_id
        AND iu.type = 'j'
    ) THEN
        RAISE EXCEPTION 'No job execution found for the specified id %', var_execution_id;
    END IF;

    -- Update the custom_json_object, appending new messages to the existing array
   UPDATE perch.instrument_execution
        SET custom_json_object = jsonb_set(
                                    COALESCE(custom_json_object::jsonb, '{}'::jsonb),
                                    '{statistics}',
                                    COALESCE(
                                        (custom_json_object->'statistics')::jsonb, '{}'::jsonb
                                    ) || var_new_statistics,
                                    true
                                )
    WHERE id = var_execution_id;

    -- Return a JSON object indicating success
    RETURN '{"success": true}';
END;
$$;


--
-- Name: add_statistics_to_task(json); Type: FUNCTION; Schema: perch; Owner: -
--

CREATE FUNCTION perch.add_statistics_to_task(params json) RETURNS json
    LANGUAGE plpgsql
    AS $$
DECLARE
    var_execution_id uuid := cast(params->>'execution_id' as uuid);
    var_new_statistics jsonb := cast(params->'statistics' as jsonb);
BEGIN
    -- Check if the task execution exists
    IF NOT EXISTS (
        SELECT 1
        FROM perch.instrument_unit iu
        JOIN perch.instrument_execution ie ON ie.instrument_unit_id = iu.id
        WHERE ie.id = var_execution_id
        AND iu.type = 't'
    ) THEN
        RAISE EXCEPTION 'No task execution found for the specified id%', var_execution_id;
    END IF;

    -- Update the custom_json_object, appending new messages to the existing array
   UPDATE perch.instrument_execution
        SET custom_json_object = jsonb_set(
                                    COALESCE(custom_json_object::jsonb, '{}'::jsonb),
                                    '{statistics}',
                                    COALESCE(
                                        (custom_json_object->'statistics')::jsonb, '{}'::jsonb
                                    ) || var_new_statistics,
                                    true
                                )
    WHERE id = var_execution_id;

    -- Return a JSON object indicating success
    RETURN '{"success": true}';
END;
$$;


--
-- Name: create_group(json); Type: FUNCTION; Schema: perch; Owner: -
--

CREATE FUNCTION perch.create_group(params json) RETURNS json
    LANGUAGE plpgsql
    AS $$
DECLARE
    var_customer_id uuid := NULLIF(trim(params->>'customer_id'), '')::uuid;
    var_name varchar := NULLIF(trim(params->>'name'), '');
    var_application_name varchar := NULLIF(trim(params->>'application_name'), '');
    var_system_name varchar := NULLIF(trim(params->>'system_name'), '');
    var_description varchar := NULLIF(trim(params->>'description'), '');
    var_environment varchar := NULLIF(trim(params->>'environment'), '');
    var_enabled boolean := coalesce(NULLIF(params->>'enabled', '')::boolean, false);
    var_environment_id integer;
    var_group_id uuid;
BEGIN
    IF var_customer_id IS NULL THEN
        RAISE EXCEPTION 'customer_id is required to create a Perch group.';
    END IF;
    IF var_name IS NULL THEN
        RAISE EXCEPTION 'name is required to create a Perch group.';
    END IF;
    IF var_application_name IS NULL THEN
        RAISE EXCEPTION 'application_name is required to create a Perch group.';
    END IF;

    SELECT id INTO var_environment_id
    FROM perch.environment
    WHERE var_environment IS NOT NULL
      AND lower("name") = lower(var_environment)
    LIMIT 1;

    INSERT INTO perch.instrument_unit (
        customer_id, name, application_name, system_name, description,
        enabled, created_at, updated_at, type, environment_id
    )
    VALUES (
        var_customer_id, var_name, var_application_name, var_system_name, var_description,
        var_enabled, localtimestamp, localtimestamp, 'g', var_environment_id
    )
    ON CONFLICT DO NOTHING
    RETURNING id INTO var_group_id;

    IF var_group_id IS NULL THEN
        SELECT id INTO var_group_id
        FROM perch.instrument_unit
        WHERE customer_id = var_customer_id
          AND lower(trim(name)) = lower(var_name)
          AND lower(trim(application_name)) = lower(var_application_name)
          AND lower(trim(type)) = 'g'
        ORDER BY created_at ASC NULLS LAST, id ASC
        LIMIT 1;
    END IF;

    IF var_group_id IS NULL THEN
        RAISE EXCEPTION 'Perch group could not be created or resolved.';
    END IF;

    RETURN json_build_object('group_id', var_group_id);
END
$$;


--
-- Name: create_job(json); Type: FUNCTION; Schema: perch; Owner: -
--

CREATE FUNCTION perch.create_job(params json) RETURNS json
    LANGUAGE plpgsql
    AS $$
DECLARE
    var_customer_id uuid := NULLIF(trim(params->>'customer_id'), '')::uuid;
    var_name varchar := NULLIF(trim(params->>'name'), '');
    var_application_name varchar := NULLIF(trim(params->>'application_name'), '');
    var_system_name varchar := NULLIF(trim(params->>'system_name'), '');
    var_description varchar := NULLIF(trim(params->>'description'), '');
    var_environment varchar := NULLIF(trim(params->>'environment'), '');
    var_enabled boolean := coalesce(NULLIF(params->>'enabled', '')::boolean, false);
    var_group_id uuid := NULLIF(NULLIF(trim(params->>'group_id'), ''), 'null')::uuid;
    var_environment_id integer;
    var_job_id uuid;
BEGIN
    IF var_customer_id IS NULL THEN
        RAISE EXCEPTION 'customer_id is required to create a Perch job.';
    END IF;
    IF var_name IS NULL THEN
        RAISE EXCEPTION 'name is required to create a Perch job.';
    END IF;
    IF var_application_name IS NULL THEN
        RAISE EXCEPTION 'application_name is required to create a Perch job.';
    END IF;
    IF var_group_id IS NOT NULL AND NOT EXISTS (
        SELECT 1 FROM perch.instrument_unit
        WHERE id = var_group_id
          AND customer_id = var_customer_id
          AND lower(trim(type)) = 'g'
    ) THEN
        RAISE EXCEPTION 'Group does not exist for this customer.';
    END IF;

    SELECT id INTO var_environment_id
    FROM perch.environment
    WHERE var_environment IS NOT NULL
      AND lower("name") = lower(var_environment)
    LIMIT 1;

    INSERT INTO perch.instrument_unit (
        customer_id, name, application_name, system_name, description,
        enabled, created_at, updated_at, type, parent_id, environment_id
    )
    VALUES (
        var_customer_id, var_name, var_application_name, var_system_name, var_description,
        var_enabled, localtimestamp, localtimestamp, 'j', var_group_id, var_environment_id
    )
    ON CONFLICT DO NOTHING
    RETURNING id INTO var_job_id;

    IF var_job_id IS NULL THEN
        SELECT id INTO var_job_id
        FROM perch.instrument_unit
        WHERE customer_id = var_customer_id
          AND lower(trim(name)) = lower(var_name)
          AND lower(trim(application_name)) = lower(var_application_name)
          AND lower(trim(type)) = 'j'
        ORDER BY created_at ASC NULLS LAST, id ASC
        LIMIT 1;
    END IF;

    IF var_job_id IS NULL THEN
        RAISE EXCEPTION 'Perch job could not be created or resolved.';
    END IF;

    RETURN json_build_object('job_id', var_job_id);
END
$$;


--
-- Name: create_task(json); Type: FUNCTION; Schema: perch; Owner: -
--

CREATE FUNCTION perch.create_task(params json) RETURNS json
    LANGUAGE plpgsql
    AS $$
DECLARE
    var_customer_id uuid := NULLIF(trim(params->>'customer_id'), '')::uuid;
    var_name varchar := NULLIF(trim(params->>'name'), '');
    var_application_name varchar := NULLIF(trim(params->>'application_name'), '');
    var_system_name varchar := NULLIF(trim(params->>'system_name'), '');
    var_description varchar := NULLIF(trim(params->>'description'), '');
    var_environment varchar := NULLIF(trim(params->>'environment'), '');
    var_enabled boolean := coalesce(NULLIF(params->>'enabled', '')::boolean, false);
    var_job_id uuid := NULLIF(NULLIF(trim(params->>'job_id'), ''), 'null')::uuid;
    var_environment_id integer;
    var_task_id uuid;
BEGIN
    IF var_customer_id IS NULL THEN
        RAISE EXCEPTION 'customer_id is required to create a Perch task.';
    END IF;
    IF var_name IS NULL THEN
        RAISE EXCEPTION 'name is required to create a Perch task.';
    END IF;
    IF var_application_name IS NULL THEN
        RAISE EXCEPTION 'application_name is required to create a Perch task.';
    END IF;
    IF var_job_id IS NOT NULL AND NOT EXISTS (
        SELECT 1 FROM perch.instrument_unit
        WHERE id = var_job_id
          AND customer_id = var_customer_id
          AND lower(trim(type)) = 'j'
    ) THEN
        RAISE EXCEPTION 'Job does not exist for this customer.';
    END IF;

    SELECT id INTO var_environment_id
    FROM perch.environment
    WHERE var_environment IS NOT NULL
      AND lower("name") = lower(var_environment)
    LIMIT 1;

    INSERT INTO perch.instrument_unit (
        customer_id, name, application_name, system_name, description,
        enabled, created_at, updated_at, type, parent_id, environment_id
    )
    VALUES (
        var_customer_id, var_name, var_application_name, var_system_name, var_description,
        var_enabled, localtimestamp, localtimestamp, 't', var_job_id, var_environment_id
    )
    ON CONFLICT DO NOTHING
    RETURNING id INTO var_task_id;

    IF var_task_id IS NULL THEN
        SELECT id INTO var_task_id
        FROM perch.instrument_unit
        WHERE customer_id = var_customer_id
          AND lower(trim(name)) = lower(var_name)
          AND lower(trim(application_name)) = lower(var_application_name)
          AND lower(trim(type)) = 't'
        ORDER BY created_at ASC NULLS LAST, id ASC
        LIMIT 1;
    END IF;

    IF var_task_id IS NULL THEN
        RAISE EXCEPTION 'Perch task could not be created or resolved.';
    END IF;

    RETURN json_build_object('task_id', var_task_id);
END
$$;


--
-- Name: delete_group(json); Type: FUNCTION; Schema: perch; Owner: -
--

CREATE FUNCTION perch.delete_group(params json) RETURNS json
    LANGUAGE plpgsql
    AS $$
DECLARE
    affected_rows integer;
    instrument_unit_id uuid := cast(params->>'group_id' as uuid);
    var_customer_id uuid := cast(params->>'customer_id' as uuid);
BEGIN
    -- Ensure the group exists and belongs to the customer
    IF NOT EXISTS (
        SELECT 1
        FROM perch.instrument_unit iu
        WHERE iu.id = instrument_unit_id
        AND iu.customer_id = var_customer_id
        AND lower(iu.type) = 'g'
    ) THEN
        RAISE EXCEPTION 'Group does not exist.';
    END IF;

    -- Delete the group
    WITH result AS (
        DELETE FROM perch.instrument_unit iu
        WHERE iu.id = instrument_unit_id
        RETURNING 1
    )
    SELECT INTO affected_rows count(result.*) FROM result;

    -- Check if the operation was successful or not
    IF affected_rows != 1 THEN
        RAISE EXCEPTION 'Could not delete group.';
    ELSE
        RETURN '{"success": true}';
    END IF;
END
$$;


--
-- Name: delete_instrument_execution_insert(json); Type: FUNCTION; Schema: perch; Owner: -
--

CREATE FUNCTION perch.delete_instrument_execution_insert(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'perch', 'public'
    AS $$
   DECLARE
       v_rows JSON;
       v_count INT;
   BEGIN
       -- Wrap input in an array if it's not already an array.
       IF json_typeof(p_data) <> 'array' THEN
           v_rows := json_build_array(p_data);
       ELSE
           v_rows := p_data;
       END IF;

       -- Check maximum number of rows.
       SELECT json_array_length(v_rows) INTO v_count;
       IF v_count > 1000 THEN
           RETURN json_build_object('status', 'error', 'message', 'Maximum 1000 rows allowed.');
       END IF;

       -- Perform set-based insert using json_to_recordset.
       INSERT INTO "delete_instrument_execution" ("id", "instrument_unit_id", "start_time", "end_time", "exception", "runtime_env", "custom_json_object", "customer_id", "parent_id", "traffic_classification")
       SELECT x."id", x."instrument_unit_id", x."start_time", x."end_time", x."exception", x."runtime_env", x."custom_json_object", x."customer_id", x."parent_id", COALESCE(x."traffic_classification", 'unclassified')
       FROM json_to_recordset(v_rows) AS x("id" uuid, "instrument_unit_id" uuid, "start_time" timestamp, "end_time" timestamp, "exception" text, "runtime_env" varchar, "custom_json_object" jsonb, "customer_id" uuid, "parent_id" uuid, "traffic_classification" varchar);

       RETURN json_build_object('status', 'success', 'message', 'Rows inserted successfully');
   EXCEPTION
       WHEN OTHERS THEN
            RETURN json_build_object('status', 'error', 'message', SQLERRM);
   END;
   $$;


--
-- Name: FUNCTION delete_instrument_execution_insert(p_data json); Type: COMMENT; Schema: perch; Owner: -
--

COMMENT ON FUNCTION perch.delete_instrument_execution_insert(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"perch","function":"delete_instrument_execution_insert","sourceHash":"804501782c3e6203b8c90f0eabf32870366242894f6d08ec5b0036d4c4b5f552","storedDefinitionHash":"583a40bacb62f770a84fe646e443d712ecf6f79c8a618d919a83686d8dd0481e","algorithm":"sha256:norm-v1"}';


--
-- Name: end_group(json); Type: FUNCTION; Schema: perch; Owner: -
--

CREATE FUNCTION perch.end_group(params json) RETURNS json
    LANGUAGE plpgsql
    AS $$
DECLARE
    var_group_execution_id uuid := cast(params->>'group_execution_id' as uuid);
    var_end_time timestamp without time zone := localtimestamp;
    var_exception varchar := trim(params->>'exception');
    var_enabled boolean;
    var_existing_group_execution_id uuid;
    var_existing_end_time timestamp without time zone;
BEGIN
    SELECT iu.enabled, ie.id, ie.end_time
    INTO var_enabled, var_existing_group_execution_id, var_existing_end_time
    FROM perch.instrument_unit iu
    JOIN perch.instrument_execution ie ON ie.instrument_unit_id = iu.id
    WHERE lower(iu.type) = 'g'
      AND ie.id = var_group_execution_id;

    IF var_existing_group_execution_id IS NULL THEN
        RAISE EXCEPTION 'No group execution found with specified group execution id.';
    ELSIF var_existing_end_time IS NOT NULL THEN
        RAISE EXCEPTION 'Group has already ended.';
    ELSIF var_enabled != true THEN
        RAISE EXCEPTION 'Group is not enabled.';
    END IF;

    UPDATE perch.instrument_execution
    SET end_time = var_end_time,
        "exception" = var_exception
    WHERE id = var_group_execution_id;

    WITH child_jobs AS (
        SELECT id
        FROM perch.instrument_execution
        WHERE parent_id = var_group_execution_id
    ),
    ended_jobs AS (
        UPDATE perch.instrument_execution
        SET end_time = var_end_time,
            "exception" = var_exception
        WHERE id IN (SELECT id FROM child_jobs)
          AND end_time IS NULL
        RETURNING id
    )
    UPDATE perch.instrument_execution
    SET end_time = var_end_time,
        "exception" = var_exception
    WHERE parent_id IN (
        SELECT id FROM child_jobs
        UNION
        SELECT id FROM ended_jobs
    )
      AND end_time IS NULL;

    RETURN '{"success" : true}';
END
$$;


--
-- Name: end_job(json); Type: FUNCTION; Schema: perch; Owner: -
--

CREATE FUNCTION perch.end_job(params json) RETURNS json
    LANGUAGE plpgsql
    AS $$
DECLARE
    var_job_execution_id uuid := cast(params->>'job_execution_id' as uuid);
    var_end_time timestamp without time zone := localtimestamp;
    var_exception varchar := trim(params->>'exception');
    var_enabled boolean;
    var_existing_job_execution_id uuid;
    var_existing_end_time timestamp without time zone;
BEGIN
    SELECT iu.enabled, ie.id, ie.end_time
    INTO var_enabled, var_existing_job_execution_id, var_existing_end_time
    FROM perch.instrument_unit iu
    JOIN perch.instrument_execution ie ON ie.instrument_unit_id = iu.id
    WHERE lower(iu.type) = 'j'
      AND ie.id = var_job_execution_id;

    IF var_existing_job_execution_id IS NULL THEN
        RAISE EXCEPTION 'No job execution found with specified job execution id.';
    ELSIF var_existing_end_time IS NOT NULL THEN
        RAISE EXCEPTION 'Job has already ended.';
    ELSIF var_enabled != true THEN
        RAISE EXCEPTION 'Job is not enabled.';
    END IF;

    UPDATE perch.instrument_execution
    SET end_time = var_end_time,
        "exception" = var_exception
    WHERE id = var_job_execution_id;

    UPDATE perch.instrument_execution
    SET end_time = var_end_time,
        "exception" = var_exception
    WHERE parent_id = var_job_execution_id
      AND end_time IS NULL;

    RETURN '{"success" : true}';
END
$$;


--
-- Name: end_task(json); Type: FUNCTION; Schema: perch; Owner: -
--

CREATE FUNCTION perch.end_task(params json) RETURNS json
    LANGUAGE plpgsql
    AS $$
DECLARE
    var_task_execution_id uuid := cast(params->>'task_execution_id' as uuid);
    var_end_time timestamp without time zone := localtimestamp;
    var_exception varchar := trim(params->>'exception');
    var_enabled boolean;
    var_existing_task_execution_id uuid;
    var_existing_end_time timestamp without time zone;
BEGIN
    SELECT INTO var_enabled, var_existing_task_execution_id, var_existing_end_time
        iu.enabled, ie.id, ie.end_time
    FROM perch.instrument_unit iu,
         perch.instrument_execution ie
    WHERE ie.instrument_unit_id = iu.id
    AND lower(iu.type) = 't'
    AND ie.id = var_task_execution_id;

    IF var_existing_task_execution_id IS NULL THEN
        RAISE EXCEPTION 'No task execution found with specified task execution id.';
    ELSIF var_existing_end_time IS NOT NULL THEN
        RAISE EXCEPTION 'Task has already ended.';
    ELSIF var_enabled != true THEN
        RAISE EXCEPTION 'Task is not enabled.';
    END IF;

    UPDATE perch.instrument_execution
    SET end_time = var_end_time, "exception" = var_exception
    WHERE id = var_task_execution_id;

    IF NOT FOUND THEN
        RAISE EXCEPTION 'Task execution could not be ended.';
    ELSE
        RETURN '{"success" : true}';
    END IF;
END
$$;


--
-- Name: environment_insert(json); Type: FUNCTION; Schema: perch; Owner: -
--

CREATE FUNCTION perch.environment_insert(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'perch', 'public'
    AS $$
   DECLARE
       v_rows JSON;
       v_count INT;
   BEGIN
       -- Wrap input in an array if it's not already an array.
       IF json_typeof(p_data) <> 'array' THEN
           v_rows := json_build_array(p_data);
       ELSE
           v_rows := p_data;
       END IF;

       -- Check maximum number of rows.
       SELECT json_array_length(v_rows) INTO v_count;
       IF v_count > 1000 THEN
           RETURN json_build_object('status', 'error', 'message', 'Maximum 1000 rows allowed.');
       END IF;

       -- Perform set-based insert using json_to_recordset.
       INSERT INTO "environment" ("id", "name")
       SELECT x."id", x."name"
       FROM json_to_recordset(v_rows) AS x("id" int4, "name" varchar);

       RETURN json_build_object('status', 'success', 'message', 'Rows inserted successfully');
   EXCEPTION
       WHEN OTHERS THEN
            RETURN json_build_object('status', 'error', 'message', SQLERRM);
   END;
   $$;


--
-- Name: FUNCTION environment_insert(p_data json); Type: COMMENT; Schema: perch; Owner: -
--

COMMENT ON FUNCTION perch.environment_insert(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"perch","function":"environment_insert","sourceHash":"b7eb4afb6a133f246bafa7df9da313d2a280cb92bf25d781378cee35d6a2c7df","storedDefinitionHash":"0eb5898ad4d8bba99494137e2e809748e5914af276648ea19b67ac0e0635e381","algorithm":"sha256:norm-v1"}';


--
-- Name: get_all_instrument_unit_application_names(json); Type: FUNCTION; Schema: perch; Owner: -
--

CREATE FUNCTION perch.get_all_instrument_unit_application_names(params json) RETURNS json
    LANGUAGE plpgsql
    AS $$
declare
	result_json json;
begin
	select into
	result_json
	json_agg(distinct iu.application_name) filter (where iu.application_name is not null)
	from perch.instrument_unit iu
	where iu.customer_id = (params->>'customer_id')::uuid;

	if result_json is null then
		return '[]';
	else
		return result_json;
	end if;
end
$$;


--
-- Name: get_all_instrument_unit_system_names(json); Type: FUNCTION; Schema: perch; Owner: -
--

CREATE FUNCTION perch.get_all_instrument_unit_system_names(params json) RETURNS json
    LANGUAGE plpgsql
    AS $$
declare
	result_json json;
begin
	select into
	result_json
	json_agg(distinct iu.system_name) filter (where iu.system_name is not null)
	from perch.instrument_unit iu
	where iu.customer_id = (params->>'customer_id')::uuid;

	if result_json is null then
		return '[]';
	else
		return result_json;
	end if;
end
$$;


--
-- Name: get_average_duration_of_job_executions(json); Type: FUNCTION; Schema: perch; Owner: -
--

CREATE FUNCTION perch.get_average_duration_of_job_executions(params json) RETURNS json
    LANGUAGE plpgsql
    AS $$
declare
	var_application_name character varying := params->>'application_name';
	var_system_name character varying := params->>'system_name';
	var_start_time timestamp without time zone := cast(params->>'start_time' as timestamp without time zone);
	var_end_time timestamp without time zone := cast(params->>'end_time' as timestamp without time zone);
	var_limit int := cast(params->>'limit' as int);
	var_environment varchar := trim(params->>'environment');
	var_data json;
begin
	select json_agg(sq.*)
	into var_data
	from (select ie1.start_time::date as "date", iu1."name" as "name", avg(extract(epoch from ie1.end_time - ie1.start_time)) as "duration"
			from perch.instrument_unit iu1
			join perch.instrument_execution ie1 on ie1.instrument_unit_id = iu1.id
			where (var_start_time is null or ie1.start_time >= var_start_time)
			and (var_end_time is null or ie1.start_time <= var_end_time)
			and iu1.id in (select iu2.id
							from perch.instrument_unit iu2
							join perch.instrument_execution ie2 on ie2.instrument_unit_id = iu2.id
							join perch.environment e on iu2.environment_Id = e.id
							where iu2.type = 'j'
							and iu2.customer_id = (params->>'customer_id')::uuid
							and (var_environment is null or lower(e."name") = lower(var_environment))
							and (var_application_name is null or iu2.application_name = var_application_name)
							and (var_system_name is null or iu2.system_name = var_system_name)
							and (var_start_time is null or ie2.start_time >= var_start_time)
							and (var_end_time is null or ie2.start_time <= var_end_time)
							group by iu2.id
							order by count(ie2.id) desc
							limit case when var_limit is null then 10 else var_limit end)
			group by "date", "job"
			order by "date") sq;

	if var_data is null then
		var_data := '[]';
	end if;

	return var_data;
end;
$$;


--
-- Name: get_environments(json); Type: FUNCTION; Schema: perch; Owner: -
--

CREATE FUNCTION perch.get_environments(params json) RETURNS json
    LANGUAGE plpgsql
    AS $$
declare
	result_json_string varchar;
begin
	select coalesce(json_agg(json_build_object('id', e.id, 'name', e."name")), '[]'::json)::varchar
	into result_json_string
	from perch.environment e;

	return result_json_string;
end
$$;


--
-- Name: get_fastest_jobs(json); Type: FUNCTION; Schema: perch; Owner: -
--

CREATE FUNCTION perch.get_fastest_jobs(params json) RETURNS json
    LANGUAGE plpgsql
    AS $$
declare
	var_application_name character varying := params->>'application_name';
	var_system_name character varying := params->>'system_name';
	var_start_time timestamp without time zone := cast(params->>'start_time' as timestamp without time zone);
	var_end_time timestamp without time zone := cast(params->>'end_time' as timestamp without time zone);
	var_limit int := cast(params->>'limit' as int);
	var_environment varchar := trim(params->>'environment');
	var_data json;
begin
	select into
	var_data
	json_agg(sq2.*)
	from (select *
			from (select distinct on (iu.name) iu.*, extract(epoch from ie.end_time - ie.start_time) as duration
					from perch.instrument_unit iu
					join perch.instrument_execution ie on ie.instrument_unit_id = iu.id
					join perch.environment e on iu.environment_id = e.id
					where iu.type = 'j'
					and ie.end_time is not null
					and iu.customer_id = (params->>'customer_id')::uuid
					and (var_environment is null or lower(e."name") = lower(var_environment))
					and (var_application_name is null or iu.application_name = var_application_name)
					and (var_system_name is null or iu.system_name = var_system_name)
					and (var_start_time is null or ie.start_time >= var_start_time)
					and (var_end_time is null or ie.end_time <= var_end_time)
					order by iu."name"
					) sq1
			order by duration asc
			limit case when var_limit is null then 10 else var_limit end
			) sq2;

	if var_data is null then
		var_data := '[]';
	end if;

	return var_data;
end;
$$;


--
-- Name: get_fastest_jobs_by_average_duration(json); Type: FUNCTION; Schema: perch; Owner: -
--

CREATE FUNCTION perch.get_fastest_jobs_by_average_duration(params json) RETURNS json
    LANGUAGE plpgsql
    AS $$
declare
	var_application_name character varying := params->>'application_name';
	var_system_name character varying := params->>'system_name';
	var_start_time timestamp without time zone := cast(params->>'start_time' as timestamp without time zone);
	var_end_time timestamp without time zone := cast(params->>'end_time' as timestamp without time zone);
	var_limit int := cast(params->>'limit' as int);
	var_environment varchar := trim(params->>'environment');
	var_data json;
begin
	select into
	var_data
	json_agg(sq2.*)
	from (select *
			from (select iu.*, avg(extract(epoch from ie.end_time - ie.start_time)) as duration
					from perch.instrument_unit iu
					join perch.instrument_execution ie on ie.instrument_unit_id = iu.id
					join perch.environment e on iu.environment_id = e.id
					where iu.type = 'j'
					and ie.end_time is not null
					and iu.customer_id = (params->>'customer_id')::uuid
					and (var_environment is null or lower(e."name") = lower(var_environment))
					and (var_application_name is null or iu.application_name = var_application_name)
					and (var_system_name is null or iu.system_name = var_system_name)
					and (var_start_time is null or ie.start_time >= var_start_time)
					and (var_end_time is null or ie.end_time <= var_end_time)
					group by iu.id, iu.customer_id, iu."name", iu.application_name,
						iu.system_name, iu.description, iu."type", iu.parent_id,
						iu.enabled, iu.created_at, iu.updated_at, iu.environment_id,
						iu.is_system
					order by iu."name"
					) sq1
			order by duration asc
			limit case when var_limit is null then 10 else var_limit end
			) sq2;

	if var_data is null then
		var_data := '[]';
	end if;

	return var_data;
end;
$$;


--
-- Name: get_group(json); Type: FUNCTION; Schema: perch; Owner: -
--

CREATE FUNCTION perch.get_group(params json) RETURNS json
    LANGUAGE plpgsql
    AS $$
DECLARE
    var_group_id uuid := cast(params->>'group_id' as uuid);
    var_customer_id uuid := cast(params->>'customer_id' as uuid);
    result_json_string varchar;
BEGIN

    SELECT INTO result_json_string
    json_build_object(
        'group_id', iu.id,
        'name', iu.name,
        'application_name', iu.application_name,
        'system_name', iu.system_name,
        'description', iu.description,
        'environment', e."name",
        'enabled', iu.enabled,
        'created_at', iu.created_at,
        'updated_at', iu.updated_at,
        'customer_id', iu.customer_id
    )::varchar
    FROM perch.instrument_unit iu
    JOIN perch.environment e ON iu.environment_id = e.id
    WHERE iu.id = var_group_id
    AND lower(iu.type) = 'g';

    RETURN result_json_string;
END
$$;


--
-- Name: get_group_by_name(json); Type: FUNCTION; Schema: perch; Owner: -
--

CREATE FUNCTION perch.get_group_by_name(params json) RETURNS json
    LANGUAGE plpgsql
    AS $$
DECLARE
    var_customer_id uuid := NULLIF(trim(params->>'customer_id'), '')::uuid;
    var_group_name varchar := NULLIF(trim(params->>'group_name'), '');
    var_application_name varchar := NULLIF(trim(params->>'application_name'), '');
    var_system_name varchar := NULLIF(trim(params->>'system_name'), '');
    var_environment varchar := NULLIF(trim(params->>'environment'), '');
    result_json json;
BEGIN
    IF var_customer_id IS NULL THEN
        RAISE EXCEPTION 'customer_id is required to resolve a Perch group.';
    END IF;
    IF var_group_name IS NULL THEN
        RAISE EXCEPTION 'group_name is required to resolve a Perch group.';
    END IF;

    SELECT json_build_object(
        'group_id', iu.id,
        'name', iu.name,
        'application_name', iu.application_name,
        'system_name', iu.system_name,
        'description', iu.description,
        'environment', e."name",
        'enabled', iu.enabled,
        'created_at', iu.created_at,
        'updated_at', iu.updated_at,
        'customer_id', iu.customer_id
    )
    INTO result_json
    FROM perch.instrument_unit iu
    LEFT JOIN perch.environment e ON iu.environment_id = e.id
    WHERE iu.customer_id = var_customer_id
      AND lower(trim(iu.name)) = lower(var_group_name)
      AND lower(trim(iu.type)) = 'g'
      AND (var_application_name IS NULL OR lower(trim(iu.application_name)) = lower(var_application_name))
      AND (var_system_name IS NULL OR lower(coalesce(trim(iu.system_name), '')) = lower(var_system_name))
      AND (var_environment IS NULL OR lower(coalesce(e."name", '')) = lower(var_environment))
    ORDER BY iu.created_at ASC NULLS LAST, iu.id ASC
    LIMIT 1;

    RETURN COALESCE(result_json, '{}'::json);
END
$$;


--
-- Name: get_groups(json); Type: FUNCTION; Schema: perch; Owner: -
--

CREATE FUNCTION perch.get_groups(params json) RETURNS json
    LANGUAGE plpgsql
    AS $$
DECLARE
    var_customer_id uuid := cast(params->>'customer_id' as uuid);
    result_json_string varchar;
BEGIN

    -- Unified query with conditional group_id filtering
    SELECT INTO result_json_string
    json_agg(sq1.*)::varchar
    FROM (
        SELECT
            iu.id as "group_id",
            iu."name",
            iu.application_name,
            iu.system_name,
            iu.description,
            e."name" as "environment",
            iu.enabled,
            iu.created_at,
            iu.updated_at,
            iu.customer_id
        FROM
            perch.instrument_unit iu
        JOIN
            perch.environment e ON iu.environment_id = e.id
        WHERE
            lower(iu.type) = 'g'
            AND iu.customer_id = var_customer_id
    ) sq1;

    IF result_json_string IS NULL THEN
        RETURN '[]';
    ELSE
        RETURN result_json_string;
    END IF;
END
$$;


--
-- Name: get_instrument_executions(json); Type: FUNCTION; Schema: perch; Owner: -
--

CREATE FUNCTION perch.get_instrument_executions(params json) RETURNS jsonb
    LANGUAGE plpgsql
    AS $$
DECLARE
    var_ids jsonb := params->'ids'; -- Extract the IDs array from the params JSON
    result_json jsonb;
BEGIN
    -- Ensure the provided IDs array is valid
    IF var_ids IS NULL OR jsonb_array_length(var_ids) = 0 THEN
        RETURN '[]'::jsonb; -- Return an empty JSON array if no IDs are provided
    END IF;

    -- Fetch rows from perch.instrument_execution where id is in the provided array
    SELECT jsonb_agg(ie)
    INTO result_json
    FROM perch.instrument_execution ie
    WHERE ie.id IN (
        SELECT jsonb_array_elements_text(var_ids)::uuid
    );

    -- Return the aggregated JSON result
    RETURN COALESCE(result_json, '[]'::jsonb);
END
$$;


--
-- Name: get_instrument_executions_by_parent_id(json); Type: FUNCTION; Schema: perch; Owner: -
--

CREATE FUNCTION perch.get_instrument_executions_by_parent_id(params json) RETURNS jsonb
    LANGUAGE plpgsql
    AS $$
DECLARE
    result_json jsonb;
BEGIN

    SELECT jsonb_agg(ie)
    INTO result_json
    FROM perch.instrument_execution ie
	WHERE ie.parent_id = (params->>'parent_id')::uuid
       AND ie.customer_id = (params->>'customer_id')::uuid;

    -- Return the aggregated JSON result
    RETURN COALESCE(result_json, '[]'::jsonb);
END
$$;


--
-- Name: get_instrument_executions_by_unit_parent_id(json); Type: FUNCTION; Schema: perch; Owner: -
--

CREATE FUNCTION perch.get_instrument_executions_by_unit_parent_id(params json) RETURNS jsonb
    LANGUAGE plpgsql
    AS $$
DECLARE
    result_json jsonb;
BEGIN
    SELECT jsonb_agg(ie)
    INTO result_json
    FROM perch.instrument_execution ie
    INNER JOIN perch.instrument_unit iu ON iu.parent_id = (params->>'parent_id')::uuid
      AND iu.id = ie.instrument_unit_id
      AND ie.customer_id = (params->>'customer_id')::uuid;
    RETURN COALESCE(result_json, '[]'::jsonb);
END
$$;


--
-- Name: get_instrument_unit_executions(json); Type: FUNCTION; Schema: perch; Owner: -
--

CREATE FUNCTION perch.get_instrument_unit_executions(params json) RETURNS jsonb
    LANGUAGE plpgsql
    AS $$
DECLARE
    result_json jsonb;
BEGIN
    SELECT jsonb_agg(ie)
    INTO result_json
    FROM perch.instrument_execution ie
    WHERE ie.instrument_unit_id = (params->>'id')::uuid
      AND ie.customer_id = (params->>'customer_id')::uuid;
    RETURN COALESCE(result_json, '[]'::jsonb);
END
$$;


--
-- Name: get_instrument_unit_last_executions_by_name(json); Type: FUNCTION; Schema: perch; Owner: -
--

CREATE FUNCTION perch.get_instrument_unit_last_executions_by_name(params json) RETURNS json
    LANGUAGE plpgsql
    AS $$
DECLARE
	result_json jsonb;
       names_list varchar[];
   var_customer_id uuid := cast(params->>'customer_id' as uuid);
begin
	SELECT ARRAY_AGG(elem)
      INTO names_list
      FROM json_array_elements_text(params->'names') AS elem;

    -- Unified query with conditional group_id filtering
    with "rows" as (
        SELECT jsonb_build_object(
                'name', iu."name",
                'start_time', max(ie.start_time)
            ) as "row"
        INTO result_json
        from perch.instrument_unit iu
        join perch.instrument_execution ie on ie.instrument_unit_id = iu.id
        where iu."name" = any(names_list)
       and iu.customer_id = var_customer_id
          group by iu."name"
      ) select jsonb_agg(r."row")
      from "rows" r;

    IF result_json IS NULL THEN
        RETURN '[]';
    ELSE
        RETURN result_json;
    END IF;
END
$$;


--
-- Name: get_job(json); Type: FUNCTION; Schema: perch; Owner: -
--

CREATE FUNCTION perch.get_job(params json) RETURNS json
    LANGUAGE plpgsql
    AS $$
DECLARE
    var_job_id uuid := cast(params->>'job_id' as uuid);
    var_customer_id uuid := cast(params->>'customer_id' as uuid);
    result_json_string varchar;
BEGIN
    SELECT INTO result_json_string
    json_build_object(
        'job_id', iu.id,
        'name', iu.name,
        'application_name', iu.application_name,
        'system_name', iu.system_name,
        'description', iu.description,
        'environment', e."name",
        'enabled', iu.enabled,
        'created_at', iu.created_at,
        'updated_at', iu.updated_at,
        'customer_id', iu.customer_id,
        'group_id', iu.parent_id
    )::varchar
    FROM perch.instrument_unit iu
    JOIN perch.environment e ON iu.environment_id = e.id
    WHERE iu.id = var_job_id
    AND lower(iu.type) = 'j';

    IF result_json_string IS NULL THEN
		RAISE EXCEPTION 'No job found with specified id.';
	ELSE
        RETURN result_json_string;
	END IF;
END
$$;


--
-- Name: get_job_by_name(json); Type: FUNCTION; Schema: perch; Owner: -
--

CREATE FUNCTION perch.get_job_by_name(params json) RETURNS json
    LANGUAGE plpgsql
    AS $$
DECLARE
    var_customer_id uuid := NULLIF(trim(params->>'customer_id'), '')::uuid;
    var_job_name varchar := NULLIF(trim(params->>'job_name'), '');
    var_group_id uuid := NULLIF(NULLIF(trim(params->>'group_id'), ''), 'null')::uuid;
    var_application_name varchar := NULLIF(trim(params->>'application_name'), '');
    var_system_name varchar := NULLIF(trim(params->>'system_name'), '');
    var_environment varchar := NULLIF(trim(params->>'environment'), '');
    result_json json;
BEGIN
    IF var_customer_id IS NULL THEN
        RAISE EXCEPTION 'customer_id is required to resolve a Perch job.';
    END IF;
    IF var_job_name IS NULL THEN
        RAISE EXCEPTION 'job_name is required to resolve a Perch job.';
    END IF;

    SELECT json_build_object(
        'job_id', iu.id,
        'name', iu.name,
        'application_name', iu.application_name,
        'system_name', iu.system_name,
        'description', iu.description,
        'environment', e."name",
        'enabled', iu.enabled,
        'created_at', iu.created_at,
        'updated_at', iu.updated_at,
        'customer_id', iu.customer_id,
        'group_id', iu.parent_id
    )
    INTO result_json
    FROM perch.instrument_unit iu
    LEFT JOIN perch.environment e ON iu.environment_id = e.id
    WHERE iu.customer_id = var_customer_id
      AND lower(trim(iu.name)) = lower(var_job_name)
      AND lower(trim(iu.type)) = 'j'
      AND (var_group_id IS NULL OR iu.parent_id = var_group_id)
      AND (var_application_name IS NULL OR lower(trim(iu.application_name)) = lower(var_application_name))
      AND (var_system_name IS NULL OR lower(coalesce(trim(iu.system_name), '')) = lower(var_system_name))
      AND (var_environment IS NULL OR lower(coalesce(e."name", '')) = lower(var_environment))
    ORDER BY iu.created_at ASC NULLS LAST, iu.id ASC
    LIMIT 1;

    RETURN COALESCE(result_json, '{}'::json);
END
$$;


--
-- Name: get_job_executions_average_duration_grouped_by_date(json); Type: FUNCTION; Schema: perch; Owner: -
--

CREATE FUNCTION perch.get_job_executions_average_duration_grouped_by_date(params json) RETURNS json
    LANGUAGE plpgsql
    AS $$
declare
	var_application_name character varying := params->>'application_name';
	var_system_name character varying := params->>'system_name';
	var_start_time timestamp without time zone := cast(params->>'start_time' as timestamp without time zone);
	var_end_time timestamp without time zone := cast(params->>'end_time' as timestamp without time zone);
	var_limit int := cast(params->>'limit' as int);
	var_environment varchar := trim(params->>'environment');
	var_data json;
begin
	select json_agg(sq.*)
	into var_data
	from (select ie1.start_time::date as "date", iu1."name" as "name", avg(extract(epoch from ie1.end_time - ie1.start_time)) as "duration"
			from perch.instrument_unit iu1
			join perch.instrument_execution ie1 on ie1.instrument_unit_id = iu1.id
			where (var_start_time is null or ie1.start_time >= var_start_time)
			and (var_end_time is null or ie1.start_time <= var_end_time)
			and iu1.id in (select iu2.id
							from perch.instrument_unit iu2
							join perch.instrument_execution ie2 on ie2.instrument_unit_id = iu2.id
							join perch.environment e on iu2.environment_Id = e.id
							where iu2.type = 'j'
							and iu2.customer_id = (params->>'customer_id')::uuid
							and (var_environment is null or lower(e."name") = lower(var_environment))
							and (var_application_name is null or iu2.application_name = var_application_name)
							and (var_system_name is null or iu2.system_name = var_system_name)
							and (var_start_time is null or ie2.start_time >= var_start_time)
							and (var_end_time is null or ie2.start_time <= var_end_time)
							group by iu2.id
							order by count(ie2.id) desc
							limit case when var_limit is null then 10 else var_limit end)
			group by "date", "name"
			order by "date") sq;

	if var_data is null then
		var_data := '[]';
	end if;

	return var_data;
end;
$$;


--
-- Name: get_job_executions_count(json); Type: FUNCTION; Schema: perch; Owner: -
--

CREATE FUNCTION perch.get_job_executions_count(params json) RETURNS json
    LANGUAGE plpgsql
    AS $$
declare
	var_application_name varchar := params->>'application_name';
	var_system_name varchar := params->>'system_name';
	var_start_time timestamp without time zone := cast(params->>'start_time' as timestamp without time zone);
	var_end_time timestamp without time zone := cast(params->>'end_time' as timestamp without time zone);
	var_environment varchar := trim(params->>'environment');
	var_hide_internal_traffic boolean := coalesce(NULLIF(params->>'hide_internal_traffic', '')::boolean, false);
	var_data json;
begin
	select count(ie.id)
	into var_data
	from perch.instrument_unit iu
	join perch.instrument_execution ie on iu.id = ie.instrument_unit_id
	join perch.environment e on iu.environment_id = e.id
	where iu."type" = 'j'
	and iu.customer_id = (params->>'customer_id')::uuid
	and (var_environment is null or lower(e."name") = lower(var_environment))
	and (var_application_name is null or iu.application_name = var_application_name)
	and (var_system_name is null or iu.system_name = var_system_name)
	and (var_start_time is null or ie.start_time >= var_start_time)
	and (var_end_time is null or ie.end_time <= var_end_time)
	and (not var_hide_internal_traffic or ie.traffic_classification <> 'platform_internal');

	if var_data is null then
		var_data := 0;
	end if;

	return var_data;
end;
$$;


--
-- Name: get_job_executions_count_grouped_by_date(json); Type: FUNCTION; Schema: perch; Owner: -
--

CREATE FUNCTION perch.get_job_executions_count_grouped_by_date(params json) RETURNS json
    LANGUAGE plpgsql
    AS $$
declare
	var_application_name character varying := params->>'application_name';
	var_system_name character varying := params->>'system_name';
	var_start_time timestamp without time zone := cast(params->>'start_time' as timestamp without time zone);
	var_end_time timestamp without time zone := cast(params->>'end_time' as timestamp without time zone);
	var_limit int := cast(params->>'limit' as int);
	var_environment varchar := trim(params->>'environment');
	var_data json;
begin

	select json_agg(sq.*)
	into var_data
	from (select ie1.start_time::date as "date", iu1."name" as "name", count(ie1.id) as "count"
			from perch.instrument_unit iu1
			join perch.instrument_execution ie1 on ie1.instrument_unit_id = iu1.id
			where (var_start_time is null or ie1.start_time >= var_start_time)
			and (var_end_time is null or ie1.start_time <= var_end_time)
			and iu1.id in (select iu2.id
							from perch.instrument_unit iu2
							join perch.instrument_execution ie2 on ie2.instrument_unit_id = iu2.id
							join perch.environment e on iu2.environment_Id = e.id
							where iu2.type = 'j'
							and iu2.customer_id = (params->>'customer_id')::uuid
							and (var_environment is null or lower(e."name") = lower(var_environment))
							and (var_application_name is null or iu2.application_name = var_application_name)
							and (var_system_name is null or iu2.system_name = var_system_name)
							and (var_start_time is null or ie2.start_time >= var_start_time)
							and (var_end_time is null or ie2.start_time <= var_end_time)
							group by iu2.id
							order by count(ie2.id) desc
							limit case when var_limit is null then 10 else var_limit end)
			group by "date", "name"
			order by "date") sq;

	if var_data is null then
		var_data := '[]';
	end if;

	return var_data;
end;
$$;


--
-- Name: get_jobs(json); Type: FUNCTION; Schema: perch; Owner: -
--

CREATE FUNCTION perch.get_jobs(params json) RETURNS json
    LANGUAGE plpgsql
    AS $$
DECLARE
    var_customer_id uuid := cast(params->>'customer_id' as uuid);
    var_group_id uuid := NULLIF(params->>'group_id', 'null')::uuid;
    result_json_string varchar;
BEGIN

    -- Unified query with conditional group_id filtering
    SELECT INTO result_json_string
    json_agg(sq1.*)::varchar
    FROM (
        SELECT
            iu.id as "job_id",
            iu."name",
            iu.application_name,
            iu.system_name,
            iu.description,
            e."name" as "environment",
            iu.enabled,
            iu.created_at,
            iu.updated_at,
            iu.customer_id,
            iu.parent_id as "group_id"
        FROM
            perch.instrument_unit iu
        JOIN
            perch.environment e ON iu.environment_id = e.id
        WHERE
            (var_group_id IS NOT NULL AND iu.parent_id = var_group_id) OR
            (var_group_id IS NULL AND iu.parent_id IS NULL)
            AND lower(iu.type) = 'j'
            AND iu.customer_id = var_customer_id
    ) sq1;

    IF result_json_string IS NULL THEN
        RETURN '[]';
    ELSE
        RETURN result_json_string;
    END IF;
END
$$;


--
-- Name: get_jobs_metrics(json); Type: FUNCTION; Schema: perch; Owner: -
--

CREATE FUNCTION perch.get_jobs_metrics(params json) RETURNS json
    LANGUAGE plpgsql
    AS $$
DECLARE
    result_json jsonb;
       id_list UUID[];
BEGIN
	SELECT ARRAY_AGG(elem::UUID)
      INTO id_list
      FROM json_array_elements_text(params->'jobIds') AS elem;

    with jobs_metrics as (
		select iuj.id,
		iuj.name,
		max(iej.start_time) as "last_execution_date",
		count(iej.*) as "executions",
		coalesce(sum((iej.custom_json_object->'statistics'->>'bytes')::int), 0) as "bytes",
		coalesce(sum((iej.custom_json_object->'statistics'->>'rows')::int), 0) as "rows"
		from perch.instrument_unit iuj
		join perch.instrument_execution iej on iej.instrument_unit_id = iuj.id
		where iuj.id = any(id_list)
		group by iuj.id, iuj.name
	), tasks_metrics as (
		select iut.parent_id as "job_id",
		coalesce(sum((iet.custom_json_object->'statistics'->>'bytes')::int), 0) as "bytes",
		coalesce(sum((iet.custom_json_object->'statistics'->>'rows')::int), 0) as "rows"
		from perch.instrument_unit iut
		join perch.instrument_execution iet on iet.instrument_unit_id = iut.id
		where iut.parent_id = any(id_list)
		group by iut.parent_id
	)
	select jsonb_agg(
				jsonb_build_object(
					'id', jm.id,
					'name', jm.name,
					'last_execution_date', jm.last_execution_date,
					'executions', jm.executions,
					'bytes', jm.bytes + tm.bytes,
					'rows', jm."rows" + tm."rows"
				)
			)
	into result_json
	from jobs_metrics jm
	join tasks_metrics tm on jm.id = tm.job_id;


    IF result_json IS NULL THEN
        RETURN '[]';
    ELSE
        RETURN result_json;
    END IF;
END
$$;


--
-- Name: get_jobs_success_rate(json); Type: FUNCTION; Schema: perch; Owner: -
--

CREATE FUNCTION perch.get_jobs_success_rate(params json) RETURNS json
    LANGUAGE plpgsql
    AS $$
declare
	var_application_name character varying := params->>'application_name';
	var_system_name character varying := params->>'system_name';
	var_start_time timestamp without time zone := cast(params->>'start_time' as timestamp without time zone);
	var_end_time timestamp without time zone := cast(params->>'end_time' as timestamp without time zone);
	var_environment varchar := trim(params->>'environment');
	var_hide_internal_traffic boolean := coalesce(NULLIF(params->>'hide_internal_traffic', '')::boolean, false);
	var_data json;
	var_exception_count int;
	var_execution_count int;
begin
	select count(ie.exception), count(ie.id)
	into
	var_exception_count, var_execution_count
	from perch.instrument_unit iu
	join perch.instrument_execution ie on ie.instrument_unit_id = iu.id
	join perch.environment e on iu.environment_id = e.id
	where iu.type = 'j'
	and iu.customer_id = (params->>'customer_id')::uuid
	and (var_environment is null or lower(e."name") = lower(var_environment))
	and (var_application_name is null or iu.application_name = var_application_name)
	and (var_system_name is null or iu.system_name = var_system_name)
	and (var_start_time is null or ie.start_time >= var_start_time)
	and (var_end_time is null or ie.end_time <= var_end_time)
	and (not var_hide_internal_traffic or ie.traffic_classification <> 'platform_internal');

	if var_execution_count = 0 then
		var_data := 0;
	else
		var_data := (1.0 - (var_exception_count::decimal/var_execution_count::decimal)) * 100;
	end if;

	if var_data is null then
		var_data := 0;
	end if;

	return var_data;
end;
$$;


--
-- Name: get_jobs_with_most_errors(json); Type: FUNCTION; Schema: perch; Owner: -
--

CREATE FUNCTION perch.get_jobs_with_most_errors(params json) RETURNS json
    LANGUAGE plpgsql
    AS $$
declare
	var_application_name character varying := params->>'application_name';
	var_system_name character varying := params->>'system_name';
	var_start_time timestamp without time zone := cast(params->>'start_time' as timestamp without time zone);
	var_end_time timestamp without time zone := cast(params->>'end_time' as timestamp without time zone);
	var_limit int := cast(params->>'limit' as int);
	var_environment varchar := trim(params->>'environment');
	var_data json;
begin
	select into
	var_data
	json_agg(sq1.*)
	from (select iu.*, count(ie.exception) as count
		from perch.instrument_unit iu
		join perch.instrument_execution ie on ie.instrument_unit_id = iu.id
		join perch.environment e on iu.environment_id = e.id
		where iu.type = 'j'
		and iu.customer_id = (params->>'customer_id')::uuid
		and (var_environment is null or lower(e."name") = lower(var_environment))
		and (var_application_name is null or iu.application_name = var_application_name)
		and (var_system_name is null or iu.system_name = var_system_name)
		and (var_start_time is null or ie.start_time >= var_start_time)
		and (var_end_time is null or ie.end_time <= var_end_time)
		group by iu.id, iu.customer_id, iu."name", iu.application_name,
			iu.system_name, iu.description, iu."type", iu.parent_id,
			iu.enabled, iu.created_at, iu.updated_at, iu.environment_id,
			iu.is_system
		having count(ie.exception) != 0
		order by count desc
		limit case when var_limit is null then 10 else var_limit end) sq1;

	if var_data is null then
		var_data := '[]';
	end if;

	return var_data;
end;
$$;


--
-- Name: get_latest_job_executions(json); Type: FUNCTION; Schema: perch; Owner: -
--

CREATE FUNCTION perch.get_latest_job_executions(params json) RETURNS json
    LANGUAGE plpgsql
    AS $$
declare
	var_application_name character varying := params->>'application_name';
	var_system_name character varying := params->>'system_name';
	var_environment varchar := trim(params->>'environment');
	var_start_time timestamp without time zone := cast(params->>'start_time' as timestamp without time zone);
	var_end_time timestamp without time zone := cast(params->>'end_time' as timestamp without time zone);
	var_hide_internal_traffic boolean := coalesce(NULLIF(params->>'hide_internal_traffic', '')::boolean, false);
	var_latest_executions_limit int := 10;
	var_data json;
begin

with jobs as (
    select
        iu.name,
        iu.application_name,
        iu.system_name,
        ie.id as "execution_id",
        iu.id as "job_id",
        row_number() over (
            partition by iu.name,
            iu.application_name,
            iu.system_name
            order by
                ie.start_time desc
        ) as row_num
     from perch.instrument_unit iu
	join perch.instrument_execution ie on ie.instrument_unit_id = iu.id
	join perch.environment e on iu.environment_id = e.id
	where iu.type = 'j'
	and iu.customer_id = (params->>'customer_id')::uuid
	and (var_environment is null or lower(e."name") = lower(var_environment))
	and (var_application_name is null or iu.application_name = var_application_name)
	and (var_system_name is null or iu.system_name = var_system_name)
	and (var_start_time is null or ie.start_time >= var_start_time)
	and (var_end_time is null or ie.start_time <= var_end_time)
	and (not var_hide_internal_traffic or ie.traffic_classification <> 'platform_internal')
),
latest_executions as (
    select
        *
    from
        jobs
    where
        row_num <= var_latest_executions_limit
),
execution_statistics as (
    select
        le.name,
        le.application_name,
        le.system_name,
        iej.exception,
        iej.start_time as "start_at",
        le.row_num,
        nullif(
            iej.custom_json_object::jsonb->'statistics',
            '{}'::jsonb
        ) as statistics
    from
        latest_executions le
        left join perch.instrument_execution iej on le.execution_id = iej.id
        left join perch.instrument_unit iut on iut.parent_id = le.job_id
        left join perch.instrument_execution iet on iet.instrument_unit_id = iut.id
    group by
        le.name,
        le.application_name,
        le.system_name,
        iej.id,
        iej.exception,
        iej.start_time,
        iej.custom_json_object,
        le.row_num
),
aggregated_statistics as (
    select
        json_build_object(
            'job',
            js.name,
            'application',
            js.application_name,
            'system',
            js.system_name,
            'executions',
            json_agg(
                json_build_object(
                    'execution_number',
                    js.row_num,
                    'successful',
                    js.exception is null,
                    'exception',
                    js.exception,
                    'start_at',
                    js.start_at,
                    'statistics',
                    js.statistics
                )
            )
        ) as aggregated_statistics
    from
        execution_statistics js
    group by
        js.name,
        js.application_name,
        js.system_name
)
select
    json_agg("as".aggregated_statistics) into var_data
from
    aggregated_statistics as "as";

	if var_data is null then
		var_data := '[]';
	end if;

	return var_data;
end;
$$;


--
-- Name: get_least_executed_jobs(json); Type: FUNCTION; Schema: perch; Owner: -
--

CREATE FUNCTION perch.get_least_executed_jobs(params json) RETURNS json
    LANGUAGE plpgsql
    AS $$
declare
	var_application_name character varying := params->>'application_name';
	var_system_name character varying := params->>'system_name';
	var_start_time timestamp without time zone := cast(params->>'start_time' as timestamp without time zone);
	var_end_time timestamp without time zone := cast(params->>'end_time' as timestamp without time zone);
	var_limit int := cast(params->>'limit' as int);
	var_environment varchar := trim(params->>'environment');
	var_data json;
begin
	select into
	var_data
	json_agg(sq1.*)
	from (select iu.*, count(ie.id) as count
		from perch.instrument_unit iu
		join perch.instrument_execution ie on ie.instrument_unit_id = iu.id
		join perch.environment e on iu.environment_id = e.id
		where iu.type = 'j'
		and iu.customer_id = (params->>'customer_id')::uuid
		and (var_environment is null or lower(e."name") = lower(var_environment))
		and (var_application_name is null or iu.application_name = var_application_name)
		and (var_system_name is null or iu.system_name = var_system_name)
		and (var_start_time is null or ie.start_time >= var_start_time)
		and (var_end_time is null or ie.end_time <= var_end_time)
		group by iu.id, iu.customer_id, iu."name", iu.application_name,
			iu.system_name, iu.description, iu."type", iu.parent_id,
			iu.enabled, iu.created_at, iu.updated_at, iu.environment_id,
			iu.is_system
		having count(ie.id) != 0
		order by count asc
		limit case when var_limit is null then 10 else var_limit end) sq1;

	if var_data is null then
		var_data := '[]';
	end if;

	return var_data;
end;
$$;


--
-- Name: get_most_executed_jobs(json); Type: FUNCTION; Schema: perch; Owner: -
--

CREATE FUNCTION perch.get_most_executed_jobs(params json) RETURNS json
    LANGUAGE plpgsql
    AS $$
declare
	var_customer_id uuid;
	var_application_name character varying := params->>'application_name';
	var_system_name character varying := params->>'system_name';
	var_start_time timestamp without time zone := cast(params->>'start_time' as timestamp without time zone);
	var_end_time timestamp without time zone := cast(params->>'end_time' as timestamp without time zone);
	var_limit int := cast(params->>'limit' as int);
	var_environment varchar := trim(params->>'environment');
	requesting_user_id uuid;
	var_data json;
begin
	select into
	var_data
	json_agg(sq1.*)
	from (select iu.*, count(ie.id) as count
		from perch.instrument_unit iu
		join perch.instrument_execution ie on ie.instrument_unit_id = iu.id
		join perch.environment e on iu.environment_id = e.id
		where iu.type = 'j'
		and iu.customer_id = (params->>'customer_id')::uuid
		and (var_environment is null or lower(e."name") = lower(var_environment))
		and (var_application_name is null or iu.application_name = var_application_name)
		and (var_system_name is null or iu.system_name = var_system_name)
		and (var_start_time is null or ie.start_time >= var_start_time)
		and (var_end_time is null or ie.end_time <= var_end_time)
		group by iu.id, iu.customer_id, iu."name", iu.application_name,
			iu.system_name, iu.description, iu."type", iu.parent_id,
			iu.enabled, iu.created_at, iu.updated_at, iu.environment_id,
			iu.is_system
		order by count desc
		limit case when var_limit is null then 10 else var_limit end) sq1;

	if var_data is null then
		var_data := '[]';
	end if;

	return var_data;
end;
$$;


--
-- Name: get_slowest_jobs(json); Type: FUNCTION; Schema: perch; Owner: -
--

CREATE FUNCTION perch.get_slowest_jobs(params json) RETURNS json
    LANGUAGE plpgsql
    AS $$
declare
	var_application_name character varying := params->>'application_name';
	var_system_name character varying := params->>'system_name';
	var_start_time timestamp without time zone := cast(params->>'start_time' as timestamp without time zone);
	var_end_time timestamp without time zone := cast(params->>'end_time' as timestamp without time zone);
	var_limit int := cast(params->>'limit' as int);
	var_environment varchar := trim(params->>'environment');
	var_data json;
begin
	select into
	var_data
	json_agg(sq2.*)
	from (select *
			from (select distinct on (iu.name) iu.*, extract(epoch from ie.end_time - ie.start_time) as duration
					from perch.instrument_unit iu
					join perch.instrument_execution ie on ie.instrument_unit_id = iu.id
					join perch.environment e on iu.environment_id = e.id
					where iu.type = 'j'
					and ie.end_time is not null
					and iu.customer_id = (params->>'customer_id')::uuid
					and (var_environment is null or lower(e."name") = lower(var_environment))
					and (var_application_name is null or iu.application_name = var_application_name)
					and (var_system_name is null or iu.system_name = var_system_name)
					and (var_start_time is null or ie.start_time >= var_start_time)
					and (var_end_time is null or ie.end_time <= var_end_time)
					order by iu."name"
					) sq1
			order by duration desc
			limit case when var_limit is null then 10 else var_limit end
			) sq2;

	if var_data is null then
		var_data := '[]';
	end if;

	return var_data;
end;
$$;


--
-- Name: get_slowest_jobs_by_average_duration(json); Type: FUNCTION; Schema: perch; Owner: -
--

CREATE FUNCTION perch.get_slowest_jobs_by_average_duration(params json) RETURNS json
    LANGUAGE plpgsql
    AS $$
declare
	var_application_name character varying := params->>'application_name';
	var_system_name character varying := params->>'system_name';
	var_start_time timestamp without time zone := cast(params->>'start_time' as timestamp without time zone);
	var_end_time timestamp without time zone := cast(params->>'end_time' as timestamp without time zone);
	var_limit int := cast(params->>'limit' as int);
	var_environment varchar := trim(params->>'environment');
	var_data json;
begin
	select into
	var_data
	json_agg(sq2.*)
	from (select *
			from (select iu.*, avg(extract(epoch from ie.end_time - ie.start_time)) as duration
					from perch.instrument_unit iu
					join perch.instrument_execution ie on ie.instrument_unit_id = iu.id
					join perch.environment e on iu.environment_id = e.id
					where iu.type = 'j'
					and ie.end_time is not null
					and iu.customer_id = (params->>'customer_id')::uuid
					and (var_environment is null or lower(e."name") = lower(var_environment))
					and (var_application_name is null or iu.application_name = var_application_name)
					and (var_system_name is null or iu.system_name = var_system_name)
					and (var_start_time is null or ie.start_time >= var_start_time)
					and (var_end_time is null or ie.end_time <= var_end_time)
					group by iu.id, iu.customer_id, iu."name", iu.application_name,
						iu.system_name, iu.description, iu."type", iu.parent_id,
						iu.enabled, iu.created_at, iu.updated_at, iu.environment_id,
						iu.is_system
					order by iu."name"
					) sq1
			order by duration desc
			limit case when var_limit is null then 10 else var_limit end
			) sq2;

	if var_data is null then
		var_data := '[]';
	end if;

	return var_data;
end;
$$;


--
-- Name: get_task_by_name(json); Type: FUNCTION; Schema: perch; Owner: -
--

CREATE FUNCTION perch.get_task_by_name(params json) RETURNS json
    LANGUAGE plpgsql
    AS $$
DECLARE
    var_customer_id uuid := NULLIF(trim(params->>'customer_id'), '')::uuid;
    var_task_name varchar := NULLIF(trim(params->>'task_name'), '');
    var_job_id uuid := NULLIF(NULLIF(trim(params->>'job_id'), ''), 'null')::uuid;
    var_application_name varchar := NULLIF(trim(params->>'application_name'), '');
    var_system_name varchar := NULLIF(trim(params->>'system_name'), '');
    var_environment varchar := NULLIF(trim(params->>'environment'), '');
    result_json json;
BEGIN
    IF var_customer_id IS NULL THEN
        RAISE EXCEPTION 'customer_id is required to resolve a Perch task.';
    END IF;
    IF var_task_name IS NULL THEN
        RAISE EXCEPTION 'task_name is required to resolve a Perch task.';
    END IF;

    SELECT json_build_object(
        'task_id', iu.id,
        'name', iu.name,
        'application_name', iu.application_name,
        'system_name', iu.system_name,
        'description', iu.description,
        'environment', e."name",
        'enabled', iu.enabled,
        'created_at', iu.created_at,
        'updated_at', iu.updated_at,
        'customer_id', iu.customer_id,
        'job_id', iu.parent_id
    )
    INTO result_json
    FROM perch.instrument_unit iu
    LEFT JOIN perch.environment e ON iu.environment_id = e.id
    WHERE iu.customer_id = var_customer_id
      AND lower(trim(iu.name)) = lower(var_task_name)
      AND lower(trim(iu.type)) = 't'
      AND (var_job_id IS NULL OR iu.parent_id = var_job_id)
      AND (var_application_name IS NULL OR lower(trim(iu.application_name)) = lower(var_application_name))
      AND (var_system_name IS NULL OR lower(coalesce(trim(iu.system_name), '')) = lower(var_system_name))
      AND (var_environment IS NULL OR lower(coalesce(e."name", '')) = lower(var_environment))
    ORDER BY iu.created_at ASC NULLS LAST, iu.id ASC
    LIMIT 1;

    RETURN COALESCE(result_json, '{}'::json);
END
$$;


--
-- Name: get_tasks(json); Type: FUNCTION; Schema: perch; Owner: -
--

CREATE FUNCTION perch.get_tasks(params json) RETURNS json
    LANGUAGE plpgsql
    AS $$
DECLARE
    var_customer_id uuid := cast(params->>'customer_id' as uuid);
    var_job_id uuid := NULLIF(params->>'job_id', 'null')::uuid;
    result_json_string varchar;
BEGIN

    SELECT INTO result_json_string
    json_agg(sq1.*)::varchar
    FROM (
        SELECT
            iu.id as "task_id",
            iu."name",
            iu.application_name,
            iu.system_name,
            iu.description,
            e."name" as "environment",
            iu.enabled,
            iu.created_at,
            iu.updated_at,
            iu.customer_id,
            iu.parent_id as "job_id"
        FROM
            perch.instrument_unit iu
        JOIN
            perch.environment e ON iu.environment_id = e.id
        WHERE
             (var_job_id IS NOT NULL AND iu.parent_id = var_job_id) OR
            (var_job_id IS NULL AND iu.parent_id IS NULL)
            AND lower(iu.type) = 't'
            AND iu.customer_id = var_customer_id
    ) sq1;

    IF result_json_string IS NULL THEN
        RETURN '[]';
    ELSE
        RETURN result_json_string;
    END IF;
END
$$;


--
-- Name: instrument_execution_insert(json); Type: FUNCTION; Schema: perch; Owner: -
--

CREATE FUNCTION perch.instrument_execution_insert(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'perch', 'public'
    AS $$
   DECLARE
       v_rows JSON;
       v_count INT;
   BEGIN
       -- Wrap input in an array if it's not already an array.
       IF json_typeof(p_data) <> 'array' THEN
           v_rows := json_build_array(p_data);
       ELSE
           v_rows := p_data;
       END IF;

       -- Check maximum number of rows.
       SELECT json_array_length(v_rows) INTO v_count;
       IF v_count > 1000 THEN
           RETURN json_build_object('status', 'error', 'message', 'Maximum 1000 rows allowed.');
       END IF;

       -- Perform set-based insert using json_to_recordset.
       INSERT INTO "instrument_execution" ("id", "instrument_unit_id", "start_time", "end_time", "exception", "runtime_env", "custom_json_object", "parent_id", "user_id", "customer_id", "traffic_classification")
       SELECT x."id", x."instrument_unit_id", x."start_time", x."end_time", x."exception", x."runtime_env", x."custom_json_object", x."parent_id", x."user_id", x."customer_id", COALESCE(x."traffic_classification", 'unclassified')
       FROM json_to_recordset(v_rows) AS x("id" uuid, "instrument_unit_id" uuid, "start_time" timestamp, "end_time" timestamp, "exception" text, "runtime_env" varchar, "custom_json_object" jsonb, "parent_id" uuid, "user_id" uuid, "customer_id" uuid, "traffic_classification" varchar);

       RETURN json_build_object('status', 'success', 'message', 'Rows inserted successfully');
   EXCEPTION
       WHEN OTHERS THEN
            RETURN json_build_object('status', 'error', 'message', SQLERRM);
   END;
   $$;


--
-- Name: FUNCTION instrument_execution_insert(p_data json); Type: COMMENT; Schema: perch; Owner: -
--

COMMENT ON FUNCTION perch.instrument_execution_insert(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"perch","function":"instrument_execution_insert","sourceHash":"33700e7dd1a73a1bfddcd1be2bbc88d6c6255d213f2ce257879557b00200bcd1","storedDefinitionHash":"804aaa7ba7ba4f07f295880dac3c05876e3d97e58e7f9745dcf818e229ea891b","algorithm":"sha256:norm-v1"}';


--
-- Name: instrument_unit_insert(json); Type: FUNCTION; Schema: perch; Owner: -
--

CREATE FUNCTION perch.instrument_unit_insert(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'perch', 'public'
    AS $$
   DECLARE
       v_rows JSON;
       v_count INT;
   BEGIN
       -- Wrap input in an array if it's not already an array.
       IF json_typeof(p_data) <> 'array' THEN
           v_rows := json_build_array(p_data);
       ELSE
           v_rows := p_data;
       END IF;

       -- Check maximum number of rows.
       SELECT json_array_length(v_rows) INTO v_count;
       IF v_count > 1000 THEN
           RETURN json_build_object('status', 'error', 'message', 'Maximum 1000 rows allowed.');
       END IF;

       -- Perform set-based insert using json_to_recordset.
       INSERT INTO "instrument_unit" ("id", "customer_id", "name", "application_name", "system_name", "description", "type", "parent_id", "enabled", "created_at", "updated_at", "environment_id", "is_system")
       SELECT x."id", x."customer_id", x."name", x."application_name", x."system_name", x."description", x."type", x."parent_id", x."enabled", x."created_at", x."updated_at", x."environment_id", x."is_system"
       FROM json_to_recordset(v_rows) AS x("id" uuid, "customer_id" uuid, "name" varchar, "application_name" varchar, "system_name" varchar, "description" varchar, "type" bpchar, "parent_id" uuid, "enabled" bool, "created_at" timestamp, "updated_at" timestamp, "environment_id" int4, "is_system" bool);

       RETURN json_build_object('status', 'success', 'message', 'Rows inserted successfully');
   EXCEPTION
       WHEN OTHERS THEN
            RETURN json_build_object('status', 'error', 'message', SQLERRM);
   END;
   $$;


--
-- Name: FUNCTION instrument_unit_insert(p_data json); Type: COMMENT; Schema: perch; Owner: -
--

COMMENT ON FUNCTION perch.instrument_unit_insert(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"perch","function":"instrument_unit_insert","sourceHash":"a5de081e2d451f7cad8a2031f40f6d11aca35ee9a69542b5fad4ca644824ea57","storedDefinitionHash":"80bb7c848c724771f901b32ac36c5943da5dcf0c2bf3d7e6e7061082fd4aec1c","algorithm":"sha256:norm-v1"}';


--
-- Name: instrumentation_alert_insert(json); Type: FUNCTION; Schema: perch; Owner: -
--

CREATE FUNCTION perch.instrumentation_alert_insert(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'perch', 'public'
    AS $$
   DECLARE
       v_rows JSON;
       v_count INT;
   BEGIN
       -- Wrap input in an array if it's not already an array.
       IF json_typeof(p_data) <> 'array' THEN
           v_rows := json_build_array(p_data);
       ELSE
           v_rows := p_data;
       END IF;

       -- Check maximum number of rows.
       SELECT json_array_length(v_rows) INTO v_count;
       IF v_count > 1000 THEN
           RETURN json_build_object('status', 'error', 'message', 'Maximum 1000 rows allowed.');
       END IF;

       -- Perform set-based insert using json_to_recordset.
       INSERT INTO "instrumentation_alert" ("id", "user_id", "instrument_unit_id", "type", "created_at", "updated_at")
       SELECT x."id", x."user_id", x."instrument_unit_id", x."type", x."created_at", x."updated_at"
       FROM json_to_recordset(v_rows) AS x("id" int4, "user_id" uuid, "instrument_unit_id" uuid, "type" bpchar, "created_at" timestamp, "updated_at" timestamp);

       RETURN json_build_object('status', 'success', 'message', 'Rows inserted successfully');
   EXCEPTION
       WHEN OTHERS THEN
            RETURN json_build_object('status', 'error', 'message', SQLERRM);
   END;
   $$;


--
-- Name: FUNCTION instrumentation_alert_insert(p_data json); Type: COMMENT; Schema: perch; Owner: -
--

COMMENT ON FUNCTION perch.instrumentation_alert_insert(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"perch","function":"instrumentation_alert_insert","sourceHash":"8bb3a58d8fc1d40750180a02f47f6064dcaefbdd0335dc70429f0315da3f701a","storedDefinitionHash":"2a4abb37107340e212ccb24372ef9b5115f0131e177978698114024d80010981","algorithm":"sha256:norm-v1"}';


--
-- Name: merge_task_custom_json_object(json); Type: FUNCTION; Schema: perch; Owner: -
--

CREATE FUNCTION perch.merge_task_custom_json_object(params json) RETURNS json
    LANGUAGE plpgsql
    AS $$
DECLARE
    var_execution_id uuid := cast(params->>'execution_id' as uuid);
    var_custom_json_object jsonb := params->'custom_json_object';
BEGIN
    -- Check if the task execution exists
    IF NOT EXISTS (
        SELECT 1
        FROM perch.instrument_unit iu
        JOIN perch.instrument_execution ie ON ie.instrument_unit_id = iu.id
        WHERE ie.id = var_execution_id
        AND iu.type = 't'
    ) THEN
        RAISE EXCEPTION 'No task execution found for the specified id %', var_execution_id;
    END IF;

    -- Update the custom_json_object
    UPDATE perch.instrument_execution
    SET custom_json_object = COALESCE(custom_json_object::jsonb, '{}'::jsonb) || var_custom_json_object
    WHERE id = var_execution_id;

    -- Return a JSON object indicating success
    RETURN '{"success": true}';
END;
$$;


--
-- Name: start_group(json); Type: FUNCTION; Schema: perch; Owner: -
--

CREATE FUNCTION perch.start_group(params json) RETURNS json
    LANGUAGE plpgsql
    AS $$
DECLARE
    var_group_id uuid := cast(params->>'group_id' as uuid);
    var_start_time timestamp without time zone := localtimestamp;
    var_runtime_env varchar := trim(params->>'runtime_env');
    var_custom_json_object jsonb;
    var_traffic_classification varchar := lower(coalesce(NULLIF(trim(params->>'traffic_classification'), ''), 'unclassified'));
    var_customer_id uuid := NULLIF(NULLIF(trim(params->>'customer_id'), ''), 'null')::uuid;
    var_user_id uuid := NULLIF(
        NULLIF(
            trim(
                COALESCE(
                    params->>'principal_id',
                    params->>'user_id',
                    params->'custom_json_object'->'actor'->>'principal_id',
                    params->'custom_json_object'->'actor'->>'user_id'
                )
            ),
            ''
        ),
        'null'
    )::uuid;
    var_enabled boolean;
    var_group_execution_id uuid;
BEGIN
    IF var_traffic_classification NOT IN ('customer_workload', 'platform_internal', 'unclassified') THEN
        RAISE EXCEPTION 'Unsupported Perch traffic classification.';
    END IF;

    var_custom_json_object := CASE
        WHEN json_typeof(params->'custom_json_object') = 'object' THEN (params->'custom_json_object')::jsonb
        WHEN nullif(params->>'custom_json_object', '') IS NOT NULL THEN (params->>'custom_json_object')::jsonb
        ELSE '{}'::jsonb
    END;

    SELECT iu.enabled
    INTO var_enabled
    FROM perch.instrument_unit iu
    WHERE iu.id = var_group_id
      AND lower(iu.type) = 'g';

    IF var_enabled IS NULL THEN
        RAISE EXCEPTION 'No group found with specified id.';
    ELSIF var_enabled != true THEN
        RAISE EXCEPTION 'Group is not enabled.';
    END IF;

    INSERT INTO perch.instrument_execution (
        instrument_unit_id, start_time, runtime_env, custom_json_object, customer_id, user_id,
        traffic_classification
    )
    VALUES (
        var_group_id, var_start_time, var_runtime_env, var_custom_json_object, var_customer_id, var_user_id,
        var_traffic_classification
    )
    RETURNING id INTO var_group_execution_id;

    RETURN json_build_object('group_execution_id', var_group_execution_id);
END
$$;


--
-- Name: start_job(json); Type: FUNCTION; Schema: perch; Owner: -
--

CREATE FUNCTION perch.start_job(params json) RETURNS json
    LANGUAGE plpgsql
    AS $$
DECLARE
    var_job_id uuid := cast(params->>'job_id' as uuid);
    var_start_time timestamp without time zone := localtimestamp;
    var_runtime_env varchar := trim(params->>'runtime_env');
    var_custom_json_object jsonb;
    var_traffic_classification varchar := lower(coalesce(NULLIF(trim(params->>'traffic_classification'), ''), 'unclassified'));
    var_parent_id uuid := NULLIF(NULLIF(trim(params->>'parent_id'), ''), 'null')::uuid;
    var_customer_id uuid := NULLIF(NULLIF(trim(params->>'customer_id'), ''), 'null')::uuid;
    var_user_id uuid := NULLIF(
        NULLIF(
            trim(
                COALESCE(
                    params->>'principal_id',
                    params->>'user_id',
                    params->'custom_json_object'->'actor'->>'principal_id',
                    params->'custom_json_object'->'actor'->>'user_id'
                )
            ),
            ''
        ),
        'null'
    )::uuid;
    var_enabled boolean;
    var_job_execution_id uuid;
BEGIN
    IF var_traffic_classification NOT IN ('customer_workload', 'platform_internal', 'unclassified') THEN
        RAISE EXCEPTION 'Unsupported Perch traffic classification.';
    END IF;

    var_custom_json_object := CASE
        WHEN json_typeof(params->'custom_json_object') = 'object' THEN (params->'custom_json_object')::jsonb
        WHEN nullif(params->>'custom_json_object', '') IS NOT NULL THEN (params->>'custom_json_object')::jsonb
        ELSE '{}'::jsonb
    END;

    SELECT iu.enabled
    INTO var_enabled
    FROM perch.instrument_unit iu
    WHERE iu.id = var_job_id
      AND lower(iu.type) = 'j';

    IF var_enabled IS NULL THEN
        RAISE EXCEPTION 'No job found with specified id.';
    ELSIF var_enabled != true THEN
        RAISE EXCEPTION 'Job is not enabled.';
    END IF;

    INSERT INTO perch.instrument_execution (
        instrument_unit_id, start_time, runtime_env, custom_json_object, parent_id, customer_id, user_id,
        traffic_classification
    )
    VALUES (
        var_job_id, var_start_time, var_runtime_env, var_custom_json_object, var_parent_id, var_customer_id, var_user_id,
        var_traffic_classification
    )
    RETURNING id INTO var_job_execution_id;

    RETURN json_build_object('job_execution_id', var_job_execution_id, 'start_time', var_start_time);
END
$$;


--
-- Name: start_task(json); Type: FUNCTION; Schema: perch; Owner: -
--

CREATE FUNCTION perch.start_task(params json) RETURNS json
    LANGUAGE plpgsql
    AS $$
DECLARE
    var_task_id uuid := cast(params->>'task_id' as uuid);
    var_start_time timestamp without time zone := localtimestamp;
    var_runtime_env varchar := trim(params->>'runtime_env');
    var_custom_json_object jsonb;
    var_traffic_classification varchar := lower(coalesce(NULLIF(trim(params->>'traffic_classification'), ''), 'unclassified'));
    var_parent_id uuid := NULLIF(NULLIF(trim(params->>'parent_id'), ''), 'null')::uuid;
    var_customer_id uuid := NULLIF(NULLIF(trim(params->>'customer_id'), ''), 'null')::uuid;
    var_user_id uuid := NULLIF(
        NULLIF(
            trim(
                COALESCE(
                    params->>'principal_id',
                    params->>'user_id',
                    params->'custom_json_object'->'actor'->>'principal_id',
                    params->'custom_json_object'->'actor'->>'user_id'
                )
            ),
            ''
        ),
        'null'
    )::uuid;
    var_enabled boolean;
    var_task_execution_id uuid;
BEGIN
    IF var_traffic_classification NOT IN ('customer_workload', 'platform_internal', 'unclassified') THEN
        RAISE EXCEPTION 'Unsupported Perch traffic classification.';
    END IF;

    var_custom_json_object := CASE
        WHEN json_typeof(params->'custom_json_object') = 'object' THEN (params->'custom_json_object')::jsonb
        WHEN nullif(params->>'custom_json_object', '') IS NOT NULL THEN (params->>'custom_json_object')::jsonb
        ELSE '{}'::jsonb
    END;

    SELECT iu.enabled
    INTO var_enabled
    FROM perch.instrument_unit iu
    WHERE iu.id = var_task_id
      AND lower(iu.type) = 't';

    IF var_enabled IS NULL THEN
        RAISE EXCEPTION 'No task found with specified id.';
    ELSIF var_enabled != true THEN
        RAISE EXCEPTION 'Task is not enabled.';
    END IF;

    INSERT INTO perch.instrument_execution (
        instrument_unit_id, start_time, runtime_env, custom_json_object, parent_id, customer_id, user_id,
        traffic_classification
    )
    VALUES (
        var_task_id, var_start_time, var_runtime_env, var_custom_json_object, var_parent_id, var_customer_id, var_user_id,
        var_traffic_classification
    )
    RETURNING id INTO var_task_execution_id;

    RETURN json_build_object('task_execution_id', var_task_execution_id);
END
$$;


--
-- Name: update_group(json); Type: FUNCTION; Schema: perch; Owner: -
--

CREATE FUNCTION perch.update_group(params json) RETURNS json
    LANGUAGE plpgsql
    AS $$
DECLARE
    var_group_id uuid := cast(params->>'group_id' as uuid);
    var_name varchar := trim(params->>'name');
    var_application_name varchar := trim(params->>'application_name');
    var_system_name varchar := trim(params->>'system_name');
    var_description varchar := trim(params->>'description');
    var_environment varchar := trim(params->>'environment');
    var_enabled boolean := cast(params->>'enabled' as boolean);
    var_updated_at timestamp without time zone := localtimestamp;
    var_customer_id uuid := cast(params->>'customer_id' as uuid);
BEGIN
    IF EXISTS (
        SELECT 1
        FROM perch.instrument_unit iu
        WHERE iu.id != var_group_id
        AND lower(iu.name) = lower(var_name)
        AND lower(type) = 'g'
    ) THEN
        RAISE EXCEPTION 'A group with this name already exists.';
    END IF;

    UPDATE perch.instrument_unit
    SET
        name = var_name,
        application_name = var_application_name,
        system_name = var_system_name,
        description = var_description,
        environment_id = (SELECT id FROM perch.environment e WHERE lower(e."name") = lower(var_environment)),
        enabled = var_enabled,
        updated_at = var_updated_at
    WHERE id = var_group_id;

    IF NOT FOUND THEN
        RAISE EXCEPTION 'Could not update group.';
    ELSE
        RETURN '{"success": true}';
    END IF;
END
$$;


--
-- Name: delete_pipeline_metadata_group_schedule(json); Type: FUNCTION; Schema: pipeline; Owner: -
--

CREATE FUNCTION pipeline.delete_pipeline_metadata_group_schedule(params json) RETURNS jsonb
    LANGUAGE plpgsql
    AS $$
BEGIN
    -- Delete the schedule with the given ID
    DELETE FROM pipeline.pipeline_metadata_group_schedule
    WHERE id = (params->>'scheduleId')::int;

    -- Check if the delete was successful
    IF NOT FOUND THEN
        RAISE EXCEPTION 'Schedule with id % does not exist', (params->>'scheduleId')::int;
    END IF;

    -- Return a confirmation as JSONB
    RETURN jsonb_build_object('success', true);
END;
$$;


--
-- Name: fetch_and_lock_ready_pipelines(uuid); Type: FUNCTION; Schema: pipeline; Owner: -
--

CREATE FUNCTION pipeline.fetch_and_lock_ready_pipelines(p_group_id uuid, p_group_execution_id uuid) RETURNS TABLE(pmd_id uuid, pipeline_metadata jsonb)
    LANGUAGE sql
    SET search_path TO 'pipeline', 'public'
    AS $$
WITH RECURSIVE
  latest_mapping AS (
    SELECT DISTINCT ON (group_id, id)
      group_id, id, is_deleted
    FROM pipeline.pipeline_metadata_group_mapping
    WHERE group_id = p_group_id
    ORDER BY group_id, id, updated_at DESC
  ),
  mapped AS (
    SELECT id FROM latest_mapping WHERE is_deleted = FALSE
  ),
  latest_deps AS (
    SELECT DISTINCT ON (group_id, id, depends_on_id)
      group_id, id, depends_on_id, run_on_errors, is_deleted
    FROM pipeline.pipeline_metadata_dependency
    WHERE group_id = p_group_id
    ORDER BY group_id, id, depends_on_id, updated_at DESC
  ),
  active_deps AS (
    SELECT * FROM latest_deps
    WHERE is_deleted = FALSE AND run_on_errors = FALSE
  ),
  graph_deps AS (
    SELECT id, depends_on_id
    FROM latest_deps
    WHERE is_deleted = FALSE
  ),
  depth_walk AS (
    SELECT m.id, 0 AS depth
    FROM mapped m
    WHERE NOT EXISTS (
      SELECT 1 FROM graph_deps d WHERE d.id = m.id
    )

    UNION ALL

    SELECT d.id, parent.depth + 1
    FROM depth_walk parent
    JOIN graph_deps d ON d.depends_on_id = parent.id
  ),
  node_depth AS (
    SELECT id, max(depth) AS depth
    FROM depth_walk
    GROUP BY id
  ),
  current_depth AS (
    SELECT min(depth.depth) AS depth
    FROM pipeline.pipeline_metadata_status status
    JOIN node_depth depth ON depth.id = status.pmd_id
    WHERE status.group_id = p_group_id
      AND status.group_execution_id = p_group_execution_id
      AND status.status NOT IN (
        'SUCCESSFUL', 'COMPLETED_WITH_ERRORS', 'FAILED', 'TIMED_OUT', 'CANCELLED'
      )
  ),
  ready AS (
    SELECT pms.pmd_id
    FROM pipeline.pipeline_metadata_status pms
    JOIN mapped m ON m.id = pms.pmd_id
    JOIN node_depth depth ON depth.id = pms.pmd_id
    WHERE pms.group_id = p_group_id
      AND pms.group_execution_id = p_group_execution_id
      AND pms.status = 'PENDING'
      AND depth.depth = (SELECT current_depth.depth FROM current_depth)
      AND NOT EXISTS (
        SELECT 1
        FROM active_deps d
        LEFT JOIN pipeline.pipeline_metadata_status s
          ON s.group_id = d.group_id
         AND s.group_execution_id = p_group_execution_id
         AND s.pmd_id = d.depends_on_id
        WHERE d.group_id = p_group_id
          AND d.id = pms.pmd_id
          AND (
            s.pmd_id IS NULL
            OR s.status NOT IN ('SUCCESSFUL', 'COMPLETED_WITH_ERRORS')
          )
      )
    FOR UPDATE SKIP LOCKED
  ),
  locked AS (
    UPDATE pipeline.pipeline_metadata_status pms
    SET status = 'WAITING'
    FROM ready
    WHERE pms.group_id = p_group_id
      AND pms.group_execution_id = p_group_execution_id
      AND pms.pmd_id = ready.pmd_id
    RETURNING pms.pmd_id
  )
SELECT
  l.pmd_id,
  jsonb_set(
    jsonb_set(
      pm.pipeline_metadata::jsonb,
      '{sourceResourceToProcess,server}',
      jsonb_build_object('id', scs.id, 'name', scs.name, 'type', sss.type,
                         'connectionDetails',
                         COALESCE(scs.connection_properties, '{}'::jsonb)
                           || jsonb_build_object(
                                lower(sss.type) || 'Type',
                                regexp_replace(sss.name, '[^A-Za-z0-9]', '', 'g') || 'Server'
                              ),
                         'additionalProperties', '{}'::jsonb),
      true
    ),
    '{targetResourceToProcess,server}',
    jsonb_build_object('id', tcs.id, 'name', tcs.name, 'type', tss.type,
                       'connectionDetails',
                       COALESCE(tcs.connection_properties, '{}'::jsonb)
                         || jsonb_build_object(
                              lower(tss.type) || 'Type',
                              regexp_replace(tss.name, '[^A-Za-z0-9]', '', 'g') || 'Server'
                            ),
                       'additionalProperties', '{}'::jsonb),
    true
  ) AS pipeline_metadata
FROM locked l
JOIN pipeline.pipeline_metadata pm ON pm.id = l.pmd_id
JOIN connector.customer_server scs ON pm.source_server_id = scs.id
JOIN connector.customer_server tcs ON pm.target_server_id = tcs.id
JOIN connector.supported_servers sss ON sss.id = scs.supported_server_id
JOIN connector.supported_servers tss ON tss.id = tcs.supported_server_id;
$$;


--
-- Name: fetch_and_lock_ready_pipelines(uuid); Type: FUNCTION; Schema: pipeline; Owner: -
--

CREATE FUNCTION pipeline.fetch_and_lock_ready_pipelines(p_group_id uuid) RETURNS TABLE(pmd_id uuid, pipeline_metadata jsonb)
    LANGUAGE sql
    SET search_path TO 'pipeline', 'public'
    AS $$
SELECT ready.pmd_id, ready.pipeline_metadata
FROM (
    SELECT pms.group_execution_id
    FROM pipeline.pipeline_metadata_status pms
    WHERE pms.group_id = p_group_id
      AND pms.group_execution_id IS NOT NULL
    GROUP BY pms.group_execution_id
    ORDER BY max(pms.updated_at) DESC NULLS LAST
    LIMIT 1
) current_run
CROSS JOIN LATERAL pipeline.fetch_and_lock_ready_pipelines(
    p_group_id,
    current_run.group_execution_id
) ready;
$$;


--
-- Name: fetch_and_lock_ready_pipelines(json); Type: FUNCTION; Schema: pipeline; Owner: -
--

CREATE FUNCTION pipeline.fetch_and_lock_ready_pipelines(params json) RETURNS jsonb
    LANGUAGE plpgsql
    AS $$
DECLARE
    v_group_id uuid := (params->>'group_id')::uuid;
    v_group_execution_id uuid := NULLIF(params->>'group_execution_id', '')::uuid;
    v_pipelines jsonb;
BEGIN
    IF v_group_execution_id IS NULL THEN
        SELECT COALESCE(
            jsonb_agg(
                jsonb_set(
                    jsonb_set(pipeline_metadata, '{id}', to_jsonb(pmd_id), true),
                    '{metadata_id}', to_jsonb(pmd_id), true
                )
            ),
            '[]'::jsonb
        )
        INTO v_pipelines
        FROM pipeline.fetch_and_lock_ready_pipelines(v_group_id);
    ELSE
        SELECT COALESCE(
            jsonb_agg(
                jsonb_set(
                    jsonb_set(pipeline_metadata, '{id}', to_jsonb(pmd_id), true),
                    '{metadata_id}', to_jsonb(pmd_id), true
                )
            ),
            '[]'::jsonb
        )
        INTO v_pipelines
        FROM pipeline.fetch_and_lock_ready_pipelines(v_group_id, v_group_execution_id);
    END IF;

    RETURN jsonb_build_object('pipelines', v_pipelines);
END;
$$;


--
-- Name: get_pipeline_group_status(uuid, uuid); Type: FUNCTION; Schema: pipeline; Owner: -
--

CREATE FUNCTION pipeline.get_pipeline_group_status(p_group_id uuid, p_group_execution_id uuid) RETURNS text
    LANGUAGE plpgsql STABLE
    AS $$
DECLARE
    v_statuses text[];
    v_has_success boolean;
    v_has_failure boolean;
BEGIN
    SELECT array_agg(
        CASE upper(COALESCE(status, 'PENDING'))
            WHEN 'WAITING' THEN 'PROVISIONING'
            WHEN 'IN_PROGRESS' THEN 'RUNNING'
            WHEN 'HEARTBEAT' THEN 'RUNNING'
            WHEN 'SUCCESS' THEN 'SUCCESSFUL'
            WHEN 'COMPLETED' THEN 'SUCCESSFUL'
            WHEN 'ERROR' THEN 'FAILED'
            WHEN 'BLOCKED' THEN 'CANCELLED'
            ELSE upper(COALESCE(status, 'PENDING'))
        END
    )
      INTO v_statuses
      FROM pipeline.pipeline_metadata_status
     WHERE group_id = p_group_id
       AND group_execution_id IS NOT DISTINCT FROM p_group_execution_id;

    IF v_statuses IS NULL OR cardinality(v_statuses) = 0 THEN
        RETURN 'PENDING';
    END IF;
    IF 'RUNNING' = ANY(v_statuses) THEN RETURN 'RUNNING'; END IF;
    IF 'PROVISIONING' = ANY(v_statuses) THEN RETURN 'PROVISIONING'; END IF;
    IF 'QUEUED' = ANY(v_statuses) THEN RETURN 'QUEUED'; END IF;
    IF 'PENDING' = ANY(v_statuses) THEN RETURN 'PENDING'; END IF;

    v_has_success := 'SUCCESSFUL' = ANY(v_statuses);
    v_has_failure := v_statuses && ARRAY['FAILED','TIMED_OUT','CANCELLED','COMPLETED_WITH_ERRORS'];

    IF v_has_success AND v_has_failure THEN RETURN 'COMPLETED_WITH_ERRORS'; END IF;
    IF 'FAILED' = ANY(v_statuses) THEN RETURN 'FAILED'; END IF;
    IF 'TIMED_OUT' = ANY(v_statuses) THEN RETURN 'TIMED_OUT'; END IF;
    IF 'CANCELLED' = ANY(v_statuses) THEN RETURN 'CANCELLED'; END IF;
    IF 'COMPLETED_WITH_ERRORS' = ANY(v_statuses) THEN RETURN 'COMPLETED_WITH_ERRORS'; END IF;
    RETURN 'SUCCESSFUL';
END;
$$;


--
-- Name: get_pipeline_group_status(uuid); Type: FUNCTION; Schema: pipeline; Owner: -
--

CREATE FUNCTION pipeline.get_pipeline_group_status(p_group_id uuid) RETURNS text
    LANGUAGE plpgsql STABLE STRICT
    AS $$
DECLARE
    v_group_execution_id uuid;
BEGIN
    SELECT group_execution_id
      INTO v_group_execution_id
      FROM pipeline.pipeline_metadata_status
     WHERE group_id = p_group_id
     ORDER BY updated_at DESC NULLS LAST
     LIMIT 1;

    RETURN pipeline.get_pipeline_group_status(p_group_id, v_group_execution_id);
END;
$$;


--
-- Name: get_pipeline_group_status(json); Type: FUNCTION; Schema: pipeline; Owner: -
--

CREATE FUNCTION pipeline.get_pipeline_group_status(params json) RETURNS jsonb
    LANGUAGE plpgsql STABLE
    AS $$
DECLARE
    v_group_id uuid := NULLIF(params->>'group_id', '')::uuid;
    v_group_execution_id uuid := NULLIF(params->>'group_execution_id', '')::uuid;
BEGIN
    IF v_group_id IS NULL THEN
        RAISE EXCEPTION 'group_id is required';
    END IF;

    RETURN jsonb_build_object(
        'status',
        CASE
            WHEN v_group_execution_id IS NULL
                THEN pipeline.get_pipeline_group_status(v_group_id)
            ELSE pipeline.get_pipeline_group_status(v_group_id, v_group_execution_id)
        END
    );
END;
$$;


--
-- Name: get_pipeline_metadata(json); Type: FUNCTION; Schema: pipeline; Owner: -
--

CREATE FUNCTION pipeline.get_pipeline_metadata(params json) RETURNS json
    LANGUAGE plpgsql
    AS $$
declare
	var_pipeline_metadata_id uuid := cast(params->>'id' as uuid);
-- 	requesting_user_id uuid := cast(params->'claims'->>'sub' as uuid);
	result_json_string varchar;
begin
-- 	call pipeline.can_user_access_pipeline_metadata(requesting_user_id, var_pipeline_metadata_id);

	select into
	result_json_string
	jsonb_build_object('id', pm.id, 'customer_id', pm.customer_id,
			'pipeline_metadata',
			jsonb_set(jsonb_set(
                       pm.pipeline_metadata::jsonb,
                       '{sourceResourceToProcess,server}',
                       jsonb_build_object(
                         'id', scs.id,
                         'name', scs.name,
                         'type', sss.type,
                         'connectionDetails',
                         COALESCE(scs.connection_properties, '{}'::jsonb)
                           || jsonb_build_object(
                                lower(sss.type) || 'Type',
                                regexp_replace(sss.name, '[^A-Za-z0-9]', '', 'g') || 'Server'
                              ),
                         'additionalProperties', '{}'::jsonb
                       ),
                       true  -- create missing keys if needed
                     ),
                     '{targetResourceToProcess,server}',
                     jsonb_build_object(
                       'id', tcs.id,
                       'name', tcs.name,
                       'type', tss.type,
                       'connectionDetails',
                       COALESCE(tcs.connection_properties, '{}'::jsonb)
                         || jsonb_build_object(
                              lower(tss.type) || 'Type',
                              regexp_replace(tss.name, '[^A-Za-z0-9]', '', 'g') || 'Server'
                            ),
                       'additionalProperties', '{}'::jsonb
                     ),
                     true
                   ),
                   'source_supported_server_id', sss.id,
					'target_supported_server_id', tss.id)::varchar
	from pipeline.pipeline_metadata pm
	join connector.customer_server scs on pm.source_server_id = scs.id
	join connector.customer_server tcs on pm.target_server_id = tcs.id
	join connector.supported_servers sss on sss.id = scs.supported_server_id
	join connector.supported_servers tss on tss.id = tcs.supported_server_id
	where pm.id = var_pipeline_metadata_id
	and pm.customer_id = (params->>'customer_id')::uuid;

	if result_json_string is null then
		raise exception 'No PipelineMetadata found against specified Id.';
	end if;

	return result_json_string;
end
$$;


--
-- Name: get_pipeline_metadata_group(json); Type: FUNCTION; Schema: pipeline; Owner: -
--

CREATE FUNCTION pipeline.get_pipeline_metadata_group(params json) RETURNS jsonb
    LANGUAGE plpgsql STABLE PARALLEL SAFE
    AS $$
DECLARE
  -- mode: none | names_only | full
  v_mode           TEXT    := COALESCE(params->>'include_pipeline_metadata', 'none');
  v_group_id       UUID    := (params->>'id')::UUID;
  v_customer_id    UUID    := (params->>'customer_id')::UUID;
  group_data       JSONB;
  pipeline_list    JSONB;
  dependencies_list JSONB;
BEGIN
  -- validate mode
  IF v_mode NOT IN ('none','names_only','full') THEN
    RAISE EXCEPTION 'Invalid include_pipeline_metadata value: %, expected one of none, names_only, full', v_mode
      USING HINT = 'Use "none", "names_only" or "full".';
  END IF;

  -- fetch just the group basic info
  SELECT JSONB_BUILD_OBJECT(
           'id',                   id,
           'name',                 name,
           'description',          description,
           'is_created_by_system', is_created_by_system
         )
    INTO group_data
    FROM pipeline.pipeline_metadata_group
   WHERE customer_id = v_customer_id
     AND id          = v_group_id;

  IF group_data IS NULL THEN
    RETURN NULL;  -- not found or wrong customer
  END IF;

  -- if no metadata requested, return immediately
  IF v_mode = 'none' THEN
    RETURN group_data;
  END IF;

  --
  -- build the list of pipeline_metadata entries:
  --   * for 'names_only':  { id, name }
  --   * for 'full': inject server info and original payload under pipeline_metadata
  --
  WITH latest_map AS (
    SELECT DISTINCT ON (id)
           id AS metadata_id
    FROM   pipeline.pipeline_metadata_group_mapping
    WHERE  group_id   = v_group_id
      AND  is_deleted = FALSE
    ORDER  BY id, updated_at DESC
  )
  SELECT JSONB_AGG(
           CASE
             WHEN v_mode = 'full' THEN
               -- full payload + server info + id override
               JSONB_SET(
                 JSONB_SET(
                   JSONB_SET(
                     pm.pipeline_metadata::JSONB,
                     '{sourceResourceToProcess,server}',jsonb_build_object(
                         'id', scs.id,
                         'name', scs.name,
                         'type', sss.type,
                         'connectionDetails',
                         COALESCE(scs.connection_properties, '{}'::jsonb)
                           || jsonb_build_object(
                                lower(sss.type) || 'Type',
                                regexp_replace(sss.name, '[^A-Za-z0-9]', '', 'g') || 'Server'
                              ),
                         'additionalProperties', '{}'::jsonb
                       ), true
                   ),
                   '{targetResourceToProcess,server}', jsonb_build_object(
                       'id', tcs.id,
                       'name', tcs.name,
                       'type', tss.type,
                       'connectionDetails',
                       COALESCE(tcs.connection_properties, '{}'::jsonb)
                         || jsonb_build_object(
                              lower(tss.type) || 'Type',
                              regexp_replace(tss.name, '[^A-Za-z0-9]', '', 'g') || 'Server'
                            ),
                       'additionalProperties', '{}'::jsonb
                     ),
                     true
                 ),
                 '{id}', TO_JSONB(pm.id)
               )
             ELSE
               -- names_only: id + name
               JSONB_BUILD_OBJECT(
                 'id',   pm.id,
                 'name', pm.name
               )
           END
         )
    INTO pipeline_list
    FROM latest_map lm
    JOIN pipeline.pipeline_metadata pm
      ON pm.id = lm.metadata_id
    join connector.customer_server scs on pm.source_server_id = scs.id
	join connector.customer_server tcs on pm.target_server_id = tcs.id
	join connector.supported_servers sss on sss.id = scs.supported_server_id
	join connector.supported_servers tss on tss.id = tcs.supported_server_id;

  -- if no mappings, ensure empty array
  pipeline_list := COALESCE(pipeline_list, '[]'::JSONB);

  -- build dependencies (always the same shape)
  SELECT COALESCE(
           JSONB_AGG(
             JSONB_BUILD_OBJECT(
               'pipelineMetadataId',         id,
               'dependentPipelineMetadataId', depends_on_id,
               'runOnErrors',                run_on_errors
             )
           ),
           '[]'::JSONB
         )
    INTO dependencies_list
    FROM pipeline.pipeline_metadata_dependency
   WHERE group_id   = v_group_id
     AND is_deleted = FALSE;

  -- assemble everything
  RETURN group_data ||
         JSONB_BUILD_OBJECT(
           'pipelineMetadataList', pipeline_list,
           'dependencies',         dependencies_list
         );
END;
$$;


--
-- Name: get_pipeline_metadata_group_instrument_unit_id(json); Type: FUNCTION; Schema: pipeline; Owner: -
--

CREATE FUNCTION pipeline.get_pipeline_metadata_group_instrument_unit_id(params json) RETURNS json
    LANGUAGE plpgsql STABLE PARALLEL SAFE
    AS $$
BEGIN
    RETURN (
        SELECT COALESCE(
            json_build_object('instrument_unit_id', instrument_unit_id),
            '{}'::json
        )
        FROM pipeline.pipeline_metadata_group
        WHERE id = (params->>'id')::uuid
    );
END;
$$;


--
-- Name: get_pipeline_metadata_groups_schedules(json); Type: FUNCTION; Schema: pipeline; Owner: -
--

CREATE FUNCTION pipeline.get_pipeline_metadata_groups_schedules(params json) RETURNS jsonb
    LANGUAGE plpgsql
    AS $$
begin
	RETURN (SELECT coalesce(jsonb_agg(sq), '[]'::jsonb)
			FROM (select pmgs.*
					from pipeline.pipeline_metadata_group_schedule pmgs
					join pipeline.pipeline_metadata_group pmg on pmgs.pmdg_id = pmg.id
					where pmg.customer_id = (params->>'customer_id')::uuid) as sq);
end
$$;


--
-- Name: pipeline_metadata_delete(json); Type: FUNCTION; Schema: pipeline; Owner: -
--

CREATE FUNCTION pipeline.pipeline_metadata_delete(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'pipeline', 'public'
    AS $$
   DECLARE
       v_data JSON;
   BEGIN
       -- Ensure the input is a JSON object
       IF json_typeof(p_data) <> 'object' THEN
           RETURN json_build_object('status', 'error', 'message', 'Input must be a JSON object.');
       END IF;

       DELETE FROM pipeline_metadata
       WHERE pipeline_metadata.id = (p_data->>'id')::uuid;

       RETURN json_build_object('status', 'success', 'message', 'Record deleted successfully');
   EXCEPTION
       WHEN OTHERS THEN
            RETURN json_build_object('status', 'error', 'message', SQLERRM);
   END;
   $$;


--
-- Name: FUNCTION pipeline_metadata_delete(p_data json); Type: COMMENT; Schema: pipeline; Owner: -
--

COMMENT ON FUNCTION pipeline.pipeline_metadata_delete(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"pipeline","function":"pipeline_metadata_delete","sourceHash":"a64dbcab926fd146670f58a978c9da11689ee93d8821ab82a064a702876c236c","storedDefinitionHash":"afbe8025b95520371cdeef8016ea29116efc66ccbd9cd2297431d5e805be3494","algorithm":"sha256:norm-v1"}';


--
-- Name: pipeline_metadata_dependency_delete(json); Type: FUNCTION; Schema: pipeline; Owner: -
--

CREATE FUNCTION pipeline.pipeline_metadata_dependency_delete(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'pipeline', 'public'
    AS $$
   DECLARE
       v_data JSON;
   BEGIN
       -- Ensure the input is a JSON object
       IF json_typeof(p_data) <> 'object' THEN
           RETURN json_build_object('status', 'error', 'message', 'Input must be a JSON object.');
       END IF;

       DELETE FROM pipeline_metadata_dependency
       WHERE pipeline_metadata_dependency.group_id = (p_data->>'group_id')::uuid;

       RETURN json_build_object('status', 'success', 'message', 'Record deleted successfully');
   EXCEPTION
       WHEN OTHERS THEN
            RETURN json_build_object('status', 'error', 'message', SQLERRM);
   END;
   $$;


--
-- Name: FUNCTION pipeline_metadata_dependency_delete(p_data json); Type: COMMENT; Schema: pipeline; Owner: -
--

COMMENT ON FUNCTION pipeline.pipeline_metadata_dependency_delete(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"pipeline","function":"pipeline_metadata_dependency_delete","sourceHash":"4f62eca564c53f05781428c2e6989c971780d804e02822cc82fa05a368523087","storedDefinitionHash":"0afb43e48e39452ac989c467f18a308449405b0ae0ecb628c841fbf7850ac419","algorithm":"sha256:norm-v1"}';


--
-- Name: pipeline_metadata_dependency_insert(json); Type: FUNCTION; Schema: pipeline; Owner: -
--

CREATE FUNCTION pipeline.pipeline_metadata_dependency_insert(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'pipeline', 'public'
    AS $$
   DECLARE
       v_rows JSON;
       v_count INT;
   BEGIN
       -- Wrap input in an array if it's not already an array.
       IF json_typeof(p_data) <> 'array' THEN
           v_rows := json_build_array(p_data);
       ELSE
           v_rows := p_data;
       END IF;

       -- Check maximum number of rows.
       SELECT json_array_length(v_rows) INTO v_count;
       IF v_count > 1000 THEN
           RETURN json_build_object('status', 'error', 'message', 'Maximum 1000 rows allowed.');
       END IF;

       -- Perform set-based insert using json_to_recordset.
       INSERT INTO "pipeline_metadata_dependency" ("group_id", "id", "depends_on_id", "run_on_errors", "updated_at", "is_deleted")
       SELECT x."group_id", x."id", x."depends_on_id", x."run_on_errors", x."updated_at", x."is_deleted"
       FROM json_to_recordset(v_rows) AS x("group_id" uuid, "id" uuid, "depends_on_id" uuid, "run_on_errors" bool, "updated_at" timestamptz, "is_deleted" bool);

       RETURN json_build_object('status', 'success', 'message', 'Rows inserted successfully');
   EXCEPTION
       WHEN OTHERS THEN
            RETURN json_build_object('status', 'error', 'message', SQLERRM);
   END;
   $$;


--
-- Name: FUNCTION pipeline_metadata_dependency_insert(p_data json); Type: COMMENT; Schema: pipeline; Owner: -
--

COMMENT ON FUNCTION pipeline.pipeline_metadata_dependency_insert(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"pipeline","function":"pipeline_metadata_dependency_insert","sourceHash":"6fc71f9b92c36df7d838efa2f3820deeb476e3e414cb2a16b64f028ce3e5db67","storedDefinitionHash":"50eb0e240e64d00d6ec2893ae75db25583d75288d924bd105d8aa241ece1854e","algorithm":"sha256:norm-v1"}';


--
-- Name: pipeline_metadata_dependency_select_one(json); Type: FUNCTION; Schema: pipeline; Owner: -
--

CREATE FUNCTION pipeline.pipeline_metadata_dependency_select_one(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'pipeline', 'public'
    AS $$
DECLARE
   result JSON;
BEGIN
   SELECT row_to_json(t) INTO result
   FROM (
       SELECT "group_id", "id", "depends_on_id", "run_on_errors", "updated_at", "is_deleted"
       FROM pipeline_metadata_dependency
       WHERE pipeline_metadata_dependency."group_id" = (p_data->>'group_id')::uuid
   ) t;
   RETURN result;
EXCEPTION
   WHEN OTHERS THEN
        RETURN json_build_object('status', 'error', 'message', SQLERRM);
END;
$$;


--
-- Name: FUNCTION pipeline_metadata_dependency_select_one(p_data json); Type: COMMENT; Schema: pipeline; Owner: -
--

COMMENT ON FUNCTION pipeline.pipeline_metadata_dependency_select_one(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"pipeline","function":"pipeline_metadata_dependency_select_one","sourceHash":"0a9eb12642212a24e0dd51d314de00f0844ec5bbd2e87029e76d1de7e7f3bd36","storedDefinitionHash":"e650df32fce6f14a8b12400cc9a977c08d1daf6e58119519cee3301af62d80b9","algorithm":"sha256:norm-v1"}';


--
-- Name: pipeline_metadata_dependency_update(json); Type: FUNCTION; Schema: pipeline; Owner: -
--

CREATE FUNCTION pipeline.pipeline_metadata_dependency_update(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'pipeline', 'public'
    AS $$
   DECLARE
       v_data JSON;
       v_count INT;
   BEGIN
       IF json_typeof(p_data) <> 'array' THEN
           v_data := json_build_array(p_data);
       ELSE
           v_data := p_data;
       END IF;

       SELECT json_array_length(v_data) INTO v_count;
       IF v_count > 10 THEN
           RETURN json_build_object('status', 'error', 'message', 'Maximum 10 rows allowed.');
       END IF;

       UPDATE pipeline_metadata_dependency
       SET id = x.id, depends_on_id = x.depends_on_id, run_on_errors = x.run_on_errors, updated_at = x.updated_at, is_deleted = x.is_deleted
       FROM json_to_recordset(v_data) AS x(group_id uuid, id uuid, depends_on_id uuid, run_on_errors bool, updated_at timestamptz, is_deleted bool)
       WHERE pipeline_metadata_dependency.group_id = x.group_id;



       RETURN json_build_object('status', 'success', 'message', 'Record updated successfully');
   EXCEPTION
       WHEN OTHERS THEN
            RETURN json_build_object('status', 'error', 'message', SQLERRM);
   END;
   $$;


--
-- Name: FUNCTION pipeline_metadata_dependency_update(p_data json); Type: COMMENT; Schema: pipeline; Owner: -
--

COMMENT ON FUNCTION pipeline.pipeline_metadata_dependency_update(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"pipeline","function":"pipeline_metadata_dependency_update","sourceHash":"f2d5aabbe945338dc5921033d8bb3f7f2bd040113463997f1a91d2588dfe05b2","storedDefinitionHash":"17509ead93338793eeec3a5803c9cfe7cb099d6f7d0c6569b0e21bd722ea5b33","algorithm":"sha256:norm-v1"}';


--
-- Name: update_pipeline_metadata_dependencies(json); Type: FUNCTION; Schema: pipeline; Owner: -
--

CREATE FUNCTION pipeline.update_pipeline_metadata_dependencies(p_params json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'pipeline', 'public'
    AS $$
DECLARE
    j                jsonb := p_params::jsonb;
    _group_id        uuid := (j ->> 'group_id')::uuid;
    _id              uuid := (j ->> 'id')::uuid;
    _depends_on_ids  uuid[];
    _run_on_errors   boolean[];
    _len_dep         integer;
    _len_err         integer;
BEGIN
    IF _group_id IS NULL OR _id IS NULL THEN
        RAISE EXCEPTION 'update_pipeline_metadata_dependencies(): "group_id" and "id" are required';
    END IF;

    SELECT COALESCE(array_agg(value::uuid), ARRAY[]::uuid[])
      INTO _depends_on_ids
      FROM jsonb_array_elements_text(COALESCE(j -> 'depends_on_ids', '[]'::jsonb));

    SELECT COALESCE(array_agg(value::boolean), ARRAY[]::boolean[])
      INTO _run_on_errors
      FROM jsonb_array_elements_text(COALESCE(j -> 'run_on_errors', '[]'::jsonb));

    _len_dep := cardinality(_depends_on_ids);
    _len_err := cardinality(_run_on_errors);
    IF _len_dep IS DISTINCT FROM _len_err THEN
        RAISE EXCEPTION 'update_pipeline_metadata_dependencies(): array-length mismatch (depends_on_ids=% , run_on_errors=%)',
                        _len_dep, _len_err;
    END IF;

    UPDATE pipeline_metadata_dependency
       SET is_deleted = true,
           updated_at = now()
     WHERE group_id = _group_id
       AND id = _id
       AND is_deleted = false;

    IF _len_dep > 0 THEN
        FOR i IN 1 .. _len_dep LOOP
            INSERT INTO pipeline_metadata_dependency
                (group_id, id, depends_on_id, run_on_errors, updated_at, is_deleted)
            VALUES
                (_group_id, _id, _depends_on_ids[i], _run_on_errors[i], now(), false)
            ON CONFLICT (group_id, id, depends_on_id) DO UPDATE
                SET run_on_errors = EXCLUDED.run_on_errors,
                    is_deleted = false,
                    updated_at = now();
        END LOOP;
    END IF;

    RETURN json_build_object('success', true);
END;
$$;


--
-- Name: pipeline_metadata_group_delete(json); Type: FUNCTION; Schema: pipeline; Owner: -
--

CREATE FUNCTION pipeline.pipeline_metadata_group_delete(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'pipeline', 'public'
    AS $$
   DECLARE
       v_data JSON;
   BEGIN
       -- Ensure the input is a JSON object
       IF json_typeof(p_data) <> 'object' THEN
           RETURN json_build_object('status', 'error', 'message', 'Input must be a JSON object.');
       END IF;

       DELETE FROM pipeline_metadata_group
       WHERE pipeline_metadata_group.id = (p_data->>'id')::uuid;

       RETURN json_build_object('status', 'success', 'message', 'Record deleted successfully');
   EXCEPTION
       WHEN OTHERS THEN
            RETURN json_build_object('status', 'error', 'message', SQLERRM);
   END;
   $$;


--
-- Name: FUNCTION pipeline_metadata_group_delete(p_data json); Type: COMMENT; Schema: pipeline; Owner: -
--

COMMENT ON FUNCTION pipeline.pipeline_metadata_group_delete(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"pipeline","function":"pipeline_metadata_group_delete","sourceHash":"b8d9bd225cad477b493e39642976614ca6ca409e574f42d8a3429d6f27bb927a","storedDefinitionHash":"191faf64a09318e68ef863b4dc288a1d3cb0b58fbc49cb8e2cef53c613e3a62e","algorithm":"sha256:norm-v1"}';


--
-- Name: pipeline_metadata_group_insert(json); Type: FUNCTION; Schema: pipeline; Owner: -
--

CREATE FUNCTION pipeline.pipeline_metadata_group_insert(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'pipeline', 'public'
    AS $$
   DECLARE
       v_rows JSON;
       v_count INT;
   BEGIN
       -- Wrap input in an array if it's not already an array.
       IF json_typeof(p_data) <> 'array' THEN
           v_rows := json_build_array(p_data);
       ELSE
           v_rows := p_data;
       END IF;

       -- Check maximum number of rows.
       SELECT json_array_length(v_rows) INTO v_count;
       IF v_count > 1000 THEN
           RETURN json_build_object('status', 'error', 'message', 'Maximum 1000 rows allowed.');
       END IF;

       -- Perform set-based insert using json_to_recordset.
       INSERT INTO "pipeline_metadata_group" ("id", "name", "description", "customer_id", "created_at", "updated_at", "is_created_by_system", "instrument_unit_id")
       SELECT x."id", x."name", x."description", x."customer_id", x."created_at", x."updated_at", x."is_created_by_system", x."instrument_unit_id"
       FROM json_to_recordset(v_rows) AS x("id" uuid, "name" varchar, "description" varchar, "customer_id" uuid, "created_at" timestamp, "updated_at" timestamp, "is_created_by_system" bool, "instrument_unit_id" uuid);

       RETURN json_build_object('status', 'success', 'message', 'Rows inserted successfully');
   EXCEPTION
       WHEN OTHERS THEN
            RETURN json_build_object('status', 'error', 'message', SQLERRM);
   END;
   $$;


--
-- Name: FUNCTION pipeline_metadata_group_insert(p_data json); Type: COMMENT; Schema: pipeline; Owner: -
--

COMMENT ON FUNCTION pipeline.pipeline_metadata_group_insert(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"pipeline","function":"pipeline_metadata_group_insert","sourceHash":"be59ceff3b77cc9e94448e8fa1304df577a8172624625de5643ce1ba001081bc","storedDefinitionHash":"49a4103f207f56a34d7777a9a94aea1a9a4eff116751f5edad1ff0e4c1877e94","algorithm":"sha256:norm-v1"}';


--
-- Name: pipeline_metadata_group_mapping_delete(json); Type: FUNCTION; Schema: pipeline; Owner: -
--

CREATE FUNCTION pipeline.pipeline_metadata_group_mapping_delete(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'pipeline', 'public'
    AS $$
   DECLARE
       v_data JSON;
   BEGIN
       -- Ensure the input is a JSON object
       IF json_typeof(p_data) <> 'object' THEN
           RETURN json_build_object('status', 'error', 'message', 'Input must be a JSON object.');
       END IF;

       DELETE FROM pipeline_metadata_group_mapping
       WHERE pipeline_metadata_group_mapping.group_id = (p_data->>'group_id')::uuid;

       RETURN json_build_object('status', 'success', 'message', 'Record deleted successfully');
   EXCEPTION
       WHEN OTHERS THEN
            RETURN json_build_object('status', 'error', 'message', SQLERRM);
   END;
   $$;


--
-- Name: FUNCTION pipeline_metadata_group_mapping_delete(p_data json); Type: COMMENT; Schema: pipeline; Owner: -
--

COMMENT ON FUNCTION pipeline.pipeline_metadata_group_mapping_delete(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"pipeline","function":"pipeline_metadata_group_mapping_delete","sourceHash":"eea37d4a3c1d8ea1207d898cabc8cd32361676e37a33617524c2fc16b0df405c","storedDefinitionHash":"1f754eb5f7a4f4e97e4322b20f4eb818e524357e05a81010667e720a8705ed55","algorithm":"sha256:norm-v1"}';


--
-- Name: pipeline_metadata_group_mapping_insert(json); Type: FUNCTION; Schema: pipeline; Owner: -
--

CREATE FUNCTION pipeline.pipeline_metadata_group_mapping_insert(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'pipeline', 'public'
    AS $$
   DECLARE
       v_rows JSON;
       v_count INT;
   BEGIN
       -- Wrap input in an array if it's not already an array.
       IF json_typeof(p_data) <> 'array' THEN
           v_rows := json_build_array(p_data);
       ELSE
           v_rows := p_data;
       END IF;

       -- Check maximum number of rows.
       SELECT json_array_length(v_rows) INTO v_count;
       IF v_count > 1000 THEN
           RETURN json_build_object('status', 'error', 'message', 'Maximum 1000 rows allowed.');
       END IF;

       -- Perform set-based insert using json_to_recordset.
       INSERT INTO "pipeline_metadata_group_mapping" ("group_id", "id", "updated_at", "is_deleted")
       SELECT x."group_id", x."id", x."updated_at", x."is_deleted"
       FROM json_to_recordset(v_rows) AS x("group_id" uuid, "id" uuid, "updated_at" timestamptz, "is_deleted" bool);

       RETURN json_build_object('status', 'success', 'message', 'Rows inserted successfully');
   EXCEPTION
       WHEN OTHERS THEN
            RETURN json_build_object('status', 'error', 'message', SQLERRM);
   END;
   $$;


--
-- Name: FUNCTION pipeline_metadata_group_mapping_insert(p_data json); Type: COMMENT; Schema: pipeline; Owner: -
--

COMMENT ON FUNCTION pipeline.pipeline_metadata_group_mapping_insert(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"pipeline","function":"pipeline_metadata_group_mapping_insert","sourceHash":"45bdcf2dd148f644f06364cdc9f8659a41b9fb1b2b1fa7f894a0630ba1523fa0","storedDefinitionHash":"d9c380480d554b9211fc8a8518fdc40d86d8f3afd8ea74d00176f724c86043f4","algorithm":"sha256:norm-v1"}';


--
-- Name: pipeline_metadata_group_mapping_select_one(json); Type: FUNCTION; Schema: pipeline; Owner: -
--

CREATE FUNCTION pipeline.pipeline_metadata_group_mapping_select_one(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'pipeline', 'public'
    AS $$
DECLARE
   result JSON;
BEGIN
   SELECT row_to_json(t) INTO result
   FROM (
       SELECT "group_id", "id", "updated_at", "is_deleted"
       FROM pipeline_metadata_group_mapping
       WHERE pipeline_metadata_group_mapping."group_id" = (p_data->>'group_id')::uuid
   ) t;
   RETURN result;
EXCEPTION
   WHEN OTHERS THEN
        RETURN json_build_object('status', 'error', 'message', SQLERRM);
END;
$$;


--
-- Name: FUNCTION pipeline_metadata_group_mapping_select_one(p_data json); Type: COMMENT; Schema: pipeline; Owner: -
--

COMMENT ON FUNCTION pipeline.pipeline_metadata_group_mapping_select_one(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"pipeline","function":"pipeline_metadata_group_mapping_select_one","sourceHash":"7ccedaab1a5dced7074ecd1785ca2a09f0de0d0a4c7541c96f711e5db7fc85bf","storedDefinitionHash":"3faf80f284e4cd069cd153c662bcfa901119fedfb8979afe5c5591569509cfeb","algorithm":"sha256:norm-v1"}';


--
-- Name: pipeline_metadata_group_mapping_update(json); Type: FUNCTION; Schema: pipeline; Owner: -
--

CREATE FUNCTION pipeline.pipeline_metadata_group_mapping_update(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'pipeline', 'public'
    AS $$
   DECLARE
       v_data JSON;
       v_count INT;
   BEGIN
       IF json_typeof(p_data) <> 'array' THEN
           v_data := json_build_array(p_data);
       ELSE
           v_data := p_data;
       END IF;

       SELECT json_array_length(v_data) INTO v_count;
       IF v_count > 10 THEN
           RETURN json_build_object('status', 'error', 'message', 'Maximum 10 rows allowed.');
       END IF;

       UPDATE pipeline_metadata_group_mapping
       SET id = x.id, updated_at = x.updated_at, is_deleted = x.is_deleted
       FROM json_to_recordset(v_data) AS x(group_id uuid, id uuid, updated_at timestamptz, is_deleted bool)
       WHERE pipeline_metadata_group_mapping.group_id = x.group_id;



       RETURN json_build_object('status', 'success', 'message', 'Record updated successfully');
   EXCEPTION
       WHEN OTHERS THEN
            RETURN json_build_object('status', 'error', 'message', SQLERRM);
   END;
   $$;


--
-- Name: FUNCTION pipeline_metadata_group_mapping_update(p_data json); Type: COMMENT; Schema: pipeline; Owner: -
--

COMMENT ON FUNCTION pipeline.pipeline_metadata_group_mapping_update(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"pipeline","function":"pipeline_metadata_group_mapping_update","sourceHash":"a35e52f2cb68413f57a95d2b0f3e638f337122e5209e3e9f4696f10e02265481","storedDefinitionHash":"9ce3f1a277be6a9f3d0ad69b559a52a3c56ee3696b76d11acb76401ae76872f7","algorithm":"sha256:norm-v1"}';


--
-- Name: pipeline_metadata_group_notifications_delete(json); Type: FUNCTION; Schema: pipeline; Owner: -
--

CREATE FUNCTION pipeline.pipeline_metadata_group_notifications_delete(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'pipeline', 'public'
    AS $$
   DECLARE
       v_data JSON;
   BEGIN
       -- Ensure the input is a JSON object
       IF json_typeof(p_data) <> 'object' THEN
           RETURN json_build_object('status', 'error', 'message', 'Input must be a JSON object.');
       END IF;

       DELETE FROM pipeline_metadata_group_notifications
       WHERE pipeline_metadata_group_notifications.id = (p_data->>'id')::int4;

       RETURN json_build_object('status', 'success', 'message', 'Record deleted successfully');
   EXCEPTION
       WHEN OTHERS THEN
            RETURN json_build_object('status', 'error', 'message', SQLERRM);
   END;
   $$;


--
-- Name: FUNCTION pipeline_metadata_group_notifications_delete(p_data json); Type: COMMENT; Schema: pipeline; Owner: -
--

COMMENT ON FUNCTION pipeline.pipeline_metadata_group_notifications_delete(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"pipeline","function":"pipeline_metadata_group_notifications_delete","sourceHash":"7f00e2b57d77133a47382f683f4d455fb135305bc28da6f0ffe675825ad794f6","storedDefinitionHash":"8c152f0ca66c3aeae17f4738b2e5edc6a9beb1b2f8308be2a2a1e641d2ab601b","algorithm":"sha256:norm-v1"}';


--
-- Name: pipeline_metadata_group_notifications_insert(json); Type: FUNCTION; Schema: pipeline; Owner: -
--

CREATE FUNCTION pipeline.pipeline_metadata_group_notifications_insert(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'pipeline', 'public'
    AS $$
   DECLARE
       v_rows JSON;
       v_count INT;
   BEGIN
       -- Wrap input in an array if it's not already an array.
       IF json_typeof(p_data) <> 'array' THEN
           v_rows := json_build_array(p_data);
       ELSE
           v_rows := p_data;
       END IF;

       -- Check maximum number of rows.
       SELECT json_array_length(v_rows) INTO v_count;
       IF v_count > 1000 THEN
           RETURN json_build_object('status', 'error', 'message', 'Maximum 1000 rows allowed.');
       END IF;

       -- Perform set-based insert using json_to_recordset.
       INSERT INTO "pipeline_metadata_group_notifications" ("id", "pmdg_id", "type", "config")
       SELECT x."id", x."pmdg_id", x."type", x."config"
       FROM json_to_recordset(v_rows) AS x("id" int4, "pmdg_id" uuid, "type" varchar, "config" jsonb);

       RETURN json_build_object('status', 'success', 'message', 'Rows inserted successfully');
   EXCEPTION
       WHEN OTHERS THEN
            RETURN json_build_object('status', 'error', 'message', SQLERRM);
   END;
   $$;


--
-- Name: FUNCTION pipeline_metadata_group_notifications_insert(p_data json); Type: COMMENT; Schema: pipeline; Owner: -
--

COMMENT ON FUNCTION pipeline.pipeline_metadata_group_notifications_insert(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"pipeline","function":"pipeline_metadata_group_notifications_insert","sourceHash":"fc466463e263c70db472be795e0a44151430c69f82148ab26b3469071918acde","storedDefinitionHash":"d24b33b96c4511294324a138283193a483adaefb629b36fb20ab81965048c110","algorithm":"sha256:norm-v1"}';


--
-- Name: pipeline_metadata_group_notifications_select_one(json); Type: FUNCTION; Schema: pipeline; Owner: -
--

CREATE FUNCTION pipeline.pipeline_metadata_group_notifications_select_one(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'pipeline', 'public'
    AS $$
DECLARE
   result JSON;
BEGIN
   SELECT row_to_json(t) INTO result
   FROM (
       SELECT "id", "pmdg_id", "type", "config"
       FROM pipeline_metadata_group_notifications
       WHERE pipeline_metadata_group_notifications."id" = (p_data->>'id')::int4
   ) t;
   RETURN result;
EXCEPTION
   WHEN OTHERS THEN
        RETURN json_build_object('status', 'error', 'message', SQLERRM);
END;
$$;


--
-- Name: FUNCTION pipeline_metadata_group_notifications_select_one(p_data json); Type: COMMENT; Schema: pipeline; Owner: -
--

COMMENT ON FUNCTION pipeline.pipeline_metadata_group_notifications_select_one(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"pipeline","function":"pipeline_metadata_group_notifications_select_one","sourceHash":"a2081e9520bb68374fdb73c9170b21e28b4896eadbf0347c12afaefda42c292e","storedDefinitionHash":"aa32f97ebcd8ff23af41e9951e934e7e64e0927fe720097b0f582a768672efea","algorithm":"sha256:norm-v1"}';


--
-- Name: pipeline_metadata_group_notifications_update(json); Type: FUNCTION; Schema: pipeline; Owner: -
--

CREATE FUNCTION pipeline.pipeline_metadata_group_notifications_update(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'pipeline', 'public'
    AS $$
   DECLARE
       v_data JSON;
       v_count INT;
   BEGIN
       IF json_typeof(p_data) <> 'array' THEN
           v_data := json_build_array(p_data);
       ELSE
           v_data := p_data;
       END IF;

       SELECT json_array_length(v_data) INTO v_count;
       IF v_count > 10 THEN
           RETURN json_build_object('status', 'error', 'message', 'Maximum 10 rows allowed.');
       END IF;

       UPDATE pipeline_metadata_group_notifications
       SET pmdg_id = x.pmdg_id, type = x.type, config = x.config
       FROM json_to_recordset(v_data) AS x(id int4, pmdg_id uuid, type varchar, config jsonb)
       WHERE pipeline_metadata_group_notifications.id = x.id;



       RETURN json_build_object('status', 'success', 'message', 'Record updated successfully');
   EXCEPTION
       WHEN OTHERS THEN
            RETURN json_build_object('status', 'error', 'message', SQLERRM);
   END;
   $$;


--
-- Name: FUNCTION pipeline_metadata_group_notifications_update(p_data json); Type: COMMENT; Schema: pipeline; Owner: -
--

COMMENT ON FUNCTION pipeline.pipeline_metadata_group_notifications_update(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"pipeline","function":"pipeline_metadata_group_notifications_update","sourceHash":"8e34604a277a4c0231c936b20522ceaacd63d7c632b8d0d716699b0e9da9a306","storedDefinitionHash":"95faff0eed3f0295bbbdcd4f3dddd05143b5fd29aa1159a03b1f1e8db138a596","algorithm":"sha256:norm-v1"}';


--
-- Name: pipeline_metadata_group_schedule_delete(json); Type: FUNCTION; Schema: pipeline; Owner: -
--

CREATE FUNCTION pipeline.pipeline_metadata_group_schedule_delete(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'pipeline', 'public'
    AS $$
   DECLARE
       v_data JSON;
   BEGIN
       -- Ensure the input is a JSON object
       IF json_typeof(p_data) <> 'object' THEN
           RETURN json_build_object('status', 'error', 'message', 'Input must be a JSON object.');
       END IF;

       DELETE FROM pipeline_metadata_group_schedule
       WHERE pipeline_metadata_group_schedule.id = (p_data->>'id')::int4;

       RETURN json_build_object('status', 'success', 'message', 'Record deleted successfully');
   EXCEPTION
       WHEN OTHERS THEN
            RETURN json_build_object('status', 'error', 'message', SQLERRM);
   END;
   $$;


--
-- Name: FUNCTION pipeline_metadata_group_schedule_delete(p_data json); Type: COMMENT; Schema: pipeline; Owner: -
--

COMMENT ON FUNCTION pipeline.pipeline_metadata_group_schedule_delete(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"pipeline","function":"pipeline_metadata_group_schedule_delete","sourceHash":"edeacfc82cf1285b62fd25cfedb7bd62a384419b5d7932929c19b8e8bf512708","storedDefinitionHash":"c7d63cc37692402847ef9068cf44ffbd2fd09da414a151620bb38b65788ec604","algorithm":"sha256:norm-v1"}';


--
-- Name: pipeline_metadata_group_schedule_insert(json); Type: FUNCTION; Schema: pipeline; Owner: -
--

CREATE FUNCTION pipeline.pipeline_metadata_group_schedule_insert(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'pipeline', 'public'
    AS $$
   DECLARE
       v_rows JSON;
       v_count INT;
   BEGIN
       -- Wrap input in an array if it's not already an array.
       IF json_typeof(p_data) <> 'array' THEN
           v_rows := json_build_array(p_data);
       ELSE
           v_rows := p_data;
       END IF;

       -- Check maximum number of rows.
       SELECT json_array_length(v_rows) INTO v_count;
       IF v_count > 1000 THEN
           RETURN json_build_object('status', 'error', 'message', 'Maximum 1000 rows allowed.');
       END IF;

       -- Perform set-based insert using json_to_recordset.
       INSERT INTO "pipeline_metadata_group_schedule" ("id", "pmdg_id", "frequency", "start_at", "end_at", "days_of_week", "day_of_month", "month", "status", "created_at", "updated_at", "created_by_id", "updated_by_id")
       SELECT x."id", x."pmdg_id", x."frequency", x."start_at", x."end_at", x."days_of_week", x."day_of_month", x."month", x."status", x."created_at", x."updated_at", x."created_by_id", x."updated_by_id"
       FROM json_to_recordset(v_rows) AS x("id" int4, "pmdg_id" uuid, "frequency" varchar, "start_at" timestamp, "end_at" timestamp, "days_of_week" varchar, "day_of_month" int2, "month" int2, "status" varchar, "created_at" timestamp, "updated_at" timestamp, "created_by_id" uuid, "updated_by_id" uuid);

       RETURN json_build_object('status', 'success', 'message', 'Rows inserted successfully');
   EXCEPTION
       WHEN OTHERS THEN
            RETURN json_build_object('status', 'error', 'message', SQLERRM);
   END;
   $$;


--
-- Name: FUNCTION pipeline_metadata_group_schedule_insert(p_data json); Type: COMMENT; Schema: pipeline; Owner: -
--

COMMENT ON FUNCTION pipeline.pipeline_metadata_group_schedule_insert(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"pipeline","function":"pipeline_metadata_group_schedule_insert","sourceHash":"f6b0fd9481cb646ee99192c5f6b93a49f06eb3bb2f39e935db45a6ace5ecf21a","storedDefinitionHash":"231f82cd19ff1242fe51d9291fcaffa2ad76fb482829cc81f355c6a5dd966f5e","algorithm":"sha256:norm-v1"}';


--
-- Name: pipeline_metadata_group_schedule_select_one(json); Type: FUNCTION; Schema: pipeline; Owner: -
--

CREATE FUNCTION pipeline.pipeline_metadata_group_schedule_select_one(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'pipeline', 'public'
    AS $$
DECLARE
   result JSON;
BEGIN
   SELECT row_to_json(t) INTO result
   FROM (
       SELECT "id", "pmdg_id", "frequency", "start_at", "end_at", "days_of_week", "day_of_month", "month", "status", "created_at", "updated_at", "created_by_id", "updated_by_id"
       FROM pipeline_metadata_group_schedule
       WHERE pipeline_metadata_group_schedule."id" = (p_data->>'id')::int4
   ) t;
   RETURN result;
EXCEPTION
   WHEN OTHERS THEN
        RETURN json_build_object('status', 'error', 'message', SQLERRM);
END;
$$;


--
-- Name: FUNCTION pipeline_metadata_group_schedule_select_one(p_data json); Type: COMMENT; Schema: pipeline; Owner: -
--

COMMENT ON FUNCTION pipeline.pipeline_metadata_group_schedule_select_one(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"pipeline","function":"pipeline_metadata_group_schedule_select_one","sourceHash":"5ff23b9f058081bf3fef39871887b201436f0ce217dd9964cc6b74dda39b6d66","storedDefinitionHash":"724bb8419bf8741f14a1af0169bc1aaafa962332848e33853d48cbd7403c1f61","algorithm":"sha256:norm-v1"}';


--
-- Name: pipeline_metadata_group_schedule_update(json); Type: FUNCTION; Schema: pipeline; Owner: -
--

CREATE FUNCTION pipeline.pipeline_metadata_group_schedule_update(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'pipeline', 'public'
    AS $$
   DECLARE
       v_data JSON;
       v_count INT;
   BEGIN
       IF json_typeof(p_data) <> 'array' THEN
           v_data := json_build_array(p_data);
       ELSE
           v_data := p_data;
       END IF;

       SELECT json_array_length(v_data) INTO v_count;
       IF v_count > 10 THEN
           RETURN json_build_object('status', 'error', 'message', 'Maximum 10 rows allowed.');
       END IF;

       UPDATE pipeline_metadata_group_schedule
       SET pmdg_id = x.pmdg_id, frequency = x.frequency, start_at = x.start_at, end_at = x.end_at, days_of_week = x.days_of_week, day_of_month = x.day_of_month, month = x.month, status = x.status, created_at = x.created_at, updated_at = x.updated_at, created_by_id = x.created_by_id, updated_by_id = x.updated_by_id
       FROM json_to_recordset(v_data) AS x(id int4, pmdg_id uuid, frequency varchar, start_at timestamp, end_at timestamp, days_of_week varchar, day_of_month int2, month int2, status varchar, created_at timestamp, updated_at timestamp, created_by_id uuid, updated_by_id uuid)
       WHERE pipeline_metadata_group_schedule.id = x.id;



       RETURN json_build_object('status', 'success', 'message', 'Record updated successfully');
   EXCEPTION
       WHEN OTHERS THEN
            RETURN json_build_object('status', 'error', 'message', SQLERRM);
   END;
   $$;


--
-- Name: FUNCTION pipeline_metadata_group_schedule_update(p_data json); Type: COMMENT; Schema: pipeline; Owner: -
--

COMMENT ON FUNCTION pipeline.pipeline_metadata_group_schedule_update(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"pipeline","function":"pipeline_metadata_group_schedule_update","sourceHash":"18ecf469f703d5e0ca2f0bb8b8cfabbbfa41a95cc94a48a4c5f21682210d876d","storedDefinitionHash":"8825b8ac1e9ae4db68339bb2319315c148b9bb1cb5630b401a0a127d85899af7","algorithm":"sha256:norm-v1"}';


--
-- Name: pipeline_metadata_group_select_one(json); Type: FUNCTION; Schema: pipeline; Owner: -
--

CREATE FUNCTION pipeline.pipeline_metadata_group_select_one(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'pipeline', 'public'
    AS $$
DECLARE
   result JSON;
BEGIN
   SELECT row_to_json(t) INTO result
   FROM (
       SELECT "id", "name", "description", "customer_id", "created_at", "updated_at", "is_created_by_system", "instrument_unit_id"
       FROM pipeline_metadata_group
       WHERE pipeline_metadata_group."id" = (p_data->>'id')::uuid
   ) t;
   RETURN result;
EXCEPTION
   WHEN OTHERS THEN
        RETURN json_build_object('status', 'error', 'message', SQLERRM);
END;
$$;


--
-- Name: FUNCTION pipeline_metadata_group_select_one(p_data json); Type: COMMENT; Schema: pipeline; Owner: -
--

COMMENT ON FUNCTION pipeline.pipeline_metadata_group_select_one(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"pipeline","function":"pipeline_metadata_group_select_one","sourceHash":"60ba2ed997ab42f723c3fe81bd2c743144d27c68bcd6ba2b50ad625d8e6cf127","storedDefinitionHash":"32dbd4c77b10b6644db2e7784b4be6edbfe1441139fe17d664e641bbc4f757ed","algorithm":"sha256:norm-v1"}';


--
-- Name: pipeline_metadata_group_update(json); Type: FUNCTION; Schema: pipeline; Owner: -
--

CREATE FUNCTION pipeline.pipeline_metadata_group_update(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'pipeline', 'public'
    AS $$
   DECLARE
       v_data JSON;
       v_count INT;
   BEGIN
       IF json_typeof(p_data) <> 'array' THEN
           v_data := json_build_array(p_data);
       ELSE
           v_data := p_data;
       END IF;

       SELECT json_array_length(v_data) INTO v_count;
       IF v_count > 10 THEN
           RETURN json_build_object('status', 'error', 'message', 'Maximum 10 rows allowed.');
       END IF;

       UPDATE pipeline_metadata_group
       SET name = x.name, description = x.description, customer_id = x.customer_id, created_at = x.created_at, updated_at = x.updated_at, is_created_by_system = x.is_created_by_system, instrument_unit_id = x.instrument_unit_id
       FROM json_to_recordset(v_data) AS x(id uuid, name varchar, description varchar, customer_id uuid, created_at timestamp, updated_at timestamp, is_created_by_system bool, instrument_unit_id uuid)
       WHERE pipeline_metadata_group.id = x.id;



       RETURN json_build_object('status', 'success', 'message', 'Record updated successfully');
   EXCEPTION
       WHEN OTHERS THEN
            RETURN json_build_object('status', 'error', 'message', SQLERRM);
   END;
   $$;


--
-- Name: FUNCTION pipeline_metadata_group_update(p_data json); Type: COMMENT; Schema: pipeline; Owner: -
--

COMMENT ON FUNCTION pipeline.pipeline_metadata_group_update(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"pipeline","function":"pipeline_metadata_group_update","sourceHash":"66dc224c69109d78678d9f77d2dbe0a75b3c147167816adf703aa9caba3921d4","storedDefinitionHash":"b69de042339b96c3f99391b7a0f7c4e1f4bc692f3f3d9f233aba380b68e6560b","algorithm":"sha256:norm-v1"}';


--
-- Name: pipeline_metadata_insert(json); Type: FUNCTION; Schema: pipeline; Owner: -
--

CREATE FUNCTION pipeline.pipeline_metadata_insert(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'pipeline', 'public'
    AS $$
   DECLARE
       v_rows JSON;
       v_count INT;
   BEGIN
       -- Wrap input in an array if it's not already an array.
       IF json_typeof(p_data) <> 'array' THEN
           v_rows := json_build_array(p_data);
       ELSE
           v_rows := p_data;
       END IF;

       -- Check maximum number of rows.
       SELECT json_array_length(v_rows) INTO v_count;
       IF v_count > 1000 THEN
           RETURN json_build_object('status', 'error', 'message', 'Maximum 1000 rows allowed.');
       END IF;

       -- Perform set-based insert using json_to_recordset.
       INSERT INTO "pipeline_metadata" ("id", "customer_id", "name", "created_at", "updated_at", "pipeline_metadata", "source_server_id", "target_server_id")
       SELECT x."id", x."customer_id", x."name", x."created_at", x."updated_at", x."pipeline_metadata", x."source_server_id", x."target_server_id"
       FROM json_to_recordset(v_rows) AS x("id" uuid, "customer_id" uuid, "name" varchar, "created_at" timestamp, "updated_at" timestamp, "pipeline_metadata" json, "source_server_id" int4, "target_server_id" int4);

       RETURN json_build_object('status', 'success', 'message', 'Rows inserted successfully');
   EXCEPTION
       WHEN OTHERS THEN
            RETURN json_build_object('status', 'error', 'message', SQLERRM);
   END;
   $$;


--
-- Name: FUNCTION pipeline_metadata_insert(p_data json); Type: COMMENT; Schema: pipeline; Owner: -
--

COMMENT ON FUNCTION pipeline.pipeline_metadata_insert(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"pipeline","function":"pipeline_metadata_insert","sourceHash":"bd453b4a830073a1810a0597b46235de92ec259988bd6e802b35ed051e206560","storedDefinitionHash":"62030da4ae934937828cdd13488526e740a08a6059fd48aa2026ab4dda293403","algorithm":"sha256:norm-v1"}';


--
-- Name: pipeline_metadata_select_one(json); Type: FUNCTION; Schema: pipeline; Owner: -
--

CREATE FUNCTION pipeline.pipeline_metadata_select_one(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'pipeline', 'public'
    AS $$
DECLARE
   result JSON;
BEGIN
   SELECT row_to_json(t) INTO result
   FROM (
       SELECT "id", "customer_id", "name", "created_at", "updated_at", "pipeline_metadata", "source_server_id", "target_server_id"
       FROM pipeline_metadata
       WHERE pipeline_metadata."id" = (p_data->>'id')::uuid
   ) t;
   RETURN result;
EXCEPTION
   WHEN OTHERS THEN
        RETURN json_build_object('status', 'error', 'message', SQLERRM);
END;
$$;


--
-- Name: FUNCTION pipeline_metadata_select_one(p_data json); Type: COMMENT; Schema: pipeline; Owner: -
--

COMMENT ON FUNCTION pipeline.pipeline_metadata_select_one(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"pipeline","function":"pipeline_metadata_select_one","sourceHash":"acfe606483c0402af333230dadcb4617cd6bdbec7f6104b13bffaff975ef6472","storedDefinitionHash":"35f430e3bca614c7b909457791c82c9f4eff2b6ca2efebac4490c52cf994f48d","algorithm":"sha256:norm-v1"}';


--
-- Name: pipeline_metadata_status_delete(json); Type: FUNCTION; Schema: pipeline; Owner: -
--

CREATE FUNCTION pipeline.pipeline_metadata_status_delete(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'pipeline', 'public'
    AS $$
   DECLARE
       v_data JSON;
   BEGIN
       -- Ensure the input is a JSON object
       IF json_typeof(p_data) <> 'object' THEN
           RETURN json_build_object('status', 'error', 'message', 'Input must be a JSON object.');
       END IF;

       DELETE FROM pipeline_metadata_status
       WHERE pipeline_metadata_status.pmd_id = (p_data->>'pmd_id')::uuid;

       RETURN json_build_object('status', 'success', 'message', 'Record deleted successfully');
   EXCEPTION
       WHEN OTHERS THEN
            RETURN json_build_object('status', 'error', 'message', SQLERRM);
   END;
   $$;


--
-- Name: FUNCTION pipeline_metadata_status_delete(p_data json); Type: COMMENT; Schema: pipeline; Owner: -
--

COMMENT ON FUNCTION pipeline.pipeline_metadata_status_delete(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"pipeline","function":"pipeline_metadata_status_delete","sourceHash":"4b4651b3507445e9f6aa539185b04d3a355fe57c8b7e050b68710baf81068e1f","storedDefinitionHash":"915b40e8bb540e8a1f6746aca16a550f833639fe88ac99de509f3f7dd8e3458e","algorithm":"sha256:norm-v1"}';


--
-- Name: pipeline_metadata_status_insert(json); Type: FUNCTION; Schema: pipeline; Owner: -
--

CREATE FUNCTION pipeline.pipeline_metadata_status_insert(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'pipeline', 'public'
    AS $$
   DECLARE
       v_rows JSON;
       v_count INT;
   BEGIN
       -- Wrap input in an array if it's not already an array.
       IF json_typeof(p_data) <> 'array' THEN
           v_rows := json_build_array(p_data);
       ELSE
           v_rows := p_data;
       END IF;

       -- Check maximum number of rows.
       SELECT json_array_length(v_rows) INTO v_count;
       IF v_count > 1000 THEN
           RETURN json_build_object('status', 'error', 'message', 'Maximum 1000 rows allowed.');
       END IF;

       -- Perform set-based insert using json_to_recordset.
       INSERT INTO "pipeline_metadata_status" ("group_id", "pmd_id", "status", "pipeline_execution_id", "instance_provider", "instance_id", "last_heartbeat_at", "group_execution_id", "started_by_id", "retry_count")
       SELECT x."group_id", x."pmd_id", x."status", x."pipeline_execution_id", x."instance_provider", x."instance_id", x."last_heartbeat_at", x."group_execution_id", x."started_by_id", x."retry_count"
       FROM json_to_recordset(v_rows) AS x("group_id" uuid, "pmd_id" uuid, "status" varchar, "pipeline_execution_id" uuid, "instance_provider" varchar, "instance_id" varchar, "last_heartbeat_at" timestamptz, "group_execution_id" uuid, "started_by_id" uuid, "retry_count" int4);

       RETURN json_build_object('status', 'success', 'message', 'Rows inserted successfully');
   EXCEPTION
       WHEN OTHERS THEN
            RETURN json_build_object('status', 'error', 'message', SQLERRM);
   END;
   $$;


--
-- Name: FUNCTION pipeline_metadata_status_insert(p_data json); Type: COMMENT; Schema: pipeline; Owner: -
--

COMMENT ON FUNCTION pipeline.pipeline_metadata_status_insert(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"pipeline","function":"pipeline_metadata_status_insert","sourceHash":"5fa44abffbb9417c1b0c501a1a63f8980118fb1b4bda6567f9f426e57af7fb8d","storedDefinitionHash":"d442f3baf977ed94219d69dcca9f0bbc9781bcec695b2b792f41c76d93564687","algorithm":"sha256:norm-v1"}';


--
-- Name: pipeline_metadata_status_select_one(json); Type: FUNCTION; Schema: pipeline; Owner: -
--

CREATE FUNCTION pipeline.pipeline_metadata_status_select_one(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'pipeline', 'public'
    AS $$
DECLARE
   result JSON;
BEGIN
   SELECT row_to_json(t) INTO result
   FROM (
       SELECT "group_id", "pmd_id", "status", "pipeline_execution_id", "instance_provider", "instance_id", "last_heartbeat_at", "group_execution_id", "started_by_id", "retry_count"
       FROM pipeline_metadata_status
       WHERE pipeline_metadata_status."pmd_id" = (p_data->>'pmd_id')::uuid
   ) t;
   RETURN result;
EXCEPTION
   WHEN OTHERS THEN
        RETURN json_build_object('status', 'error', 'message', SQLERRM);
END;
$$;


--
-- Name: FUNCTION pipeline_metadata_status_select_one(p_data json); Type: COMMENT; Schema: pipeline; Owner: -
--

COMMENT ON FUNCTION pipeline.pipeline_metadata_status_select_one(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"pipeline","function":"pipeline_metadata_status_select_one","sourceHash":"c4f8a7250de478268f7dd1a5fea1b8a7de64391f9e275b5edb09218cae4088a8","storedDefinitionHash":"3efc2717924ed2dd9edd6489192c97ee172ae37b5ef8c24432b661227d9d22e8","algorithm":"sha256:norm-v1"}';


--
-- Name: pipeline_metadata_status_update(json); Type: FUNCTION; Schema: pipeline; Owner: -
--

CREATE FUNCTION pipeline.pipeline_metadata_status_update(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'pipeline', 'public'
    AS $$
   DECLARE
       v_data JSON;
       v_count INT;
   BEGIN
       IF json_typeof(p_data) <> 'array' THEN
           v_data := json_build_array(p_data);
       ELSE
           v_data := p_data;
       END IF;

       SELECT json_array_length(v_data) INTO v_count;
       IF v_count > 10 THEN
           RETURN json_build_object('status', 'error', 'message', 'Maximum 10 rows allowed.');
       END IF;

       UPDATE pipeline_metadata_status
       SET group_id = x.group_id, status = x.status, pipeline_execution_id = x.pipeline_execution_id, instance_provider = x.instance_provider, instance_id = x.instance_id, last_heartbeat_at = x.last_heartbeat_at, group_execution_id = x.group_execution_id, started_by_id = x.started_by_id, retry_count = x.retry_count
       FROM json_to_recordset(v_data) AS x(group_id uuid, pmd_id uuid, status varchar, pipeline_execution_id uuid, instance_provider varchar, instance_id varchar, last_heartbeat_at timestamptz, group_execution_id uuid, started_by_id uuid, retry_count int4)
       WHERE pipeline_metadata_status.pmd_id = x.pmd_id;



       RETURN json_build_object('status', 'success', 'message', 'Record updated successfully');
   EXCEPTION
       WHEN OTHERS THEN
            RETURN json_build_object('status', 'error', 'message', SQLERRM);
   END;
   $$;


--
-- Name: FUNCTION pipeline_metadata_status_update(p_data json); Type: COMMENT; Schema: pipeline; Owner: -
--

COMMENT ON FUNCTION pipeline.pipeline_metadata_status_update(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"pipeline","function":"pipeline_metadata_status_update","sourceHash":"24c782f04216deaaacfa778cacf4253a53e443af07721cd20b968e7879ce774c","storedDefinitionHash":"de3f8b88c2042e00d186bfb8b893ef71cdafb0a626c7e729215b5c9922a362b6","algorithm":"sha256:norm-v1"}';


--
-- Name: pipeline_metadata_update(json); Type: FUNCTION; Schema: pipeline; Owner: -
--

CREATE FUNCTION pipeline.pipeline_metadata_update(p_data json) RETURNS json
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path TO 'pipeline', 'public'
    AS $$
   DECLARE
       v_data JSON;
       v_count INT;
   BEGIN
       IF json_typeof(p_data) <> 'array' THEN
           v_data := json_build_array(p_data);
       ELSE
           v_data := p_data;
       END IF;

       SELECT json_array_length(v_data) INTO v_count;
       IF v_count > 10 THEN
           RETURN json_build_object('status', 'error', 'message', 'Maximum 10 rows allowed.');
       END IF;

       UPDATE pipeline_metadata
       SET customer_id = x.customer_id, name = x.name, created_at = x.created_at, updated_at = x.updated_at, pipeline_metadata = x.pipeline_metadata, source_server_id = x.source_server_id, target_server_id = x.target_server_id
       FROM json_to_recordset(v_data) AS x(id uuid, customer_id uuid, name varchar, created_at timestamp, updated_at timestamp, pipeline_metadata json, source_server_id int4, target_server_id int4)
       WHERE pipeline_metadata.id = x.id;



       RETURN json_build_object('status', 'success', 'message', 'Record updated successfully');
   EXCEPTION
       WHEN OTHERS THEN
            RETURN json_build_object('status', 'error', 'message', SQLERRM);
   END;
   $$;


--
-- Name: FUNCTION pipeline_metadata_update(p_data json); Type: COMMENT; Schema: pipeline; Owner: -
--

COMMENT ON FUNCTION pipeline.pipeline_metadata_update(p_data json) IS 'EA_DBGEN_V1 {"tool":"postgres-function-generator","schema":"pipeline","function":"pipeline_metadata_update","sourceHash":"30572adb30198d2c17d6b19da3cc2abbf6a91a62f9973f5d2e24501ea5dc6f88","storedDefinitionHash":"68ece62c1b6276a0d05546c203172e78464c633b5b2b588bb62ae57deb8c4162","algorithm":"sha256:norm-v1"}';


--
-- Name: schedule_pipeline_metadata_group(json); Type: FUNCTION; Schema: pipeline; Owner: -
--

CREATE FUNCTION pipeline.schedule_pipeline_metadata_group(params json) RETURNS jsonb
    LANGUAGE plpgsql
    AS $$
DECLARE
    new_id INTEGER;
BEGIN
    -- Insert into the table based on the frequency type
    INSERT INTO pipeline.pipeline_metadata_group_schedule (
        pmdg_id,
        frequency,
        start_at,
        end_at,
        days_of_week,
        day_of_month,
        "month",
        status,
        created_at
    )
    VALUES (
        (params->>'pipelineMetadataGroupId')::uuid,
        params->>'frequency',
        (params->>'startAt')::timestamp,
        (params->>'endAt')::timestamp,
        params->>'daysOfWeek',
        (params->>'dayOfMonth')::int,
        (params->>'month')::int,
        'ACTIVE',
        NOW()
    )
    RETURNING id INTO new_id;

    -- Return the ID of the newly inserted schedule as JSONB
    RETURN jsonb_build_object('id', new_id);
END;
$$;


--
-- Name: update_pipeline_metadata_group_schedule(json); Type: FUNCTION; Schema: pipeline; Owner: -
--

CREATE FUNCTION pipeline.update_pipeline_metadata_group_schedule(params json) RETURNS jsonb
    LANGUAGE plpgsql
    AS $$
BEGIN
    -- Update the table directly, overriding existing fields with null if not provided
    UPDATE pipeline.pipeline_metadata_group_schedule
    SET
        pmdg_id = (params->>'pipelineMetadataGroupId')::uuid,
        frequency = params->>'frequency',
        start_at = (params->>'startAt')::timestamptz AT TIME ZONE 'UTC',
        end_at = (params->>'endAt')::timestamp,
        days_of_week = params->>'daysOfWeek',
        day_of_month = (params->>'dayOfMonth')::int,
        month = (params->>'month')::int,
        status = 'ACTIVE',
        updated_at = NOW()
    WHERE id = (params->>'scheduleId')::int;

    -- Check if the update was successful
    IF NOT FOUND THEN
        RAISE EXCEPTION 'Schedule with id % does not exist', (params->>'scheduleId')::int;
    END IF;

    RETURN jsonb_build_object('success', true);
END;
$$;


--
-- Name: update_pipeline_status(json); Type: FUNCTION; Schema: pipeline; Owner: -
--

CREATE FUNCTION pipeline.update_pipeline_status(params json) RETURNS json
    LANGUAGE plpgsql
    AS $$
DECLARE
    v_pipeline_id uuid := NULLIF(params->>'pipeline_id', '')::uuid;
    v_group_id uuid := NULLIF(params->>'group_id', '')::uuid;
    v_requested_status text := upper(NULLIF(btrim(params->>'status'), ''));
    v_status text;
    v_instance_id varchar := NULLIF(params->>'instance_id', '');
    v_instance_provider varchar := NULLIF(params->>'instance_provider', '');
    v_pipeline_execution_id uuid := NULLIF(params->>'pipeline_execution_id', '')::uuid;
    v_group_execution_id uuid := NULLIF(params->>'group_execution_id', '')::uuid;
    v_failure_message text := COALESCE(NULLIF(params->>'failure_message', ''), NULLIF(params->>'error', ''));
    v_failure_code varchar := NULLIF(params->>'failure_code', '');
    v_requested_version bigint := NULLIF(params->>'status_version', '')::bigint;
    v_now timestamptz := clock_timestamp();
    v_current pipeline.pipeline_metadata_status%ROWTYPE;
    v_current_status text;
    v_current_rank integer;
    v_next_rank integer;
    v_terminal text[] := ARRAY['SUCCESSFUL','COMPLETED_WITH_ERRORS','FAILED','TIMED_OUT','CANCELLED'];
BEGIN
    IF v_pipeline_id IS NULL THEN
        RETURN json_build_object('success', false, 'error', 'pipeline_id is required');
    END IF;

    IF v_group_id IS NULL THEN
        SELECT group_id
          INTO v_group_id
          FROM pipeline.pipeline_metadata_status
         WHERE pmd_id = v_pipeline_id
         ORDER BY updated_at DESC NULLS LAST
         LIMIT 1;
    END IF;

    IF v_group_id IS NULL THEN
        RETURN json_build_object('success', false, 'error', 'pipeline status row was not found');
    END IF;

    SELECT *
      INTO v_current
      FROM pipeline.pipeline_metadata_status
     WHERE pmd_id = v_pipeline_id
       AND group_id = v_group_id
     FOR UPDATE;

    IF NOT FOUND THEN
        RETURN json_build_object('success', false, 'error', 'pipeline status row was not found');
    END IF;

    IF v_group_execution_id IS NOT NULL
       AND v_current.group_execution_id IS DISTINCT FROM v_group_execution_id THEN
        RETURN json_build_object(
            'success', true,
            'accepted', false,
            'reason', 'stale_group_execution',
            'status', v_current.status,
            'status_version', v_current.status_version,
            'group_execution_id', v_current.group_execution_id
        );
    END IF;

    IF v_pipeline_execution_id IS NOT NULL
       AND v_current.pipeline_execution_id IS NOT NULL
       AND v_current.pipeline_execution_id IS DISTINCT FROM v_pipeline_execution_id THEN
        RETURN json_build_object(
            'success', true,
            'accepted', false,
            'stale', true,
            'reason', 'stale_pipeline_execution',
            'status', v_current.status,
            'status_version', v_current.status_version,
            'group_execution_id', v_current.group_execution_id,
            'pipeline_execution_id', v_current.pipeline_execution_id
        );
    END IF;

    v_group_execution_id := COALESCE(v_group_execution_id, v_current.group_execution_id);

    v_current_status := CASE upper(COALESCE(v_current.status, 'PENDING'))
        WHEN 'WAITING' THEN 'PROVISIONING'
        WHEN 'IN_PROGRESS' THEN 'RUNNING'
        WHEN 'HEARTBEAT' THEN 'RUNNING'
        WHEN 'SUCCESS' THEN 'SUCCESSFUL'
        WHEN 'COMPLETED' THEN 'SUCCESSFUL'
        WHEN 'ERROR' THEN 'FAILED'
        ELSE upper(COALESCE(v_current.status, 'PENDING'))
    END;

    v_status := CASE v_requested_status
        WHEN 'WAITING' THEN 'PROVISIONING'
        WHEN 'IN_PROGRESS' THEN 'RUNNING'
        WHEN 'HEARTBEAT' THEN 'RUNNING'
        WHEN 'SUCCESS' THEN 'SUCCESSFUL'
        WHEN 'COMPLETED' THEN 'SUCCESSFUL'
        WHEN 'ERROR' THEN 'FAILED'
        ELSE v_requested_status
    END;

    IF v_current.pipeline_execution_id IS NOT NULL
       AND v_pipeline_execution_id IS NULL
       AND v_status IN ('RUNNING','SUCCESSFUL','COMPLETED_WITH_ERRORS','FAILED','TIMED_OUT','CANCELLED') THEN
        RETURN json_build_object(
            'success', true,
            'accepted', false,
            'stale', true,
            'reason', 'missing_pipeline_execution',
            'status', v_current_status,
            'status_version', v_current.status_version,
            'pipeline_execution_id', v_current.pipeline_execution_id
        );
    END IF;

    IF v_requested_version IS NOT NULL
       AND v_requested_version <= v_current.status_version THEN
        RETURN json_build_object(
            'success', true,
            'accepted', false,
            'reason', 'stale_version',
            'status', v_current_status,
            'status_version', v_current.status_version
        );
    END IF;

    IF v_status IS NOT NULL
       AND v_current_status = ANY(v_terminal)
       AND v_status <> v_current_status THEN
        RETURN json_build_object(
            'success', true,
            'accepted', false,
            'reason', 'terminal_state',
            'status', v_current_status,
            'status_version', v_current.status_version
        );
    END IF;

    v_current_rank := CASE v_current_status
        WHEN 'PENDING' THEN 10
        WHEN 'QUEUED' THEN 20
        WHEN 'PROVISIONING' THEN 30
        WHEN 'RUNNING' THEN 40
        ELSE 100
    END;
    v_next_rank := CASE v_status
        WHEN 'PENDING' THEN 10
        WHEN 'QUEUED' THEN 20
        WHEN 'PROVISIONING' THEN 30
        WHEN 'RUNNING' THEN 40
        ELSE 100
    END;

    IF v_status IS NOT NULL
       AND v_next_rank < v_current_rank
       AND NOT (
           upper(COALESCE(v_current.status, 'PENDING')) = 'WAITING'
           AND v_status = 'PENDING'
       )
       AND NOT (
           v_current.status = 'WAITING'
           AND v_current.pipeline_execution_id IS NULL
           AND v_status = 'QUEUED'
           AND v_pipeline_execution_id IS NOT NULL
           AND v_group_execution_id IS NOT DISTINCT FROM v_current.group_execution_id
           AND NULLIF(params->>'group_execution_id', '') IS NOT NULL
           AND NULLIF(v_instance_id, '') IS NOT NULL
           AND COALESCE(v_instance_provider IN ('DOCKER', 'EC2'), false)
       ) THEN
        RETURN json_build_object(
            'success', true,
            'accepted', false,
            'reason', 'status_regression',
            'status', v_current_status,
            'status_version', v_current.status_version
        );
    END IF;

    UPDATE pipeline.pipeline_metadata_status
       SET status = COALESCE(v_status, v_current_status),
           instance_id = COALESCE(v_instance_id, instance_id),
           instance_provider = COALESCE(v_instance_provider, instance_provider),
           pipeline_execution_id = COALESCE(v_pipeline_execution_id, pipeline_execution_id),
           group_execution_id = COALESCE(v_group_execution_id, group_execution_id),
           status_version = COALESCE(v_requested_version, status_version + 1),
           queued_at = COALESCE(
               NULLIF(params->>'queued_at', '')::timestamptz,
               CASE WHEN v_status = 'QUEUED' THEN v_now END,
               queued_at
           ),
           provisioning_at = COALESCE(
               NULLIF(params->>'provisioning_at', '')::timestamptz,
               CASE WHEN v_status = 'PROVISIONING' THEN v_now END,
               provisioning_at
           ),
           started_at = COALESCE(
               NULLIF(params->>'started_at', '')::timestamptz,
               CASE WHEN v_status = 'RUNNING' THEN v_now END,
               started_at
           ),
           finished_at = COALESCE(
               NULLIF(params->>'finished_at', '')::timestamptz,
               CASE WHEN v_status = ANY(v_terminal) THEN v_now END,
               finished_at
           ),
           last_heartbeat_at = CASE
               WHEN v_status = 'RUNNING' OR params::jsonb ? 'heartbeat_at'
                   THEN COALESCE(NULLIF(params->>'heartbeat_at', '')::timestamptz, v_now)
               ELSE last_heartbeat_at
           END,
           failure_code = CASE
               WHEN v_status IN ('FAILED','TIMED_OUT','CANCELLED','COMPLETED_WITH_ERRORS')
                   THEN COALESCE(v_failure_code, failure_code)
               WHEN v_status = 'SUCCESSFUL'
                   THEN NULL
               ELSE failure_code
           END,
           failure_message = CASE
               WHEN v_status IN ('FAILED','TIMED_OUT','CANCELLED','COMPLETED_WITH_ERRORS')
                   THEN COALESCE(v_failure_message, failure_message)
               WHEN v_status = 'SUCCESSFUL'
                   THEN NULL
               ELSE failure_message
           END,
           summary_available = COALESCE(NULLIF(params->>'summary_available', '')::boolean, summary_available),
           summary_updated_at = CASE
               WHEN params::jsonb ? 'summary_available' THEN v_now
               ELSE summary_updated_at
           END,
           updated_at = v_now
     WHERE pmd_id = v_pipeline_id
       AND group_id = v_group_id
     RETURNING * INTO v_current;

    IF v_status IN ('FAILED','TIMED_OUT','CANCELLED') THEN
        WITH RECURSIVE current_dependencies AS (
            SELECT DISTINCT ON (dependency.id, dependency.depends_on_id)
                   dependency.id,
                   dependency.depends_on_id,
                   COALESCE(dependency.run_on_errors, false) AS run_on_errors,
                   COALESCE(dependency.is_deleted, false) AS is_deleted
              FROM pipeline.pipeline_metadata_dependency dependency
             WHERE dependency.group_id = v_group_id
             ORDER BY dependency.id, dependency.depends_on_id, dependency.updated_at DESC NULLS LAST
        ),
        blocked_descendants AS (
            SELECT dependency.id
              FROM current_dependencies dependency
             WHERE dependency.depends_on_id = v_pipeline_id
               AND dependency.run_on_errors = false
               AND dependency.is_deleted = false

            UNION

            SELECT dependency.id
              FROM current_dependencies dependency
              JOIN blocked_descendants blocked
                ON dependency.depends_on_id = blocked.id
             WHERE dependency.run_on_errors = false
               AND dependency.is_deleted = false
        )
        UPDATE pipeline.pipeline_metadata_status pipeline_status
           SET status = 'CANCELLED',
               failure_code = COALESCE(pipeline_status.failure_code, 'DEPENDENCY_BLOCKED'),
               failure_message = COALESCE(
                   pipeline_status.failure_message,
                   'Blocked by terminal dependency ' || v_pipeline_id
               ),
               finished_at = COALESCE(pipeline_status.finished_at, v_now),
               status_version = pipeline_status.status_version + 1,
               updated_at = v_now
         WHERE pipeline_status.group_id = v_group_id
           AND pipeline_status.group_execution_id IS NOT DISTINCT FROM v_group_execution_id
           AND pipeline_status.pmd_id IN (SELECT id FROM blocked_descendants)
           AND upper(COALESCE(pipeline_status.status, 'PENDING')) IN
               ('PENDING','QUEUED','WAITING','PROVISIONING');
    END IF;

    RETURN json_build_object(
        'success', true,
        'accepted', true,
        'status', CASE upper(v_current.status)
            WHEN 'WAITING' THEN 'PROVISIONING'
            WHEN 'IN_PROGRESS' THEN 'RUNNING'
            WHEN 'HEARTBEAT' THEN 'RUNNING'
            WHEN 'SUCCESS' THEN 'SUCCESSFUL'
            WHEN 'COMPLETED' THEN 'SUCCESSFUL'
            WHEN 'ERROR' THEN 'FAILED'
            ELSE upper(v_current.status)
        END,
        'status_version', v_current.status_version,
        'updated_at', v_current.updated_at
    );
END;
$$;


--
-- Delete an orchestration and all group-scoped runtime state.
--

CREATE OR REPLACE FUNCTION pipeline.delete_orchestration(params json)
RETURNS json
LANGUAGE plpgsql
AS $$
DECLARE
    v_group_id uuid;
    v_deleted_count integer;
BEGIN
    IF NULLIF(params->>'id', '') IS NULL THEN
        RAISE EXCEPTION 'Parameter "id" (UUID) is required.';
    END IF;

    v_group_id := (params->>'id')::uuid;

    DELETE FROM pipeline.pipeline_metadata_status
    WHERE group_id = v_group_id;

    DELETE FROM pipeline.pipeline_metadata_dependency
    WHERE group_id = v_group_id;

    DELETE FROM pipeline.pipeline_metadata_group_schedule
    WHERE pmdg_id = v_group_id;

    DELETE FROM pipeline.pipeline_metadata_group_notifications
    WHERE pmdg_id = v_group_id;

    DELETE FROM pipeline.pipeline_metadata_group_mapping
    WHERE group_id = v_group_id;

    DELETE FROM pipeline.pipeline_metadata_group
    WHERE id = v_group_id;

    GET DIAGNOSTICS v_deleted_count = ROW_COUNT;

    RETURN json_build_object(
        'success', true,
        'deleted', v_deleted_count > 0,
        'id', v_group_id
    );
END;
$$;


-- Internal Event Manager audit writes use a narrow function boundary so the
-- application role never needs direct access to event_manager.service_call_log.

CREATE OR REPLACE FUNCTION event_manager.service_call_log_create(p_request jsonb)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = event_manager, public
AS $function$
DECLARE
    v_id uuid := COALESCE(
        NULLIF(p_request->>'id', '')::uuid,
        NULLIF(p_request->>'event_engine_guid', '')::uuid,
        gen_random_uuid()
    );
    v_inserted integer;
BEGIN
    INSERT INTO event_manager.service_call_log (
        id,
        registry_owner,
        source_id,
        params,
        aws_event_id,
        comments,
        created_by_id,
        created_date,
        event_engine_guid
    )
    VALUES (
        v_id,
        NULLIF(p_request->>'registry_owner', ''),
        NULLIF(p_request->>'source_id', '')::integer,
        COALESCE((p_request->'params')::json, '{}'::json),
        NULLIF(p_request->>'aws_event_id', '')::uuid,
        NULLIF(p_request->>'comments', ''),
        NULLIF(p_request->>'created_by_id', ''),
        now(),
        COALESCE(NULLIF(p_request->>'event_engine_guid', '')::uuid, v_id)
    )
    ON CONFLICT (id) DO NOTHING;

    GET DIAGNOSTICS v_inserted = ROW_COUNT;

    RETURN jsonb_build_object(
        'id', v_id,
        'created', v_inserted = 1
    );
END;
$function$;


CREATE OR REPLACE FUNCTION event_manager.service_call_log_update(p_request jsonb)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = event_manager, public
AS $function$
DECLARE
    v_id uuid := NULLIF(p_request->>'id', '')::uuid;
    v_updated_id uuid;
BEGIN
    IF v_id IS NULL THEN
        RAISE EXCEPTION 'service_call_log_update requires id';
    END IF;

    UPDATE event_manager.service_call_log
    SET params = COALESCE((p_request->'params')::json, params),
        comments = COALESCE(NULLIF(p_request->>'comments', ''), comments),
        error = COALESCE(NULLIF(p_request->>'error', ''), error),
        last_updated_by_id = COALESCE(
            NULLIF(p_request->>'last_updated_by_id', ''),
            last_updated_by_id
        ),
        last_updated_date = now(),
        end_time = COALESCE(
            NULLIF(p_request->>'end_time', '')::timestamp,
            now()
        )
    WHERE id = v_id
    RETURNING id INTO v_updated_id;

    RETURN jsonb_build_object(
        'id', v_id,
        'updated', v_updated_id IS NOT NULL
    );
END;
$function$;


--
-- Name: principal_role_assignment app_security_principal_role_assignment_policy_bd; Type: TRIGGER; Schema: app_security; Owner: -
--

CREATE TRIGGER app_security_principal_role_assignment_policy_bd BEFORE DELETE ON app_security.principal_role_assignment FOR EACH ROW EXECUTE FUNCTION app_security.enforce_role_assignment_policy();


--
-- Name: principal_role_assignment app_security_principal_role_assignment_policy_biu; Type: TRIGGER; Schema: app_security; Owner: -
--

CREATE TRIGGER app_security_principal_role_assignment_policy_biu BEFORE INSERT OR UPDATE ON app_security.principal_role_assignment FOR EACH ROW EXECUTE FUNCTION app_security.enforce_role_assignment_policy();


--
-- Name: principal_role_assignment app_security_billing_manager_assignment_limit_biu; Type: TRIGGER; Schema: app_security; Owner: -
--

CREATE TRIGGER app_security_billing_manager_assignment_limit_biu BEFORE INSERT OR UPDATE ON app_security.principal_role_assignment FOR EACH ROW EXECUTE FUNCTION app_security.enforce_billing_manager_assignment_limit();


--
-- PostgreSQL database dump complete
--

\unrestrict JItLLTGbenAcuzGYK25iAtv5E4sJEudjrj2mcaWTuBzh7V97E4BdN0A6mpWmnFs
--
-- Event Manager runtime registry surface reconciliation
--

CREATE OR REPLACE FUNCTION event_manager.load_registry_surface(p_request jsonb)
RETURNS jsonb
LANGUAGE sql
SECURITY DEFINER
SET search_path = event_manager, public
AS $function$
    SELECT COALESCE(jsonb_agg(to_jsonb(registry_row) ORDER BY registry_row.service_type), '[]'::jsonb)
    FROM (
        SELECT *
        FROM event_manager.registry_functions
        WHERE is_active = true
          AND (
              NULLIF(p_request->>'surface_id', '') IS NULL
              OR NULLIF(surface_id, '') IS NULL
              OR surface_id = p_request->>'surface_id'
          )
          AND missing_from_surface = false
          AND (
              registry_entry_kind <> 'db_function'
              OR function_exists = true
          )
    ) AS registry_row;
$function$;

CREATE OR REPLACE FUNCTION event_manager.refresh_registry_surface(p_request jsonb)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = event_manager, public
AS $function$
DECLARE
    v_surface_id text := COALESCE(NULLIF(p_request->>'surface_id', ''), 'default');
    v_entries jsonb := CASE
        WHEN jsonb_typeof(p_request->'entries') = 'array' THEN p_request->'entries'
        ELSE '[]'::jsonb
    END;
    v_upserted_count integer := 0;
    v_missing_count integer := 0;
    v_missing_function_count integer := 0;
BEGIN
    WITH incoming AS (
        SELECT *
        FROM jsonb_to_recordset(v_entries) AS entry(
            service_type text,
            registry_entry_kind text,
            database_name text,
            schema_name text,
            table_name text,
            function_name text,
            function_type text,
            selector text,
            selector_columns jsonb,
            json_type text,
            http_method text,
            route_path text,
            annotations jsonb,
            description text,
            source text,
            function_exists boolean,
            handler_class text,
            target_method_name text,
            category text,
            plugin_id text,
            surface_id text,
            metadata_hash text
        )
        WHERE NULLIF(service_type, '') IS NOT NULL
    ),
    upserted AS (
        INSERT INTO event_manager.registry_functions AS existing_registry_function (
            service_type, database_name, schema_name, table_name, function_name,
            function_type, selector, selector_columns, json_type, http_method,
            route_path, annotations, description, source, is_active,
            function_exists, registry_entry_kind, handler_class, target_method_name,
            category, plugin_id, surface_id, metadata_hash, missing_from_surface,
            last_discovered_at, last_seen_at, deactivated_at, updated_at
        )
        SELECT
            service_type,
            COALESCE(NULLIF(database_name, ''), 'EveryArrow'),
            COALESCE(NULLIF(schema_name, ''), 'event_manager'),
            COALESCE(NULLIF(table_name, ''), 'registry_functions'),
            COALESCE(NULLIF(function_name, ''), NULLIF(target_method_name, ''), service_type),
            COALESCE(NULLIF(function_type, ''), COALESCE(NULLIF(registry_entry_kind, ''), 'db_function')),
            selector,
            COALESCE(selector_columns, '[]'::jsonb),
            COALESCE(NULLIF(json_type, ''), 'jsonb'),
            NULLIF(http_method, ''),
            NULLIF(route_path, ''),
            annotations,
            NULLIF(description, ''),
            COALESCE(NULLIF(source, ''), 'runtime'),
            true,
            COALESCE(function_exists, false),
            COALESCE(NULLIF(registry_entry_kind, ''), 'db_function'),
            NULLIF(handler_class, ''),
            NULLIF(target_method_name, ''),
            NULLIF(category, ''),
            NULLIF(plugin_id, ''),
            COALESCE(NULLIF(surface_id, ''), v_surface_id),
            NULLIF(metadata_hash, ''),
            false,
            now(),
            now(),
            NULL,
            now()
        FROM incoming
        ON CONFLICT (service_type) DO UPDATE
        SET database_name = EXCLUDED.database_name,
            schema_name = EXCLUDED.schema_name,
            table_name = EXCLUDED.table_name,
            function_name = EXCLUDED.function_name,
            function_type = EXCLUDED.function_type,
            selector = EXCLUDED.selector,
            selector_columns = EXCLUDED.selector_columns,
            json_type = EXCLUDED.json_type,
            http_method = EXCLUDED.http_method,
            route_path = EXCLUDED.route_path,
            annotations = EXCLUDED.annotations,
            description = EXCLUDED.description,
            source = EXCLUDED.source,
            is_active = true,
            function_exists = EXCLUDED.function_exists,
            registry_entry_kind = EXCLUDED.registry_entry_kind,
            handler_class = EXCLUDED.handler_class,
            target_method_name = EXCLUDED.target_method_name,
            category = EXCLUDED.category,
            plugin_id = EXCLUDED.plugin_id,
            surface_id = EXCLUDED.surface_id,
            metadata_hash = EXCLUDED.metadata_hash,
            missing_from_surface = false,
            last_discovered_at = now(),
            last_seen_at = now(),
            deactivated_at = NULL,
            updated_at = now()
        -- Preserve a database-owned fallback when a local Java handler uses
        -- the same service type.
        WHERE NOT (
            existing_registry_function.registry_entry_kind = 'db_function'
            AND EXCLUDED.registry_entry_kind IN ('java_handler', 'annotation_metadata')
        )
        RETURNING 1
    )
    SELECT count(*) INTO v_upserted_count FROM upserted;

    UPDATE event_manager.registry_functions AS registry_function
    SET function_exists = EXISTS (
            SELECT 1
            FROM pg_catalog.pg_proc AS procedure
            JOIN pg_catalog.pg_namespace AS namespace
              ON namespace.oid = procedure.pronamespace
            WHERE namespace.nspname = registry_function.schema_name
              AND procedure.proname = registry_function.function_name
              AND procedure.pronargs = 1
              AND procedure.proargtypes[0] IN (
                  'json'::regtype,
                  'jsonb'::regtype
              )
        ),
        updated_at = now()
    WHERE registry_function.registry_entry_kind = 'db_function'
      AND registry_function.database_name = current_database()
      AND registry_function.surface_id = v_surface_id;

    WITH current_services AS (
        SELECT NULLIF(entry->>'service_type', '') AS service_type
        FROM jsonb_array_elements(v_entries) AS entry
        WHERE NULLIF(entry->>'service_type', '') IS NOT NULL
    ),
    marked_missing AS (
        UPDATE event_manager.registry_functions AS registry_function
        SET missing_from_surface = true,
            is_active = false,
            deactivated_at = now(),
            updated_at = now()
        WHERE registry_function.surface_id = v_surface_id
          AND registry_function.missing_from_surface = false
          AND NOT EXISTS (
              SELECT 1
              FROM current_services
              WHERE current_services.service_type = registry_function.service_type
          )
        RETURNING 1
    )
    SELECT count(*) INTO v_missing_count FROM marked_missing;

    SELECT count(*)
    INTO v_missing_function_count
    FROM event_manager.registry_functions AS registry_function
    WHERE registry_function.registry_entry_kind = 'db_function'
      AND registry_function.database_name = current_database()
      AND registry_function.surface_id = v_surface_id
      AND registry_function.is_active = true
      AND registry_function.missing_from_surface = false
      AND registry_function.function_exists = false;

    RETURN jsonb_build_object(
        'status', 'success',
        'refreshed_count', v_upserted_count,
        'missing_count', v_missing_count,
        'missing_function_count', v_missing_function_count
    );
END;
$function$;


-- Final public bindings for issue #42. Keeping these at the end ensures the
-- project-scoped contracts supersede generated compatibility definitions.

CREATE OR REPLACE FUNCTION pipeline.get_pipeline_metadata(params json)
RETURNS json LANGUAGE sql STABLE
AS $$ SELECT pipeline.get_pipeline_metadata_project_scoped(params); $$;

CREATE OR REPLACE FUNCTION pipeline.get_pipeline_metadata_group(params json)
RETURNS jsonb LANGUAGE sql STABLE
AS $$ SELECT pipeline.get_pipeline_metadata_group_project_scoped(params); $$;

CREATE OR REPLACE FUNCTION pipeline.get_pipeline_metadata_group_instrument_unit_id(params json)
RETURNS json LANGUAGE sql STABLE
AS $$ SELECT pipeline.get_pipeline_metadata_group_instrument_unit_id_project_scoped(params); $$;

CREATE OR REPLACE FUNCTION pipeline.get_pipeline_metadata_groups_schedules(params json)
RETURNS jsonb LANGUAGE sql STABLE
AS $$ SELECT pipeline.get_pipeline_metadata_groups_schedules_project_scoped(params); $$;

CREATE OR REPLACE FUNCTION pipeline.pipeline_metadata_insert(p_data json)
RETURNS json LANGUAGE plpgsql SECURITY DEFINER
SET search_path TO 'pipeline', 'event_manager', 'public'
AS $function$
DECLARE
    v_rows jsonb := CASE WHEN jsonb_typeof(p_data::jsonb) = 'array'
        THEN p_data::jsonb ELSE jsonb_build_array(p_data::jsonb) END;
    v_row jsonb;
BEGIN
    IF jsonb_array_length(v_rows) > 1000 THEN
        RETURN json_build_object('status', 'error', 'message', 'Maximum 1000 rows allowed.');
    END IF;
    FOR v_row IN SELECT value FROM jsonb_array_elements(v_rows) LOOP
        IF NULLIF(v_row->>'customer_id', '') IS NULL OR NULLIF(v_row->>'project_id', '') IS NULL THEN
            RETURN json_build_object('status', 'error', 'message', 'customer_id and project_id are required');
        END IF;
        INSERT INTO pipeline.pipeline_metadata (
            id, customer_id, project_id, name, created_at, updated_at,
            pipeline_metadata, source_server_id, target_server_id
        ) VALUES (
            COALESCE(NULLIF(v_row->>'id', '')::uuid, gen_random_uuid()),
            (v_row->>'customer_id')::uuid,
            (v_row->>'project_id')::uuid,
            NULLIF(v_row->>'name', ''),
            COALESCE(NULLIF(v_row->>'created_at', '')::timestamp, now()),
            COALESCE(NULLIF(v_row->>'updated_at', '')::timestamp, now()),
            COALESCE((v_row->'pipeline_metadata')::json, '{}'::json),
            NULLIF(v_row->>'source_server_id', '')::integer,
            NULLIF(v_row->>'target_server_id', '')::integer
        );
    END LOOP;
    RETURN json_build_object('status', 'success', 'message', 'Rows inserted successfully');
EXCEPTION WHEN OTHERS THEN
    RETURN json_build_object('status', 'error', 'message', SQLERRM);
END;
$function$;

CREATE OR REPLACE FUNCTION pipeline.pipeline_metadata_select_one(p_data json)
RETURNS json LANGUAGE sql SECURITY DEFINER
SET search_path TO 'pipeline', 'public'
AS $$
    SELECT row_to_json(metadata_row)
    FROM (
        SELECT id, customer_id, project_id, name, created_at, updated_at,
               pipeline_metadata, source_server_id, target_server_id
        FROM pipeline.pipeline_metadata
        WHERE id = NULLIF(p_data->>'id', '')::uuid
          AND customer_id = NULLIF(p_data->>'customer_id', '')::uuid
          AND project_id = NULLIF(p_data->>'project_id', '')::uuid
    ) metadata_row;
$$;

CREATE OR REPLACE FUNCTION pipeline.pipeline_metadata_update(p_data json)
RETURNS json LANGUAGE plpgsql SECURITY DEFINER
SET search_path TO 'pipeline', 'public'
AS $function$
DECLARE
    v_updated integer;
BEGIN
    IF NULLIF(p_data->>'id', '') IS NULL
       OR NULLIF(p_data->>'customer_id', '') IS NULL
       OR NULLIF(p_data->>'project_id', '') IS NULL THEN
        RETURN json_build_object('status', 'error', 'message', 'id, customer_id, and project_id are required');
    END IF;
    UPDATE pipeline.pipeline_metadata metadata_row
    SET name = CASE WHEN p_data::jsonb ? 'name' THEN NULLIF(p_data->>'name', '') ELSE metadata_row.name END,
        pipeline_metadata = CASE WHEN p_data::jsonb ? 'pipeline_metadata'
            THEN (p_data::jsonb->'pipeline_metadata')::json ELSE metadata_row.pipeline_metadata END,
        source_server_id = CASE WHEN p_data::jsonb ? 'source_server_id'
            THEN NULLIF(p_data->>'source_server_id', '')::integer ELSE metadata_row.source_server_id END,
        target_server_id = CASE WHEN p_data::jsonb ? 'target_server_id'
            THEN NULLIF(p_data->>'target_server_id', '')::integer ELSE metadata_row.target_server_id END,
        updated_at = now()
    WHERE metadata_row.id = (p_data->>'id')::uuid
      AND metadata_row.customer_id = (p_data->>'customer_id')::uuid
      AND metadata_row.project_id = (p_data->>'project_id')::uuid;
    GET DIAGNOSTICS v_updated = ROW_COUNT;
    RETURN CASE WHEN v_updated = 1
        THEN json_build_object('status', 'success', 'updated', true)
        ELSE json_build_object('status', 'error', 'message', 'Pipeline not found in project') END;
EXCEPTION WHEN OTHERS THEN
    RETURN json_build_object('status', 'error', 'message', SQLERRM);
END;
$function$;

CREATE OR REPLACE FUNCTION pipeline.pipeline_metadata_delete(p_data json)
RETURNS json LANGUAGE plpgsql SECURITY DEFINER
SET search_path TO 'pipeline', 'public'
AS $function$
DECLARE v_deleted integer;
BEGIN
    DELETE FROM pipeline.pipeline_metadata metadata_row
    WHERE metadata_row.id = NULLIF(p_data->>'id', '')::uuid
      AND metadata_row.customer_id = NULLIF(p_data->>'customer_id', '')::uuid
      AND metadata_row.project_id = NULLIF(p_data->>'project_id', '')::uuid;
    GET DIAGNOSTICS v_deleted = ROW_COUNT;
    RETURN CASE WHEN v_deleted = 1
        THEN json_build_object('status', 'success', 'deleted', true)
        ELSE json_build_object('status', 'error', 'message', 'Pipeline not found in project') END;
EXCEPTION WHEN OTHERS THEN
    RETURN json_build_object('status', 'error', 'message', SQLERRM);
END;
$function$;

CREATE OR REPLACE FUNCTION pipeline.pipeline_metadata_group_insert(p_data json)
RETURNS json LANGUAGE plpgsql SECURITY DEFINER
SET search_path TO 'pipeline', 'public'
AS $function$
DECLARE v_id uuid := COALESCE(NULLIF(p_data->>'id', '')::uuid, gen_random_uuid());
BEGIN
    IF NULLIF(p_data->>'customer_id', '') IS NULL OR NULLIF(p_data->>'project_id', '') IS NULL THEN
        RETURN json_build_object('status', 'error', 'message', 'customer_id and project_id are required');
    END IF;
    INSERT INTO pipeline.pipeline_metadata_group (
        id, name, description, customer_id, project_id, created_at, updated_at,
        is_created_by_system, instrument_unit_id
    ) VALUES (
        v_id, NULLIF(p_data->>'name', ''), NULLIF(p_data->>'description', ''),
        (p_data->>'customer_id')::uuid, (p_data->>'project_id')::uuid,
        now(), now(), COALESCE(NULLIF(p_data->>'is_created_by_system', '')::boolean, false),
        NULLIF(p_data->>'instrument_unit_id', '')::uuid
    );
    RETURN json_build_object('status', 'success', 'id', v_id, 'project_id', p_data->>'project_id');
EXCEPTION WHEN OTHERS THEN
    RETURN json_build_object('status', 'error', 'message', SQLERRM);
END;
$function$;

CREATE OR REPLACE FUNCTION pipeline.pipeline_metadata_group_select_one(p_data json)
RETURNS json LANGUAGE sql SECURITY DEFINER
SET search_path TO 'pipeline', 'public'
AS $$
    SELECT row_to_json(group_row)
    FROM (
        SELECT id, name, description, customer_id, project_id, created_at, updated_at,
               is_created_by_system, instrument_unit_id
        FROM pipeline.pipeline_metadata_group
        WHERE id = NULLIF(p_data->>'id', '')::uuid
          AND customer_id = NULLIF(p_data->>'customer_id', '')::uuid
          AND project_id = NULLIF(p_data->>'project_id', '')::uuid
    ) group_row;
$$;

CREATE OR REPLACE FUNCTION pipeline.pipeline_metadata_group_update(p_data json)
RETURNS json LANGUAGE plpgsql SECURITY DEFINER
SET search_path TO 'pipeline', 'public'
AS $function$
DECLARE v_updated integer;
BEGIN
    UPDATE pipeline.pipeline_metadata_group group_row
    SET name = CASE WHEN p_data::jsonb ? 'name' THEN NULLIF(p_data->>'name', '') ELSE group_row.name END,
        description = CASE WHEN p_data::jsonb ? 'description' THEN NULLIF(p_data->>'description', '') ELSE group_row.description END,
        updated_at = now()
    WHERE group_row.id = NULLIF(p_data->>'id', '')::uuid
      AND group_row.customer_id = NULLIF(p_data->>'customer_id', '')::uuid
      AND group_row.project_id = NULLIF(p_data->>'project_id', '')::uuid;
    GET DIAGNOSTICS v_updated = ROW_COUNT;
    RETURN CASE WHEN v_updated = 1
        THEN json_build_object('status', 'success', 'updated', true)
        ELSE json_build_object('status', 'error', 'message', 'Orchestration not found in project') END;
EXCEPTION WHEN OTHERS THEN
    RETURN json_build_object('status', 'error', 'message', SQLERRM);
END;
$function$;

CREATE OR REPLACE FUNCTION pipeline.pipeline_metadata_group_mapping_insert(p_data json)
RETURNS json LANGUAGE plpgsql SECURITY DEFINER
SET search_path TO 'pipeline', 'public'
AS $function$
BEGIN
    IF NOT EXISTS (
        SELECT 1
        FROM pipeline.pipeline_metadata_group g
        JOIN pipeline.pipeline_metadata pm
          ON pm.id = NULLIF(p_data->>'id', '')::uuid
         AND pm.project_id = g.project_id
         AND pm.customer_id = g.customer_id
        WHERE g.id = NULLIF(p_data->>'group_id', '')::uuid
          AND g.project_id = NULLIF(p_data->>'project_id', '')::uuid
          AND g.customer_id = NULLIF(p_data->>'customer_id', '')::uuid
    ) THEN
        RETURN json_build_object('status', 'error', 'message', 'Group and pipeline must belong to the requested project');
    END IF;
    INSERT INTO pipeline.pipeline_metadata_group_mapping (
        group_id, id, project_id, updated_at, is_deleted
    ) VALUES (
        (p_data->>'group_id')::uuid,
        (p_data->>'id')::uuid,
        (p_data->>'project_id')::uuid,
        now(),
        COALESCE(NULLIF(p_data->>'is_deleted', '')::boolean, false)
    )
    ON CONFLICT (group_id, id) DO UPDATE
    SET project_id = EXCLUDED.project_id,
        updated_at = now(),
        is_deleted = EXCLUDED.is_deleted;
    RETURN json_build_object('status', 'success');
EXCEPTION WHEN OTHERS THEN
    RETURN json_build_object('status', 'error', 'message', SQLERRM);
END;
$function$;

CREATE OR REPLACE FUNCTION pipeline.pipeline_metadata_group_mapping_update(p_data json)
RETURNS json LANGUAGE sql SECURITY DEFINER
SET search_path TO 'pipeline', 'public'
AS $$ SELECT pipeline.pipeline_metadata_group_mapping_insert(p_data); $$;

CREATE OR REPLACE FUNCTION pipeline.pipeline_metadata_group_mapping_delete(p_data json)
RETURNS json LANGUAGE plpgsql SECURITY DEFINER
SET search_path TO 'pipeline', 'public'
AS $function$
DECLARE v_deleted integer;
BEGIN
    DELETE FROM pipeline.pipeline_metadata_group_mapping mapping
    USING pipeline.pipeline_metadata_group g
    WHERE mapping.group_id = NULLIF(p_data->>'group_id', '')::uuid
      AND mapping.id = NULLIF(p_data->>'id', '')::uuid
      AND mapping.project_id = NULLIF(p_data->>'project_id', '')::uuid
      AND g.id = mapping.group_id
      AND g.project_id = mapping.project_id
      AND g.customer_id = NULLIF(p_data->>'customer_id', '')::uuid;
    GET DIAGNOSTICS v_deleted = ROW_COUNT;
    RETURN json_build_object('status', 'success', 'deleted', v_deleted = 1);
END;
$function$;

CREATE OR REPLACE FUNCTION pipeline.delete_orchestration(params json)
RETURNS json LANGUAGE plpgsql
AS $function$
DECLARE
    v_group_id uuid := NULLIF(params->>'id', '')::uuid;
    v_project_id uuid := NULLIF(params->>'project_id', '')::uuid;
    v_customer_id uuid := NULLIF(params->>'customer_id', '')::uuid;
    v_deleted_count integer;
BEGIN
    IF v_group_id IS NULL OR v_project_id IS NULL OR v_customer_id IS NULL THEN
        RAISE EXCEPTION 'id, customer_id, and project_id are required';
    END IF;
    IF NOT EXISTS (
        SELECT 1 FROM pipeline.pipeline_metadata_group g
        WHERE g.id = v_group_id AND g.project_id = v_project_id AND g.customer_id = v_customer_id
    ) THEN
        RETURN json_build_object('success', false, 'deleted', false, 'error', 'Orchestration not found in project');
    END IF;
    DELETE FROM pipeline.pipeline_metadata_status WHERE group_id = v_group_id;
    DELETE FROM pipeline.pipeline_metadata_dependency WHERE group_id = v_group_id;
    DELETE FROM pipeline.pipeline_metadata_group_schedule WHERE pmdg_id = v_group_id;
    DELETE FROM pipeline.pipeline_metadata_group_notifications WHERE pmdg_id = v_group_id;
    DELETE FROM pipeline.pipeline_metadata_group_mapping
    WHERE group_id = v_group_id AND project_id = v_project_id;
    DELETE FROM pipeline.pipeline_metadata_group
    WHERE id = v_group_id AND project_id = v_project_id AND customer_id = v_customer_id;
    GET DIAGNOSTICS v_deleted_count = ROW_COUNT;
    RETURN json_build_object('success', true, 'deleted', v_deleted_count = 1, 'id', v_group_id, 'project_id', v_project_id);
END;
$function$;

CREATE OR REPLACE FUNCTION pipeline.pipeline_metadata_group_delete(p_data json)
RETURNS json LANGUAGE sql
AS $$ SELECT pipeline.delete_orchestration(p_data); $$;

CREATE OR REPLACE FUNCTION pipeline.schedule_pipeline_metadata_group(params json)
RETURNS jsonb LANGUAGE plpgsql
AS $function$
DECLARE v_id integer;
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pipeline.pipeline_metadata_group g
        WHERE g.id = NULLIF(params->>'pipelineMetadataGroupId', '')::uuid
          AND g.customer_id = NULLIF(params->>'customer_id', '')::uuid
          AND g.project_id = NULLIF(params->>'project_id', '')::uuid
    ) THEN
        RAISE EXCEPTION 'Orchestration not found in project';
    END IF;
    INSERT INTO pipeline.pipeline_metadata_group_schedule (
        pmdg_id, frequency, start_at, end_at, days_of_week,
        day_of_month, month, status, created_at
    ) VALUES (
        (params->>'pipelineMetadataGroupId')::uuid,
        params->>'frequency', NULLIF(params->>'startAt', '')::timestamp,
        NULLIF(params->>'endAt', '')::timestamp, params->>'daysOfWeek',
        NULLIF(params->>'dayOfMonth', '')::integer,
        NULLIF(params->>'month', '')::integer, 'ACTIVE', now()
    ) RETURNING id INTO v_id;
    RETURN jsonb_build_object('id', v_id, 'project_id', params->>'project_id');
END;
$function$;

CREATE OR REPLACE FUNCTION pipeline.update_pipeline_metadata_group_schedule(params json)
RETURNS jsonb LANGUAGE plpgsql
AS $function$
BEGIN
    UPDATE pipeline.pipeline_metadata_group_schedule schedule
    SET frequency = params->>'frequency',
        start_at = NULLIF(params->>'startAt', '')::timestamptz AT TIME ZONE 'UTC',
        end_at = NULLIF(params->>'endAt', '')::timestamp,
        days_of_week = params->>'daysOfWeek',
        day_of_month = NULLIF(params->>'dayOfMonth', '')::integer,
        month = NULLIF(params->>'month', '')::integer,
        status = 'ACTIVE', updated_at = now()
    FROM pipeline.pipeline_metadata_group g
    WHERE schedule.id = NULLIF(params->>'scheduleId', '')::integer
      AND g.id = schedule.pmdg_id
      AND g.customer_id = NULLIF(params->>'customer_id', '')::uuid
      AND g.project_id = NULLIF(params->>'project_id', '')::uuid;
    IF NOT FOUND THEN RAISE EXCEPTION 'Schedule not found in project'; END IF;
    RETURN jsonb_build_object('success', true, 'project_id', params->>'project_id');
END;
$function$;

CREATE OR REPLACE FUNCTION pipeline.delete_pipeline_metadata_group_schedule(params json)
RETURNS jsonb LANGUAGE plpgsql
AS $function$
BEGIN
    DELETE FROM pipeline.pipeline_metadata_group_schedule schedule
    USING pipeline.pipeline_metadata_group g
    WHERE schedule.id = NULLIF(params->>'scheduleId', '')::integer
      AND g.id = schedule.pmdg_id
      AND g.customer_id = NULLIF(params->>'customer_id', '')::uuid
      AND g.project_id = NULLIF(params->>'project_id', '')::uuid;
    IF NOT FOUND THEN RAISE EXCEPTION 'Schedule not found in project'; END IF;
    RETURN jsonb_build_object('success', true, 'project_id', params->>'project_id');
END;
$function$;


-- Final public bindings for issue #43. Generated compatibility definitions
-- above must not restore mutable artifact update/delete behavior.

CREATE OR REPLACE FUNCTION event_manager.project_artifact_insert(p_data json)
RETURNS json
LANGUAGE sql
AS $$ SELECT event_manager.project_artifact_store(p_data)::json; $$;

CREATE OR REPLACE FUNCTION event_manager.project_artifact_update(p_data json)
RETURNS json
LANGUAGE plpgsql
AS $function$
BEGIN
    RAISE EXCEPTION 'Foundry artifact versions are immutable; store a new version instead';
END;
$function$;

CREATE OR REPLACE FUNCTION event_manager.project_artifact_delete(p_data json)
RETURNS json
LANGUAGE plpgsql
AS $function$
BEGIN
    RAISE EXCEPTION 'Foundry artifact history cannot be deleted through the artifact service';
END;
$function$;


-- Final project-aware Perch bindings for issue #44.
CREATE OR REPLACE FUNCTION perch.enforce_instrument_execution_project_scope()
RETURNS trigger
LANGUAGE plpgsql
AS $function$
DECLARE
    v_parent_customer_id uuid;
    v_parent_project_id uuid;
BEGIN
    IF TG_OP = 'UPDATE' AND NEW.project_id IS DISTINCT FROM OLD.project_id THEN
        RAISE EXCEPTION 'Perch execution project correlation is immutable';
    END IF;

    IF NEW.parent_id IS NOT NULL THEN
        SELECT parent.customer_id, parent.project_id
        INTO v_parent_customer_id, v_parent_project_id
        FROM perch.instrument_execution parent
        WHERE parent.id = NEW.parent_id;
        IF NOT FOUND THEN
            RAISE EXCEPTION 'Perch parent execution not found: %', NEW.parent_id;
        END IF;

        NEW.customer_id := COALESCE(NEW.customer_id, v_parent_customer_id);
        IF NEW.customer_id IS DISTINCT FROM v_parent_customer_id THEN
            RAISE EXCEPTION 'Perch child execution customer must match its parent';
        END IF;
        IF NEW.project_id IS NULL THEN
            NEW.project_id := v_parent_project_id;
        ELSIF NEW.project_id IS DISTINCT FROM v_parent_project_id THEN
            RAISE EXCEPTION 'Perch child execution project must match its parent';
        END IF;
    END IF;

    IF NEW.project_id IS NOT NULL THEN
        IF NEW.customer_id IS NULL THEN
            RAISE EXCEPTION 'customer_id is required for a project-owned Perch execution';
        END IF;
        IF NOT EXISTS (
            SELECT 1
            FROM event_manager.project project_row
            WHERE project_row.id = NEW.project_id
              AND project_row.customer_id = NEW.customer_id
        ) THEN
            RAISE EXCEPTION 'Perch project is not owned by execution customer';
        END IF;
    END IF;
    RETURN NEW;
END;
$function$;

DROP TRIGGER IF EXISTS instrument_execution_project_scope_trigger
    ON perch.instrument_execution;
CREATE TRIGGER instrument_execution_project_scope_trigger
BEFORE INSERT OR UPDATE OF project_id, customer_id, parent_id
ON perch.instrument_execution
FOR EACH ROW
EXECUTE FUNCTION perch.enforce_instrument_execution_project_scope();

CREATE OR REPLACE FUNCTION perch.start_instrument_execution(
    params json,
    p_unit_type text,
    p_unit_id_key text)
RETURNS jsonb
LANGUAGE plpgsql
AS $function$
DECLARE
    v_unit_id uuid := NULLIF(NULLIF(trim(params->>p_unit_id_key), ''), 'null')::uuid;
    v_parent_id uuid := NULLIF(NULLIF(trim(params->>'parent_id'), ''), 'null')::uuid;
    v_customer_id uuid := NULLIF(NULLIF(trim(params->>'customer_id'), ''), 'null')::uuid;
    v_project_id uuid := NULLIF(NULLIF(trim(params->>'project_id'), ''), 'null')::uuid;
    v_user_id uuid := NULLIF(NULLIF(trim(COALESCE(
        params->>'principal_id',
        params->>'user_id',
        params->'custom_json_object'->'actor'->>'principal_id',
        params->'custom_json_object'->'actor'->>'user_id'
    )), ''), 'null')::uuid;
    v_runtime_env varchar := trim(params->>'runtime_env');
    v_traffic_classification varchar := lower(COALESCE(
        NULLIF(trim(params->>'traffic_classification'), ''), 'unclassified'));
    v_custom_json_object jsonb;
    v_unit_customer_id uuid;
    v_enabled boolean;
    v_execution_id uuid;
    v_start_time timestamp without time zone := localtimestamp;
BEGIN
    IF v_unit_id IS NULL THEN
        RAISE EXCEPTION '% is required', p_unit_id_key;
    END IF;
    IF v_traffic_classification NOT IN ('customer_workload', 'platform_internal', 'unclassified') THEN
        RAISE EXCEPTION 'Unsupported Perch traffic classification';
    END IF;

    v_custom_json_object := CASE
        WHEN json_typeof(params->'custom_json_object') = 'object'
            THEN (params->'custom_json_object')::jsonb
        WHEN NULLIF(params->>'custom_json_object', '') IS NOT NULL
            THEN (params->>'custom_json_object')::jsonb
        ELSE '{}'::jsonb
    END;

    SELECT unit_row.customer_id, unit_row.enabled
    INTO v_unit_customer_id, v_enabled
    FROM perch.instrument_unit unit_row
    WHERE unit_row.id = v_unit_id
      AND lower(unit_row.type) = lower(p_unit_type);
    IF NOT FOUND THEN
        RAISE EXCEPTION 'No % instrument unit found with specified id', p_unit_type;
    END IF;
    IF v_enabled IS DISTINCT FROM true THEN
        RAISE EXCEPTION 'Perch instrument unit is not enabled';
    END IF;

    v_customer_id := COALESCE(v_customer_id, v_unit_customer_id);
    IF v_customer_id IS DISTINCT FROM v_unit_customer_id THEN
        RAISE EXCEPTION 'Perch execution customer must match its instrument unit';
    END IF;

    INSERT INTO perch.instrument_execution (
        instrument_unit_id, start_time, runtime_env, custom_json_object,
        parent_id, customer_id, project_id, user_id, traffic_classification
    ) VALUES (
        v_unit_id, v_start_time, v_runtime_env, v_custom_json_object,
        v_parent_id, v_customer_id, v_project_id, v_user_id, v_traffic_classification
    )
    RETURNING id INTO v_execution_id;

    RETURN jsonb_build_object('execution_id', v_execution_id, 'start_time', v_start_time);
END;
$function$;

CREATE OR REPLACE FUNCTION perch.start_group(params json)
RETURNS json
LANGUAGE plpgsql
AS $function$
DECLARE
    v_execution jsonb;
BEGIN
    v_execution := perch.start_instrument_execution(params, 'g', 'group_id');
    RETURN json_build_object('group_execution_id', v_execution->>'execution_id');
END;
$function$;

CREATE OR REPLACE FUNCTION perch.start_job(params json)
RETURNS json
LANGUAGE plpgsql
AS $function$
DECLARE
    v_execution jsonb;
BEGIN
    v_execution := perch.start_instrument_execution(params, 'j', 'job_id');
    RETURN json_build_object(
        'job_execution_id', v_execution->>'execution_id',
        'start_time', v_execution->>'start_time');
END;
$function$;

CREATE OR REPLACE FUNCTION perch.start_task(params json)
RETURNS json
LANGUAGE plpgsql
AS $function$
DECLARE
    v_execution jsonb;
BEGIN
    v_execution := perch.start_instrument_execution(params, 't', 'task_id');
    RETURN json_build_object('task_execution_id', v_execution->>'execution_id');
END;
$function$;

CREATE OR REPLACE FUNCTION perch.instrument_execution_insert(p_data json)
RETURNS json
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = perch, public
AS $function$
DECLARE
    v_rows json;
    v_count integer;
BEGIN
    v_rows := CASE WHEN json_typeof(p_data) = 'array' THEN p_data ELSE json_build_array(p_data) END;
    SELECT json_array_length(v_rows) INTO v_count;
    IF v_count > 1000 THEN
        RETURN json_build_object('status', 'error', 'message', 'Maximum 1000 rows allowed.');
    END IF;

    INSERT INTO perch.instrument_execution (
        id, instrument_unit_id, start_time, end_time, exception, runtime_env,
        custom_json_object, parent_id, user_id, customer_id, project_id,
        traffic_classification
    )
    SELECT rows.id, rows.instrument_unit_id, rows.start_time, rows.end_time,
           rows.exception, rows.runtime_env, rows.custom_json_object, rows.parent_id,
           rows.user_id, COALESCE(rows.customer_id, unit_row.customer_id), rows.project_id,
           COALESCE(rows.traffic_classification, 'unclassified')
    FROM json_to_recordset(v_rows) AS rows(
        id uuid, instrument_unit_id uuid, start_time timestamp, end_time timestamp,
        exception text, runtime_env varchar, custom_json_object jsonb, parent_id uuid,
        user_id uuid, customer_id uuid, project_id uuid, traffic_classification varchar)
    LEFT JOIN perch.instrument_unit unit_row ON unit_row.id = rows.instrument_unit_id;

    RETURN json_build_object('status', 'success', 'message', 'Rows inserted successfully');
EXCEPTION WHEN OTHERS THEN
    RETURN json_build_object('status', 'error', 'message', SQLERRM);
END;
$function$;

CREATE OR REPLACE FUNCTION perch.delete_instrument_execution_insert(p_data json)
RETURNS json
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = perch, public
AS $function$
DECLARE
    v_rows json;
    v_count integer;
BEGIN
    v_rows := CASE WHEN json_typeof(p_data) = 'array' THEN p_data ELSE json_build_array(p_data) END;
    SELECT json_array_length(v_rows) INTO v_count;
    IF v_count > 1000 THEN
        RETURN json_build_object('status', 'error', 'message', 'Maximum 1000 rows allowed.');
    END IF;

    INSERT INTO perch.delete_instrument_execution (
        id, instrument_unit_id, start_time, end_time, exception, runtime_env,
        custom_json_object, customer_id, project_id, parent_id, traffic_classification
    )
    SELECT rows.id, rows.instrument_unit_id, rows.start_time, rows.end_time,
           rows.exception, rows.runtime_env, rows.custom_json_object,
           COALESCE(rows.customer_id, active.customer_id),
           COALESCE(rows.project_id, active.project_id), rows.parent_id,
           COALESCE(rows.traffic_classification, 'unclassified')
    FROM json_to_recordset(v_rows) AS rows(
        id uuid, instrument_unit_id uuid, start_time timestamp, end_time timestamp,
        exception text, runtime_env varchar, custom_json_object jsonb, customer_id uuid,
        project_id uuid, parent_id uuid, traffic_classification varchar)
    LEFT JOIN perch.instrument_execution active ON active.id = rows.id;

    RETURN json_build_object('status', 'success', 'message', 'Rows inserted successfully');
EXCEPTION WHEN OTHERS THEN
    RETURN json_build_object('status', 'error', 'message', SQLERRM);
END;
$function$;

CREATE OR REPLACE FUNCTION perch.get_project_runs(params json)
RETURNS jsonb
LANGUAGE plpgsql
AS $function$
DECLARE
    v_customer_id uuid := NULLIF(params->>'customer_id', '')::uuid;
    v_project_id uuid := NULLIF(params->>'project_id', '')::uuid;
    v_hide_internal boolean := COALESCE(NULLIF(params->>'hide_internal_traffic', '')::boolean, false);
    v_start_time timestamp := NULLIF(params->>'start_time', '')::timestamp;
    v_end_time timestamp := NULLIF(params->>'end_time', '')::timestamp;
    v_limit integer := LEAST(GREATEST(COALESCE(NULLIF(params->>'limit', '')::integer, 50), 1), 200);
    v_offset integer := GREATEST(COALESCE(NULLIF(params->>'offset', '')::integer, 0), 0);
    v_result jsonb;
BEGIN
    IF v_customer_id IS NULL OR v_project_id IS NULL THEN
        RAISE EXCEPTION 'customer_id and project_id are required';
    END IF;
    IF NOT EXISTS (
        SELECT 1 FROM event_manager.project project_row
        WHERE project_row.id = v_project_id AND project_row.customer_id = v_customer_id
    ) THEN
        RAISE EXCEPTION 'Project not found for customer';
    END IF;

    WITH execution_history AS (
        SELECT execution.id, execution.instrument_unit_id, execution.start_time,
               execution.end_time, execution.exception, execution.runtime_env,
               execution.custom_json_object, execution.parent_id,
               execution.customer_id, execution.project_id,
               execution.traffic_classification, false AS retained
        FROM perch.instrument_execution execution
        UNION ALL
        SELECT retained.id, retained.instrument_unit_id, retained.start_time,
               retained.end_time, retained.exception, retained.runtime_env,
               retained.custom_json_object, retained.parent_id,
               retained.customer_id, retained.project_id,
               retained.traffic_classification, true AS retained
        FROM perch.delete_instrument_execution retained
        WHERE NOT EXISTS (
            SELECT 1 FROM perch.instrument_execution active WHERE active.id = retained.id
        )
    ), bounded_runs AS (
        SELECT jsonb_build_object(
            'execution_id', execution.id,
            'project_id', execution.project_id,
            'job_id', unit_row.id,
            'parent_execution_id', execution.parent_id,
            'job_name', unit_row.name,
            'application_name', unit_row.application_name,
            'system_name', unit_row.system_name,
            'start_time', execution.start_time,
            'end_time', execution.end_time,
            'duration_ms', CASE WHEN execution.start_time IS NULL THEN NULL ELSE
                round(extract(epoch FROM (COALESCE(execution.end_time, localtimestamp) - execution.start_time)) * 1000) END,
            'status', CASE
                WHEN execution.end_time IS NULL THEN 'RUNNING'
                WHEN execution.exception IS NOT NULL THEN 'FAILED'
                ELSE 'SUCCEEDED' END,
            'exception', execution.exception,
            'runtime_env', execution.runtime_env,
            'traffic_classification', execution.traffic_classification,
            'statistics', execution.custom_json_object->'statistics',
            'retained_history', execution.retained
        ) AS run, execution.start_time
        FROM execution_history execution
        JOIN perch.instrument_unit unit_row ON unit_row.id = execution.instrument_unit_id
        WHERE execution.customer_id = v_customer_id
          AND execution.project_id = v_project_id
          AND lower(unit_row.type) = 'j'
          AND (v_start_time IS NULL OR execution.start_time >= v_start_time)
          AND (v_end_time IS NULL OR execution.start_time <= v_end_time)
          AND (NOT v_hide_internal OR execution.traffic_classification <> 'platform_internal')
        ORDER BY execution.start_time DESC, execution.id
        LIMIT v_limit OFFSET v_offset
    )
    SELECT COALESCE(jsonb_agg(run ORDER BY start_time DESC), '[]'::jsonb)
    INTO v_result
    FROM bounded_runs;
    RETURN v_result;
END;
$function$;

CREATE OR REPLACE FUNCTION perch.get_project_logs(params json)
RETURNS jsonb
LANGUAGE plpgsql
AS $function$
DECLARE
    v_customer_id uuid := NULLIF(params->>'customer_id', '')::uuid;
    v_project_id uuid := NULLIF(params->>'project_id', '')::uuid;
    v_execution_id uuid := NULLIF(params->>'execution_id', '')::uuid;
    v_message_limit integer := LEAST(GREATEST(COALESCE(NULLIF(params->>'limit', '')::integer, 200), 1), 1000);
    v_execution jsonb;
    v_messages jsonb;
    v_result jsonb;
BEGIN
    IF v_customer_id IS NULL OR v_project_id IS NULL OR v_execution_id IS NULL THEN
        RAISE EXCEPTION 'customer_id, project_id, and execution_id are required';
    END IF;

    WITH execution_history AS (
        SELECT execution.id, execution.instrument_unit_id, execution.start_time,
               execution.end_time, execution.exception, execution.runtime_env,
               execution.custom_json_object, execution.customer_id,
               execution.project_id, execution.traffic_classification, false AS retained
        FROM perch.instrument_execution execution
        WHERE execution.id = v_execution_id
        UNION ALL
        SELECT retained.id, retained.instrument_unit_id, retained.start_time,
               retained.end_time, retained.exception, retained.runtime_env,
               retained.custom_json_object, retained.customer_id,
               retained.project_id, retained.traffic_classification, true AS retained
        FROM perch.delete_instrument_execution retained
        WHERE retained.id = v_execution_id
          AND NOT EXISTS (
              SELECT 1 FROM perch.instrument_execution active WHERE active.id = retained.id
          )
    )
    SELECT jsonb_build_object(
        'execution_id', execution.id,
        'project_id', execution.project_id,
        'job_id', unit_row.id,
        'job_name', unit_row.name,
        'application_name', unit_row.application_name,
        'system_name', unit_row.system_name,
        'start_time', execution.start_time,
        'end_time', execution.end_time,
        'exception', execution.exception,
        'runtime_env', execution.runtime_env,
        'traffic_classification', execution.traffic_classification,
        'statistics', execution.custom_json_object->'statistics',
        'retained_history', execution.retained
    ), CASE
        WHEN jsonb_typeof(execution.custom_json_object->'messages') = 'array'
            THEN execution.custom_json_object->'messages'
        ELSE '[]'::jsonb
    END
    INTO v_execution, v_messages
    FROM execution_history execution
    JOIN perch.instrument_unit unit_row ON unit_row.id = execution.instrument_unit_id
    WHERE execution.customer_id = v_customer_id
      AND execution.project_id = v_project_id
    LIMIT 1;

    IF v_execution IS NULL THEN
        RAISE EXCEPTION 'Project execution not found for customer';
    END IF;

    SELECT COALESCE(jsonb_agg(message ORDER BY ordinal), '[]'::jsonb)
    INTO v_result
    FROM jsonb_array_elements(v_messages) WITH ORDINALITY AS messages(message, ordinal)
    WHERE ordinal > GREATEST(jsonb_array_length(v_messages) - v_message_limit, 0);

    RETURN v_execution || jsonb_build_object('messages', v_result);
END;
$function$;

CREATE OR REPLACE FUNCTION perch.get_project_metrics(params json)
RETURNS jsonb
LANGUAGE plpgsql
AS $function$
DECLARE
    v_customer_id uuid := NULLIF(params->>'customer_id', '')::uuid;
    v_project_id uuid := NULLIF(params->>'project_id', '')::uuid;
    v_hide_internal boolean := COALESCE(NULLIF(params->>'hide_internal_traffic', '')::boolean, false);
    v_start_time timestamp := NULLIF(params->>'start_time', '')::timestamp;
    v_end_time timestamp := NULLIF(params->>'end_time', '')::timestamp;
    v_result jsonb;
BEGIN
    IF v_customer_id IS NULL OR v_project_id IS NULL THEN
        RAISE EXCEPTION 'customer_id and project_id are required';
    END IF;
    IF NOT EXISTS (
        SELECT 1 FROM event_manager.project project_row
        WHERE project_row.id = v_project_id AND project_row.customer_id = v_customer_id
    ) THEN
        RAISE EXCEPTION 'Project not found for customer';
    END IF;

    WITH execution_history AS (
        SELECT execution.id, execution.instrument_unit_id, execution.start_time,
               execution.end_time, execution.exception, execution.custom_json_object,
               execution.customer_id, execution.project_id,
               execution.traffic_classification
        FROM perch.instrument_execution execution
        UNION ALL
        SELECT retained.id, retained.instrument_unit_id, retained.start_time,
               retained.end_time, retained.exception, retained.custom_json_object,
               retained.customer_id, retained.project_id,
               retained.traffic_classification
        FROM perch.delete_instrument_execution retained
        WHERE NOT EXISTS (
            SELECT 1 FROM perch.instrument_execution active WHERE active.id = retained.id
        )
    ), scoped AS (
        SELECT execution.*
        FROM execution_history execution
        JOIN perch.instrument_unit unit_row ON unit_row.id = execution.instrument_unit_id
        WHERE execution.customer_id = v_customer_id
          AND execution.project_id = v_project_id
          AND lower(unit_row.type) = 'j'
          AND (v_start_time IS NULL OR execution.start_time >= v_start_time)
          AND (v_end_time IS NULL OR execution.start_time <= v_end_time)
          AND (NOT v_hide_internal OR execution.traffic_classification <> 'platform_internal')
    ), aggregate AS (
        SELECT count(*) AS total_runs,
               count(*) FILTER (WHERE end_time IS NULL) AS running_runs,
               count(*) FILTER (WHERE end_time IS NOT NULL AND exception IS NOT NULL) AS failed_runs,
               count(*) FILTER (WHERE end_time IS NOT NULL AND exception IS NULL) AS successful_runs,
               count(*) FILTER (WHERE end_time IS NOT NULL) AS completed_runs,
               COALESCE(sum(CASE
                   WHEN custom_json_object->'statistics'->>'rows' ~ '^-?[0-9]+$'
                       THEN (custom_json_object->'statistics'->>'rows')::bigint ELSE 0 END), 0) AS rows,
               COALESCE(sum(CASE
                   WHEN custom_json_object->'statistics'->>'bytes' ~ '^-?[0-9]+$'
                       THEN (custom_json_object->'statistics'->>'bytes')::bigint ELSE 0 END), 0) AS bytes,
               avg(extract(epoch FROM (end_time - start_time)) * 1000)
                   FILTER (WHERE end_time IS NOT NULL AND start_time IS NOT NULL) AS average_duration_ms,
               max(start_time) AS latest_start_time
        FROM scoped
    )
    SELECT jsonb_build_object(
        'project_id', v_project_id,
        'total_runs', total_runs,
        'running_runs', running_runs,
        'failed_runs', failed_runs,
        'successful_runs', successful_runs,
        'success_rate', CASE WHEN completed_runs = 0 THEN 0
            ELSE round(successful_runs::numeric * 100 / completed_runs, 2) END,
        'rows', rows,
        'bytes', bytes,
        'average_duration_ms', round(average_duration_ms),
        'latest_start_time', latest_start_time
    )
    INTO v_result
    FROM aggregate;
    RETURN v_result;
END;
$function$;

-- Legacy Console Operations queries remain supported, but project-aware callers
-- must never fall back to customer-wide telemetry.
CREATE OR REPLACE FUNCTION perch.get_job_executions_count(params json)
RETURNS json
LANGUAGE plpgsql
AS $function$
DECLARE
    v_application_name varchar := params->>'application_name';
    v_system_name varchar := params->>'system_name';
    v_start_time timestamp := NULLIF(params->>'start_time', '')::timestamp;
    v_end_time timestamp := NULLIF(params->>'end_time', '')::timestamp;
    v_environment varchar := NULLIF(trim(params->>'environment'), '');
    v_project_id uuid := NULLIF(params->>'project_id', '')::uuid;
    v_hide_internal boolean := COALESCE(NULLIF(params->>'hide_internal_traffic', '')::boolean, false);
    v_data json;
BEGIN
    SELECT count(execution.id)
    INTO v_data
    FROM perch.instrument_unit unit_row
    JOIN perch.instrument_execution execution ON execution.instrument_unit_id = unit_row.id
    JOIN perch.environment environment_row ON environment_row.id = unit_row.environment_id
    WHERE lower(unit_row.type) = 'j'
      AND unit_row.customer_id = (params->>'customer_id')::uuid
      AND (v_project_id IS NULL OR execution.project_id = v_project_id)
      AND (v_environment IS NULL OR lower(environment_row.name) = lower(v_environment))
      AND (v_application_name IS NULL OR unit_row.application_name = v_application_name)
      AND (v_system_name IS NULL OR unit_row.system_name = v_system_name)
      AND (v_start_time IS NULL OR execution.start_time >= v_start_time)
      AND (v_end_time IS NULL OR execution.end_time <= v_end_time)
      AND (NOT v_hide_internal OR execution.traffic_classification <> 'platform_internal');

    RETURN COALESCE(v_data, '0'::json);
END;
$function$;

CREATE OR REPLACE FUNCTION perch.get_jobs_success_rate(params json)
RETURNS json
LANGUAGE plpgsql
AS $function$
DECLARE
    v_application_name varchar := params->>'application_name';
    v_system_name varchar := params->>'system_name';
    v_start_time timestamp := NULLIF(params->>'start_time', '')::timestamp;
    v_end_time timestamp := NULLIF(params->>'end_time', '')::timestamp;
    v_environment varchar := NULLIF(trim(params->>'environment'), '');
    v_project_id uuid := NULLIF(params->>'project_id', '')::uuid;
    v_hide_internal boolean := COALESCE(NULLIF(params->>'hide_internal_traffic', '')::boolean, false);
    v_exception_count integer;
    v_execution_count integer;
BEGIN
    SELECT count(execution.exception), count(execution.id)
    INTO v_exception_count, v_execution_count
    FROM perch.instrument_unit unit_row
    JOIN perch.instrument_execution execution ON execution.instrument_unit_id = unit_row.id
    JOIN perch.environment environment_row ON environment_row.id = unit_row.environment_id
    WHERE lower(unit_row.type) = 'j'
      AND unit_row.customer_id = (params->>'customer_id')::uuid
      AND (v_project_id IS NULL OR execution.project_id = v_project_id)
      AND (v_environment IS NULL OR lower(environment_row.name) = lower(v_environment))
      AND (v_application_name IS NULL OR unit_row.application_name = v_application_name)
      AND (v_system_name IS NULL OR unit_row.system_name = v_system_name)
      AND (v_start_time IS NULL OR execution.start_time >= v_start_time)
      AND (v_end_time IS NULL OR execution.end_time <= v_end_time)
      AND (NOT v_hide_internal OR execution.traffic_classification <> 'platform_internal');

    IF v_execution_count = 0 THEN
        RETURN to_json(0);
    END IF;
    RETURN ((1.0 - (v_exception_count::decimal / v_execution_count::decimal)) * 100)::text::json;
END;
$function$;

CREATE OR REPLACE FUNCTION perch.get_latest_job_executions(params json)
RETURNS json
LANGUAGE plpgsql
AS $function$
DECLARE
    v_application_name varchar := params->>'application_name';
    v_system_name varchar := params->>'system_name';
    v_environment varchar := NULLIF(trim(params->>'environment'), '');
    v_start_time timestamp := NULLIF(params->>'start_time', '')::timestamp;
    v_end_time timestamp := NULLIF(params->>'end_time', '')::timestamp;
    v_project_id uuid := NULLIF(params->>'project_id', '')::uuid;
    v_hide_internal boolean := COALESCE(NULLIF(params->>'hide_internal_traffic', '')::boolean, false);
    v_latest_executions_limit integer := 10;
    v_data json;
BEGIN
    WITH jobs AS (
        SELECT unit_row.name,
               unit_row.application_name,
               unit_row.system_name,
               execution.id AS execution_id,
               unit_row.id AS job_id,
               row_number() OVER (
                   PARTITION BY unit_row.name, unit_row.application_name, unit_row.system_name
                   ORDER BY execution.start_time DESC
               ) AS row_num
        FROM perch.instrument_unit unit_row
        JOIN perch.instrument_execution execution ON execution.instrument_unit_id = unit_row.id
        JOIN perch.environment environment_row ON environment_row.id = unit_row.environment_id
        WHERE lower(unit_row.type) = 'j'
          AND unit_row.customer_id = (params->>'customer_id')::uuid
          AND (v_project_id IS NULL OR execution.project_id = v_project_id)
          AND (v_environment IS NULL OR lower(environment_row.name) = lower(v_environment))
          AND (v_application_name IS NULL OR unit_row.application_name = v_application_name)
          AND (v_system_name IS NULL OR unit_row.system_name = v_system_name)
          AND (v_start_time IS NULL OR execution.start_time >= v_start_time)
          AND (v_end_time IS NULL OR execution.start_time <= v_end_time)
          AND (NOT v_hide_internal OR execution.traffic_classification <> 'platform_internal')
    ), latest_executions AS (
        SELECT * FROM jobs WHERE row_num <= v_latest_executions_limit
    ), execution_statistics AS (
        SELECT latest.name,
               latest.application_name,
               latest.system_name,
               job_execution.exception,
               job_execution.start_time AS start_at,
               latest.row_num,
               NULLIF(job_execution.custom_json_object::jsonb->'statistics', '{}'::jsonb) AS statistics
        FROM latest_executions latest
        JOIN perch.instrument_execution job_execution ON job_execution.id = latest.execution_id
        LEFT JOIN perch.instrument_unit task_unit ON task_unit.parent_id = latest.job_id
        LEFT JOIN perch.instrument_execution task_execution
          ON task_execution.instrument_unit_id = task_unit.id
         AND (v_project_id IS NULL OR task_execution.project_id = v_project_id)
        GROUP BY latest.name, latest.application_name, latest.system_name,
                 job_execution.id, job_execution.exception, job_execution.start_time,
                 job_execution.custom_json_object, latest.row_num
    ), aggregated_statistics AS (
        SELECT json_build_object(
            'job', statistics.name,
            'application', statistics.application_name,
            'system', statistics.system_name,
            'executions', json_agg(json_build_object(
                'execution_number', statistics.row_num,
                'successful', statistics.exception IS NULL,
                'exception', statistics.exception,
                'start_at', statistics.start_at,
                'statistics', statistics.statistics
            ) ORDER BY statistics.row_num)
        ) AS aggregated_statistics
        FROM execution_statistics statistics
        GROUP BY statistics.name, statistics.application_name, statistics.system_name
    )
    SELECT json_agg(aggregated.aggregated_statistics)
    INTO v_data
    FROM aggregated_statistics aggregated;

    RETURN COALESCE(v_data, '[]'::json);
END;
$function$;


-- Issue #45: referential project-scoped Security assignments.
CREATE OR REPLACE FUNCTION app_security.enforce_project_role_assignment_scope() RETURNS trigger
LANGUAGE plpgsql
AS $function$
BEGIN
    IF NEW.scope_kind IS DISTINCT FROM 'PROJECT' THEN
        RETURN NEW;
    END IF;

    IF NEW.project_id IS NULL OR NEW.customer_id IS NULL THEN
        RAISE EXCEPTION 'PROJECT assignments require project_id and customer_id.';
    END IF;
    IF NEW.console_id IS NOT NULL OR NEW.resource_namespace IS NOT NULL THEN
        RAISE EXCEPTION 'PROJECT assignments cannot use console_id or resource_namespace.';
    END IF;
    IF NOT EXISTS (
        SELECT 1
        FROM event_manager.project project_row
        WHERE project_row.id = NEW.project_id
          AND project_row.customer_id = NEW.customer_id
          AND (NOT COALESCE(NEW.is_active_row, false) OR project_row.status = 'ACTIVE')
    ) THEN
        RAISE EXCEPTION 'Active project was not found for assignment customer.';
    END IF;
    IF NOT EXISTS (
        SELECT 1
        FROM app_security.principal principal_row
        WHERE principal_row.id = NEW.principal_id
          AND principal_row.home_customer_id = NEW.customer_id
          AND (NOT COALESCE(NEW.is_active_row, false) OR principal_row.is_active_row)
    ) THEN
        RAISE EXCEPTION 'Active principal was not found for assignment customer.';
    END IF;
    IF NOT EXISTS (
        SELECT 1
        FROM app_security.role role_row
        WHERE role_row.id = NEW.role_id
          AND role_row.customer_id = NEW.customer_id
          AND (NOT COALESCE(NEW.is_active_row, false) OR role_row.is_active_row)
    ) THEN
        RAISE EXCEPTION 'Active role was not found for assignment customer.';
    END IF;

    RETURN NEW;
END;
$function$;

DROP TRIGGER IF EXISTS app_security_project_role_assignment_scope_biu
    ON app_security.principal_role_assignment;
CREATE TRIGGER app_security_project_role_assignment_scope_biu
    BEFORE INSERT OR UPDATE ON app_security.principal_role_assignment
    FOR EACH ROW
    EXECUTE FUNCTION app_security.enforce_project_role_assignment_scope();

CREATE OR REPLACE FUNCTION app_security.project_role_assignment_list(params json) RETURNS json
LANGUAGE plpgsql SECURITY DEFINER
SET search_path TO 'app_security', 'event_manager', 'public'
AS $function$
DECLARE
    v_project_id uuid := NULLIF(params->>'project_id', '')::uuid;
    v_customer_id uuid := NULLIF(params->>'customer_id', '')::uuid;
    v_include_inactive boolean := COALESCE(NULLIF(params->>'include_inactive', '')::boolean, false);
    v_result json;
BEGIN
    IF v_project_id IS NULL OR v_customer_id IS NULL THEN
        RETURN json_build_object('status', 'error', 'message', 'project_id and customer_id are required');
    END IF;
    IF NOT EXISTS (
        SELECT 1 FROM event_manager.project project_row
        WHERE project_row.id = v_project_id AND project_row.customer_id = v_customer_id
    ) THEN
        RETURN json_build_object('status', 'error', 'message', 'Project was not found for customer');
    END IF;

    SELECT COALESCE(json_agg(row_to_json(assignment_row) ORDER BY assignment_row.created_at, assignment_row.assignment_id), '[]'::json)
    INTO v_result
    FROM (
        SELECT assignment.id AS assignment_id,
               assignment.project_id,
               assignment.customer_id,
               assignment.principal_id,
               principal_row.display_name AS principal_display_name,
               principal_row.email AS principal_email,
               assignment.role_id,
               role_row.role_name,
               role_row.built_in_role_key,
               role_template.template_key,
               assignment.scope_kind,
               assignment.created_at,
               assignment.updated_at,
               assignment.created_by_id,
               assignment.last_updated_by_id,
               assignment.is_active_row,
               assignment.source_reference
        FROM app_security.principal_role_assignment assignment
        JOIN app_security.principal principal_row ON principal_row.id = assignment.principal_id
        JOIN app_security.role role_row ON role_row.id = assignment.role_id
        LEFT JOIN app_security.role_template role_template ON role_template.id = role_row.role_template_id
        WHERE assignment.project_id = v_project_id
          AND assignment.customer_id = v_customer_id
          AND assignment.scope_kind = 'PROJECT'
          AND (v_include_inactive OR assignment.is_active_row)
    ) assignment_row;

    RETURN v_result;
EXCEPTION
    WHEN OTHERS THEN
        RETURN json_build_object('status', 'error', 'message', SQLERRM);
END;
$function$;

CREATE OR REPLACE FUNCTION app_security.project_role_assignment_create(p_data json) RETURNS json
LANGUAGE plpgsql SECURITY DEFINER
SET search_path TO 'app_security', 'event_manager', 'public'
AS $function$
DECLARE
    v_assignment_id uuid := COALESCE(NULLIF(p_data->>'assignment_id', '')::uuid, NULLIF(p_data->>'id', '')::uuid, gen_random_uuid());
    v_project_id uuid := NULLIF(p_data->>'project_id', '')::uuid;
    v_customer_id uuid := NULLIF(p_data->>'customer_id', '')::uuid;
    v_principal_id uuid := NULLIF(p_data->>'principal_id', '')::uuid;
    v_role_id uuid := NULLIF(p_data->>'role_id', '')::uuid;
    v_result json;
BEGIN
    IF v_project_id IS NULL OR v_customer_id IS NULL OR v_principal_id IS NULL OR v_role_id IS NULL THEN
        RETURN json_build_object(
            'status', 'error',
            'message', 'project_id, customer_id, principal_id, and role_id are required'
        );
    END IF;
    IF NOT EXISTS (
        SELECT 1 FROM event_manager.project project_row
        WHERE project_row.id = v_project_id
          AND project_row.customer_id = v_customer_id
          AND project_row.status = 'ACTIVE'
    ) THEN
        RETURN json_build_object('status', 'error', 'message', 'Active project was not found for customer');
    END IF;
    IF NOT EXISTS (
        SELECT 1 FROM app_security.principal principal_row
        WHERE principal_row.id = v_principal_id
          AND principal_row.home_customer_id = v_customer_id
          AND principal_row.is_active_row
    ) THEN
        RETURN json_build_object('status', 'error', 'message', 'Active principal was not found for customer');
    END IF;
    IF NOT EXISTS (
        SELECT 1
        FROM app_security.role role_row
        LEFT JOIN app_security.role_template role_template ON role_template.id = role_row.role_template_id
        WHERE role_row.id = v_role_id
          AND role_row.customer_id = v_customer_id
          AND role_row.is_active_row
          AND COALESCE(role_row.is_assignable_in_ux, true)
          AND COALESCE(role_template.assignable_in_ux, true)
          AND COALESCE(role_template.template_key, '') <> 'EVERYARROW_ADMIN'
    ) THEN
        RETURN json_build_object('status', 'error', 'message', 'Assignable active role was not found for customer');
    END IF;

    INSERT INTO app_security.principal_role_assignment (
        id, principal_id, role_id, customer_id, console_id, project_id,
        scope_kind, resource_namespace, created_at, updated_at,
        created_by_id, last_updated_by_id, is_active_row, source_reference
    ) VALUES (
        v_assignment_id, v_principal_id, v_role_id, v_customer_id, NULL, v_project_id,
        'PROJECT', NULL, now(), now(),
        NULLIF(p_data->>'created_by_id', '')::uuid,
        NULLIF(p_data->>'last_updated_by_id', '')::uuid,
        true, 'security.access_control.project_role_assignment_create'
    )
    RETURNING row_to_json(principal_role_assignment) INTO v_result;

    RETURN v_result;
EXCEPTION
    WHEN unique_violation THEN
        RETURN json_build_object('status', 'error', 'message', 'Principal already has this active role in the project');
    WHEN OTHERS THEN
        RETURN json_build_object('status', 'error', 'message', SQLERRM);
END;
$function$;

CREATE OR REPLACE FUNCTION app_security.project_role_assignment_revoke(p_data json) RETURNS json
LANGUAGE plpgsql SECURITY DEFINER
SET search_path TO 'app_security', 'event_manager', 'public'
AS $function$
DECLARE
    v_assignment_id uuid := COALESCE(NULLIF(p_data->>'assignment_id', '')::uuid, NULLIF(p_data->>'id', '')::uuid);
    v_project_id uuid := NULLIF(p_data->>'project_id', '')::uuid;
    v_customer_id uuid := NULLIF(p_data->>'customer_id', '')::uuid;
    v_template_key text;
BEGIN
    IF v_assignment_id IS NULL OR v_project_id IS NULL OR v_customer_id IS NULL THEN
        RETURN json_build_object('status', 'error', 'message', 'assignment_id, project_id, and customer_id are required');
    END IF;

    SELECT role_template.template_key
    INTO v_template_key
    FROM app_security.principal_role_assignment assignment
    JOIN app_security.role role_row ON role_row.id = assignment.role_id
    LEFT JOIN app_security.role_template role_template ON role_template.id = role_row.role_template_id
    WHERE assignment.id = v_assignment_id
      AND assignment.project_id = v_project_id
      AND assignment.customer_id = v_customer_id
      AND assignment.scope_kind = 'PROJECT'
      AND assignment.is_active_row;

    IF NOT FOUND THEN
        RETURN json_build_object('status', 'error', 'message', 'Active project assignment was not found');
    END IF;
    IF v_template_key = 'EVERYARROW_ADMIN' THEN
        RETURN json_build_object('status', 'error', 'message', 'EveryArrow Admin assignment cannot be changed here');
    END IF;

    UPDATE app_security.principal_role_assignment
    SET is_active_row = false,
        updated_at = now(),
        last_updated_by_id = COALESCE(NULLIF(p_data->>'last_updated_by_id', '')::uuid, last_updated_by_id)
    WHERE id = v_assignment_id;

    RETURN json_build_object(
        'status', 'success',
        'assignment_id', v_assignment_id,
        'project_id', v_project_id,
        'revoked', true
    );
EXCEPTION
    WHEN OTHERS THEN
        RETURN json_build_object('status', 'error', 'message', SQLERRM);
END;
$function$;

CREATE OR REPLACE FUNCTION app_security.project_security_projection(params json) RETURNS json
LANGUAGE plpgsql SECURITY DEFINER
SET search_path TO 'app_security', 'event_manager', 'public'
AS $function$
DECLARE
    v_project_id uuid := NULLIF(params->>'project_id', '')::uuid;
    v_customer_id uuid := NULLIF(params->>'customer_id', '')::uuid;
    v_project_status text;
    v_result json;
BEGIN
    SELECT project_row.status
    INTO v_project_status
    FROM event_manager.project project_row
    WHERE project_row.id = v_project_id AND project_row.customer_id = v_customer_id;

    IF NOT FOUND THEN
        RETURN json_build_object('status', 'error', 'message', 'Project was not found for customer');
    END IF;

    SELECT json_build_object(
        'project_id', v_project_id,
        'customer_id', v_customer_id,
        'project_status', v_project_status,
        'assignments', app_security.project_role_assignment_list(json_build_object(
            'project_id', v_project_id,
            'customer_id', v_customer_id,
            'include_inactive', true
        )),
        'principals', COALESCE((
            SELECT json_agg(json_build_object(
                'principal_id', principal_row.id,
                'principal_type', principal_row.principal_type,
                'display_name', principal_row.display_name,
                'email', principal_row.email,
                'job_title', principal_row.job_title,
                'is_human', principal_row.is_human,
                'is_internal', principal_row.is_internal,
                'credentials', COALESCE((
                    SELECT json_agg(json_build_object(
                        'credential_id', credential.id,
                        'credential_type', credential.credential_type,
                        'credential_provider', credential.credential_provider,
                        'name', credential.name,
                        'key_prefix', credential.key_prefix,
                        'created_at', credential.created_at,
                        'updated_at', credential.updated_at,
                        'expires_at', credential.expires_at,
                        'is_active_row', credential.is_active_row
                    ) ORDER BY credential.created_at, credential.id)
                    FROM app_security.principal_credential credential
                    WHERE credential.principal_id = principal_row.id
                ), '[]'::json)
            ) ORDER BY principal_row.display_name, principal_row.id)
            FROM app_security.principal principal_row
            WHERE principal_row.home_customer_id = v_customer_id
              AND principal_row.is_active_row
        ), '[]'::json),
        'roles', COALESCE((
            SELECT json_agg(json_build_object(
                'role_id', role_row.id,
                'role_name', role_row.role_name,
                'role_description', role_row.role_description,
                'role_scope', role_row.scope,
                'role_origin', role_row.role_origin,
                'built_in_role_key', role_row.built_in_role_key,
                'template_key', role_template.template_key,
                'template_display_name', role_template.display_name,
                'assignable', COALESCE(role_row.is_assignable_in_ux, true)
                    AND COALESCE(role_template.assignable_in_ux, true)
                    AND COALESCE(role_template.template_key, '') <> 'EVERYARROW_ADMIN'
            ) ORDER BY role_row.role_name, role_row.id)
            FROM app_security.role role_row
            LEFT JOIN app_security.role_template role_template ON role_template.id = role_row.role_template_id
            WHERE role_row.customer_id = v_customer_id
              AND role_row.is_active_row
        ), '[]'::json)
    ) INTO v_result;

    RETURN v_result;
EXCEPTION
    WHEN OTHERS THEN
        RETURN json_build_object('status', 'error', 'message', SQLERRM);
END;
$function$;

CREATE OR REPLACE FUNCTION app_security.principal_role_assignment_select_by_principal(params json) RETURNS json
LANGUAGE plpgsql SECURITY DEFINER
SET search_path TO 'app_security', 'public'
AS $function$
DECLARE
    v_principal json;
    v_principal_id uuid;
    v_result json;
BEGIN
    v_principal := app_security.resolve_principal(params);
    v_principal_id := NULLIF(v_principal->>'principal_id', '')::uuid;

    SELECT COALESCE(json_agg(row_to_json(assignment_row)), '[]'::json)
    INTO v_result
    FROM (
        SELECT assignment.assignment_id,
               assignment.principal_id,
               assignment.role_id,
               assignment.customer_id,
               assignment.console_id,
               assignment.project_id,
               assignment.scope_kind,
               assignment.resource_namespace,
               assignment.created_at,
               assignment.updated_at,
               assignment.is_active_row,
               assignment.role_name,
               assignment.template_key,
               assignment.template_display_name
        FROM app_security.active_principal_role assignment
        LEFT JOIN event_manager.project project_row ON project_row.id = assignment.project_id
        WHERE assignment.principal_id = v_principal_id
          AND (assignment.scope_kind <> 'PROJECT' OR project_row.status = 'ACTIVE')
        ORDER BY assignment.role_name
    ) assignment_row;

    RETURN v_result;
END;
$function$;

CREATE OR REPLACE FUNCTION app_security.authorize_service_call(p_params json) RETURNS json
LANGUAGE plpgsql SECURITY DEFINER
SET search_path TO 'app_security', 'public'
AS $function$
DECLARE
    v_service_type text := NULLIF(btrim(p_params->>'service_type'), '');
    v_secured_item text := NULLIF(btrim(p_params->>'secured_item'), '');
    v_capability_name text := app_security.runtime_capability_name(
        COALESCE(NULLIF(btrim(p_params->>'secured_item'), ''), NULLIF(btrim(p_params->>'service_type'), ''))
    );
    v_console_id uuid := NULLIF(p_params->>'console_id', '')::uuid;
    v_project_id uuid := NULLIF(p_params->>'project_id', '')::uuid;
    v_customer_id uuid := NULLIF(p_params->>'customer_id_hint', '')::uuid;
    v_credential json := COALESCE(p_params->'credential', '{}'::json);
    v_principal json;
    v_principal_id uuid;
    v_client_id uuid;
    v_customer_principal_id uuid;
    v_authenticated boolean := false;
    v_authorized boolean := false;
    v_everyarrow_admin boolean := false;
BEGIN
    v_principal := app_security.resolve_principal(json_build_object(
        'principal_id', COALESCE(v_credential->>'principal_id', p_params->>'principal_id'),
        'auth_provider_id', v_credential->>'auth_provider_id',
        'email', v_credential->>'email',
        'key_hash', COALESCE(v_credential->>'key_hash', v_credential->>'hash')
    ));
    v_principal_id := NULLIF(v_principal->>'principal_id', '')::uuid;
    v_client_id := NULLIF(v_principal->>'client_id', '')::uuid;
    v_customer_id := COALESCE(v_customer_id, NULLIF(v_principal->>'customer_id', '')::uuid);
    v_customer_principal_id := NULLIF(v_principal->>'customer_principal_id', '')::uuid;
    v_authenticated := v_principal_id IS NOT NULL;

    IF v_customer_principal_id IS NULL AND v_customer_id IS NOT NULL THEN
        SELECT customer.principal_id INTO v_customer_principal_id
        FROM app_security.customer customer
        WHERE customer.id = v_customer_id AND customer.is_active_row
        LIMIT 1;
    END IF;

    IF v_authenticated THEN
        SELECT EXISTS (
            SELECT 1 FROM app_security.active_everyarrow_admin_assignment admin_assignment
            WHERE admin_assignment.principal_id = v_principal_id
        ) INTO v_everyarrow_admin;
    END IF;

    IF v_everyarrow_admin THEN
        v_authorized := true;
    ELSIF v_authenticated THEN
        SELECT EXISTS (
            SELECT 1
            FROM app_security.effective_principal_capability grant_row
            LEFT JOIN event_manager.project project_row
              ON project_row.id = grant_row.project_id
             AND project_row.customer_id = grant_row.customer_id
            WHERE grant_row.principal_id = v_principal_id
              AND (
                    (grant_row.scope_kind = 'PROJECT'
                     AND v_project_id IS NOT NULL
                     AND grant_row.project_id = v_project_id
                     AND (v_customer_id IS NULL OR grant_row.customer_id = v_customer_id)
                     AND project_row.status = 'ACTIVE')
                 OR (grant_row.scope_kind <> 'PROJECT'
                     AND (grant_row.scope_kind = 'PLATFORM'
                          OR v_console_id IS NULL
                          OR grant_row.console_id IS NULL
                          OR grant_row.console_id = v_console_id)
                     AND (grant_row.scope_kind IN ('PLATFORM', 'GLOBAL')
                          OR v_customer_id IS NULL
                          OR grant_row.customer_id IS NULL
                          OR grant_row.customer_id = v_customer_id))
                  )
              AND (
                    grant_row.capability_name = v_capability_name
                 OR grant_row.source_secured_item = v_secured_item
                 OR grant_row.capability_name = v_service_type
                 OR grant_row.capability_name = app_security.capability_namespace(v_capability_name) || '.*'
                 OR grant_row.capability_name = 'service.*'
                 OR grant_row.capability_name = 'service_call.*'
                  )
        ) INTO v_authorized;
    END IF;

    RETURN json_build_object(
        'authenticated', v_authenticated,
        'authorized', v_authorized,
        'value', v_authorized,
        'principal_id', v_principal_id,
        'client_id', v_client_id,
        'customer_id', v_customer_id,
        'customer_principal_id', v_customer_principal_id,
        'console_id', v_console_id,
        'project_id', v_project_id,
        'capability_name', v_capability_name,
        'everyarrow_admin', v_everyarrow_admin
    );
END;
$function$;

-- Issue #72: synchronize canonical perch_dev reflected functions.
-- Only the product-owned perch schema is packaged; ea_database change-capture functions are internal-only.

-- schema: perch
-- object_name: create_environment
-- source_database: perch_dev
-- identity_arguments: params json
-- object_type: function

CREATE OR REPLACE FUNCTION perch.create_environment(params json)
 RETURNS json
 LANGUAGE plpgsql
AS $function$
declare
    var_name varchar := trim(params->>'name');
begin

    if exists(select *
                from perch.environment e
                where lower(e.name) = lower(var_name)) then
        raise exception 'An environment with this name already exists.';
    end if;

    insert into perch.environment ("name") values (var_name);

    if found != true then
        raise exception 'Could not create environment.';
    else
        return '{"success": true}';
    end if;
end
$function$;

-- schema: perch
-- object_name: create_group_and_jobs
-- source_database: perch_dev
-- identity_arguments: params json
-- object_type: function

CREATE OR REPLACE FUNCTION perch.create_group_and_jobs(params json)
 RETURNS json
 LANGUAGE plpgsql
AS $function$
DECLARE
    -- Group fields
    var_group_name varchar := trim(params->>'group_name');
    var_application_name varchar := trim(params->>'application_name');
    var_system_name varchar := trim(params->>'system_name');
    var_description varchar := trim(params->>'description');
    var_environment varchar := trim(params->>'environment');
    var_enabled boolean := coalesce(cast(params->>'enabled' as boolean), false);
    var_created_at timestamp without time zone := localtimestamp;
    var_group_id uuid;
    var_customer_id uuid := cast(params->>'customer_id' as uuid);

    -- Job fields
    var_names text[] := ARRAY(SELECT json_array_elements_text(params->'job_names'));
    var_job_id uuid;
    job_list jsonb := '[]'::jsonb;
    var_name varchar;
BEGIN
    -- Check if group already exists
    IF EXISTS (
        SELECT 1
        FROM perch.instrument_unit iu
        WHERE iu.customer_id = var_customer_id
        AND iu.name = var_group_name
        AND lower(iu.type) = 'g'
    ) THEN
        RAISE EXCEPTION 'A group with this name already exists.';
    END IF;

    -- Insert group
    INSERT INTO perch.instrument_unit (
        customer_id, name, application_name, system_name, description,
        enabled, created_at, type, environment_id
    )
    VALUES (
        var_customer_id, var_group_name, var_application_name, var_system_name, var_description,
        var_enabled, var_created_at, 'g',
        (SELECT id
         FROM perch.environment e
         WHERE lower(e."name") = lower(var_environment))
    )
    RETURNING id INTO var_group_id;

    IF var_group_id IS NULL THEN
        RAISE EXCEPTION 'Could not create group.';
    END IF;

    -- Now create jobs under this group
    FOREACH var_name IN ARRAY var_names LOOP
        var_name := trim(var_name);

        -- Ensure no duplicate job name in same group
        IF EXISTS (
            SELECT 1
            FROM perch.instrument_unit iu
            WHERE iu.customer_id = var_customer_id
            AND iu.parent_id = var_group_id
            AND iu.name = var_name
            AND lower(iu.type) = 'j'
        ) THEN
            RAISE EXCEPTION 'A job with name "%" already exists in the group.', var_name;
        END IF;

        INSERT INTO perch.instrument_unit (
            customer_id, name, application_name, system_name, description,
            enabled, created_at, type, parent_id, environment_id
        )
        VALUES (
            var_customer_id, var_name, var_application_name, var_system_name, var_description,
            var_enabled, var_created_at, 'j', var_group_id,
            (SELECT id
             FROM perch.environment e
             WHERE lower(e."name") = lower(var_environment))
        )
        RETURNING id INTO var_job_id;

        IF var_job_id IS NULL THEN
            RAISE EXCEPTION 'Could not create job "%".', var_name;
        END IF;

        job_list := job_list || jsonb_build_object('name', var_name, 'job_id', var_job_id);
    END LOOP;

    RETURN json_build_object(
        'group_id', var_group_id,
        'jobs', job_list
    );
END
$function$;

-- schema: perch
-- object_name: delete_environment
-- source_database: perch_dev
-- identity_arguments: params json
-- object_type: function

CREATE OR REPLACE FUNCTION perch.delete_environment(params json)
 RETURNS json
 LANGUAGE plpgsql
AS $function$
declare
    affected_rows integer;
    var_id int := cast(params->>'id' as int);
begin

    with result as (delete from perch.environment e
                    where e.id = var_id
                      returning 1)
    select into affected_rows count(result.*)  from result;

--     checking if operation was successful or not
    if affected_rows != 1 then
        raise exception 'Could not delete environment.';
    else
        return '{"success": true}';
    end if;
end
$function$;

-- schema: perch
-- object_name: delete_job
-- source_database: perch_dev
-- identity_arguments: params json
-- object_type: function

CREATE OR REPLACE FUNCTION perch.delete_job(params json)
 RETURNS json
 LANGUAGE plpgsql
AS $function$
DECLARE
    affected_rows integer;
    job_id uuid := cast(params->>'job_id' as uuid);
    var_customer_id uuid := cast(params->>'customer_id' as uuid);
BEGIN
    -- Ensure the job exists and belongs to the customer
    IF NOT EXISTS (
        SELECT 1
        FROM perch.instrument_unit iu
        WHERE iu.id = job_id
        AND iu.customer_id = var_customer_id
        AND lower(iu.type) = 'j'
    ) THEN
        RAISE EXCEPTION 'Job does not exist.';
    END IF;

    -- Delete the job
    WITH result AS (
        DELETE FROM perch.instrument_unit iu
        WHERE iu.id = job_id
        RETURNING 1
    )
    SELECT INTO affected_rows count(result.*) FROM result;

    -- Check if the operation was successful or not
    IF affected_rows != 1 THEN
        RAISE EXCEPTION 'Could not delete job.';
    ELSE
        RETURN '{"success": true}';
    END IF;
END
$function$;

-- schema: perch
-- object_name: delete_task
-- source_database: perch_dev
-- identity_arguments: params json
-- object_type: function

CREATE OR REPLACE FUNCTION perch.delete_task(params json)
 RETURNS json
 LANGUAGE plpgsql
AS $function$
DECLARE
    affected_rows integer;
    task_id uuid := cast(params->>'task_id' as uuid);
    var_customer_id uuid := cast(params->>'customer_id' as uuid);
BEGIN
    -- Ensure the task exists and belongs to the customer
    IF NOT EXISTS (
        SELECT 1
        FROM perch.instrument_unit iu
        WHERE iu.id = task_id
        AND iu.customer_id = var_customer_id
        AND lower(iu.type) = 't'
    ) THEN
        RAISE EXCEPTION 'Task does not exist.';
    END IF;


    -- Delete the task
    WITH result AS (
        DELETE FROM perch.instrument_unit iu
        WHERE iu.id = task_id
        RETURNING 1
    )
    SELECT INTO affected_rows count(result.*) FROM result;

    -- Check if the operation was successful or not
    IF affected_rows != 1 THEN
        RAISE EXCEPTION 'Could not delete task.';
    ELSE
        RETURN '{"success": true}';
    END IF;
END
$function$;

-- schema: perch
-- object_name: get_instrument_units_last_executions
-- source_database: perch_dev
-- identity_arguments: params json
-- object_type: function

CREATE OR REPLACE FUNCTION perch.get_instrument_units_last_executions(params json)
 RETURNS json
 LANGUAGE plpgsql
AS $function$
DECLARE
    result_json jsonb;
       id_list UUID[];
begin
    SELECT ARRAY_AGG(elem::UUID)
      INTO id_list
      FROM json_array_elements_text(params->'ids') AS elem;

    -- Unified query with conditional group_id filtering
    SELECT jsonb_agg(
        jsonb_build_object(
            'ids', iu.id,
            'start_time', ie.start_time
        )
    )
    INTO result_json
    from perch.instrument_unit iu
    join perch.instrument_execution ie on ie.instrument_unit_id = iu.id
    where iu.id = any(id_list);

    IF result_json IS NULL THEN
        RETURN '[]';
    ELSE
        RETURN result_json;
    END IF;
END
$function$;

-- schema: perch
-- object_name: get_job_executions
-- source_database: perch_dev
-- identity_arguments: params json
-- object_type: function

CREATE OR REPLACE FUNCTION perch.get_job_executions(params json)
 RETURNS json
 LANGUAGE plpgsql
AS $function$
declare
    var_job_id uuid := cast(params->>'job_id' as uuid);
    result_json_string varchar;
begin
    select into
    result_json_string
    json_agg(sq1.*)
    from (select ie.id as "job_execution_id", ie.start_time, ie.runtime_env,
          ie.end_time, ie.exception, ie.custom_json_object, ie.parent_id
         from perch.instrument_execution ie
         where ie.instrument_unit_id = var_job_id) sq1;

    if result_json_string is null then
        return '[]';
    else
        return result_json_string;
    end if;
end
$function$;

-- schema: perch
-- object_name: get_rows_processed_in_group_execution
-- source_database: perch_dev
-- object_type: function

CREATE OR REPLACE FUNCTION perch.get_rows_processed_in_group_execution()
 RETURNS bigint
 LANGUAGE plpgsql
AS $function$
declare
    rows_processed bigint;
begin
     return rows_processed;
end
$function$;

-- schema: perch
-- object_name: get_rows_processed_in_job_execution
-- source_database: perch_dev
-- identity_arguments: params json
-- object_type: function

CREATE OR REPLACE FUNCTION perch.get_rows_processed_in_job_execution(params json)
 RETURNS bigint
 LANGUAGE plpgsql
AS $function$
declare
    var_customer_id uuid := (params->>'customer_id')::uuid;
    var_job_execution_id uuid := (params->>'job_execution_id')::uuid;
begin
    return (select (select coalesce(sum((iej.custom_json_object->'statistics'->>'Rows processed')::int), 0)
                    from perch.instrument_execution iej
                    where iej.id = var_job_execution_id
                    and iej.customer_id = var_customer_id)
                    +
                    (select coalesce(sum((iet.custom_json_object->'statistics'->>'Rows processed')::int), 0)
                    from perch.instrument_execution iet
                    where (iet.custom_json_object->>'jobExecutionId')::uuid = var_job_execution_id
                    and iej.customer_id = var_customer_id)
                );
end
$function$;

-- schema: perch
-- object_name: get_running_jobs
-- source_database: perch_dev
-- identity_arguments: params json
-- object_type: function

CREATE OR REPLACE FUNCTION perch.get_running_jobs(params json)
 RETURNS json
 LANGUAGE plpgsql
AS $function$
declare
    result_json_string varchar;
    var_environment varchar := trim(params->>'environment');
begin


    select into
    result_json_string
    json_agg(sq1.*)
    from (select iu.name, ie.start_time
        from perch.instrument_unit iu,
        perch.instrument_execution ie,
        perch.environment e
        where ie.instrument_unit_id = iu.id
        and iu.environment_id = e.id
        and ie.end_time is null
        and lower(e."name") = lower(var_environment)
        group by iu.name, ie.start_time
        order by ie.start_time) sq1;

    if result_json_string is null then
        return '[]';
    else
        return result_json_string;
    end if;
end
$function$;

-- schema: perch
-- object_name: get_task
-- source_database: perch_dev
-- identity_arguments: params json
-- object_type: function

CREATE OR REPLACE FUNCTION perch.get_task(params json)
 RETURNS json
 LANGUAGE plpgsql
AS $function$
DECLARE
    var_task_id uuid := cast(params->>'task_id' as uuid);
    var_customer_id uuid := cast(params->>'customer_id' as uuid);
    result_json_string varchar;
BEGIN

    SELECT INTO result_json_string
    json_build_object(
        'task_id', iu.id,
        'name', iu.name,
        'application_name', iu.application_name,
        'system_name', iu.system_name,
        'description', iu.description,
        'environment', e."name",
        'enabled', iu.enabled,
        'created_at', iu.created_at,
        'updated_at', iu.updated_at,
        'customer_id', iu.customer_id,
        'job_id', iu.parent_id
    )::varchar
    FROM perch.instrument_unit iu
    JOIN perch.environment e ON iu.environment_id = e.id
    WHERE iu.id = var_task_id
    AND iu.customer_id = var_customer_id
    AND lower(iu.type) = 't';

    IF result_json_string IS NULL THEN
        RAISE EXCEPTION 'No task found with specified id.';
    ELSE
        RETURN result_json_string;
    END IF;
END
$function$;

-- schema: perch
-- object_name: get_task_executions
-- source_database: perch_dev
-- identity_arguments: params json
-- object_type: function

CREATE OR REPLACE FUNCTION perch.get_task_executions(params json)
 RETURNS json
 LANGUAGE plpgsql
AS $function$
DECLARE
    var_task_id uuid := cast(params->>'task_id' AS uuid);
    var_can_view boolean;
    var_existing_task_id uuid;
    result_json_string varchar;
BEGIN

    -- Check if the user has permission to view the task and if the task exists
    SELECT INTO
        var_can_view, var_existing_task_id
        iu_task.id
    FROM
        perch.instrument_unit iu_task,
        perch.instrument_execution ie,
        perch.instrument_unit iu_job
    WHERE
        iu_task.parent_id = ie.id
        AND ie.instrument_unit_id = iu_job.id
        AND uiu.instrument_unit_id = iu_job.id
        AND LOWER(iu_job.type) = 'j'
        AND LOWER(iu_task.type) = 't'
        AND iu.customer_id = (params->>'customer_id')::uuid
        AND iu_task.id = var_task_id;

    -- Handle cases where the task does not exist or the user does not have permission
    IF var_existing_task_id IS NULL THEN
        RAISE EXCEPTION 'No task found with specified task id.';
    ELSIF var_can_view != true THEN
        RAISE EXCEPTION 'You do not have the permission to view executions of this task.';
    END IF;

    -- Retrieve the task execution details and convert them to JSON
    SELECT INTO
        result_json_string
        json_agg(sq1.*)
    FROM (
        SELECT
            ie.id AS "task_execution_id",
            ie.start_time,
            ie.runtime_env,
            ie.end_time,
            ie.exception,
            ie.custom_json_object
        FROM
            perch.instrument_execution ie
        WHERE
            ie.instrument_unit_id = var_task_id
    ) sq1;

    -- Return the JSON result
    IF result_json_string IS NULL THEN
        RETURN '[]';
    ELSE
        RETURN result_json_string;
    END IF;
END
$function$;

-- schema: perch
-- object_name: get_user_jobs
-- source_database: perch_dev
-- identity_arguments: params json
-- object_type: function

CREATE OR REPLACE FUNCTION perch.get_user_jobs(params json)
 RETURNS json
 LANGUAGE plpgsql
AS $function$
declare
    result_json_string varchar;
    inp_user_id uuid := cast(params->>'id' as uuid);
    var_environment varchar := trim(params->>'environment');
    requesting_user_id uuid;
begin
    requesting_user_id := public.get_user_id(params->>'auth_provider_id');

    select into result_json_string
    json_agg(sq.*)::varchar
    from (select uiu.instrument_unit_id as "job_id", iu.name as "name"
            from perch.instrument_unit iu,
              perch.environment e
            where iu.environment_id = e.id
            and lower(e."name") = lower(var_environment)
              and uiu.customer_id = inp_user_id) sq;

--     checking empty
    if result_json_string is null then
        return '[]';
    else
        return result_json_string;
    end if;
end
$function$;

-- schema: perch
-- object_name: import_executions
-- source_database: perch_dev
-- identity_arguments: params json
-- object_type: function

CREATE OR REPLACE FUNCTION perch.import_executions(params json)
 RETURNS json
 LANGUAGE plpgsql
AS $function$
declare
    var_executions json := cast(params->>'executions' as json);
    var_customer_id uuid;
    var_job json;
    var_job_execution json;
    var_task json;
    var_task_execution json;
    var_job_id uuid;
    var_job_execution_id uuid;
    var_task_id uuid;
begin

    var_customer_id := (params->>'customer_id')::uuid;

    for var_job in select * from json_array_elements(var_executions)
    loop
        select into
        var_job_id
        iu.id
        from perch.instrument_unit iu
        where iu.name = var_job->>'name'
        and iu.customer_id = var_customer_id;

        for var_job_execution in select * from json_array_elements(var_job->'executions')
        loop
            insert into perch.instrument_execution (instrument_unit_id, start_time, end_time, runtime_env,
                                                    exception, custom_json_object)
            values (var_job_id, cast(var_job_execution->>'start_time' as timestamp without time zone),
                   cast(var_job_execution->>'end_time' as timestamp without time zone),
                   var_job_execution->>'runtime_env', var_job_execution->>'exception',
                    var_job_execution->'custom_json_object')
            returning id into var_job_execution_id;

            for var_task in select * from json_array_elements(var_job_execution->'tasks')
            loop
                insert into perch.instrument_unit (customer_id, name, description, type, parent_id)
                values (var_customer_id, var_task->>'name', var_task->>'description', 't', var_job_execution_id)
                returning id into var_task_id;

                for var_task_execution in select * from json_array_elements(var_task->'executions')
                loop
                    insert into perch.instrument_execution (instrument_unit_id, start_time, end_time, runtime_env,
                                                    exception, custom_json_object)
                    values (var_task_id, cast(var_task_execution->>'start_time' as timestamp without time zone),
                           cast(var_task_execution->>'end_time' as timestamp without time zone),
                           var_task_execution->>'runtime_env', var_task_execution->>'exception',
                            var_task_execution->'custom_json_object');
                end loop;

            end loop;

        end loop;

    end loop;

    return '{"success": true}';
end
$function$;

-- schema: perch
-- object_name: merge_job_custom_json_object
-- source_database: perch_dev
-- identity_arguments: params json
-- object_type: function

CREATE OR REPLACE FUNCTION perch.merge_job_custom_json_object(params json)
 RETURNS json
 LANGUAGE plpgsql
AS $function$
DECLARE
    var_execution_id uuid := cast(params->>'execution_id' as uuid);
    var_custom_json_object jsonb := params->'custom_json_object';
BEGIN
    -- Check if the job execution exists
    IF NOT EXISTS (
        SELECT 1
        FROM perch.instrument_unit iu
        JOIN perch.instrument_execution ie ON ie.instrument_unit_id = iu.id
        WHERE ie.id = var_execution_id
        AND iu.type = 'j'
    ) THEN
        RAISE EXCEPTION 'No job execution found for the specified id %', var_execution_id;
    END IF;

    -- Update the custom_json_object
    UPDATE perch.instrument_execution
    SET custom_json_object = COALESCE(custom_json_object::jsonb, '{}'::jsonb) || var_custom_json_object
    WHERE id = var_execution_id;

    -- Return a JSON object indicating success
    RETURN '{"success": true}';
END;
$function$;

-- schema: perch
-- object_name: submit_job
-- source_database: perch_dev
-- identity_arguments: params json
-- object_type: function

CREATE OR REPLACE FUNCTION perch.submit_job(params json)
 RETURNS json
 LANGUAGE plpgsql
AS $function$
declare
    var_customer_id uuid;
    var_job_execution json;
    var_task json;
    var_task_execution json;
    var_job_id uuid;
    var_job_execution_id uuid;
    var_task_id uuid;
begin

    var_customer_id := (params->>'customer_id')::uuid;

    select into
    var_job_id
    iu.id
    from perch.instrument_unit iu
    where iu.name = params->>'name'
    and iu.customer_id = var_customer_id;

    if var_job_id is null then
        raise exception 'No job found with specified name.';
    end if;

    if params->'executions' is null then
        raise exception 'No executions provided for job %.', params->>'name';
    end if;

    for var_job_execution in select * from json_array_elements(params->'executions')
    loop
        insert into perch.instrument_execution (instrument_unit_id, start_time, end_time, runtime_env,
                                                exception, custom_json_object, customer_id)
        values (var_job_id, cast(var_job_execution->>'start_time' as timestamp without time zone),
               cast(var_job_execution->>'end_time' as timestamp without time zone),
               var_job_execution->>'runtime_env', var_job_execution->>'exception',
                var_job_execution->'custom_json_object', var_customer_id)
        returning id into var_job_execution_id;

        if var_job_execution->'tasks' is not null then
            for var_task in select * from json_array_elements(var_job_execution->'tasks')
            loop
                insert into perch.instrument_unit (customer_id, name, description, type, parent_id)
                values (var_customer_id, var_task->>'name', var_task->>'description', 't', var_job_execution_id)
                returning id into var_task_id;

                if var_task->'executions' is not null then
                    for var_task_execution in select * from json_array_elements(var_task->'executions')
                    loop
                        insert into perch.instrument_execution (instrument_unit_id, start_time, end_time, runtime_env,
                                                        exception, custom_json_object, customer_id)
                        values (var_task_id, cast(var_task_execution->>'start_time' as timestamp without time zone),
                               cast(var_task_execution->>'end_time' as timestamp without time zone),
                               var_task_execution->>'runtime_env', var_task_execution->>'exception',
                                var_task_execution->'custom_json_object', var_customer_id);
                    end loop;
                end if;

            end loop;
        end if;

    end loop;


    return '{"success": true}';
end
$function$;

-- schema: perch
-- object_name: update_environment
-- source_database: perch_dev
-- identity_arguments: params json
-- object_type: function

CREATE OR REPLACE FUNCTION perch.update_environment(params json)
 RETURNS json
 LANGUAGE plpgsql
AS $function$
declare
    var_id int := cast((params->>'id') as int);
    var_name varchar := trim(params->>'name');
begin
    if exists(select *
                from perch.environment e
                where e.id != var_id
                and lower(e.name) = lower(var_name)) then
        raise exception 'An environment with this name already exists.';
    end if;

    update perch.environment
    set "name" = var_name
    where id = var_id;

    if found != true then
        raise exception 'Could not update environment.';
    else
        return '{"success": true}';
    end if;
end
$function$;

-- schema: perch
-- object_name: update_instrument_execution_error
-- source_database: perch_dev
-- identity_arguments: params json
-- object_type: function

CREATE OR REPLACE FUNCTION perch.update_instrument_execution_error(params json)
 RETURNS json
 LANGUAGE plpgsql
AS $function$
DECLARE
    -- parse inputs
    v_execution_id uuid := (params->>'instrument_execution_id')::uuid;
    v_error        text := trim(params->>'error_message');
    v_now          timestamp without time zone := localtimestamp;
BEGIN
    -- input validation
    IF v_execution_id IS NULL THEN
        RAISE EXCEPTION 'Parameter "instrument_execution_id" is required and must be a valid UUID.';
    END IF;

    -- ensure the execution exists
    PERFORM 1
      FROM perch.instrument_execution
     WHERE id = v_execution_id;
    IF NOT FOUND THEN
        RAISE EXCEPTION 'Instrument execution with id % does not exist.', v_execution_id;
    END IF;

    -- perform the update
    UPDATE perch.instrument_execution
       SET exception = v_error
         , end_time  = COALESCE(end_time, v_now)
     WHERE id = v_execution_id;

    -- double-check update succeeded
    IF NOT FOUND THEN
        RAISE EXCEPTION 'Failed to update exception for instrument execution %.', v_execution_id;
    END IF;

    -- all done!
    RETURN json_build_object('success', true);
END;
$function$;

-- schema: perch
-- object_name: update_job
-- source_database: perch_dev
-- identity_arguments: params json
-- object_type: function

CREATE OR REPLACE FUNCTION perch.update_job(params json)
 RETURNS json
 LANGUAGE plpgsql
AS $function$
DECLARE
    var_job_id uuid := cast(params->>'job_id' as uuid);
    var_name varchar := trim(params->>'name');
    var_application_name varchar := trim(params->>'application_name');
    var_system_name varchar := trim(params->>'system_name');
    var_description varchar := trim(params->>'description');
    var_environment varchar := trim(params->>'environment');
    var_enabled boolean := cast(params->>'enabled' as boolean);
    var_updated_at timestamp without time zone := localtimestamp;
    var_customer_id uuid := cast(params->>'customer_id' as uuid);
    var_group_id uuid;
BEGIN
    -- Get the group_id of the existing job (it can be NULL if no group is assigned)
    SELECT parent_id INTO var_group_id
    FROM perch.instrument_unit
    WHERE id = var_job_id;

    -- Check if a job with the new name already exists, considering group context
    IF var_group_id IS NOT NULL THEN
        -- If job has a group, check if a job with the same name already exists within that group
        IF EXISTS (
            SELECT 1
            FROM perch.instrument_unit iu
            WHERE iu.id != var_job_id
            AND lower(iu.name) = lower(var_name)
            AND iu.customer_id = var_customer_id
            AND iu.parent_id = var_group_id
            AND lower(iu.type) = 'j'
        ) THEN
            RAISE EXCEPTION 'A job with this name already exists in the specified group.';
        END IF;
    ELSE
        -- If job does not have a group, check for duplicates without a group for the customer
        IF EXISTS (
            SELECT 1
            FROM perch.instrument_unit iu
            WHERE iu.id != var_job_id
            AND lower(iu.name) = lower(var_name)
            AND iu.customer_id = var_customer_id
            AND iu.parent_id IS NULL
            AND lower(iu.type) = 'j'
        ) THEN
            RAISE EXCEPTION 'A job with this name already exists without a group for the customer.';
        END IF;
    END IF;

    -- Update the job details
    UPDATE perch.instrument_unit
    SET
        name = var_name,
        application_name = var_application_name,
        system_name = var_system_name,
        description = var_description,
        environment_id = (SELECT id FROM perch.environment e WHERE lower(e."name") = lower(var_environment)),
        enabled = var_enabled,
        updated_at = var_updated_at
    WHERE id = var_job_id;

    IF NOT FOUND THEN
        RAISE EXCEPTION 'Could not update job.';
    ELSE
        RETURN '{"success": true}';
    END IF;
END
$function$;

-- schema: perch
-- object_name: update_task
-- source_database: perch_dev
-- identity_arguments: params json
-- object_type: function

CREATE OR REPLACE FUNCTION perch.update_task(params json)
 RETURNS json
 LANGUAGE plpgsql
AS $function$
DECLARE
    var_task_id uuid := cast(params->>'task_id' as uuid);
    var_name varchar := trim(params->>'name');
    var_application_name varchar := trim(params->>'application_name');
    var_system_name varchar := trim(params->>'system_name');
    var_description varchar := trim(params->>'description');
    var_environment varchar := trim(params->>'environment');
    var_enabled boolean := cast(params->>'enabled' as boolean);
    var_updated_at timestamp without time zone := localtimestamp;
    var_customer_id uuid := cast(params->>'customer_id' as uuid);
    var_job_id uuid;
BEGIN

    -- Retrieve the job_id (parent_id) of the existing task (it may be NULL if no job is assigned)
    SELECT parent_id INTO var_job_id
    FROM perch.instrument_unit
    WHERE id = var_task_id;

    -- Check if a task with the new name already exists, considering job context
    IF var_job_id IS NOT NULL THEN
        -- If the task has a job, check if a task with the same name already exists within that job
        IF EXISTS (
            SELECT 1
            FROM perch.instrument_unit iu
            WHERE iu.id != var_task_id
            AND lower(iu.name) = lower(var_name)
            AND iu.customer_id = var_customer_id
            AND iu.parent_id = var_job_id
            AND lower(iu.type) = 't'
        ) THEN
            RAISE EXCEPTION 'A task with this name already exists in the specified job.';
        END IF;
    ELSE
        -- If task does not have a job, check for duplicates without a job for the customer
        IF EXISTS (
            SELECT 1
            FROM perch.instrument_unit iu
            WHERE iu.id != var_task_id
            AND lower(iu.name) = lower(var_name)
            AND iu.customer_id = var_customer_id
            AND iu.parent_id IS NULL
            AND lower(iu.type) = 't'
        ) THEN
            RAISE EXCEPTION 'A task with this name already exists without a job for the customer.';
        END IF;
    END IF;

    -- Update the task details
    UPDATE perch.instrument_unit
    SET
        name = var_name,
        application_name = var_application_name,
        system_name = var_system_name,
        description = var_description,
        environment_id = (SELECT id FROM perch.environment e WHERE lower(e."name") = lower(var_environment)),
        enabled = var_enabled,
        updated_at = var_updated_at
    WHERE id = var_task_id;

    IF NOT FOUND THEN
        RAISE EXCEPTION 'Could not update task.';
    ELSE
        RETURN '{"success": true}';
    END IF;
END
$function$;
