--
-- PostgreSQL database dump
--

\restrict V1lkx2zyGI7WEfXZtTsmgve80PomqAjYrIXmfGmLtDpBQMewwTIUb7JNzaarIlj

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
-- Name: app_security; Type: SCHEMA; Schema: -; Owner: -
--

CREATE SCHEMA app_security;


--
-- Name: connector; Type: SCHEMA; Schema: -; Owner: -
--

CREATE SCHEMA connector;


--
-- Name: console; Type: SCHEMA; Schema: -; Owner: -
--

CREATE SCHEMA console;


--
-- Name: event_manager; Type: SCHEMA; Schema: -; Owner: -
--

CREATE SCHEMA event_manager;


--
-- Name: perch; Type: SCHEMA; Schema: -; Owner: -
--

CREATE SCHEMA perch;


--
-- Name: pipeline; Type: SCHEMA; Schema: -; Owner: -
--

CREATE SCHEMA pipeline;


--
-- Name: public; Type: SCHEMA; Schema: -; Owner: -
--

CREATE SCHEMA IF NOT EXISTS public;


--
-- Name: SCHEMA public; Type: COMMENT; Schema: -; Owner: -
--

COMMENT ON SCHEMA public IS 'standard public schema';


--
-- Name: role_scope; Type: TYPE; Schema: public; Owner: -
--

CREATE TYPE public.role_scope AS ENUM (
    'GLOBAL',
    'APPLICATION',
    'CLIENT'
);


SET default_tablespace = '';

SET default_table_access_method = heap;

--
-- Name: customer; Type: TABLE; Schema: app_security; Owner: -
--

CREATE TABLE app_security.customer (
    id uuid NOT NULL,
    client_id uuid,
    customer_name character varying(50),
    email character varying(50),
    company_name character varying(128),
    contact_number character varying(50),
    created_at timestamp with time zone,
    updated_at timestamp with time zone,
    is_active_row boolean,
    has_onboarded boolean,
    principal_id uuid NOT NULL
);


--
-- Name: principal; Type: TABLE; Schema: app_security; Owner: -
--

CREATE TABLE app_security.principal (
    id uuid NOT NULL,
    principal_type text,
    display_name character varying(50),
    home_customer_id uuid,
    email character varying(50),
    auth_provider text,
    auth_provider_subject character varying(128),
    job_title character varying(64),
    created_at timestamp with time zone,
    updated_at timestamp with time zone,
    is_active_row boolean,
    is_human boolean,
    is_internal boolean,
    source_reference text
);


--
-- Name: active_principal; Type: VIEW; Schema: app_security; Owner: -
--

CREATE VIEW app_security.active_principal AS
 SELECT principal.id AS principal_id,
    principal.principal_type,
    principal.display_name,
    principal.home_customer_id AS customer_id,
    customer.principal_id AS customer_principal_id,
    customer.client_id,
    principal.email,
    principal.auth_provider,
    principal.auth_provider_subject,
    principal.job_title,
    principal.created_at,
    principal.updated_at,
    principal.is_active_row,
    principal.is_human,
    principal.is_internal
   FROM (app_security.principal principal
     LEFT JOIN app_security.customer customer ON ((customer.id = principal.home_customer_id)))
  WHERE principal.is_active_row;


--
-- Name: principal_credential; Type: TABLE; Schema: app_security; Owner: -
--

CREATE TABLE app_security.principal_credential (
    id uuid NOT NULL,
    principal_id uuid,
    credential_type text,
    credential_provider text,
    credential_subject text,
    name character varying(50),
    key_prefix text,
    key_hash character varying,
    customer_id uuid,
    created_at timestamp with time zone,
    updated_at timestamp with time zone,
    created_by_id uuid,
    last_updated_by_id uuid,
    is_active_row boolean,
    source_reference text,
    expires_at timestamp with time zone
);


--
-- Name: active_api_key_principal; Type: VIEW; Schema: app_security; Owner: -
--

CREATE VIEW app_security.active_api_key_principal AS
 SELECT credential.id,
    credential.principal_id,
    credential.credential_type,
    credential.credential_provider,
    credential.credential_subject,
    credential.name,
    credential.key_prefix,
    credential.key_hash,
    credential.customer_id,
    principal.customer_id AS principal_customer_id,
    COALESCE(credential.customer_id, principal.customer_id) AS effective_customer_id,
    principal.customer_principal_id,
    principal.client_id,
    credential.created_at,
    credential.updated_at,
    credential.created_by_id,
    credential.last_updated_by_id,
    credential.is_active_row,
    principal.principal_type,
    principal.display_name,
    principal.email,
    principal.auth_provider,
    principal.auth_provider_subject,
    principal.is_human,
    principal.is_internal,
    credential.expires_at
   FROM (app_security.principal_credential credential
     JOIN app_security.active_principal principal ON ((principal.principal_id = credential.principal_id)))
  WHERE ((credential.credential_type = 'api_key'::text) AND credential.is_active_row AND ((credential.expires_at IS NULL) OR (credential.expires_at > now())));


--
-- Name: role; Type: TABLE; Schema: app_security; Owner: -
--

CREATE TABLE app_security.role (
    id uuid NOT NULL,
    console_id uuid,
    role_name character varying(50),
    role_description character varying(250),
    created_at timestamp with time zone,
    updated_at timestamp with time zone,
    created_by_id uuid,
    last_updated_by_id uuid,
    is_active_row boolean,
    scope text,
    customer_id uuid,
    role_template_id uuid,
    is_system_role boolean,
    is_assignable_in_ux boolean,
    is_mutable_in_ux boolean,
    role_origin text,
    client_role_id uuid,
    built_in_role_key text
);


--
-- Name: role_template; Type: TABLE; Schema: app_security; Owner: -
--

CREATE TABLE app_security.role_template (
    id uuid DEFAULT gen_random_uuid() NOT NULL,
    template_key text NOT NULL,
    display_name text NOT NULL,
    default_role_name text NOT NULL,
    scope text NOT NULL,
    description text,
    system_managed boolean DEFAULT false NOT NULL,
    ux_visible boolean DEFAULT true NOT NULL,
    assignable_in_ux boolean DEFAULT true NOT NULL,
    mutable_in_ux boolean DEFAULT true NOT NULL,
    max_active_assignments integer,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    is_active_row boolean DEFAULT true NOT NULL
);


--
-- Name: active_role; Type: VIEW; Schema: app_security; Owner: -
--

CREATE VIEW app_security.active_role AS
 SELECT role_row.id AS role_id,
    role_row.console_id,
    role_row.role_name,
    role_row.role_description,
    role_row.created_at,
    role_row.updated_at,
    role_row.created_by_id,
    role_row.last_updated_by_id,
    role_row.is_active_row,
    role_row.scope,
    role_row.customer_id,
    role_row.role_template_id,
    role_row.is_system_role,
    role_row.is_assignable_in_ux,
    role_row.is_mutable_in_ux,
    role_row.role_origin,
    role_row.client_role_id,
    role_row.built_in_role_key,
    role_template.template_key,
    role_template.display_name AS template_display_name,
    role_template.default_role_name,
    role_template.scope AS template_scope,
    role_template.description AS template_description,
    role_template.system_managed AS template_system_managed,
    role_template.ux_visible AS template_ux_visible,
    role_template.assignable_in_ux AS template_assignable_in_ux,
    role_template.mutable_in_ux AS template_mutable_in_ux,
    role_template.max_active_assignments AS template_max_active_assignments
   FROM (app_security.role role_row
     LEFT JOIN app_security.role_template role_template ON (((role_template.id = role_row.role_template_id) AND role_template.is_active_row)))
  WHERE role_row.is_active_row;


--
-- Name: principal_role_assignment; Type: TABLE; Schema: app_security; Owner: -
--

CREATE TABLE app_security.principal_role_assignment (
    id uuid NOT NULL,
    principal_id uuid,
    role_id uuid,
    customer_id uuid,
    console_id uuid,
    project_id uuid,
    scope_kind text,
    resource_namespace text,
    created_at timestamp with time zone,
    updated_at timestamp with time zone,
    created_by_id uuid,
    last_updated_by_id uuid,
    is_active_row boolean,
    source_reference text,
    CONSTRAINT principal_role_assignment_scope_check CHECK (((scope_kind = 'PROJECT'::text) AND (project_id IS NOT NULL) AND (customer_id IS NOT NULL) AND (console_id IS NULL) AND (resource_namespace IS NULL)) OR ((scope_kind = 'CONSOLE'::text) AND (project_id IS NULL) AND (customer_id IS NOT NULL) AND (console_id IS NOT NULL)) OR ((scope_kind = 'CUSTOMER'::text) AND (project_id IS NULL) AND (customer_id IS NOT NULL) AND (console_id IS NULL)) OR (((scope_kind IS NULL) OR (scope_kind <> ALL (ARRAY['PROJECT'::text, 'CONSOLE'::text, 'CUSTOMER'::text]))) AND (project_id IS NULL)))
);


--
-- Name: active_principal_role; Type: VIEW; Schema: app_security; Owner: -
--

CREATE VIEW app_security.active_principal_role AS
 SELECT assignment.id AS assignment_id,
    assignment.principal_id,
    assignment.role_id,
    COALESCE(assignment.customer_id, role_row.customer_id) AS customer_id,
    assignment.customer_id AS assignment_customer_id,
    role_row.customer_id AS role_customer_id,
    assignment.console_id,
    role_row.console_id AS role_console_id,
    assignment.scope_kind,
    assignment.resource_namespace,
    assignment.created_at,
    assignment.updated_at,
    assignment.created_by_id,
    assignment.last_updated_by_id,
    assignment.is_active_row,
    assignment.source_reference,
    role_row.role_name,
    role_row.role_description,
    role_row.scope AS role_scope,
    role_row.role_template_id,
    role_row.is_system_role,
    role_row.is_assignable_in_ux,
    role_row.is_mutable_in_ux,
    role_row.role_origin,
    role_row.client_role_id,
    role_row.built_in_role_key,
    role_row.template_key,
    role_row.template_display_name,
    role_row.template_scope,
    role_row.template_system_managed,
    role_row.template_ux_visible,
    role_row.template_assignable_in_ux,
    role_row.template_mutable_in_ux,
    role_row.template_max_active_assignments,
    assignment.project_id
   FROM (app_security.principal_role_assignment assignment
     JOIN app_security.active_role role_row ON ((role_row.role_id = assignment.role_id)))
  WHERE assignment.is_active_row;


--
-- Name: active_everyarrow_admin_assignment; Type: VIEW; Schema: app_security; Owner: -
--

CREATE VIEW app_security.active_everyarrow_admin_assignment AS
 SELECT principal_role.assignment_id,
    principal_role.principal_id,
    principal.email,
    principal.auth_provider,
    principal.auth_provider_subject,
    principal.customer_id AS principal_customer_id,
    principal_role.customer_id,
    principal_role.role_id,
    principal_role.console_id,
    principal_role.template_key
   FROM (app_security.active_principal_role principal_role
     JOIN app_security.active_principal principal ON ((principal.principal_id = principal_role.principal_id)))
  WHERE (principal_role.template_key = 'EVERYARROW_ADMIN'::text);


--
-- Name: principal_identity; Type: TABLE; Schema: app_security; Owner: -
--

CREATE TABLE app_security.principal_identity (
    id uuid NOT NULL,
    principal_id uuid,
    identity_type text,
    provider text,
    provider_subject character varying(128),
    email character varying(50),
    username text,
    created_at timestamp with time zone,
    updated_at timestamp with time zone,
    is_active_row boolean,
    source_reference text
);


--
-- Name: active_principal_identity; Type: VIEW; Schema: app_security; Owner: -
--

CREATE VIEW app_security.active_principal_identity AS
 SELECT principal.principal_id,
    principal.principal_type,
    principal.display_name,
    principal.customer_id,
    principal.customer_principal_id,
    principal.client_id,
    principal.email,
    principal.auth_provider,
    principal.auth_provider_subject,
    principal.job_title,
    principal.created_at,
    principal.updated_at,
    principal.is_active_row,
    principal.is_human,
    principal.is_internal,
    identity.id AS identity_id,
    identity.identity_type,
    identity.provider,
    identity.provider_subject,
    identity.email AS identity_email,
    identity.username AS identity_username
   FROM (app_security.active_principal principal
     JOIN app_security.principal_identity identity ON (((identity.principal_id = principal.principal_id) AND identity.is_active_row)));


--
-- Name: capability; Type: TABLE; Schema: app_security; Owner: -
--

CREATE TABLE app_security.capability (
    id uuid NOT NULL,
    console_id uuid,
    capability_name text,
    capability_namespace text,
    source_secured_object_type_name character varying(255),
    source_secured_item character varying(255),
    scope text,
    description text,
    created_at timestamp with time zone,
    updated_at timestamp with time zone,
    created_by_id uuid,
    last_updated_by_id uuid,
    is_active_row boolean,
    source_secured_object_type_id uuid
);


--
-- Name: client; Type: TABLE; Schema: app_security; Owner: -
--

CREATE TABLE app_security.client (
    id uuid NOT NULL,
    client_name character varying(50),
    email character varying(50),
    company_name character varying(128),
    contact_number character varying(50),
    has_onboarded boolean,
    created_at timestamp with time zone,
    updated_at timestamp with time zone,
    is_active_row boolean
);


--
-- Name: role_capability_mapping; Type: TABLE; Schema: app_security; Owner: -
--

CREATE TABLE app_security.role_capability_mapping (
    id uuid NOT NULL,
    role_id uuid,
    customer_id uuid,
    console_id uuid,
    capability_id uuid,
    source_secured_item character varying(255),
    source_secured_object_type_id uuid,
    created_at timestamp with time zone,
    updated_at timestamp with time zone,
    created_by_id uuid,
    last_updated_by_id uuid,
    is_active_row boolean
);


--
-- Name: effective_principal_capability; Type: VIEW; Schema: app_security; Owner: -
--

CREATE VIEW app_security.effective_principal_capability AS
 SELECT principal_role.assignment_id,
    principal_role.principal_id,
    principal_role.role_id,
    principal_role.customer_id,
    principal_role.console_id,
    principal_role.scope_kind,
    principal_role.resource_namespace,
    principal_role.role_name,
    principal_role.template_key,
    role_capability.id AS role_capability_mapping_id,
    role_capability.customer_id AS capability_customer_id,
    role_capability.console_id AS capability_console_id,
    role_capability.source_secured_item AS mapping_source_secured_item,
    capability.id AS capability_id,
    capability.capability_name,
    capability.capability_namespace,
    capability.source_secured_object_type_name,
    COALESCE(capability.source_secured_item, role_capability.source_secured_item) AS source_secured_item,
    capability.scope AS capability_scope,
    capability.description AS capability_description,
    principal_role.project_id
   FROM ((app_security.active_principal_role principal_role
     JOIN app_security.role_capability_mapping role_capability ON (((role_capability.role_id = principal_role.role_id) AND role_capability.is_active_row)))
     JOIN app_security.capability capability ON (((capability.id = role_capability.capability_id) AND capability.is_active_row)));


--
-- Name: customer_server; Type: TABLE; Schema: connector; Owner: -
--

CREATE TABLE connector.customer_server (
    id integer NOT NULL,
    created_at timestamp without time zone,
    updated_at timestamp without time zone,
    customer_id uuid,
    connection_properties jsonb,
    verified_database_identity jsonb,
    supported_server_id integer,
    name character varying
);


--
-- Name: server_strategies; Type: TABLE; Schema: connector; Owner: -
--

CREATE TABLE connector.server_strategies (
    id integer NOT NULL,
    supported_server_id integer,
    name character varying,
    path character varying,
    type text,
    is_default boolean
);


--
-- Name: supported_server_properties; Type: TABLE; Schema: connector; Owner: -
--

CREATE TABLE connector.supported_server_properties (
    id integer NOT NULL,
    supported_server_id integer,
    property_key character varying,
    display_name character varying,
    default_value character varying,
    is_required boolean,
    order_id integer,
    is_protected boolean
);


--
-- Name: supported_servers; Type: TABLE; Schema: connector; Owner: -
--

CREATE TABLE connector.supported_servers (
    id integer NOT NULL,
    name character varying,
    icon character varying,
    type text,
    show_in_console boolean,
    is_ready boolean,
    is_review_required boolean,
    is_source boolean,
    is_target boolean
);


--
-- Name: code_template; Type: TABLE; Schema: console; Owner: -
--

CREATE TABLE console.code_template (
    id integer NOT NULL,
    name character varying,
    code character varying,
    created_by_id uuid,
    created_date timestamp without time zone,
    last_updated_by_id uuid,
    last_updated_date timestamp without time zone,
    required_fields text[]
);


--
-- Name: console; Type: TABLE; Schema: console; Owner: -
--

CREATE TABLE console.console (
    id uuid NOT NULL,
    application_key character varying(255),
    console_key character varying(255),
    console_name character varying(255),
    slug character varying(255),
    base_path character varying(512),
    default_route_path character varying(512),
    layout_config jsonb,
    is_default boolean,
    created_at timestamp with time zone,
    updated_at timestamp with time zone,
    is_active_row boolean
);


--
-- Name: console_route; Type: TABLE; Schema: console; Owner: -
--

CREATE TABLE console.console_route (
    id uuid NOT NULL,
    console_id uuid,
    route_key character varying(255),
    route_path character varying(512),
    component_key character varying(255),
    page_title character varying(255),
    capability_key character varying(255),
    is_default boolean,
    metadata jsonb,
    created_at timestamp with time zone,
    updated_at timestamp with time zone,
    is_active_row boolean
);


--
-- Name: console_user; Type: TABLE; Schema: console; Owner: -
--

CREATE TABLE console.console_user (
    id integer NOT NULL,
    user_id character varying,
    console_id integer,
    created_date timestamp without time zone,
    cmd jsonb,
    last_update_date timestamp without time zone,
    last_visited_url character varying
);


--
-- Name: console_zone; Type: TABLE; Schema: console; Owner: -
--

CREATE TABLE console.console_zone (
    id uuid NOT NULL,
    console_id uuid,
    zone_key character varying(255),
    zone_kind character varying(32),
    zone_name character varying(255),
    display_order integer,
    is_required boolean,
    created_at timestamp with time zone,
    updated_at timestamp with time zone,
    is_active_row boolean
);


--
-- Name: ea_application; Type: TABLE; Schema: console; Owner: -
--

CREATE TABLE console.ea_application (
    id uuid NOT NULL,
    application_key character varying(255),
    display_name character varying(255),
    description text,
    default_console_key character varying(255),
    created_at timestamp with time zone,
    updated_at timestamp with time zone,
    is_active_row boolean
);


--
-- Name: wizard; Type: TABLE; Schema: console; Owner: -
--

CREATE TABLE console.wizard (
    id integer NOT NULL,
    config json,
    created_by_id uuid,
    created_date timestamp without time zone,
    last_updated_by_id uuid,
    last_updated_date timestamp without time zone,
    template_id integer
);


--
-- Name: zone_item; Type: TABLE; Schema: console; Owner: -
--

CREATE TABLE console.zone_item (
    id uuid NOT NULL,
    console_zone_id uuid,
    parent_zone_item_id uuid,
    route_id uuid,
    zone_item_key character varying(255),
    item_kind character varying(32),
    display_name character varying(255),
    description text,
    capability_key character varying(255),
    icon_key character varying(255),
    component_key character varying(255),
    template_type integer,
    signal_key character varying(255),
    align character varying(16),
    display_order integer,
    is_auth_protected boolean,
    onboarding_required boolean,
    layout_override jsonb,
    metadata jsonb,
    created_at timestamp with time zone,
    updated_at timestamp with time zone,
    is_active_row boolean
);


--
-- Name: zone_item_capability_requirement; Type: TABLE; Schema: console; Owner: -
--

CREATE TABLE console.zone_item_capability_requirement (
    id uuid NOT NULL,
    zone_item_id uuid,
    capability_key character varying(255),
    requirement_kind character varying(32),
    authorization_effect character varying(32),
    is_required boolean,
    metadata jsonb,
    created_at timestamp with time zone,
    updated_at timestamp with time zone,
    is_active_row boolean
);


--
-- Name: everyarrow_reset_log_id_seq; Type: SEQUENCE; Schema: event_manager; Owner: -
--

CREATE SEQUENCE event_manager.everyarrow_reset_log_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: model; Type: TABLE; Schema: event_manager; Owner: -
--

CREATE TABLE event_manager.model (
    id uuid DEFAULT gen_random_uuid() NOT NULL,
    customer_id uuid,
    customer_server_id integer,
    name text NOT NULL,
    description text,
    dialect text,
    validation_status text,
    validation_error text,
    validated_at timestamp with time zone,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    is_active_row boolean DEFAULT true NOT NULL
);


--
-- Name: model_version; Type: TABLE; Schema: event_manager; Owner: -
--

CREATE TABLE event_manager.model_version (
    id uuid DEFAULT gen_random_uuid() NOT NULL,
    model_id uuid NOT NULL,
    version_number integer NOT NULL,
    ddl_text text,
    field_metadata jsonb,
    model_definition jsonb,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    is_active_row boolean DEFAULT true NOT NULL
);


--
-- Name: mvp_population_log_id_seq; Type: SEQUENCE; Schema: event_manager; Owner: -
--

CREATE SEQUENCE event_manager.mvp_population_log_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: project; Type: TABLE; Schema: event_manager; Owner: -
--

CREATE TABLE event_manager.project (
    id uuid DEFAULT gen_random_uuid() NOT NULL,
    customer_id uuid NOT NULL,
    name text NOT NULL,
    description text,
    status text DEFAULT 'ACTIVE'::text NOT NULL,
    is_default boolean DEFAULT false NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    archived_at timestamp with time zone,
    archived_by_principal_id uuid,
    CONSTRAINT project_status_check CHECK ((status = ANY (ARRAY['ACTIVE'::text, 'ARCHIVED'::text])))
);


--
-- Name: foundry_project_profile; Type: TABLE; Schema: event_manager; Owner: -
--

CREATE TABLE event_manager.foundry_project_profile (
    surface_id uuid DEFAULT gen_random_uuid() NOT NULL,
    name text NOT NULL,
    project_id uuid NOT NULL,
    customer_server_id integer NOT NULL,
    schema_name text,
    selected_tables jsonb DEFAULT '[]'::jsonb NOT NULL,
    table_functions jsonb DEFAULT '{}'::jsonb NOT NULL,
    generation_status text DEFAULT 'created'::text NOT NULL,
    generation_status_detail text,
    model_id uuid,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL
);


--
-- Name: project_connection; Type: TABLE; Schema: event_manager; Owner: -
--

CREATE TABLE event_manager.project_connection (
    id uuid DEFAULT gen_random_uuid() NOT NULL,
    project_id uuid NOT NULL,
    customer_server_id integer NOT NULL,
    status text DEFAULT 'ACTIVE'::text NOT NULL,
    provenance text DEFAULT 'REUSED'::text NOT NULL,
    source_customer_server_id integer,
    associated_by_principal_id uuid,
    dissociated_by_principal_id uuid,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    dissociated_at timestamp with time zone,
    CONSTRAINT project_connection_status_check CHECK ((status = ANY (ARRAY['ACTIVE'::text, 'REMOVED'::text]))),
    CONSTRAINT project_connection_provenance_check CHECK ((provenance = ANY (ARRAY['REUSED'::text, 'COPIED'::text])))
);


--
-- Name: project_order_source; Type: TABLE; Schema: event_manager; Owner: -
--

CREATE TABLE event_manager.project_order_source (
    submission_id uuid NOT NULL,
    project_id uuid NOT NULL,
    customer_id uuid NOT NULL,
    package_sha256 text NOT NULL,
    pipeline_definitions jsonb DEFAULT '[]'::jsonb NOT NULL,
    deployment_selection jsonb DEFAULT '{}'::jsonb NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    CONSTRAINT project_order_source_package_sha256_check CHECK ((package_sha256 ~ '^[0-9a-f]{64}$'::text))
);


--
-- Name: project_artifact; Type: TABLE; Schema: event_manager; Owner: -
--

CREATE TABLE event_manager.project_artifact (
    surface_id uuid,
    id uuid DEFAULT gen_random_uuid() NOT NULL,
    project_id uuid NOT NULL,
    artifact_type text NOT NULL,
    version_number integer NOT NULL,
    content_sha256 text NOT NULL,
    lifecycle_state text DEFAULT 'GENERATED'::text NOT NULL,
    producer text DEFAULT 'foundry-plugin'::text NOT NULL,
    provenance text DEFAULT 'GENERATED'::text NOT NULL,
    metadata jsonb DEFAULT '{}'::jsonb NOT NULL,
    storage_reference text,
    content jsonb,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    CONSTRAINT project_artifact_version_number_check CHECK ((version_number > 0)),
    CONSTRAINT project_artifact_content_sha256_check CHECK ((content_sha256 ~ '^[0-9a-f]{64}$'::text)),
    CONSTRAINT project_artifact_lifecycle_state_check CHECK ((lifecycle_state = ANY (ARRAY['GENERATED'::text, 'PUBLISHED'::text, 'RETIRED'::text, 'FAILED'::text]))),
    CONSTRAINT project_artifact_content_location_check CHECK (((content IS NOT NULL) OR (storage_reference IS NOT NULL)))
);


--
-- Name: project_endpoint; Type: TABLE; Schema: event_manager; Owner: -
--

CREATE TABLE event_manager.project_endpoint (
    surface_id uuid,
    id uuid DEFAULT gen_random_uuid() NOT NULL,
    project_id uuid NOT NULL,
    service_type text,
    http_method text,
    route_path text,
    db_function text,
    schema_name text,
    description text,
    created_at timestamp with time zone DEFAULT now()
);


--
-- Name: registry_functions; Type: TABLE; Schema: event_manager; Owner: -
--

CREATE TABLE event_manager.registry_functions (
    service_type text NOT NULL,
    database_name text NOT NULL,
    schema_name text NOT NULL,
    table_name text NOT NULL,
    function_name text NOT NULL,
    function_type text NOT NULL,
    selector text,
    selector_columns jsonb DEFAULT '[]'::jsonb NOT NULL,
    json_type text DEFAULT 'json'::text NOT NULL,
    http_method text,
    route_path text,
    annotations jsonb,
    description text,
    source text NOT NULL,
    is_active boolean DEFAULT true NOT NULL,
    function_exists boolean DEFAULT false NOT NULL,
    last_discovered_at timestamp with time zone,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    deactivated_at timestamp with time zone,
    registry_entry_kind text DEFAULT 'db_function'::text NOT NULL,
    handler_class text,
    target_method_name text,
    category text,
    plugin_id text,
    surface_id text,
    missing_from_surface boolean DEFAULT false NOT NULL,
    last_seen_at timestamp with time zone,
    metadata_hash text
);


--
-- Name: registry_command_projection; Type: VIEW; Schema: event_manager; Owner: -
--

CREATE VIEW event_manager.registry_command_projection AS
 WITH base AS (
         SELECT rf.service_type,
            rf.database_name,
            rf.schema_name,
            rf.table_name,
            rf.function_name,
            rf.function_type,
            rf.selector,
            rf.selector_columns,
            rf.json_type,
            rf.http_method,
            rf.route_path,
            rf.annotations,
            rf.description,
            rf.source,
            rf.is_active,
            rf.function_exists,
            rf.last_discovered_at,
            rf.updated_at,
            rf.created_at,
            rf.deactivated_at,
                CASE rf.schema_name
                    WHEN 'pipeline'::text THEN 'dittoe'::text
                    WHEN 'app_security'::text THEN 'security'::text
                    WHEN 'event_manager'::text THEN 'event-manager'::text
                    ELSE replace(rf.schema_name, '_'::text, '-'::text)
                END AS category,
            replace(rf.table_name, '_'::text, '-'::text) AS resource_path,
                CASE
                    WHEN (rf.function_type = 'insert'::text) THEN 'create'::text
                    WHEN (rf.function_type = 'select_one'::text) THEN 'get'::text
                    WHEN (rf.function_type = ANY (ARRAY['select_by_fk'::text, 'select_by_index_column'::text])) THEN 'find'::text
                    WHEN (rf.function_type = 'update'::text) THEN 'update'::text
                    WHEN (rf.function_type = 'delete'::text) THEN 'delete'::text
                    ELSE NULL::text
                END AS operation,
                CASE
                    WHEN (NULLIF(btrim(rf.selector), ''::text) IS NOT NULL) THEN rf.selector
                    WHEN (jsonb_array_length(COALESCE(rf.selector_columns, '[]'::jsonb)) = 1) THEN (rf.selector_columns ->> 0)
                    WHEN ((rf.function_type = ANY (ARRAY['select_by_fk'::text, 'select_by_index_column'::text])) AND (rf.function_name ~~ (rf.table_name || '_select_by_%'::text))) THEN substr(rf.function_name, (length((rf.table_name || '_select_by_'::text)) + 1))
                    ELSE NULL::text
                END AS lookup_key
           FROM event_manager.registry_functions rf
          WHERE (rf.database_name <> 'marketing'::text)
        ), projected AS (
         SELECT b.service_type,
            b.database_name,
            b.schema_name,
            b.table_name,
            b.function_name,
            b.function_type,
            b.selector,
            b.selector_columns,
            b.json_type,
            b.http_method,
            b.route_path,
            b.annotations,
            b.description,
            b.source,
            b.is_active,
            b.function_exists,
            b.last_discovered_at,
            b.updated_at,
            b.created_at,
            b.deactivated_at,
            b.category,
            b.resource_path,
            b.operation,
            b.lookup_key,
                CASE
                    WHEN ((b.operation = 'find'::text) AND (b.lookup_key IS NOT NULL)) THEN ('find-by-'::text || replace(b.lookup_key, '_'::text, '-'::text))
                    ELSE b.operation
                END AS command_verb,
                CASE b.function_type
                    WHEN 'insert'::text THEN 'POST'::text
                    WHEN 'select_one'::text THEN 'GET'::text
                    WHEN 'select_by_fk'::text THEN 'GET'::text
                    WHEN 'select_by_index_column'::text THEN 'GET'::text
                    WHEN 'update'::text THEN 'PATCH'::text
                    WHEN 'delete'::text THEN 'DELETE'::text
                    ELSE NULL::text
                END AS generated_http_method
           FROM base b
        )
 SELECT database_name,
    schema_name,
    table_name,
    category,
    table_name AS resource_name,
    resource_path,
    operation,
    command_verb,
    ((((('ea '::text || category) || ' '::text) || resource_path) || ' '::text) || command_verb) AS cli_command,
    generated_http_method,
        CASE
            WHEN (function_type = 'insert'::text) THEN ((('/'::text || category) || '/'::text) || resource_path)
            WHEN (function_type = 'select_one'::text) THEN (((('/'::text || category) || '/'::text) || resource_path) || '/{id}'::text)
            WHEN ((function_type = ANY (ARRAY['select_by_fk'::text, 'select_by_index_column'::text])) AND (lookup_key IS NOT NULL)) THEN (((((((('/'::text || category) || '/'::text) || resource_path) || '?'::text) || lookup_key) || '={'::text) || lookup_key) || '}'::text)
            WHEN (function_type = ANY (ARRAY['update'::text, 'delete'::text])) THEN (((('/'::text || category) || '/'::text) || resource_path) || '/{id}'::text)
            ELSE NULL::text
        END AS generated_route_path,
    COALESCE(NULLIF(http_method, ''::text), generated_http_method) AS effective_http_method,
    COALESCE(NULLIF(route_path, ''::text),
        CASE
            WHEN (function_type = 'insert'::text) THEN ((('/'::text || category) || '/'::text) || resource_path)
            WHEN (function_type = 'select_one'::text) THEN (((('/'::text || category) || '/'::text) || resource_path) || '/{id}'::text)
            WHEN ((function_type = ANY (ARRAY['select_by_fk'::text, 'select_by_index_column'::text])) AND (lookup_key IS NOT NULL)) THEN (((((((('/'::text || category) || '/'::text) || resource_path) || '?'::text) || lookup_key) || '={'::text) || lookup_key) || '}'::text)
            WHEN (function_type = ANY (ARRAY['update'::text, 'delete'::text])) THEN (((('/'::text || category) || '/'::text) || resource_path) || '/{id}'::text)
            ELSE NULL::text
        END) AS effective_route_path,
    service_type,
    function_name,
    function_type,
    selector,
    lookup_key,
    replace(lookup_key, '_'::text, '-'::text) AS lookup_flag,
    selector_columns,
    json_type,
    description,
    source,
    is_active,
    function_exists,
    (is_active AND function_exists AND (operation IS NOT NULL)) AS is_command_candidate,
        CASE
            WHEN ((NOT is_active) AND (NOT function_exists)) THEN 'inactive_missing_function'::text
            WHEN (NOT is_active) THEN 'inactive'::text
            WHEN (NOT function_exists) THEN 'missing_function'::text
            WHEN (operation IS NULL) THEN 'unsupported_function_type'::text
            ELSE 'candidate'::text
        END AS projection_status,
    created_at,
    last_discovered_at,
    updated_at,
    deactivated_at
   FROM projected;


--
-- Name: registry_tables; Type: TABLE; Schema: event_manager; Owner: -
--

CREATE TABLE event_manager.registry_tables (
    database_name text NOT NULL,
    schema_name text NOT NULL,
    table_name text NOT NULL,
    generate_insert boolean DEFAULT true NOT NULL,
    generate_update boolean DEFAULT true NOT NULL,
    generate_delete boolean DEFAULT false NOT NULL,
    generate_select_one boolean DEFAULT true NOT NULL,
    generate_select_by_fk boolean DEFAULT true NOT NULL,
    generate_select_by_index boolean DEFAULT true NOT NULL,
    is_delete_soft boolean DEFAULT false NOT NULL,
    is_active boolean DEFAULT true NOT NULL,
    description text,
    last_discovered_at timestamp with time zone,
    updated_at timestamp with time zone DEFAULT now() NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    deactivated_at timestamp with time zone
);


--
-- Name: schema_mapping_document; Type: TABLE; Schema: event_manager; Owner: -
--

CREATE TABLE event_manager.schema_mapping_document (
    mapping_key text NOT NULL,
    mapping_name text NOT NULL,
    source_document_path text NOT NULL,
    source_commit text,
    target_database text NOT NULL,
    status text NOT NULL,
    notes text,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL
);


--
-- Name: TABLE schema_mapping_document; Type: COMMENT; Schema: event_manager; Owner: -
--

COMMENT ON TABLE event_manager.schema_mapping_document IS 'Versioned migration mapping documents for EveryArrow database consolidation.';


--
-- Name: schema_mapping_entry; Type: TABLE; Schema: event_manager; Owner: -
--

CREATE TABLE event_manager.schema_mapping_entry (
    mapping_key text NOT NULL,
    entry_key text NOT NULL,
    sort_order integer NOT NULL,
    mapping_group text NOT NULL,
    mapping_type text NOT NULL,
    old_name text NOT NULL,
    new_name text,
    target_schema text,
    target_object text,
    decision text NOT NULL,
    notes text,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone DEFAULT now() NOT NULL
);


--
-- Name: TABLE schema_mapping_entry; Type: COMMENT; Schema: event_manager; Owner: -
--

COMMENT ON TABLE event_manager.schema_mapping_entry IS 'Old-to-new schema, table, function prefix, and exclusion mapping rows for database consolidation.';


--
-- Name: service_call_log; Type: TABLE; Schema: event_manager; Owner: -
--

CREATE TABLE event_manager.service_call_log (
    id uuid NOT NULL,
    registry_owner text,
    source_id integer,
    source_service_call_type_id integer,
    params json,
    aws_event_id uuid,
    comments character varying(32000),
    created_by_id text,
    created_date timestamp without time zone,
    end_time timestamp without time zone,
    error character varying,
    last_updated_by_id text,
    last_updated_date timestamp without time zone,
    event_engine_guid uuid
);


--
-- Name: service_call_type; Type: TABLE; Schema: event_manager; Owner: -
--

CREATE TABLE event_manager.service_call_type (
    id uuid NOT NULL,
    registry_owner text,
    source_id integer,
    name character varying,
    comments character varying(32000),
    created_by_id text,
    last_modified_by_id text,
    last_updated_date timestamp without time zone,
    service_call_code text,
    console_id integer,
    app_id integer,
    is_auth_protected boolean,
    onboarding_required boolean,
    required_acr_level integer
);


--
-- Name: source_inventory_run_id_seq; Type: SEQUENCE; Schema: event_manager; Owner: -
--

CREATE SEQUENCE event_manager.source_inventory_run_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1;


--
-- Name: delete_instrument_execution; Type: TABLE; Schema: perch; Owner: -
--

CREATE TABLE perch.delete_instrument_execution (
    id uuid,
    instrument_unit_id uuid,
    start_time timestamp without time zone,
    end_time timestamp without time zone,
    exception text,
    runtime_env character varying(50),
    custom_json_object jsonb,
    customer_id uuid,
    project_id uuid,
    parent_id uuid,
    traffic_classification character varying(32) DEFAULT 'unclassified'::character varying NOT NULL,
    CONSTRAINT delete_instrument_execution_project_customer_check CHECK (((project_id IS NULL) OR (customer_id IS NOT NULL)))
);


--
-- Name: environment; Type: TABLE; Schema: perch; Owner: -
--

CREATE TABLE perch.environment (
    id integer,
    name character varying(100)
);

CREATE UNIQUE INDEX perch_environment_name_unique_idx
    ON perch.environment (lower(name));


--
-- Name: instrument_execution; Type: TABLE; Schema: perch; Owner: -
--

CREATE TABLE perch.instrument_execution (
    id uuid DEFAULT gen_random_uuid() NOT NULL,
    instrument_unit_id uuid,
    start_time timestamp without time zone,
    end_time timestamp without time zone,
    exception text,
    runtime_env character varying(50),
    custom_json_object jsonb,
    parent_id uuid,
    user_id uuid,
    customer_id uuid,
    project_id uuid,
    traffic_classification character varying(32) DEFAULT 'unclassified'::character varying NOT NULL,
    CONSTRAINT instrument_execution_traffic_classification_check CHECK (((traffic_classification)::text = ANY ((ARRAY['customer_workload'::character varying, 'platform_internal'::character varying, 'unclassified'::character varying])::text[]))),
    CONSTRAINT instrument_execution_project_customer_check CHECK (((project_id IS NULL) OR (customer_id IS NOT NULL)))
);


--
-- Name: instrument_unit; Type: TABLE; Schema: perch; Owner: -
--

CREATE TABLE perch.instrument_unit (
    id uuid DEFAULT gen_random_uuid() NOT NULL,
    customer_id uuid NOT NULL,
    name character varying NOT NULL,
    application_name character varying NOT NULL,
    system_name character varying,
    description character varying,
    type character(1) NOT NULL,
    parent_id uuid,
    enabled boolean,
    created_at timestamp without time zone,
    updated_at timestamp without time zone,
    environment_id integer DEFAULT 1,
    is_system boolean
);


--
-- Name: instrumentation_alert; Type: TABLE; Schema: perch; Owner: -
--

CREATE TABLE perch.instrumentation_alert (
    id integer,
    user_id uuid,
    instrument_unit_id uuid,
    type character(1),
    created_at timestamp without time zone,
    updated_at timestamp without time zone
);


--
-- Name: pipeline_metadata; Type: TABLE; Schema: pipeline; Owner: -
--

CREATE TABLE pipeline.pipeline_metadata (
    id uuid NOT NULL,
    customer_id uuid NOT NULL,
    project_id uuid NOT NULL,
    name character varying,
    created_at timestamp without time zone,
    updated_at timestamp without time zone,
    pipeline_metadata json,
    source_server_id integer,
    target_server_id integer
);


--
-- Name: pipeline_metadata_dependency; Type: TABLE; Schema: pipeline; Owner: -
--

CREATE TABLE pipeline.pipeline_metadata_dependency (
    group_id uuid NOT NULL,
    id uuid NOT NULL,
    depends_on_id uuid NOT NULL,
    run_on_errors boolean,
    updated_at timestamp with time zone,
    is_deleted boolean
);


--
-- Name: pipeline_metadata_group; Type: TABLE; Schema: pipeline; Owner: -
--

CREATE TABLE pipeline.pipeline_metadata_group (
    id uuid NOT NULL,
    name character varying,
    description character varying,
    customer_id uuid NOT NULL,
    project_id uuid NOT NULL,
    created_at timestamp without time zone,
    updated_at timestamp without time zone,
    is_created_by_system boolean,
    instrument_unit_id uuid
);


--
-- Name: pipeline_metadata_group_mapping; Type: TABLE; Schema: pipeline; Owner: -
--

CREATE TABLE pipeline.pipeline_metadata_group_mapping (
    group_id uuid NOT NULL,
    id uuid NOT NULL,
    project_id uuid NOT NULL,
    updated_at timestamp with time zone,
    is_deleted boolean
);


--
-- Name: pipeline_metadata_group_notifications; Type: TABLE; Schema: pipeline; Owner: -
--

CREATE TABLE pipeline.pipeline_metadata_group_notifications (
    id integer NOT NULL,
    pmdg_id uuid,
    type character varying,
    config jsonb
);


--
-- Name: pipeline_metadata_group_schedule; Type: TABLE; Schema: pipeline; Owner: -
--

CREATE TABLE pipeline.pipeline_metadata_group_schedule (
    id integer NOT NULL,
    pmdg_id uuid,
    frequency character varying,
    start_at timestamp without time zone,
    end_at timestamp without time zone,
    days_of_week character varying,
    day_of_month smallint,
    month smallint,
    status character varying,
    created_at timestamp without time zone,
    updated_at timestamp without time zone,
    created_by_id uuid,
    updated_by_id uuid
);


--
-- Name: pipeline_metadata_status; Type: TABLE; Schema: pipeline; Owner: -
--

CREATE TABLE pipeline.pipeline_metadata_status (
    group_id uuid NOT NULL,
    pmd_id uuid NOT NULL,
    status character varying,
    pipeline_execution_id uuid,
    instance_provider character varying
        CONSTRAINT pipeline_metadata_status_instance_provider_check
        CHECK (instance_provider IS NULL OR instance_provider IN ('DOCKER', 'EC2')),
    instance_id character varying,
    last_heartbeat_at timestamp with time zone,
    group_execution_id uuid,
    started_by_id uuid,
    retry_count integer,
    status_version bigint DEFAULT 0 NOT NULL,
    queued_at timestamp with time zone,
    provisioning_at timestamp with time zone,
    started_at timestamp with time zone,
    finished_at timestamp with time zone,
    failure_code character varying(128),
    failure_message text,
    summary_available boolean DEFAULT false NOT NULL,
    summary_updated_at timestamp with time zone,
    updated_at timestamp with time zone DEFAULT now() NOT NULL
);


--
-- Name: capability capability_pkey; Type: CONSTRAINT; Schema: app_security; Owner: -
--

ALTER TABLE ONLY app_security.capability
    ADD CONSTRAINT capability_pkey PRIMARY KEY (id);


--
-- Name: client client_pkey; Type: CONSTRAINT; Schema: app_security; Owner: -
--

ALTER TABLE ONLY app_security.client
    ADD CONSTRAINT client_pkey PRIMARY KEY (id);


--
-- Name: customer customer_pkey; Type: CONSTRAINT; Schema: app_security; Owner: -
--

ALTER TABLE ONLY app_security.customer
    ADD CONSTRAINT customer_pkey PRIMARY KEY (id);


--
-- Name: principal_credential principal_credential_pkey; Type: CONSTRAINT; Schema: app_security; Owner: -
--

ALTER TABLE ONLY app_security.principal_credential
    ADD CONSTRAINT principal_credential_pkey PRIMARY KEY (id);


--
-- Name: principal_identity principal_identity_pkey; Type: CONSTRAINT; Schema: app_security; Owner: -
--

ALTER TABLE ONLY app_security.principal_identity
    ADD CONSTRAINT principal_identity_pkey PRIMARY KEY (id);


--
-- Name: principal principal_pkey; Type: CONSTRAINT; Schema: app_security; Owner: -
--

ALTER TABLE ONLY app_security.principal
    ADD CONSTRAINT principal_pkey PRIMARY KEY (id);


--
-- Name: principal_role_assignment principal_role_assignment_pkey; Type: CONSTRAINT; Schema: app_security; Owner: -
--

ALTER TABLE ONLY app_security.principal_role_assignment
    ADD CONSTRAINT principal_role_assignment_pkey PRIMARY KEY (id);


--
-- Name: role_capability_mapping role_capability_mapping_pkey; Type: CONSTRAINT; Schema: app_security; Owner: -
--

ALTER TABLE ONLY app_security.role_capability_mapping
    ADD CONSTRAINT role_capability_mapping_pkey PRIMARY KEY (id);


--
-- Name: role role_pkey; Type: CONSTRAINT; Schema: app_security; Owner: -
--

ALTER TABLE ONLY app_security.role
    ADD CONSTRAINT role_pkey PRIMARY KEY (id);


--
-- Name: role_template role_template_pkey; Type: CONSTRAINT; Schema: app_security; Owner: -
--

ALTER TABLE ONLY app_security.role_template
    ADD CONSTRAINT role_template_pkey PRIMARY KEY (id);


--
-- Name: role_template role_template_template_key_key; Type: CONSTRAINT; Schema: app_security; Owner: -
--

ALTER TABLE ONLY app_security.role_template
    ADD CONSTRAINT role_template_template_key_key UNIQUE (template_key);


--
-- Name: customer_server customer_server_pkey; Type: CONSTRAINT; Schema: connector; Owner: -
--

ALTER TABLE ONLY connector.customer_server
    ADD CONSTRAINT customer_server_pkey PRIMARY KEY (id);


--
-- Name: server_strategies server_strategies_pkey; Type: CONSTRAINT; Schema: connector; Owner: -
--

ALTER TABLE ONLY connector.server_strategies
    ADD CONSTRAINT server_strategies_pkey PRIMARY KEY (id);


--
-- Name: supported_server_properties supported_server_properties_pkey; Type: CONSTRAINT; Schema: connector; Owner: -
--

ALTER TABLE ONLY connector.supported_server_properties
    ADD CONSTRAINT supported_server_properties_pkey PRIMARY KEY (id);


--
-- Name: supported_servers supported_servers_pkey; Type: CONSTRAINT; Schema: connector; Owner: -
--

ALTER TABLE ONLY connector.supported_servers
    ADD CONSTRAINT supported_servers_pkey PRIMARY KEY (id);


--
-- Name: code_template code_template_pkey; Type: CONSTRAINT; Schema: console; Owner: -
--

ALTER TABLE ONLY console.code_template
    ADD CONSTRAINT code_template_pkey PRIMARY KEY (id);


--
-- Name: console console_pkey; Type: CONSTRAINT; Schema: console; Owner: -
--

ALTER TABLE ONLY console.console
    ADD CONSTRAINT console_pkey PRIMARY KEY (id);


--
-- Name: console_route console_route_pkey; Type: CONSTRAINT; Schema: console; Owner: -
--

ALTER TABLE ONLY console.console_route
    ADD CONSTRAINT console_route_pkey PRIMARY KEY (id);


--
-- Name: console_user console_user_pkey; Type: CONSTRAINT; Schema: console; Owner: -
--

ALTER TABLE ONLY console.console_user
    ADD CONSTRAINT console_user_pkey PRIMARY KEY (id);


--
-- Name: console_zone console_zone_pkey; Type: CONSTRAINT; Schema: console; Owner: -
--

ALTER TABLE ONLY console.console_zone
    ADD CONSTRAINT console_zone_pkey PRIMARY KEY (id);


--
-- Name: ea_application ea_application_pkey; Type: CONSTRAINT; Schema: console; Owner: -
--

ALTER TABLE ONLY console.ea_application
    ADD CONSTRAINT ea_application_pkey PRIMARY KEY (id);


--
-- Name: wizard wizard_pkey; Type: CONSTRAINT; Schema: console; Owner: -
--

ALTER TABLE ONLY console.wizard
    ADD CONSTRAINT wizard_pkey PRIMARY KEY (id);


--
-- Name: zone_item_capability_requirement zone_item_capability_requirement_pkey; Type: CONSTRAINT; Schema: console; Owner: -
--

ALTER TABLE ONLY console.zone_item_capability_requirement
    ADD CONSTRAINT zone_item_capability_requirement_pkey PRIMARY KEY (id);


--
-- Name: zone_item zone_item_pkey; Type: CONSTRAINT; Schema: console; Owner: -
--

ALTER TABLE ONLY console.zone_item
    ADD CONSTRAINT zone_item_pkey PRIMARY KEY (id);


--
-- Name: model model_pkey; Type: CONSTRAINT; Schema: event_manager; Owner: -
--

ALTER TABLE ONLY event_manager.model
    ADD CONSTRAINT model_pkey PRIMARY KEY (id);


--
-- Name: model_version model_version_model_id_version_number_key; Type: CONSTRAINT; Schema: event_manager; Owner: -
--

ALTER TABLE ONLY event_manager.model_version
    ADD CONSTRAINT model_version_model_id_version_number_key UNIQUE (model_id, version_number);


--
-- Name: model_version model_version_pkey; Type: CONSTRAINT; Schema: event_manager; Owner: -
--

ALTER TABLE ONLY event_manager.model_version
    ADD CONSTRAINT model_version_pkey PRIMARY KEY (id);


--
-- Name: project_artifact project_artifact_pkey; Type: CONSTRAINT; Schema: event_manager; Owner: -
--

ALTER TABLE ONLY event_manager.project_artifact
    ADD CONSTRAINT project_artifact_pkey PRIMARY KEY (id);


--
-- Name: project_endpoint project_endpoint_pkey; Type: CONSTRAINT; Schema: event_manager; Owner: -
--

ALTER TABLE ONLY event_manager.project_endpoint
    ADD CONSTRAINT project_endpoint_pkey PRIMARY KEY (id);


--
-- Name: project project_pkey; Type: CONSTRAINT; Schema: event_manager; Owner: -
--

ALTER TABLE ONLY event_manager.project
    ADD CONSTRAINT project_pkey PRIMARY KEY (id);


--
-- Name: project project_id_customer_id_key; Type: CONSTRAINT; Schema: event_manager; Owner: -
--

ALTER TABLE ONLY event_manager.project
    ADD CONSTRAINT project_id_customer_id_key UNIQUE (id, customer_id);


--
-- Name: foundry_project_profile foundry_project_profile_pkey; Type: CONSTRAINT; Schema: event_manager; Owner: -
--

ALTER TABLE ONLY event_manager.foundry_project_profile
    ADD CONSTRAINT foundry_project_profile_pkey PRIMARY KEY (surface_id);


--
-- Name: project_connection project_connection_pkey; Type: CONSTRAINT; Schema: event_manager; Owner: -
--

ALTER TABLE ONLY event_manager.project_connection
    ADD CONSTRAINT project_connection_pkey PRIMARY KEY (id);


--
-- Name: project_order_source project_order_source_pkey; Type: CONSTRAINT; Schema: event_manager; Owner: -
--

ALTER TABLE ONLY event_manager.project_order_source
    ADD CONSTRAINT project_order_source_pkey PRIMARY KEY (submission_id);


--
-- Name: project_order_source project_order_source_project_id_key; Type: CONSTRAINT; Schema: event_manager; Owner: -
--

ALTER TABLE ONLY event_manager.project_order_source
    ADD CONSTRAINT project_order_source_project_id_key UNIQUE (project_id);


--
-- Name: registry_functions registry_functions_pkey; Type: CONSTRAINT; Schema: event_manager; Owner: -
--

ALTER TABLE ONLY event_manager.registry_functions
    ADD CONSTRAINT registry_functions_pkey PRIMARY KEY (service_type);


--
-- Name: registry_tables registry_tables_pkey; Type: CONSTRAINT; Schema: event_manager; Owner: -
--

ALTER TABLE ONLY event_manager.registry_tables
    ADD CONSTRAINT registry_tables_pkey PRIMARY KEY (database_name, schema_name, table_name);


--
-- Name: schema_mapping_document schema_mapping_document_pkey; Type: CONSTRAINT; Schema: event_manager; Owner: -
--

ALTER TABLE ONLY event_manager.schema_mapping_document
    ADD CONSTRAINT schema_mapping_document_pkey PRIMARY KEY (mapping_key);


--
-- Name: schema_mapping_entry schema_mapping_entry_pkey; Type: CONSTRAINT; Schema: event_manager; Owner: -
--

ALTER TABLE ONLY event_manager.schema_mapping_entry
    ADD CONSTRAINT schema_mapping_entry_pkey PRIMARY KEY (mapping_key, entry_key);


--
-- Name: service_call_log service_call_log_pkey; Type: CONSTRAINT; Schema: event_manager; Owner: -
--

ALTER TABLE ONLY event_manager.service_call_log
    ADD CONSTRAINT service_call_log_pkey PRIMARY KEY (id);


--
-- Name: service_call_type service_call_type_pkey; Type: CONSTRAINT; Schema: event_manager; Owner: -
--

ALTER TABLE ONLY event_manager.service_call_type
    ADD CONSTRAINT service_call_type_pkey PRIMARY KEY (id);


--
-- Name: pipeline_metadata_dependency pipeline_metadata_dependency_pkey; Type: CONSTRAINT; Schema: pipeline; Owner: -
--

ALTER TABLE ONLY pipeline.pipeline_metadata_dependency
    ADD CONSTRAINT pipeline_metadata_dependency_pkey PRIMARY KEY (group_id, id, depends_on_id);


--
-- Name: pipeline_metadata_group_mapping pipeline_metadata_group_mapping_pkey; Type: CONSTRAINT; Schema: pipeline; Owner: -
--

ALTER TABLE ONLY pipeline.pipeline_metadata_group_mapping
    ADD CONSTRAINT pipeline_metadata_group_mapping_pkey PRIMARY KEY (group_id, id);


--
-- Name: pipeline_metadata_group_notifications pipeline_metadata_group_notifications_pkey; Type: CONSTRAINT; Schema: pipeline; Owner: -
--

ALTER TABLE ONLY pipeline.pipeline_metadata_group_notifications
    ADD CONSTRAINT pipeline_metadata_group_notifications_pkey PRIMARY KEY (id);


--
-- Name: pipeline_metadata_group pipeline_metadata_group_pkey; Type: CONSTRAINT; Schema: pipeline; Owner: -
--

ALTER TABLE ONLY pipeline.pipeline_metadata_group
    ADD CONSTRAINT pipeline_metadata_group_pkey PRIMARY KEY (id);


--
-- Name: pipeline_metadata_group pipeline_metadata_group_id_project_id_key; Type: CONSTRAINT; Schema: pipeline; Owner: -
--

ALTER TABLE ONLY pipeline.pipeline_metadata_group
    ADD CONSTRAINT pipeline_metadata_group_id_project_id_key UNIQUE (id, project_id);


--
-- Name: pipeline_metadata_group_schedule pipeline_metadata_group_schedule_pkey; Type: CONSTRAINT; Schema: pipeline; Owner: -
--

ALTER TABLE ONLY pipeline.pipeline_metadata_group_schedule
    ADD CONSTRAINT pipeline_metadata_group_schedule_pkey PRIMARY KEY (id);


--
-- Name: pipeline_metadata pipeline_metadata_pkey; Type: CONSTRAINT; Schema: pipeline; Owner: -
--

ALTER TABLE ONLY pipeline.pipeline_metadata
    ADD CONSTRAINT pipeline_metadata_pkey PRIMARY KEY (id);


--
-- Name: pipeline_metadata pipeline_metadata_id_project_id_key; Type: CONSTRAINT; Schema: pipeline; Owner: -
--

ALTER TABLE ONLY pipeline.pipeline_metadata
    ADD CONSTRAINT pipeline_metadata_id_project_id_key UNIQUE (id, project_id);


--
-- Name: pipeline_metadata_status pipeline_metadata_status_pkey; Type: CONSTRAINT; Schema: pipeline; Owner: -
--

ALTER TABLE ONLY pipeline.pipeline_metadata_status
    ADD CONSTRAINT pipeline_metadata_status_pkey PRIMARY KEY (pmd_id, group_id);


--
-- Name: app_security_capability_name_idx; Type: INDEX; Schema: app_security; Owner: -
--

CREATE UNIQUE INDEX app_security_capability_name_idx ON app_security.capability USING btree (console_id, capability_name, source_secured_object_type_name, COALESCE(source_secured_item, ''::character varying));


--
-- Name: app_security_customer_principal_idx; Type: INDEX; Schema: app_security; Owner: -
--

CREATE UNIQUE INDEX app_security_customer_principal_idx ON app_security.customer USING btree (principal_id);


--
-- Name: app_security_principal_credential_key_hash_idx; Type: INDEX; Schema: app_security; Owner: -
--

CREATE UNIQUE INDEX app_security_principal_credential_key_hash_idx ON app_security.principal_credential USING btree (key_hash) WHERE (is_active_row AND (credential_type = 'api_key'::text) AND (key_hash IS NOT NULL));


--
-- Name: app_security_principal_credential_principal_idx; Type: INDEX; Schema: app_security; Owner: -
--

CREATE INDEX app_security_principal_credential_principal_idx ON app_security.principal_credential USING btree (principal_id, is_active_row);


--
-- Name: app_security_principal_email_idx; Type: INDEX; Schema: app_security; Owner: -
--

CREATE INDEX app_security_principal_email_idx ON app_security.principal USING btree (lower((email)::text));


--
-- Name: app_security_principal_identity_provider_idx; Type: INDEX; Schema: app_security; Owner: -
--

CREATE INDEX app_security_principal_identity_provider_idx ON app_security.principal_identity USING btree (provider, provider_subject);


--
-- Name: app_security_principal_role_assignment_principal_idx; Type: INDEX; Schema: app_security; Owner: -
--

CREATE INDEX app_security_principal_role_assignment_principal_idx ON app_security.principal_role_assignment USING btree (principal_id, is_active_row);


--
-- Name: app_security_principal_role_assignment_project_idx; Type: INDEX; Schema: app_security; Owner: -
--

CREATE INDEX app_security_principal_role_assignment_project_idx ON app_security.principal_role_assignment USING btree (project_id, is_active_row, created_at DESC) WHERE (project_id IS NOT NULL);


--
-- Name: app_security_project_role_assignment_active_unique_idx; Type: INDEX; Schema: app_security; Owner: -
--

CREATE UNIQUE INDEX app_security_project_role_assignment_active_unique_idx ON app_security.principal_role_assignment USING btree (project_id, principal_id, role_id) WHERE (is_active_row AND (scope_kind = 'PROJECT'::text));


--
-- Name: app_security_role_capability_role_idx; Type: INDEX; Schema: app_security; Owner: -
--

CREATE INDEX app_security_role_capability_role_idx ON app_security.role_capability_mapping USING btree (role_id, is_active_row);


--
-- Name: app_security_role_template_key_idx; Type: INDEX; Schema: app_security; Owner: -
--

CREATE UNIQUE INDEX app_security_role_template_key_idx ON app_security.role_template USING btree (template_key) WHERE is_active_row;


--
-- Name: zone_item_requirement_item_idx; Type: INDEX; Schema: console; Owner: -
--

CREATE INDEX zone_item_requirement_item_idx ON console.zone_item_capability_requirement USING btree (zone_item_id) WHERE is_active_row;


--
-- Name: zone_item_zone_order_idx; Type: INDEX; Schema: console; Owner: -
--

CREATE INDEX zone_item_zone_order_idx ON console.zone_item USING btree (console_zone_id, display_order) WHERE is_active_row;


--
-- Name: event_manager_project_artifact_version_idx; Type: INDEX; Schema: event_manager; Owner: -
--

CREATE UNIQUE INDEX project_artifact_project_version_idx ON event_manager.project_artifact(project_id, artifact_type, version_number) WHERE surface_id IS NULL;
CREATE UNIQUE INDEX project_artifact_surface_version_idx ON event_manager.project_artifact(project_id, surface_id, artifact_type, version_number) WHERE surface_id IS NOT NULL;


--
-- Name: event_manager_project_artifact_content_idx; Type: INDEX; Schema: event_manager; Owner: -
--

CREATE UNIQUE INDEX project_artifact_project_content_idx ON event_manager.project_artifact(project_id, artifact_type, content_sha256) WHERE surface_id IS NULL;
CREATE UNIQUE INDEX project_artifact_surface_content_idx ON event_manager.project_artifact(project_id, surface_id, artifact_type, content_sha256) WHERE surface_id IS NOT NULL;


--
-- Name: event_manager_project_artifact_list_idx; Type: INDEX; Schema: event_manager; Owner: -
--

CREATE INDEX event_manager_project_artifact_list_idx ON event_manager.project_artifact USING btree (project_id, artifact_type, version_number DESC);


--
-- Name: project_order_source_customer_created_idx; Type: INDEX; Schema: event_manager; Owner: -
--

CREATE INDEX project_order_source_customer_created_idx ON event_manager.project_order_source USING btree (customer_id, created_at DESC);


--
-- Name: project_customer_status_updated_idx; Type: INDEX; Schema: event_manager; Owner: -
--

CREATE INDEX project_customer_status_updated_idx ON event_manager.project USING btree (customer_id, status, updated_at DESC);


--
-- Name: project_one_default_per_customer_idx; Type: INDEX; Schema: event_manager; Owner: -
--

CREATE UNIQUE INDEX project_one_default_per_customer_idx ON event_manager.project USING btree (customer_id) WHERE is_default;


--
-- Name: project_connection_project_status_updated_idx; Type: INDEX; Schema: event_manager; Owner: -
--

CREATE INDEX project_connection_project_status_updated_idx ON event_manager.project_connection USING btree (project_id, status, updated_at DESC);


--
-- Name: project_connection_server_status_idx; Type: INDEX; Schema: event_manager; Owner: -
--

CREATE INDEX project_connection_server_status_idx ON event_manager.project_connection USING btree (customer_server_id, status);


--
-- Name: project_connection_active_unique_idx; Type: INDEX; Schema: event_manager; Owner: -
--

CREATE UNIQUE INDEX project_connection_active_unique_idx ON event_manager.project_connection USING btree (project_id, customer_server_id) WHERE (status = 'ACTIVE'::text);


--
-- Name: pipeline_metadata_customer_project_updated_idx; Type: INDEX; Schema: pipeline; Owner: -
--

CREATE INDEX pipeline_metadata_customer_project_updated_idx ON pipeline.pipeline_metadata USING btree (customer_id, project_id, updated_at DESC);


--
-- Name: pipeline_metadata_group_customer_project_updated_idx; Type: INDEX; Schema: pipeline; Owner: -
--

CREATE INDEX pipeline_metadata_group_customer_project_updated_idx ON pipeline.pipeline_metadata_group USING btree (customer_id, project_id, updated_at DESC);


--
-- Name: ix_schema_mapping_entry_group; Type: INDEX; Schema: event_manager; Owner: -
--

CREATE INDEX ix_schema_mapping_entry_group ON event_manager.schema_mapping_entry USING btree (mapping_key, mapping_group, sort_order);


--
-- Name: ix_schema_mapping_entry_target; Type: INDEX; Schema: event_manager; Owner: -
--

CREATE INDEX ix_schema_mapping_entry_target ON event_manager.schema_mapping_entry USING btree (target_schema, target_object);


--
-- Name: registry_functions_database_schema_idx; Type: INDEX; Schema: event_manager; Owner: -
--

CREATE INDEX registry_functions_database_schema_idx ON event_manager.registry_functions USING btree (database_name, schema_name);


--
-- Name: registry_functions_plugin_idx; Type: INDEX; Schema: event_manager; Owner: -
--

CREATE INDEX registry_functions_plugin_idx ON event_manager.registry_functions USING btree (plugin_id) WHERE (plugin_id IS NOT NULL);


--
-- Name: registry_functions_route_idx; Type: INDEX; Schema: event_manager; Owner: -
--

CREATE INDEX registry_functions_route_idx ON event_manager.registry_functions USING btree (http_method, route_path) WHERE ((http_method IS NOT NULL) AND (route_path IS NOT NULL));


--
-- Name: registry_functions_surface_kind_idx; Type: INDEX; Schema: event_manager; Owner: -
--

CREATE INDEX registry_functions_surface_kind_idx ON event_manager.registry_functions USING btree (surface_id, registry_entry_kind);


--
-- Name: registry_service_call_log_created_date_idx; Type: INDEX; Schema: event_manager; Owner: -
--

CREATE INDEX registry_service_call_log_created_date_idx ON event_manager.service_call_log USING btree (created_date);


--
-- Name: registry_service_call_log_owner_source_idx; Type: INDEX; Schema: event_manager; Owner: -
--

CREATE INDEX registry_service_call_log_owner_source_idx ON event_manager.service_call_log USING btree (registry_owner, source_id);


--
-- Name: registry_service_call_type_owner_source_idx; Type: INDEX; Schema: event_manager; Owner: -
--

CREATE UNIQUE INDEX registry_service_call_type_owner_source_idx ON event_manager.service_call_type USING btree (registry_owner, source_id);


--
-- Name: delete_instrument_execution_project_start_idx; Type: INDEX; Schema: perch; Owner: -
--

CREATE INDEX delete_instrument_execution_project_start_idx ON perch.delete_instrument_execution USING btree (customer_id, project_id, start_time DESC);


--
-- Name: registry_tables_database_schema_idx; Type: INDEX; Schema: event_manager; Owner: -
--

CREATE INDEX registry_tables_database_schema_idx ON event_manager.registry_tables USING btree (database_name, schema_name);


--
-- Name: instrument_execution_customer_start_idx; Type: INDEX; Schema: perch; Owner: -
--

CREATE INDEX instrument_execution_customer_start_idx ON perch.instrument_execution USING btree (customer_id, start_time DESC);


--
-- Name: instrument_execution_customer_traffic_start_idx; Type: INDEX; Schema: perch; Owner: -
--

CREATE INDEX instrument_execution_customer_traffic_start_idx ON perch.instrument_execution USING btree (customer_id, traffic_classification, start_time DESC);


--
-- Name: instrument_execution_project_start_idx; Type: INDEX; Schema: perch; Owner: -
--

CREATE INDEX instrument_execution_project_start_idx ON perch.instrument_execution USING btree (customer_id, project_id, start_time DESC);


--
-- Name: instrument_execution_parent_idx; Type: INDEX; Schema: perch; Owner: -
--

CREATE INDEX instrument_execution_parent_idx ON perch.instrument_execution USING btree (parent_id);


--
-- Name: instrument_execution_unit_start_idx; Type: INDEX; Schema: perch; Owner: -
--

CREATE INDEX instrument_execution_unit_start_idx ON perch.instrument_execution USING btree (instrument_unit_id, start_time DESC);


--
-- Name: instrument_execution_user_start_idx; Type: INDEX; Schema: perch; Owner: -
--

CREATE INDEX instrument_execution_user_start_idx ON perch.instrument_execution USING btree (user_id, start_time DESC);


--
-- Name: instrument_unit_customer_name_application_type_unique; Type: INDEX; Schema: perch; Owner: -
--

CREATE UNIQUE INDEX instrument_unit_customer_name_application_type_unique ON perch.instrument_unit USING btree (customer_id, lower(TRIM(BOTH FROM name)), lower(TRIM(BOTH FROM application_name)), lower(TRIM(BOTH FROM type)));


--
-- Name: pipeline_metadata_status_group_execution_idx; Type: INDEX; Schema: pipeline; Owner: -
--

CREATE INDEX pipeline_metadata_status_group_execution_idx ON pipeline.pipeline_metadata_status USING btree (group_execution_id);


--
-- Name: pipeline_metadata_status_heartbeat_idx; Type: INDEX; Schema: pipeline; Owner: -
--

CREATE INDEX pipeline_metadata_status_heartbeat_idx ON pipeline.pipeline_metadata_status USING btree (last_heartbeat_at) WHERE ((status)::text = ANY ((ARRAY['RUNNING'::character varying, 'IN_PROGRESS'::character varying, 'HEARTBEAT'::character varying, 'PROVISIONING'::character varying, 'WAITING'::character varying])::text[]));


--
-- Name: pipeline_metadata_status_pipeline_execution_idx; Type: INDEX; Schema: pipeline; Owner: -
--

CREATE INDEX pipeline_metadata_status_pipeline_execution_idx ON pipeline.pipeline_metadata_status USING btree (pipeline_execution_id);


--
-- Name: pipeline_metadata_status_state_updated_idx; Type: INDEX; Schema: pipeline; Owner: -
--

CREATE INDEX pipeline_metadata_status_state_updated_idx ON pipeline.pipeline_metadata_status USING btree (status, updated_at DESC);


--
-- Name: principal_role_assignment app_security_assignment_customer_fk; Type: FK CONSTRAINT; Schema: app_security; Owner: -
--

ALTER TABLE ONLY app_security.principal_role_assignment
    ADD CONSTRAINT app_security_assignment_customer_fk FOREIGN KEY (customer_id) REFERENCES app_security.customer(id);


--
-- Name: principal_role_assignment app_security_assignment_principal_fk; Type: FK CONSTRAINT; Schema: app_security; Owner: -
--

ALTER TABLE ONLY app_security.principal_role_assignment
    ADD CONSTRAINT app_security_assignment_principal_fk FOREIGN KEY (principal_id) REFERENCES app_security.principal(id);


--
-- Name: principal_role_assignment app_security_assignment_role_fk; Type: FK CONSTRAINT; Schema: app_security; Owner: -
--

ALTER TABLE ONLY app_security.principal_role_assignment
    ADD CONSTRAINT app_security_assignment_role_fk FOREIGN KEY (role_id) REFERENCES app_security.role(id);


--
-- Name: principal_role_assignment app_security_assignment_project_customer_fk; Type: FK CONSTRAINT; Schema: app_security; Owner: -
--

ALTER TABLE ONLY app_security.principal_role_assignment
    ADD CONSTRAINT app_security_assignment_project_customer_fk FOREIGN KEY (project_id, customer_id) REFERENCES event_manager.project(id, customer_id) ON DELETE RESTRICT;


--
-- Name: customer app_security_customer_client_fk; Type: FK CONSTRAINT; Schema: app_security; Owner: -
--

ALTER TABLE ONLY app_security.customer
    ADD CONSTRAINT app_security_customer_client_fk FOREIGN KEY (client_id) REFERENCES app_security.client(id);


--
-- Name: customer app_security_customer_principal_fk; Type: FK CONSTRAINT; Schema: app_security; Owner: -
--

ALTER TABLE ONLY app_security.customer
    ADD CONSTRAINT app_security_customer_principal_fk FOREIGN KEY (principal_id) REFERENCES app_security.principal(id);


--
-- Name: principal_credential app_security_principal_credential_customer_fk; Type: FK CONSTRAINT; Schema: app_security; Owner: -
--

ALTER TABLE ONLY app_security.principal_credential
    ADD CONSTRAINT app_security_principal_credential_customer_fk FOREIGN KEY (customer_id) REFERENCES app_security.customer(id);


--
-- Name: principal_credential app_security_principal_credential_principal_fk; Type: FK CONSTRAINT; Schema: app_security; Owner: -
--

ALTER TABLE ONLY app_security.principal_credential
    ADD CONSTRAINT app_security_principal_credential_principal_fk FOREIGN KEY (principal_id) REFERENCES app_security.principal(id);


--
-- Name: principal app_security_principal_home_customer_fk; Type: FK CONSTRAINT; Schema: app_security; Owner: -
--

ALTER TABLE ONLY app_security.principal
    ADD CONSTRAINT app_security_principal_home_customer_fk FOREIGN KEY (home_customer_id) REFERENCES app_security.customer(id);


--
-- Name: principal_identity app_security_principal_identity_principal_fk; Type: FK CONSTRAINT; Schema: app_security; Owner: -
--

ALTER TABLE ONLY app_security.principal_identity
    ADD CONSTRAINT app_security_principal_identity_principal_fk FOREIGN KEY (principal_id) REFERENCES app_security.principal(id);


--
-- Name: role_capability_mapping app_security_role_capability_capability_fk; Type: FK CONSTRAINT; Schema: app_security; Owner: -
--

ALTER TABLE ONLY app_security.role_capability_mapping
    ADD CONSTRAINT app_security_role_capability_capability_fk FOREIGN KEY (capability_id) REFERENCES app_security.capability(id);


--
-- Name: role_capability_mapping app_security_role_capability_customer_fk; Type: FK CONSTRAINT; Schema: app_security; Owner: -
--

ALTER TABLE ONLY app_security.role_capability_mapping
    ADD CONSTRAINT app_security_role_capability_customer_fk FOREIGN KEY (customer_id) REFERENCES app_security.customer(id);


--
-- Name: role_capability_mapping app_security_role_capability_role_fk; Type: FK CONSTRAINT; Schema: app_security; Owner: -
--

ALTER TABLE ONLY app_security.role_capability_mapping
    ADD CONSTRAINT app_security_role_capability_role_fk FOREIGN KEY (role_id) REFERENCES app_security.role(id);


--
-- Name: role app_security_role_customer_fk; Type: FK CONSTRAINT; Schema: app_security; Owner: -
--

ALTER TABLE ONLY app_security.role
    ADD CONSTRAINT app_security_role_customer_fk FOREIGN KEY (customer_id) REFERENCES app_security.customer(id);


--
-- Name: role app_security_role_template_fk; Type: FK CONSTRAINT; Schema: app_security; Owner: -
--

ALTER TABLE ONLY app_security.role
    ADD CONSTRAINT app_security_role_template_fk FOREIGN KEY (role_template_id) REFERENCES app_security.role_template(id);


--
-- Name: model_version model_version_model_id_fkey; Type: FK CONSTRAINT; Schema: event_manager; Owner: -
--

ALTER TABLE ONLY event_manager.model_version
    ADD CONSTRAINT model_version_model_id_fkey FOREIGN KEY (model_id) REFERENCES event_manager.model(id) ON DELETE CASCADE;


--
-- Name: project project_customer_id_fkey; Type: FK CONSTRAINT; Schema: event_manager; Owner: -
--

ALTER TABLE ONLY event_manager.project
    ADD CONSTRAINT project_customer_id_fkey FOREIGN KEY (customer_id) REFERENCES app_security.customer(id) ON DELETE RESTRICT;


--
-- Name: project project_archived_by_principal_id_fkey; Type: FK CONSTRAINT; Schema: event_manager; Owner: -
--

ALTER TABLE ONLY event_manager.project
    ADD CONSTRAINT project_archived_by_principal_id_fkey FOREIGN KEY (archived_by_principal_id) REFERENCES app_security.principal(id) ON DELETE RESTRICT;


--
-- Name: foundry_project_profile foundry_project_profile_project_id_fkey; Type: FK CONSTRAINT; Schema: event_manager; Owner: -
--

ALTER TABLE ONLY event_manager.foundry_project_profile
    ADD CONSTRAINT foundry_project_profile_project_id_fkey FOREIGN KEY (project_id) REFERENCES event_manager.project(id) ON DELETE RESTRICT;


--
-- Name: foundry_project_profile foundry_project_profile_customer_server_id_fkey; Type: FK CONSTRAINT; Schema: event_manager; Owner: -
--

ALTER TABLE ONLY event_manager.foundry_project_profile
    ADD CONSTRAINT foundry_project_profile_customer_server_id_fkey FOREIGN KEY (customer_server_id) REFERENCES connector.customer_server(id) ON DELETE RESTRICT;


--
-- Name: foundry_project_profile foundry_project_profile_model_id_fkey; Type: FK CONSTRAINT; Schema: event_manager; Owner: -
--

ALTER TABLE ONLY event_manager.foundry_project_profile
    ADD CONSTRAINT foundry_project_profile_model_id_fkey FOREIGN KEY (model_id) REFERENCES event_manager.model(id) ON DELETE RESTRICT;


--
-- Name: project_endpoint project_endpoint_project_id_fkey; Type: FK CONSTRAINT; Schema: event_manager; Owner: -
--

ALTER TABLE ONLY event_manager.project_endpoint
    ADD CONSTRAINT project_endpoint_project_id_fkey FOREIGN KEY (project_id) REFERENCES event_manager.project(id) ON DELETE RESTRICT;


--
-- Name: project_artifact project_artifact_project_id_fkey; Type: FK CONSTRAINT; Schema: event_manager; Owner: -
--

ALTER TABLE ONLY event_manager.project_artifact
    ADD CONSTRAINT project_artifact_project_id_fkey FOREIGN KEY (project_id) REFERENCES event_manager.project(id) ON DELETE RESTRICT;


--
-- Name: instrument_execution instrument_execution_project_customer_fkey; Type: FK CONSTRAINT; Schema: perch; Owner: -
--

ALTER TABLE ONLY perch.instrument_execution
    ADD CONSTRAINT instrument_execution_project_customer_fkey FOREIGN KEY (project_id, customer_id) REFERENCES event_manager.project(id, customer_id) ON DELETE RESTRICT;


--
-- Name: delete_instrument_execution delete_instrument_execution_project_customer_fkey; Type: FK CONSTRAINT; Schema: perch; Owner: -
--

ALTER TABLE ONLY perch.delete_instrument_execution
    ADD CONSTRAINT delete_instrument_execution_project_customer_fkey FOREIGN KEY (project_id, customer_id) REFERENCES event_manager.project(id, customer_id) ON DELETE RESTRICT;


--
-- Name: instrument_unit instrument_unit_pk; Type: CONSTRAINT; Schema: perch; Owner: -
--

ALTER TABLE ONLY perch.instrument_unit
    ADD CONSTRAINT instrument_unit_pk PRIMARY KEY (id);


--
-- Name: project_connection project_connection_project_id_fkey; Type: FK CONSTRAINT; Schema: event_manager; Owner: -
--

ALTER TABLE ONLY event_manager.project_connection
    ADD CONSTRAINT project_connection_project_id_fkey FOREIGN KEY (project_id) REFERENCES event_manager.project(id) ON DELETE RESTRICT;


--
-- Name: project_connection project_connection_customer_server_id_fkey; Type: FK CONSTRAINT; Schema: event_manager; Owner: -
--

ALTER TABLE ONLY event_manager.project_connection
    ADD CONSTRAINT project_connection_customer_server_id_fkey FOREIGN KEY (customer_server_id) REFERENCES connector.customer_server(id) ON DELETE RESTRICT;


--
-- Name: project_connection project_connection_source_customer_server_id_fkey; Type: FK CONSTRAINT; Schema: event_manager; Owner: -
--

ALTER TABLE ONLY event_manager.project_connection
    ADD CONSTRAINT project_connection_source_customer_server_id_fkey FOREIGN KEY (source_customer_server_id) REFERENCES connector.customer_server(id) ON DELETE RESTRICT;


--
-- Name: project_connection project_connection_associated_by_principal_id_fkey; Type: FK CONSTRAINT; Schema: event_manager; Owner: -
--

ALTER TABLE ONLY event_manager.project_connection
    ADD CONSTRAINT project_connection_associated_by_principal_id_fkey FOREIGN KEY (associated_by_principal_id) REFERENCES app_security.principal(id) ON DELETE RESTRICT;


--
-- Name: project_connection project_connection_dissociated_by_principal_id_fkey; Type: FK CONSTRAINT; Schema: event_manager; Owner: -
--

ALTER TABLE ONLY event_manager.project_connection
    ADD CONSTRAINT project_connection_dissociated_by_principal_id_fkey FOREIGN KEY (dissociated_by_principal_id) REFERENCES app_security.principal(id) ON DELETE RESTRICT;


--
-- Name: pipeline_metadata pipeline_metadata_project_customer_fkey; Type: FK CONSTRAINT; Schema: pipeline; Owner: -
--

ALTER TABLE ONLY pipeline.pipeline_metadata
    ADD CONSTRAINT pipeline_metadata_project_customer_fkey FOREIGN KEY (project_id, customer_id) REFERENCES event_manager.project(id, customer_id) ON DELETE RESTRICT;


--
-- Name: pipeline_metadata_group pipeline_metadata_group_project_customer_fkey; Type: FK CONSTRAINT; Schema: pipeline; Owner: -
--

ALTER TABLE ONLY pipeline.pipeline_metadata_group
    ADD CONSTRAINT pipeline_metadata_group_project_customer_fkey FOREIGN KEY (project_id, customer_id) REFERENCES event_manager.project(id, customer_id) ON DELETE RESTRICT;


--
-- Name: pipeline_metadata_group_mapping pipeline_metadata_group_mapping_group_project_fkey; Type: FK CONSTRAINT; Schema: pipeline; Owner: -
--

ALTER TABLE ONLY pipeline.pipeline_metadata_group_mapping
    ADD CONSTRAINT pipeline_metadata_group_mapping_group_project_fkey FOREIGN KEY (group_id, project_id) REFERENCES pipeline.pipeline_metadata_group(id, project_id) ON DELETE RESTRICT;


--
-- Name: pipeline_metadata_group_mapping pipeline_metadata_group_mapping_metadata_project_fkey; Type: FK CONSTRAINT; Schema: pipeline; Owner: -
--

ALTER TABLE ONLY pipeline.pipeline_metadata_group_mapping
    ADD CONSTRAINT pipeline_metadata_group_mapping_metadata_project_fkey FOREIGN KEY (id, project_id) REFERENCES pipeline.pipeline_metadata(id, project_id) ON DELETE RESTRICT;


--
-- Name: schema_mapping_entry schema_mapping_entry_mapping_key_fkey; Type: FK CONSTRAINT; Schema: event_manager; Owner: -
--

ALTER TABLE ONLY event_manager.schema_mapping_entry
    ADD CONSTRAINT schema_mapping_entry_mapping_key_fkey FOREIGN KEY (mapping_key) REFERENCES event_manager.schema_mapping_document(mapping_key) ON DELETE CASCADE;


--
-- PostgreSQL database dump complete
--

\unrestrict V1lkx2zyGI7WEfXZtTsmgve80PomqAjYrIXmfGmLtDpBQMewwTIUb7JNzaarIlj

-- Foundry surface ownership, issue #112.
CREATE UNIQUE INDEX foundry_surface_project_identity_idx ON event_manager.foundry_project_profile(project_id, surface_id);
ALTER TABLE event_manager.project_artifact ADD CONSTRAINT project_artifact_surface_fkey FOREIGN KEY(project_id, surface_id) REFERENCES event_manager.foundry_project_profile(project_id, surface_id) ON DELETE RESTRICT;
ALTER TABLE event_manager.project_endpoint ADD CONSTRAINT project_endpoint_surface_fkey FOREIGN KEY(project_id, surface_id) REFERENCES event_manager.foundry_project_profile(project_id, surface_id) ON DELETE RESTRICT;
CREATE INDEX project_endpoint_surface_idx ON event_manager.project_endpoint(project_id, surface_id);
