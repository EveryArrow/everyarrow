-- Issue #133: make the database the authoritative Console navigation model.
-- Safe to rerun. Existing primary rows retain their stable identifiers.

BEGIN;

UPDATE console.console
SET default_route_path = '/projects',
    updated_at = now()
WHERE id = 'f3dd66fa-7dd8-4ef7-ab5c-71a7bf60d9a8'::uuid;

UPDATE console.console_route
SET route_key = 'route.connections',
    route_path = '/connections',
    component_key = 'connections',
    page_title = 'Connections',
    updated_at = now()
WHERE id = 'aa6012dd-d14d-44b2-82aa-adcaccfeba87'::uuid;

UPDATE console.console_route
SET is_default = false,
    updated_at = now()
WHERE console_id = 'f3dd66fa-7dd8-4ef7-ab5c-71a7bf60d9a8'::uuid
  AND is_default = true;

WITH desired_routes(id, route_key, route_path, component_key, page_title) AS (
    VALUES
        ('c45f95e9-27c7-4db8-b4db-133000000001'::uuid, 'route.projects', '/projects', 'projects', 'Projects'),
        ('c45f95e9-27c7-4db8-b4db-133000000002'::uuid, 'route.foundry', '/foundry', 'foundry', 'Foundry'),
        ('c45f95e9-27c7-4db8-b4db-133000000003'::uuid, 'route.pipelines', '/pipelines', 'pipelines', 'DITTOE'),
        ('aa6012dd-d14d-44b2-82aa-adcaccfeba87'::uuid, 'route.connections', '/connections', 'connections', 'Connections'),
        ('c45f95e9-27c7-4db8-b4db-133000000005'::uuid, 'route.security', '/security', 'security', 'Security'),
        ('c45f95e9-27c7-4db8-b4db-133000000006'::uuid, 'route.analyze', '/analyze', 'analyze', 'Perch'),
        ('c45f95e9-27c7-4db8-b4db-133000000007'::uuid, 'route.operations', '/operations', 'operations', 'Operations')
)
INSERT INTO console.console_route (
    id, console_id, route_key, route_path, component_key, page_title,
    capability_key, is_default, metadata, created_at, updated_at, is_active_row
)
SELECT
    desired.id,
    'f3dd66fa-7dd8-4ef7-ab5c-71a7bf60d9a8'::uuid,
    desired.route_key,
    desired.route_path,
    desired.component_key,
    desired.page_title,
    NULL,
    desired.route_key = 'route.projects',
    '{}'::jsonb,
    now(),
    now(),
    true
FROM desired_routes desired
WHERE NOT EXISTS (
    SELECT 1
    FROM console.console_route existing
    WHERE existing.console_id = 'f3dd66fa-7dd8-4ef7-ab5c-71a7bf60d9a8'::uuid
      AND existing.route_key = desired.route_key
);

WITH desired_routes(route_key, route_path, component_key, page_title) AS (
    VALUES
        ('route.projects', '/projects', 'projects', 'Projects'),
        ('route.foundry', '/foundry', 'foundry', 'Foundry'),
        ('route.pipelines', '/pipelines', 'pipelines', 'DITTOE'),
        ('route.connections', '/connections', 'connections', 'Connections'),
        ('route.security', '/security', 'security', 'Security'),
        ('route.analyze', '/analyze', 'analyze', 'Perch'),
        ('route.operations', '/operations', 'operations', 'Operations')
)
UPDATE console.console_route route
SET route_path = desired.route_path,
    component_key = desired.component_key,
    page_title = desired.page_title,
    is_default = desired.route_key = 'route.projects',
    is_active_row = true,
    updated_at = now()
FROM desired_routes desired
WHERE route.console_id = 'f3dd66fa-7dd8-4ef7-ab5c-71a7bf60d9a8'::uuid
  AND route.route_key = desired.route_key;

WITH desired_items(
    id, route_key, zone_item_key, display_name, description, capability_key,
    icon_key, component_key, display_order, metadata
) AS (
    VALUES
        ('d65f95e9-27c7-4db8-b4db-133000000001'::uuid, 'route.projects', 'module.projects', 'Projects', 'Select or switch the active project.', NULL, 'MdWorkspaces', 'projects', 10, '{"surfaces":["everyarrow-public","everyarrow-internal"]}'::jsonb),
        ('90436258-d3b9-49a8-9346-dc27d5d5a7be'::uuid, 'route.foundry', 'module.foundry', 'Foundry', 'Generate and manage project web services.', 'everyarrow-platform.module.foundry', 'LuFactory', 'foundry', 20, '{"surfaces":["everyarrow-public","everyarrow-internal"]}'::jsonb),
        ('9665a0c5-c7ae-4a00-b452-374f8d4cca13'::uuid, 'route.pipelines', 'module.pipelines', 'DITTOE', 'Design and run project data pipelines.', 'everyarrow-platform.module.dittoe', 'LuWorkflow', 'pipelines', 30, '{"surfaces":["everyarrow-public","everyarrow-internal"]}'::jsonb),
        ('17a47b01-2bb8-49c9-8d7c-2e2b515c2bcc'::uuid, 'route.connections', 'module.connections', 'Connections', 'Manage project data connections.', NULL, 'LuCable', 'connections', 40, '{"surfaces":["everyarrow-public","everyarrow-internal"]}'::jsonb),
        ('7893db79-499d-48f9-8393-8a0f7d3b49c7'::uuid, 'route.security', 'module.security', 'Security', 'Manage users, roles, keys, and Console navigation.', 'everyarrow-platform.module.security', 'LuShield', 'security', 50, '{"surfaces":["everyarrow-public","everyarrow-internal"]}'::jsonb),
        ('f63e734c-d9b2-4f5f-93ac-88bc9584ba49'::uuid, 'route.analyze', 'module.analyze', 'Perch', 'Inspect project execution and operational telemetry.', 'everyarrow-platform.module.perch', 'LuActivity', 'analyze', 60, '{"surfaces":["everyarrow-public","everyarrow-internal"]}'::jsonb),
        ('d65f95e9-27c7-4db8-b4db-133000000007'::uuid, 'route.operations', 'module.operations', 'Operations', 'Run internal Console release and registry checks.', NULL, 'MdMiscellaneousServices', 'operations', 70, '{"surfaces":["everyarrow-internal"]}'::jsonb)
)
INSERT INTO console.zone_item (
    id, console_zone_id, parent_zone_item_id, route_id, zone_item_key,
    item_kind, display_name, description, capability_key, icon_key,
    component_key, signal_key, align, display_order, is_auth_protected,
    onboarding_required, layout_override, metadata, created_at, updated_at,
    is_active_row
)
SELECT
    desired.id,
    '1f4ad9fe-47ef-450a-8892-cf634852eb01'::uuid,
    NULL,
    route.id,
    desired.zone_item_key,
    'MODULE',
    desired.display_name,
    desired.description,
    desired.capability_key,
    desired.icon_key,
    desired.component_key,
    NULL,
    NULL,
    desired.display_order,
    true,
    false,
    '{"hasNav2":false}'::jsonb,
    desired.metadata,
    now(),
    now(),
    true
FROM desired_items desired
JOIN console.console_route route
  ON route.console_id = 'f3dd66fa-7dd8-4ef7-ab5c-71a7bf60d9a8'::uuid
 AND route.route_key = desired.route_key
WHERE NOT EXISTS (
    SELECT 1 FROM console.zone_item existing WHERE existing.id = desired.id
);

WITH desired_items(
    id, route_key, zone_item_key, display_name, description, capability_key,
    icon_key, component_key, display_order, metadata
) AS (
    VALUES
        ('d65f95e9-27c7-4db8-b4db-133000000001'::uuid, 'route.projects', 'module.projects', 'Projects', 'Select or switch the active project.', NULL, 'MdWorkspaces', 'projects', 10, '{"surfaces":["everyarrow-public","everyarrow-internal"]}'::jsonb),
        ('90436258-d3b9-49a8-9346-dc27d5d5a7be'::uuid, 'route.foundry', 'module.foundry', 'Foundry', 'Generate and manage project web services.', 'everyarrow-platform.module.foundry', 'LuFactory', 'foundry', 20, '{"surfaces":["everyarrow-public","everyarrow-internal"]}'::jsonb),
        ('9665a0c5-c7ae-4a00-b452-374f8d4cca13'::uuid, 'route.pipelines', 'module.pipelines', 'DITTOE', 'Design and run project data pipelines.', 'everyarrow-platform.module.dittoe', 'LuWorkflow', 'pipelines', 30, '{"surfaces":["everyarrow-public","everyarrow-internal"]}'::jsonb),
        ('17a47b01-2bb8-49c9-8d7c-2e2b515c2bcc'::uuid, 'route.connections', 'module.connections', 'Connections', 'Manage project data connections.', NULL, 'LuCable', 'connections', 40, '{"surfaces":["everyarrow-public","everyarrow-internal"]}'::jsonb),
        ('7893db79-499d-48f9-8393-8a0f7d3b49c7'::uuid, 'route.security', 'module.security', 'Security', 'Manage users, roles, keys, and Console navigation.', 'everyarrow-platform.module.security', 'LuShield', 'security', 50, '{"surfaces":["everyarrow-public","everyarrow-internal"]}'::jsonb),
        ('f63e734c-d9b2-4f5f-93ac-88bc9584ba49'::uuid, 'route.analyze', 'module.analyze', 'Perch', 'Inspect project execution and operational telemetry.', 'everyarrow-platform.module.perch', 'LuActivity', 'analyze', 60, '{"surfaces":["everyarrow-public","everyarrow-internal"]}'::jsonb),
        ('d65f95e9-27c7-4db8-b4db-133000000007'::uuid, 'route.operations', 'module.operations', 'Operations', 'Run internal Console release and registry checks.', NULL, 'MdMiscellaneousServices', 'operations', 70, '{"surfaces":["everyarrow-internal"]}'::jsonb)
)
UPDATE console.zone_item item
SET console_zone_id = '1f4ad9fe-47ef-450a-8892-cf634852eb01'::uuid,
    parent_zone_item_id = NULL,
    route_id = route.id,
    zone_item_key = desired.zone_item_key,
    item_kind = 'MODULE',
    display_name = desired.display_name,
    description = desired.description,
    capability_key = desired.capability_key,
    icon_key = desired.icon_key,
    component_key = desired.component_key,
    display_order = desired.display_order,
    is_auth_protected = true,
    layout_override = '{"hasNav2":false}'::jsonb,
    metadata = desired.metadata,
    is_active_row = true,
    updated_at = now()
FROM desired_items desired
JOIN console.console_route route
  ON route.console_id = 'f3dd66fa-7dd8-4ef7-ab5c-71a7bf60d9a8'::uuid
 AND route.route_key = desired.route_key
WHERE item.id = desired.id;

-- Models remains compiled for future work but is not an active database menu.
UPDATE console.zone_item
SET is_active_row = false,
    updated_at = now()
WHERE id = '9ecd8bbf-32dd-4545-b97f-93790f56f384'::uuid;

-- This screen edits Console navigation, not app_security.application rows.
UPDATE console.console_route
SET page_title = 'Navigation',
    updated_at = now()
WHERE route_key = 'route.security.applications'
  AND console_id = 'f3dd66fa-7dd8-4ef7-ab5c-71a7bf60d9a8'::uuid;

UPDATE console.zone_item
SET display_name = 'Navigation',
    description = 'Manage database-authored primary Console navigation.',
    updated_at = now()
WHERE id = '0664041e-fde3-4186-89d8-8c87a1ea7aab'::uuid;

COMMIT;
