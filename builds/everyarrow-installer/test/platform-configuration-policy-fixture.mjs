import { readFileSync } from 'node:fs';

/** Execute only SELECTs: exercise the actual policy body with isolated CTE identities. */
export function configurationPolicyFixture() {
  const migration = readFileSync(new URL('../seed-sql/84_platform_configuration_access.sql', import.meta.url), 'utf8');
  const body = migration.split('$function$')[1].trim().replace(/;$/, '')
    .replaceAll('app_security.active_everyarrow_admin_assignment', 'fixture_root')
    .replaceAll('app_security.active_principal_role', 'fixture_roles')
    .replaceAll('app_security.principal', 'fixture_principals')
    .replaceAll('app_security.customer', 'fixture_customers')
    .replaceAll("p_params->>'principal_id'", 'scenario.actor');
  return `BEGIN READ ONLY;
WITH scenarios(label, patch, actor, root_admin, expected) AS (VALUES
  ('installation owner', '{}'::jsonb, '00000000-0000-4000-8000-000000000001', false, true),
  ('ordinary role', '{"template_key":"MEMBER"}', '00000000-0000-4000-8000-000000000001', false, false),
  ('service worker', '{"template_key":"SERVICE_WORKER"}', '00000000-0000-4000-8000-000000000001', false, false),
  ('billing manager', '{"template_key":"BILLING_MANAGER"}', '00000000-0000-4000-8000-000000000001', false, false),
  ('wrong customer', '{"customer_id":"00000000-0000-4000-8000-000000000099"}', '00000000-0000-4000-8000-000000000001', false, false),
  ('role customer mismatch', '{"role_customer_id":"00000000-0000-4000-8000-000000000099"}', '00000000-0000-4000-8000-000000000001', false, false),
  ('project scope', '{"scope_kind":"PROJECT"}', '00000000-0000-4000-8000-000000000001', false, false),
  ('console scope', '{"scope_kind":"CONSOLE"}', '00000000-0000-4000-8000-000000000001', false, false),
  ('inactive assignment', '{"is_active_row":false}', '00000000-0000-4000-8000-000000000001', false, false),
  ('inactive role', '{"role_active":false}', '00000000-0000-4000-8000-000000000001', false, false),
  ('inactive principal', '{"principal_active":false}', '00000000-0000-4000-8000-000000000001', false, false),
  ('inactive customer', '{"customer_active":false}', '00000000-0000-4000-8000-000000000001', false, false),
  ('different installation', '{"installation_marker":"another_customer"}', '00000000-0000-4000-8000-000000000001', false, false),
  ('custom role', '{"is_system_role":false}', '00000000-0000-4000-8000-000000000001', false, false),
  ('unauthenticated', '{}', NULL, false, false),
  ('EveryArrow administrator', '{}', '00000000-0000-4000-8000-000000000001', true, true)
)
SELECT scenario.label, scenario.expected, (decision.result->>'authorized')::boolean AS actual
FROM scenarios scenario CROSS JOIN LATERAL (
  WITH base AS (SELECT '{
    "principal_id":"00000000-0000-4000-8000-000000000001",
    "customer_id":"00000000-0000-4000-8000-000000000002",
    "assignment_customer_id":"00000000-0000-4000-8000-000000000002",
    "role_customer_id":"00000000-0000-4000-8000-000000000002",
    "template_key":"INSTALLATION_OWNER","built_in_role_key":"INSTALLATION_OWNER",
    "is_system_role":true,"role_origin":"BUILT_IN","scope_kind":"CUSTOMER","role_scope":"CUSTOMER",
    "project_id":null,"console_id":null,"resource_namespace":null,
    "is_active_row":true,"role_active":true,"principal_active":true,"customer_active":true,
    "installation_marker":"bootstrap:platform_customer"
  }'::jsonb || scenario.patch AS data),
  fixture_roles AS (
    SELECT row.* FROM base, jsonb_to_record(data) AS row(
      principal_id uuid, customer_id uuid, assignment_customer_id uuid, role_customer_id uuid,
      template_key text, built_in_role_key text, is_system_role boolean, role_origin text,
      scope_kind text, role_scope text, project_id uuid, console_id uuid, resource_namespace text)
    WHERE (data->>'is_active_row')::boolean AND (data->>'role_active')::boolean
  ),
  fixture_principals(id,is_active_row,principal_type,source_reference,home_customer_id) AS (
    SELECT '00000000-0000-4000-8000-000000000001'::uuid,(data->>'principal_active')::boolean,
      'person',NULL::text,'00000000-0000-4000-8000-000000000002'::uuid FROM base
    UNION ALL
    SELECT '00000000-0000-4000-8000-000000000003'::uuid,true,'customer',data->>'installation_marker',NULL::uuid FROM base
  ),
  fixture_customers(id,is_active_row,principal_id) AS (
    SELECT '00000000-0000-4000-8000-000000000002'::uuid,(data->>'customer_active')::boolean,
      '00000000-0000-4000-8000-000000000003'::uuid FROM base
  ),
  fixture_root AS (SELECT scenario.actor::uuid AS principal_id WHERE scenario.root_admin)
  SELECT (${body}) AS result
) decision;
ROLLBACK;`;
}
