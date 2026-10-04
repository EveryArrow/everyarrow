-- Fixed persistence operations for trusted Security/Console plugin code (issues #134/#135/#137).
-- Policy remains in those owners; these are NOT registered ServiceCalls. Text/scalar
-- signatures and a private schema exclude JSON service-function discovery. Never expose
-- this schema through registry metadata. No dynamic SQL or caller-selected object names.
-- The runtime login is trusted application code, not an end-user database credential.
BEGIN;
CREATE SCHEMA IF NOT EXISTS platform_runtime;
REVOKE ALL ON SCHEMA platform_runtime FROM PUBLIC, ea_runtime, ea_demo_runtime;
GRANT USAGE ON SCHEMA platform_runtime TO ea_runtime;

CREATE OR REPLACE FUNCTION platform_runtime.zone_item_lock(text, text)
RETURNS SETOF uuid
LANGUAGE sql SECURITY DEFINER SET search_path = pg_catalog, pg_temp
AS $routine$
SELECT zi.id FROM console.zone_item zi
                        JOIN console.console_zone z ON z.id=zi.console_zone_id
                        JOIN console.console c ON c.id=z.console_id
                        WHERE zi.id=$1::uuid AND c.id=$2::uuid AND zi.is_active_row
                          AND z.is_active_row AND c.is_active_row AND z.zone_kind IN ('NAV_LEVEL_1','NAV_LEVEL_2','TOOLBAR')
                        FOR UPDATE OF zi;
$routine$;
REVOKE ALL ON FUNCTION platform_runtime.zone_item_lock(text, text) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION platform_runtime.zone_item_lock(text, text) TO ea_runtime;

CREATE OR REPLACE FUNCTION platform_runtime.zone_item_snapshot(text, text)
RETURNS jsonb
LANGUAGE sql SECURITY DEFINER SET search_path = pg_catalog, pg_temp
AS $routine$
SELECT jsonb_build_object('id',zi.id,'consoleId',$1::uuid,
                  'name',zi.display_name,'description',zi.description,'icon',zi.icon_key,'order',zi.display_order,
                  'protected',zi.is_auth_protected,'requirements',r.rows,
                  'revision',md5(to_jsonb(zi)::text || r.rows::text))
                FROM console.zone_item zi CROSS JOIN LATERAL (
                  SELECT COALESCE(jsonb_agg(to_jsonb(req) ORDER BY req.id),'[]'::jsonb) rows
                  FROM (SELECT * FROM console.zone_item_capability_requirement
                        WHERE zone_item_id=zi.id ORDER BY id LIMIT 101) req
                ) r WHERE zi.id=$2::uuid;
$routine$;
REVOKE ALL ON FUNCTION platform_runtime.zone_item_snapshot(text, text) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION platform_runtime.zone_item_snapshot(text, text) TO ea_runtime;

CREATE OR REPLACE FUNCTION platform_runtime.zone_capability_catalog(text)
RETURNS TABLE(id uuid, capability_name text, scope text)
LANGUAGE sql SECURITY DEFINER SET search_path = pg_catalog, pg_temp
AS $routine$
SELECT id,capability_name,scope FROM app_security.capability
                WHERE is_active_row AND (console_id=$1::uuid OR console_id IS NULL)
                  AND NULLIF(btrim(capability_name),'') IS NOT NULL
                ORDER BY capability_name,id LIMIT 501;
$routine$;
REVOKE ALL ON FUNCTION platform_runtime.zone_capability_catalog(text) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION platform_runtime.zone_capability_catalog(text) TO ea_runtime;

CREATE OR REPLACE FUNCTION platform_runtime.zone_capability_lock(text, text)
RETURNS SETOF text
LANGUAGE sql SECURITY DEFINER SET search_path = pg_catalog, pg_temp
AS $routine$
SELECT capability_name FROM app_security.capability
                    WHERE id=$1::uuid AND is_active_row AND (console_id=$2::uuid OR console_id IS NULL)
                      AND NULLIF(btrim(capability_name),'') IS NOT NULL FOR SHARE;
$routine$;
REVOKE ALL ON FUNCTION platform_runtime.zone_capability_lock(text, text) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION platform_runtime.zone_capability_lock(text, text) TO ea_runtime;

CREATE OR REPLACE FUNCTION platform_runtime.zone_item_update(text, text, text, text, text, text, text)
RETURNS void
LANGUAGE sql SECURITY DEFINER SET search_path = pg_catalog, pg_temp
AS $routine$
UPDATE console.zone_item SET display_name=$1,description=$2,icon_key=$3,display_order=$4::integer,
                  is_auth_protected=CASE WHEN $5='preserve' THEN is_auth_protected ELSE $6<>'public' END,
                  updated_at=clock_timestamp() WHERE id=$7::uuid;
$routine$;
REVOKE ALL ON FUNCTION platform_runtime.zone_item_update(text, text, text, text, text, text, text) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION platform_runtime.zone_item_update(text, text, text, text, text, text, text) TO ea_runtime;

CREATE OR REPLACE FUNCTION platform_runtime.zone_requirements_retire(text)
RETURNS void
LANGUAGE sql SECURITY DEFINER SET search_path = pg_catalog, pg_temp
AS $routine$
UPDATE console.zone_item_capability_requirement SET is_active_row=false,updated_at=clock_timestamp() WHERE zone_item_id=$1::uuid AND is_active_row;
$routine$;
REVOKE ALL ON FUNCTION platform_runtime.zone_requirements_retire(text) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION platform_runtime.zone_requirements_retire(text) TO ea_runtime;

CREATE OR REPLACE FUNCTION platform_runtime.zone_requirement_insert(text, text, text)
RETURNS void
LANGUAGE sql SECURITY DEFINER SET search_path = pg_catalog, pg_temp
AS $routine$
INSERT INTO console.zone_item_capability_requirement
                    (id,zone_item_id,capability_key,requirement_kind,authorization_effect,is_required,metadata,created_at,updated_at,is_active_row)
                    VALUES($1::uuid,$2::uuid,$3,'DISPLAY','SHOW',true,'{}',clock_timestamp(),clock_timestamp(),true);
$routine$;
REVOKE ALL ON FUNCTION platform_runtime.zone_requirement_insert(text, text, text) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION platform_runtime.zone_requirement_insert(text, text, text) TO ea_runtime;

CREATE OR REPLACE FUNCTION platform_runtime.impersonation_actor(text)
RETURNS TABLE(id text, customer_id text, auth_subject text, email text, client_id text, customer_principal_id text, active_human boolean, admin boolean, display_name text)
LANGUAGE sql SECURITY DEFINER SET search_path = pg_catalog, pg_temp
AS $routine$
SELECT p.id::text,p.home_customer_id::text,p.auth_provider_subject,p.email,c.client_id::text,c.principal_id::text,
               (p.is_active_row AND p.is_human AND c.is_active_row) AS active_human,
               EXISTS(SELECT 1 FROM app_security.active_everyarrow_admin_assignment a WHERE a.principal_id=p.id) AS admin, p.display_name
        FROM app_security.principal p JOIN app_security.customer c ON c.id=p.home_customer_id
         WHERE p.auth_provider_subject=$1 LIMIT 2;
$routine$;
REVOKE ALL ON FUNCTION platform_runtime.impersonation_actor(text) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION platform_runtime.impersonation_actor(text) TO ea_runtime;

CREATE OR REPLACE FUNCTION platform_runtime.impersonation_subject(text)
RETURNS TABLE(id text, customer_id text, auth_subject text, email text, client_id text, customer_principal_id text, active_human boolean, admin boolean, display_name text)
LANGUAGE sql SECURITY DEFINER SET search_path = pg_catalog, pg_temp
AS $routine$
SELECT p.id::text,p.home_customer_id::text,p.auth_provider_subject,p.email,c.client_id::text,c.principal_id::text,
               (p.is_active_row AND p.is_human AND c.is_active_row) AS active_human,
               EXISTS(SELECT 1 FROM app_security.active_everyarrow_admin_assignment a WHERE a.principal_id=p.id) AS admin, p.display_name
        FROM app_security.principal p JOIN app_security.customer c ON c.id=p.home_customer_id
         WHERE p.id=$1::uuid;
$routine$;
REVOKE ALL ON FUNCTION platform_runtime.impersonation_subject(text) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION platform_runtime.impersonation_subject(text) TO ea_runtime;

CREATE OR REPLACE FUNCTION platform_runtime.impersonation_revoke(text)
RETURNS void
LANGUAGE sql SECURITY DEFINER SET search_path = pg_catalog, pg_temp
AS $routine$
UPDATE app_security.impersonation_session SET revoked_at=COALESCE(revoked_at,clock_timestamp()) WHERE id=$1::uuid;
$routine$;
REVOKE ALL ON FUNCTION platform_runtime.impersonation_revoke(text) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION platform_runtime.impersonation_revoke(text) TO ea_runtime;

CREATE OR REPLACE FUNCTION platform_runtime.impersonation_project(text, text)
RETURNS SETOF integer
LANGUAGE sql SECURITY DEFINER SET search_path = pg_catalog, pg_temp
AS $routine$
SELECT 1 FROM event_manager.project WHERE id=$1::uuid AND customer_id=$2::uuid AND status='ACTIVE';
$routine$;
REVOKE ALL ON FUNCTION platform_runtime.impersonation_project(text, text) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION platform_runtime.impersonation_project(text, text) TO ea_runtime;

CREATE OR REPLACE FUNCTION platform_runtime.impersonation_replay(text, text)
RETURNS SETOF integer
LANGUAGE sql SECURITY DEFINER SET search_path = pg_catalog, pg_temp
AS $routine$
SELECT 1 FROM app_security.impersonation_audit WHERE session_id=$1::uuid AND request_id=$2::uuid AND outcome='DISPATCHED';
$routine$;
REVOKE ALL ON FUNCTION platform_runtime.impersonation_replay(text, text) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION platform_runtime.impersonation_replay(text, text) TO ea_runtime;

CREATE OR REPLACE FUNCTION platform_runtime.impersonation_end(text)
RETURNS void
LANGUAGE sql SECURITY DEFINER SET search_path = pg_catalog, pg_temp
AS $routine$
UPDATE app_security.impersonation_session SET ended_at=clock_timestamp() WHERE id=$1::uuid;
$routine$;
REVOKE ALL ON FUNCTION platform_runtime.impersonation_end(text) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION platform_runtime.impersonation_end(text) TO ea_runtime;

CREATE OR REPLACE FUNCTION platform_runtime.impersonation_insert(text, text, text, text, text)
RETURNS void
LANGUAGE sql SECURITY DEFINER SET search_path = pg_catalog, pg_temp
AS $routine$
INSERT INTO app_security.impersonation_session(id,administrator_id,effective_principal_id,customer_id,credential_binding) VALUES ($1::uuid,$2::uuid,$3::uuid,$4::uuid,$5);
$routine$;
REVOKE ALL ON FUNCTION platform_runtime.impersonation_insert(text, text, text, text, text) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION platform_runtime.impersonation_insert(text, text, text, text, text) TO ea_runtime;

CREATE OR REPLACE FUNCTION platform_runtime.impersonation_complete(text, text, text)
RETURNS void
LANGUAGE plpgsql SECURITY DEFINER SET search_path = pg_catalog, pg_temp
AS $routine$
BEGIN
IF $2 NOT IN ('SUCCEEDED','FAILED') THEN RAISE EXCEPTION 'Invalid completion outcome'; END IF;
INSERT INTO app_security.impersonation_audit(id,session_id,administrator_id,effective_principal_id,operation,request_id,parent_call_id,outcome)
                SELECT $1::uuid,session_id,administrator_id,effective_principal_id,operation,request_id,parent_call_id,$2
                FROM app_security.impersonation_audit WHERE id=$3::uuid AND outcome='DISPATCHED';
IF NOT FOUND THEN RAISE EXCEPTION 'Admission audit unavailable'; END IF;
END;
$routine$;
REVOKE ALL ON FUNCTION platform_runtime.impersonation_complete(text, text, text) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION platform_runtime.impersonation_complete(text, text, text) TO ea_runtime;

CREATE OR REPLACE FUNCTION platform_runtime.impersonation_session(text)
RETURNS TABLE(id text, subject_id text, customer_id text, binding text, expires_at timestamptz, valid boolean)
LANGUAGE sql SECURITY DEFINER SET search_path = pg_catalog, pg_temp
AS $routine$
SELECT id::text,effective_principal_id::text,customer_id::text,credential_binding,expires_at,(expires_at>clock_timestamp() AND revoked_at IS NULL) FROM app_security.impersonation_session WHERE administrator_id=$1::uuid AND ended_at IS NULL FOR UPDATE;
$routine$;
REVOKE ALL ON FUNCTION platform_runtime.impersonation_session(text) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION platform_runtime.impersonation_session(text) TO ea_runtime;

CREATE OR REPLACE FUNCTION platform_runtime.impersonation_audit(text, text, text, text, text, text, text, text)
RETURNS void
LANGUAGE sql SECURITY DEFINER SET search_path = pg_catalog, pg_temp
AS $routine$
INSERT INTO app_security.impersonation_audit(id,session_id,administrator_id,effective_principal_id,operation,request_id,parent_call_id,outcome) VALUES ($1::uuid,$2::uuid,$3::uuid,$4::uuid,$5 ,$6::uuid,$7::uuid,$8);
$routine$;
REVOKE ALL ON FUNCTION platform_runtime.impersonation_audit(text, text, text, text, text, text, text, text) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION platform_runtime.impersonation_audit(text, text, text, text, text, text, text, text) TO ea_runtime;

CREATE OR REPLACE FUNCTION platform_runtime.security_inventory_scope(text, text, text, text)
RETURNS SETOF text
LANGUAGE sql SECURITY DEFINER SET search_path = pg_catalog, pg_temp
AS $routine$
SELECT principal.customer_id::text
                FROM app_security.active_principal principal
                WHERE principal.principal_id = $1::uuid AND principal.customer_id IS NOT NULL
                  AND EXISTS (SELECT 1 FROM app_security.customer c WHERE c.id=principal.customer_id AND c.is_active_row)
                  AND EXISTS (SELECT 1 FROM console.console c WHERE c.id=$2::uuid AND c.is_active_row)
                  AND ($3::uuid IS NULL OR EXISTS (SELECT 1 FROM event_manager.project p
                       WHERE p.id=$4::uuid AND p.customer_id=principal.customer_id AND p.status='ACTIVE'));
$routine$;
REVOKE ALL ON FUNCTION platform_runtime.security_inventory_scope(text, text, text, text) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION platform_runtime.security_inventory_scope(text, text, text, text) TO ea_runtime;

CREATE OR REPLACE FUNCTION platform_runtime.security_inspection_principal(text, text)
RETURNS SETOF integer
LANGUAGE sql SECURITY DEFINER SET search_path = pg_catalog, pg_temp
AS $routine$
SELECT 1 FROM app_security.active_principal WHERE principal_id=$1::uuid AND customer_id=$2::uuid;
$routine$;
REVOKE ALL ON FUNCTION platform_runtime.security_inspection_principal(text, text) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION platform_runtime.security_inspection_principal(text, text) TO ea_runtime;

CREATE OR REPLACE FUNCTION platform_runtime.security_inventory(text)
RETURNS jsonb
LANGUAGE sql SECURITY DEFINER SET search_path = pg_catalog, pg_temp
AS $routine$
-- Read-only projection. No capability/role/principal creation, grant or authorization replacement.
WITH input AS (SELECT $1::jsonb AS value),
ctx AS (
    SELECT value, (value->>'consoleId')::uuid AS console_id,
           (value->>'customerId')::uuid AS customer_id,
           (value->>'projectId')::uuid AS project_id FROM input
), runtime AS (
    SELECT entry.* FROM ctx,
    jsonb_to_recordset(value->'runtime') AS entry(id text, target text, protection text, source text, basis text,
        "consoleId" text, "customerId" text, "projectId" text)
), registered AS (
    SELECT rf.service_type AS id, rf.plugin_id, COALESCE(rt.source, rf.source) AS source, rf.is_active,
           rf.missing_from_surface, rf.registry_entry_kind, rt.target, rt.protection,
           rt."consoleId" AS console_id, rt."customerId" AS customer_id, rt."projectId" AS project_id,
           rf.annotations, rf.service_type AS persisted_id, rt.basis
    FROM event_manager.registry_functions rf LEFT JOIN runtime rt ON rt.id=rf.service_type
    UNION ALL
    SELECT rt.id, NULL, rt.source, true, false, 'runtime', rt.target, rt.protection,
           rt."consoleId", rt."customerId", rt."projectId", NULL, NULL, rt.basis
    FROM runtime rt WHERE NOT EXISTS (SELECT 1 FROM event_manager.registry_functions rf WHERE rf.service_type=rt.id)
), objects AS (
    SELECT zi.id::text AS id, COALESCE(zi.display_name, zi.zone_item_key, zi.id::text) AS name,
           COALESCE(zi.zone_item_key, zi.id::text) AS identity, 'Console / ' || COALESCE(z.zone_kind,'unresolved') AS owner,
           'console'::text AS scope, NULL::text AS project_id,
           zi.is_active_row IS TRUE AND z.is_active_row IS TRUE AS active,
           CASE WHEN zi.is_auth_protected IS FALSE THEN 'public'
                WHEN EXISTS (SELECT 1 FROM console.zone_item_capability_requirement rq
                     WHERE rq.zone_item_id=zi.id AND rq.is_active_row AND rq.is_required
                       AND NULLIF(btrim(rq.capability_key),'') IS NULL) THEN 'unresolved'
                WHEN NOT EXISTS (SELECT 1 FROM console.zone_item_capability_requirement rq
                     WHERE rq.zone_item_id=zi.id AND rq.is_active_row AND rq.is_required) THEN 'authenticated'
                ELSE 'capability' END AS protection,
           'Console Zone Item metadata; active required rows are combined with ALL. Empty required keys are unresolved. Scalar capability_key is descriptive.' AS basis,
           zi.capability_key AS scalar_requirement, COALESCE(z.zone_kind,'unresolved') AS kind,
           CASE WHEN z.zone_kind IN ('NAV_LEVEL_1','NAV_LEVEL_2','TOOLBAR') AND zi.is_active_row AND z.is_active_row THEN '/security/applications' END AS edit_path,
           jsonb_build_object('route', cr.route_path, 'component', zi.component_key,
                              'signal', zi.signal_key, 'parentId', zi.parent_zone_item_id) AS details
    FROM ctx JOIN console.console_zone z ON z.console_id=ctx.console_id
    JOIN console.zone_item zi ON zi.console_zone_id=z.id
    LEFT JOIN console.console_route cr ON cr.id=zi.route_id AND cr.console_id=ctx.console_id
    WHERE ctx.value->>'objectClass'='console-zone-item'
    UNION ALL
    SELECT rf.id, rf.id, rf.id, COALESCE(rf.plugin_id, NULLIF(split_part(rf.source, ':', 2),''), 'Registry'),
           CASE WHEN ep.project_id IS NOT NULL OR rf.project_id IS NOT NULL THEN 'project' ELSE 'console' END,
           COALESCE(ep.project_id::text, rf.project_id), rf.is_active AND NOT rf.missing_from_surface,
           COALESCE(rf.protection, 'unresolved'),
           CASE WHEN rf.protection IS NULL THEN 'Persisted registration is not loaded in this Event Manager; protection is unresolved.'
                ELSE COALESCE(rf.basis, 'Loaded ServiceCall policy for external user calls. Internal/worker exceptions and domain checks remain separate.') END,
           rf.target, rf.registry_entry_kind, NULL,
           jsonb_build_object('registration', CASE WHEN rf.persisted_id IS NULL THEN 'runtime' ELSE 'database' END,
                              'endpointId', ep.endpoint_id,
                              'loaded', rf.protection IS NOT NULL,
                              'Authoring owner', CASE WHEN rf.protection IS NULL THEN 'Unresolved; registration is not loaded'
                                  WHEN rf.id LIKE 'foundry.%' AND ep.endpoint_id IS NOT NULL
                                  THEN 'Foundry generation; configure through the API surface owner'
                                  ELSE 'Source registry or Java declaration; reviewed source deployment required' END,
                              'Public authoring', CASE WHEN rf.protection IS NULL THEN 'Unresolved; inspect the canonical source owner'
                                  WHEN rf.id LIKE 'foundry.%' AND ep.endpoint_id IS NOT NULL
                                  THEN 'Unsupported by Foundry generation; protected-only'
                                  ELSE 'Explicit source declaration where registration policy permits; no generic runtime editor' END,
                              'Declared customer', rf.customer_id, 'Declared project', rf.project_id)
    FROM ctx CROSS JOIN registered rf
    LEFT JOIN LATERAL (
        SELECT pe.project_id, pe.id AS endpoint_id FROM event_manager.project_endpoint pe
        JOIN event_manager.project p ON p.id=pe.project_id
        WHERE pe.service_type=rf.id AND p.customer_id=ctx.customer_id AND p.status='ACTIVE'
          AND (ctx.project_id IS NULL OR p.id=ctx.project_id)
          AND (rf.project_id IS NULL OR pe.project_id::text=rf.project_id)
        ORDER BY pe.project_id,pe.id LIMIT 1
    ) ep ON true
    WHERE ctx.value->>'objectClass'='registered-event'
      AND (rf.console_id IS NULL OR rf.console_id=ctx.console_id::text)
      AND (rf.customer_id IS NULL OR rf.customer_id=ctx.customer_id::text)
      AND (rf.project_id IS NULL OR EXISTS (SELECT 1 FROM event_manager.project p
           WHERE p.id::text=rf.project_id AND p.customer_id=ctx.customer_id AND p.status='ACTIVE'
             AND (ctx.project_id IS NULL OR p.id=ctx.project_id)))
      -- Endpoint ownership is authoritative even when the registry row looks shared.
      AND (ep.project_id IS NOT NULL OR (
          NOT EXISTS (SELECT 1 FROM event_manager.project_endpoint pe WHERE pe.service_type=rf.id)
          AND (rf.project_id IS NOT NULL OR rf.customer_id IS NOT NULL OR rf.source LIKE 'plugin:%')))
      -- Persisted tenant declarations must also agree when a runtime override differs.
      AND (NULLIF(rf.annotations#>>'{secured,customerId}', '') IS NULL
           OR rf.annotations#>>'{secured,customerId}'=ctx.customer_id::text)
      AND (NULLIF(rf.annotations#>>'{secured,projectId}', '') IS NULL OR EXISTS (
          SELECT 1 FROM event_manager.project p WHERE p.id::text=rf.annotations#>>'{secured,projectId}'
            AND p.customer_id=ctx.customer_id AND p.status='ACTIVE'
            AND (ctx.project_id IS NULL OR p.id=ctx.project_id)))
), page AS (
    SELECT o.* FROM objects o CROSS JOIN ctx
    WHERE (ctx.value->>'protection'='all' OR o.protection=ctx.value->>'protection')
      AND (ctx.value->>'search'='' OR strpos(lower(o.identity || ' ' || o.name || ' ' || o.owner), lower(ctx.value->>'search'))>0)
    ORDER BY o.identity, o.id
    LIMIT (SELECT (value->>'limit')::int+1 FROM ctx)
    OFFSET (SELECT (value->>'offset')::int FROM ctx)
), visible AS (
    SELECT * FROM page ORDER BY identity,id LIMIT (SELECT (value->>'limit')::int FROM ctx)
), enriched AS (
    SELECT o.*, req.rows AS requirements, req.truncated AS requirements_truncated,
           grants.rows AS grants, grants.truncated AS grants_truncated
    FROM visible o CROSS JOIN ctx
    CROSS JOIN LATERAL (
        SELECT COALESCE(jsonb_agg(entry ORDER BY key) FILTER (WHERE n<=100),'[]'::jsonb) AS rows,
               COALESCE(bool_or(n>100),false) AS truncated
        FROM (
            SELECT jsonb_build_object('key', COALESCE(key,''), 'required', required, 'origin', origin,
                'catalogMatch', EXISTS (SELECT 1 FROM app_security.capability c WHERE c.is_active_row
                   AND (c.console_id IS NULL OR c.console_id=ctx.console_id)
                   AND (c.capability_name=app_security.runtime_capability_name(key) OR c.source_secured_item=key))) AS entry,
                key, row_number() OVER (ORDER BY key) AS n
            FROM (
                SELECT rq.capability_key AS key, rq.is_required IS TRUE AS required, 'zone-requirement' AS origin
                FROM console.zone_item_capability_requirement rq
                WHERE ctx.value->>'objectClass'='console-zone-item' AND rq.zone_item_id::text=o.id AND rq.is_active_row
                UNION ALL
                SELECT o.scalar_requirement, true, 'implicit-service-target'
                WHERE ctx.value->>'objectClass'='registered-event' AND o.protection='capability'
            ) requirements ORDER BY key LIMIT 101
        ) bounded
    ) req
    CROSS JOIN LATERAL (
        SELECT COALESCE(jsonb_agg(entry ORDER BY role_name,id) FILTER (WHERE n<=100),'[]'::jsonb) AS rows,
               COALESCE(bool_or(n>100),false) AS truncated
        FROM (
            SELECT m.id, r.role_name, row_number() OVER (ORDER BY r.role_name,m.id) AS n,
                jsonb_build_object('roleId',r.id,'roleName',COALESCE(r.role_name,r.id::text),
                    'capabilityKey',c.capability_name,'scope',COALESCE(r.scope,'unresolved'),
                    'customerId',COALESCE(m.customer_id,r.customer_id),
                    'consoleId',COALESCE(m.console_id,r.console_id,c.console_id)) AS entry
            FROM app_security.role_capability_mapping m
            JOIN app_security.role r ON r.id=m.role_id AND r.is_active_row
            JOIN app_security.capability c ON c.id=m.capability_id AND c.is_active_row
            WHERE m.is_active_row
              AND (r.customer_id=ctx.customer_id OR (r.customer_id IS NULL AND r.scope IN ('GLOBAL','PLATFORM')))
              AND (m.customer_id IS NULL OR m.customer_id=ctx.customer_id)
              AND (r.console_id IS NULL OR r.console_id=ctx.console_id)
              AND (m.console_id IS NULL OR m.console_id=ctx.console_id)
              AND (c.console_id IS NULL OR c.console_id=ctx.console_id)
              AND (ctx.project_id IS NULL OR EXISTS (SELECT 1 FROM app_security.principal_role_assignment a
                  WHERE a.role_id=r.id AND a.is_active_row
                    AND (a.customer_id=ctx.customer_id OR (a.customer_id IS NULL AND a.scope_kind IN ('GLOBAL','PLATFORM')))
                    AND ((a.scope_kind='PROJECT' AND a.project_id=ctx.project_id)
                         OR a.scope_kind='CUSTOMER'
                         OR (a.scope_kind='CONSOLE' AND a.console_id=ctx.console_id)
                         OR a.scope_kind IN ('GLOBAL','PLATFORM'))))
              AND EXISTS (
                  SELECT 1 FROM (
                      SELECT rq.capability_key AS target FROM console.zone_item_capability_requirement rq
                      WHERE ctx.value->>'objectClass'='console-zone-item' AND rq.zone_item_id::text=o.id AND rq.is_active_row
                      UNION ALL SELECT o.scalar_requirement WHERE ctx.value->>'objectClass'='registered-event'
                  ) targets
                  WHERE c.capability_name=app_security.runtime_capability_name(target)
                     OR c.source_secured_item=target
                     OR c.capability_name=app_security.capability_namespace(app_security.runtime_capability_name(target)) || '.*'
                     OR c.capability_name IN ('service.*','service_call.*')
              )
            ORDER BY r.role_name,m.id LIMIT 101
        ) bounded
    ) grants
)
SELECT jsonb_build_object(
    'objectClass',value->>'objectClass','consoleId',console_id,'customerId',customer_id,'projectId',project_id,
    'offset',(value->>'offset')::int,'limit',(value->>'limit')::int,
    'hasMore',(SELECT count(*)>(value->>'limit')::int FROM page),
    'rows', COALESCE((SELECT jsonb_agg(jsonb_build_object(
        'id',id,'identity',identity,'name',name,'owner',owner,'scope',scope,'projectId',project_id,
        'active',active,'protectionMode',protection,'protectionBasis',basis,'kind',kind,
        'scalarRequirement',scalar_requirement,'editPath',edit_path,'details',details,
        'requirements',requirements,'requirementsTruncated',requirements_truncated,
        'roleGrants',grants,'roleGrantsTruncated',grants_truncated) ORDER BY identity,id) FROM enriched),'[]'::jsonb)
) FROM ctx;
$routine$;
REVOKE ALL ON FUNCTION platform_runtime.security_inventory(text) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION platform_runtime.security_inventory(text) TO ea_runtime;

CREATE OR REPLACE FUNCTION platform_runtime.security_effective_capabilities(text)
RETURNS jsonb
LANGUAGE sql SECURITY DEFINER SET search_path = pg_catalog, pg_temp
AS $routine$
WITH context AS (SELECT $1::jsonb value), visible AS (
  SELECT grant_row.* FROM app_security.effective_principal_capability grant_row CROSS JOIN context c
  WHERE grant_row.principal_id=(c.value->>'principalId')::uuid
    AND (grant_row.customer_id=(c.value->>'customerId')::uuid
         OR (grant_row.customer_id IS NULL AND grant_row.scope_kind IN ('GLOBAL','PLATFORM')))
    AND (grant_row.console_id IS NULL OR grant_row.console_id=(c.value->>'consoleId')::uuid)
    AND (grant_row.capability_customer_id IS NULL OR grant_row.capability_customer_id=(c.value->>'customerId')::uuid)
    AND (grant_row.capability_console_id IS NULL OR grant_row.capability_console_id=(c.value->>'consoleId')::uuid)
    AND EXISTS (SELECT 1 FROM app_security.capability capability WHERE capability.id=grant_row.capability_id
                AND capability.is_active_row AND (capability.console_id IS NULL OR capability.console_id=(c.value->>'consoleId')::uuid))
    AND EXISTS (SELECT 1 FROM app_security.role r WHERE r.id=grant_row.role_id AND r.is_active_row
                AND (r.customer_id=(c.value->>'customerId')::uuid OR (r.customer_id IS NULL AND r.scope IN ('GLOBAL','PLATFORM')))
                AND (r.console_id IS NULL OR r.console_id=(c.value->>'consoleId')::uuid))
    AND (grant_row.scope_kind IN ('GLOBAL','PLATFORM','CUSTOMER','CONSOLE') OR (
         grant_row.scope_kind='PROJECT' AND c.value->>'projectId' IS NOT NULL
         AND grant_row.project_id=(c.value->>'projectId')::uuid
         AND EXISTS (SELECT 1 FROM event_manager.project p WHERE p.id=grant_row.project_id
                     AND p.customer_id=(c.value->>'customerId')::uuid AND p.status='ACTIVE')))
  ORDER BY grant_row.capability_id,grant_row.assignment_id,grant_row.role_capability_mapping_id LIMIT 501
)
SELECT COALESCE(jsonb_agg(to_jsonb(visible)),'[]'::jsonb) FROM visible;
$routine$;
REVOKE ALL ON FUNCTION platform_runtime.security_effective_capabilities(text) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION platform_runtime.security_effective_capabilities(text) TO ea_runtime;

CREATE OR REPLACE FUNCTION platform_runtime.console_navigation_items(text)
RETURNS jsonb
LANGUAGE sql SECURITY DEFINER SET search_path = pg_catalog, pg_temp
AS $routine$
SELECT COALESCE(
                         jsonb_agg(
                             jsonb_build_object(
                                 'id', zi.id,
                                 'console_zone_object_uuid', zi.id,
                                 'name', zi.display_name,
                                 'zone_kind', cz.zone_kind,
                                 'navigation_subtitle', zi.metadata ->> 'navigation_subtitle',
                                 'description', zi.description,
                                 'embedded_path',
                                     CASE
                                         WHEN cr.route_path IS NOT NULL AND cr.route_path <> ''
                                             THEN regexp_replace(cr.route_path, '^.*/', '')
                                         WHEN zi.zone_item_key LIKE 'module.%'
                                             THEN lower(split_part(zi.zone_item_key, '.', 2))
                                         ELSE NULL
                                     END,
                                 'ui_icon', zi.icon_key,
                                 'menu_order', zi.display_order,
                                 'component_key_name', zi.component_key,
                                 'route_id', zi.route_id,
                                 'surfaces', COALESCE(
                                     zi.metadata -> 'surfaces',
                                     '["everyarrow-public", "everyarrow-internal"]'::jsonb
                                 )
                             )
                             ORDER BY zi.display_order, zi.display_name, zi.id
                         ),
                         '[]'::jsonb
                     )
                     FROM console.zone_item zi
                     JOIN console.console_zone cz
                       ON cz.id = zi.console_zone_id
                     LEFT JOIN console.console_route cr
                       ON cr.id = zi.route_id
                     WHERE cz.console_id = $1::uuid
                       AND cz.zone_kind IN ('NAV_LEVEL_1','NAV_LEVEL_2','TOOLBAR')
                       AND zi.is_active_row = true;
$routine$;
REVOKE ALL ON FUNCTION platform_runtime.console_navigation_items(text) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION platform_runtime.console_navigation_items(text) TO ea_runtime;

CREATE OR REPLACE FUNCTION platform_runtime.console_record(text)
RETURNS SETOF jsonb
LANGUAGE sql SECURITY DEFINER SET search_path = pg_catalog, pg_temp
AS $routine$
SELECT jsonb_build_object(
                    'id', c.id,
                    'console_uuid', c.id,
                    'console_name', c.console_name,
                    'console_url', c.slug,
                    'slug', c.slug,
                    'base_path', c.base_path,
                    'default_route_path', c.default_route_path,
                    'console_key', c.console_key,
                    'application_key', c.application_key,
                    'layout_config', c.layout_config,
                    'customer_id', NULL
                )
                FROM console.console c
                WHERE c.id = $1::uuid
                  AND c.is_active_row = true;
$routine$;
REVOKE ALL ON FUNCTION platform_runtime.console_record(text) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION platform_runtime.console_record(text) TO ea_runtime;

CREATE OR REPLACE FUNCTION platform_runtime.console_zones(text, text, text, text, text, text)
RETURNS jsonb
LANGUAGE sql SECURITY DEFINER SET search_path = pg_catalog, pg_temp
AS $routine$
WITH request_context AS (
                    SELECT $1::uuid AS principal_id,
                           $2::uuid AS customer_id,
                           $3::uuid AS project_id,
                           $4::uuid AS console_id
                )
                SELECT COALESCE(
                    jsonb_agg(
                        jsonb_build_object(
                            'id', z.id,
                            'console_id', z.console_id,
                            'zone_type_id',
                                CASE z.zone_kind
                                    WHEN 'NAV_LEVEL_1' THEN 1
                                    WHEN 'NAV_LEVEL_2' THEN 2
                                    WHEN 'TOOLBAR' THEN 3
                                    WHEN 'FOOTER' THEN 4
                                    WHEN 'CONTENT' THEN 5
                                    ELSE NULL
                                END,
                            'zone_name',
                                CASE z.zone_kind
                                    WHEN 'NAV_LEVEL_1' THEN 'Nav1'
                                    WHEN 'NAV_LEVEL_2' THEN 'Nav2'
                                    WHEN 'TOOLBAR' THEN 'Toolbar'
                                    WHEN 'FOOTER' THEN 'Footer'
                                    WHEN 'CONTENT' THEN 'Feature'
                                    ELSE z.zone_name
                                END,
                            'console_zone_objects', COALESCE(items.zone_items, '[]'::jsonb)
                        )
                        ORDER BY z.display_order, z.zone_name
                    ),
                    '[]'::jsonb
                )
                FROM console.console_zone z
                CROSS JOIN request_context ctx
                LEFT JOIN LATERAL (
                    SELECT jsonb_agg(
                        jsonb_build_object(
                            'id', zi.id,
                            'name', zi.display_name,
                            'navigation_subtitle', zi.metadata ->> 'navigation_subtitle',
                            'description', zi.description,
                            'embedded_path',
                                CASE
                                    WHEN cr.route_path IS NOT NULL AND cr.route_path <> '' THEN regexp_replace(cr.route_path, '^.*/', '')
                                    WHEN zi.zone_item_key LIKE 'module.%' THEN lower(split_part(zi.zone_item_key, '.', 2))
                                    ELSE NULL
                                END,
                            'ui_icon', zi.icon_key,
                            'menu_order', zi.display_order,
                            'template_type', zi.template_type,
                            'component_key_name', zi.component_key,
                            'signal', zi.signal_key,
                            'route_path', cr.route_path,
                            'route_key', cr.route_key,
                            'route_aliases', COALESCE(zi.metadata -> 'route_aliases', '[]'::jsonb),
                            'target_kind', COALESCE(zi.metadata ->> 'target_kind', zi.item_kind),
                            'action_target', COALESCE(zi.metadata ->> 'action_target', zi.signal_key),
                            'handler_key', COALESCE(zi.metadata ->> 'handler_key', zi.signal_key),
                            'parent_id',
                                CASE
                                    WHEN zi.parent_zone_item_id IS NOT NULL THEN zi.parent_zone_item_id::text
                                    WHEN z.zone_kind = 'TOOLBAR' THEN $5::text
                                    ELSE NULL
                                END,
                            'align', zi.align,
                            'is_auth_protected', zi.is_auth_protected,
                            'onboarding_required', zi.onboarding_required,
                            'layout_override', zi.layout_override,
                            'capability_key', zi.capability_key,
                            'surfaces', COALESCE(
                                zi.metadata -> 'surfaces',
                                '["everyarrow-public", "everyarrow-internal"]'::jsonb
                            ),
                            'capability_requirements', COALESCE(requirements.requirements, '[]'::jsonb),
                            'authorization_audit', jsonb_build_object(
                                'mode', 'enforced',
                                'enforced', true,
                                'allowed', CASE
                                    WHEN COALESCE(zi.is_auth_protected, true) = false THEN true
                                    WHEN COALESCE(requirements.required_count, 0) = 0 THEN ctx.principal_id IS NOT NULL
                                    ELSE COALESCE(requirements.all_required_allowed, false)
                                END,
                                'required_count', COALESCE(requirements.required_count, 0)
                            )
                        )
                        ORDER BY zi.display_order, zi.display_name
                    ) AS zone_items
                    FROM console.zone_item zi
                    LEFT JOIN console.console_route cr
                      ON cr.id = zi.route_id
                    LEFT JOIN LATERAL (
                        SELECT jsonb_agg(
                                   jsonb_build_object(
                                       'capability_key', requirement.capability_key,
                                       'requirement_kind', requirement.requirement_kind,
                                       'authorization_effect', requirement.authorization_effect,
                                       'is_required', requirement.is_required,
                                       'allowed', decision.authorized
                                   )
                                   ORDER BY requirement.capability_key
                               ) AS requirements,
                               count(*) FILTER (WHERE requirement.is_required) AS required_count,
                               bool_and(NOT requirement.is_required OR decision.authorized)
                                   FILTER (WHERE requirement.is_required) AS all_required_allowed
                        FROM console.zone_item_capability_requirement requirement
                        CROSS JOIN LATERAL (
                            SELECT COALESCE(
                                (app_security.authorize_service_call(json_build_object(
                                    'service_type', requirement.capability_key,
                                    'secured_item', requirement.capability_key,
                                    'console_id', ctx.console_id,
                                    'project_id', ctx.project_id,
                                    'customer_id_hint', ctx.customer_id,
                                    'credential', json_build_object('principal_id', ctx.principal_id)
                                ))::jsonb ->> 'authorized')::boolean,
                                false
                            ) AS authorized
                        ) decision
                        WHERE requirement.zone_item_id = zi.id
                          AND requirement.is_active_row = true
                    ) requirements ON true
                    WHERE zi.console_zone_id = z.id
                      AND zi.is_active_row = true
                      AND (
                            COALESCE(zi.is_auth_protected, true) = false
                         OR (
                                ctx.principal_id IS NOT NULL
                            AND (
                                   COALESCE(requirements.required_count, 0) = 0
                                OR COALESCE(requirements.all_required_allowed, false)
                            )
                         )
                      )
                ) items ON true
                WHERE z.console_id = $6::uuid
                  AND z.is_active_row = true;
$routine$;
REVOKE ALL ON FUNCTION platform_runtime.console_zones(text, text, text, text, text, text) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION platform_runtime.console_zones(text, text, text, text, text, text) TO ea_runtime;

CREATE OR REPLACE FUNCTION platform_runtime.console_by_slug(text)
RETURNS SETOF text
LANGUAGE sql SECURITY DEFINER SET search_path = pg_catalog, pg_temp
AS $routine$
SELECT id::text
                         FROM console.console
                         WHERE slug = $1
                           AND is_active_row = true
                         LIMIT 1;
$routine$;
REVOKE ALL ON FUNCTION platform_runtime.console_by_slug(text) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION platform_runtime.console_by_slug(text) TO ea_runtime;

CREATE OR REPLACE FUNCTION platform_runtime.console_exists(text)
RETURNS SETOF integer
LANGUAGE sql SECURITY DEFINER SET search_path = pg_catalog, pg_temp
AS $routine$
SELECT 1
                     FROM console.console
                     WHERE id = $1::uuid
                       AND is_active_row = true
                     LIMIT 1;
$routine$;
REVOKE ALL ON FUNCTION platform_runtime.console_exists(text) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION platform_runtime.console_exists(text) TO ea_runtime;

CREATE OR REPLACE FUNCTION platform_runtime.console_default()
RETURNS SETOF text
LANGUAGE sql SECURITY DEFINER SET search_path = pg_catalog, pg_temp
AS $routine$
SELECT id::text
                     FROM console.console
                     WHERE is_default = true
                       AND is_active_row = true
                     ORDER BY updated_at DESC NULLS LAST, created_at DESC NULLS LAST
                     LIMIT 1;
$routine$;
REVOKE ALL ON FUNCTION platform_runtime.console_default() FROM PUBLIC;
GRANT EXECUTE ON FUNCTION platform_runtime.console_default() TO ea_runtime;

CREATE OR REPLACE FUNCTION platform_runtime.zone_creation_options(text)
RETURNS jsonb LANGUAGE sql SECURITY DEFINER SET search_path = pg_catalog, pg_temp
AS $routine$
SELECT jsonb_build_object('consoleId',$1::uuid,
  'zones',COALESCE((SELECT jsonb_agg(jsonb_build_object('id',z.id,'name',z.zone_name,'kind',z.zone_kind) ORDER BY z.display_order,z.id)
    FROM console.console_zone z JOIN console.console c ON c.id=z.console_id
    WHERE c.id=$1::uuid AND c.is_active_row AND z.is_active_row AND z.zone_kind IN ('NAV_LEVEL_1','NAV_LEVEL_2','TOOLBAR')),'[]'::jsonb),
  'items',COALESCE((SELECT jsonb_agg(jsonb_build_object('id',i.id,'name',i.display_name,'zoneId',z.id,'zoneKind',z.zone_kind,
      'kind',COALESCE(i.metadata->>'target_kind',i.item_kind),'parentId',i.parent_zone_item_id) ORDER BY i.display_name,i.id)
    FROM console.zone_item i JOIN console.console_zone z ON z.id=i.console_zone_id
    WHERE z.console_id=$1::uuid AND z.is_active_row AND i.is_active_row
      AND z.zone_kind IN ('NAV_LEVEL_1','NAV_LEVEL_2','TOOLBAR')),'[]'::jsonb));
$routine$;
REVOKE ALL ON FUNCTION platform_runtime.zone_creation_options(text) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION platform_runtime.zone_creation_options(text) TO ea_runtime;

CREATE OR REPLACE FUNCTION platform_runtime.zone_item_create(text,text,text)
RETURNS void LANGUAGE plpgsql SECURITY DEFINER SET search_path = pg_catalog, pg_temp
AS $routine$
DECLARE
  item_id uuid := $1::uuid;
  v_console_id uuid := $2::uuid;
  input jsonb := $3::jsonb;
  source_item console.zone_item%ROWTYPE;
  destination console.console_zone%ROWTYPE;
  parent_item console.zone_item%ROWTYPE;
  source_zone_kind text;
  parent_zone_kind text;
  parent_id uuid := NULLIF(input->>'parent_id','')::uuid;
BEGIN
  -- Serialize tree writers, validate membership, then copy a canonical contract.
  PERFORM 1 FROM console.console c WHERE c.id=v_console_id AND c.is_active_row FOR UPDATE;
  IF NOT FOUND THEN RAISE EXCEPTION 'Console unavailable'; END IF;
  SELECT z.* INTO destination FROM console.console_zone z
    WHERE z.id=(input->>'console_zone_id')::uuid AND z.console_id=v_console_id AND z.is_active_row;
  IF NOT FOUND OR destination.zone_kind NOT IN ('NAV_LEVEL_1','NAV_LEVEL_2','TOOLBAR') THEN
    RAISE EXCEPTION 'Editable Console zone unavailable'; END IF;
  SELECT i.* INTO source_item FROM console.zone_item i JOIN console.console_zone z ON z.id=i.console_zone_id
    WHERE i.id=(input->>'source_item_id')::uuid AND z.console_id=v_console_id AND z.is_active_row AND i.is_active_row FOR SHARE OF i;
  IF NOT FOUND THEN RAISE EXCEPTION 'Source Console item unavailable'; END IF;
  SELECT z.zone_kind INTO source_zone_kind FROM console.console_zone z WHERE z.id=source_item.console_zone_id;
  IF (destination.zone_kind='TOOLBAR') IS DISTINCT FROM (source_zone_kind='TOOLBAR')
     OR source_zone_kind NOT IN ('NAV_LEVEL_1','NAV_LEVEL_2','TOOLBAR') THEN
    RAISE EXCEPTION 'Select an item from the same navigation or toolbar family'; END IF;
  IF destination.zone_kind='NAV_LEVEL_1' AND parent_id IS NOT NULL THEN RAISE EXCEPTION 'Root items cannot have a parent'; END IF;
  IF destination.zone_kind<>'NAV_LEVEL_1' AND parent_id IS NULL THEN RAISE EXCEPTION 'Select a parent Console item'; END IF;
  IF parent_id IS NOT NULL THEN
    SELECT i.* INTO parent_item FROM console.zone_item i JOIN console.console_zone z ON z.id=i.console_zone_id
      WHERE i.id=parent_id AND z.console_id=v_console_id AND z.is_active_row AND i.is_active_row FOR SHARE OF i;
    IF NOT FOUND OR parent_id=item_id THEN RAISE EXCEPTION 'Parent Console item unavailable'; END IF;
    SELECT z.zone_kind INTO parent_zone_kind FROM console.console_zone z WHERE z.id=parent_item.console_zone_id;
    IF parent_zone_kind NOT IN ('NAV_LEVEL_1','NAV_LEVEL_2') THEN RAISE EXCEPTION 'Parent must be a navigation item'; END IF;
    IF destination.zone_kind='NAV_LEVEL_2' AND parent_zone_kind='NAV_LEVEL_2'
       AND COALESCE(parent_item.metadata->>'target_kind',parent_item.item_kind,'')<>'NAVIGATION_GROUP' THEN
      RAISE EXCEPTION 'Nested pages require a navigation group parent'; END IF;
    -- Reject already-corrupt ancestry. Creation never reparents an existing item.
    IF EXISTS (WITH RECURSIVE ancestors AS (
      SELECT i.id,i.parent_zone_item_id,ARRAY[i.id] path,false cycle FROM console.zone_item i WHERE i.id=parent_id
      UNION ALL SELECT i.id,i.parent_zone_item_id,a.path||i.id,i.id=ANY(a.path)
      FROM console.zone_item i JOIN ancestors a ON i.id=a.parent_zone_item_id WHERE NOT a.cycle
    ) SELECT 1 FROM ancestors a WHERE cycle OR a.id=item_id OR NOT EXISTS (
      SELECT 1 FROM console.zone_item i JOIN console.console_zone z ON z.id=i.console_zone_id
      WHERE i.id=a.id AND i.is_active_row AND z.is_active_row AND z.console_id=v_console_id
    )) THEN RAISE EXCEPTION 'Invalid parent ancestry'; END IF;
  END IF;
  IF source_item.route_id IS NOT NULL AND NOT EXISTS (
    SELECT 1 FROM console.console_route r WHERE r.id=source_item.route_id AND r.console_id=v_console_id AND r.is_active_row
      AND r.route_path LIKE '/%' AND r.route_path NOT LIKE '//%' AND r.route_path !~ '[[:cntrl:]\\]'
  ) THEN RAISE EXCEPTION 'Source route is unavailable or unsafe'; END IF;
  INSERT INTO console.zone_item(id,console_zone_id,parent_zone_item_id,route_id,zone_item_key,item_kind,
    display_name,description,capability_key,icon_key,component_key,template_type,signal_key,align,display_order,
    is_auth_protected,onboarding_required,layout_override,metadata,created_at,updated_at,is_active_row)
  VALUES(item_id,destination.id,parent_id,source_item.route_id,'custom.'||item_id,source_item.item_kind,
    source_item.display_name,source_item.description,source_item.capability_key,source_item.icon_key,source_item.component_key,
    source_item.template_type,source_item.signal_key,source_item.align,source_item.display_order,
    source_item.is_auth_protected,source_item.onboarding_required,source_item.layout_override,source_item.metadata,
    clock_timestamp(),clock_timestamp(),true);
  INSERT INTO console.zone_item_capability_requirement(id,zone_item_id,capability_key,requirement_kind,authorization_effect,
    is_required,metadata,created_at,updated_at,is_active_row)
    SELECT gen_random_uuid(),item_id,r.capability_key,r.requirement_kind,r.authorization_effect,r.is_required,r.metadata,
      clock_timestamp(),clock_timestamp(),true
    FROM console.zone_item_capability_requirement r WHERE r.zone_item_id=source_item.id AND r.is_active_row;
END;
$routine$;
REVOKE ALL ON FUNCTION platform_runtime.zone_item_create(text,text,text) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION platform_runtime.zone_item_create(text,text,text) TO ea_runtime;

-- Authoring actions remain canonical Console metadata; the UI only binds these signals.
INSERT INTO console.zone_item(id,console_zone_id,parent_zone_item_id,zone_item_key,item_kind,display_name,
  component_key,template_type,signal_key,icon_key,align,display_order,is_auth_protected,metadata,created_at,updated_at,is_active_row)
SELECT action.id,z.id,parent.id,action.key,'TOOLBAR_ACTION',action.name,'grid-button',3,action.signal,
  action.icon,'LEFT',action.position,true,COALESCE(parent.metadata,'{}'::jsonb),now(),now(),true
FROM console.zone_item parent JOIN console.console_zone pz ON pz.id=parent.console_zone_id
JOIN console.console_zone z ON z.console_id=pz.console_id AND z.zone_kind='TOOLBAR' AND z.is_active_row
CROSS JOIN (VALUES
  ('13500000-0000-4000-8000-000000000001'::uuid,'toolbar.security.applications.new','Add item','onAdminGridNew','LuPlus',10),
  ('13500000-0000-4000-8000-000000000002'::uuid,'toolbar.security.applications.build','Build mode','onConsoleBuildModeToggle','LuWrench',30)
) action(id,key,name,signal,icon,position)
WHERE parent.id='0664041e-fde3-4186-89d8-8c87a1ea7aab' AND parent.zone_item_key='nav2.security.applications' AND parent.is_active_row
ON CONFLICT(id) DO UPDATE SET signal_key=EXCLUDED.signal_key,updated_at=now(),is_active_row=true;
INSERT INTO console.zone_item_capability_requirement(id,zone_item_id,capability_key,requirement_kind,
  authorization_effect,is_required,metadata,created_at,updated_at,is_active_row)
SELECT gen_random_uuid(),item.id,'everyarrow-platform.nav.security.applications','DISPLAY','SHOW',true,'{}',now(),now(),true
FROM console.zone_item item WHERE item.id IN ('13500000-0000-4000-8000-000000000001','13500000-0000-4000-8000-000000000002')
AND NOT EXISTS(SELECT 1 FROM console.zone_item_capability_requirement r WHERE r.zone_item_id=item.id AND r.is_active_row);

COMMIT;
