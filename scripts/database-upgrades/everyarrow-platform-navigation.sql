-- EveryArrow/everyarrow-ui#214; EveryArrow/ea-internals#123.
-- Composition only. Retain existing identities, capabilities and service policies.
BEGIN;
DO $migration$
DECLARE
    target_console constant uuid := 'f3dd66fa-7dd8-4ef7-ab5c-71a7bf60d9a8';
    primary_zone uuid;
    secondary_zone uuid;
    item_uuid uuid;
    parent_uuid uuid;
    route_uuid uuid;
    previous_path text;
    entry record;
BEGIN
    SELECT id INTO STRICT primary_zone FROM console.console_zone
      WHERE console_id=target_console AND zone_kind='NAV_LEVEL_1' AND is_active_row;
    SELECT id INTO STRICT secondary_zone FROM console.console_zone
      WHERE console_id=target_console AND zone_kind='NAV_LEVEL_2' AND is_active_row;

    -- Parent-first order is intentional. Existing entries keep their IDs and grants.
    FOR entry IN SELECT * FROM (VALUES
      (1, 'module.platform', NULL::text, 'Platform', '/platform', 'navigation-container', true, 70, 'LuSettings', false),
      (2, 'module.analyze', 'module.platform', 'Monitoring', '/platform/monitoring', 'navigation-container', true, 10, 'LuActivity', true),
      (3, 'module.security', 'module.platform', 'Security', '/platform/security', 'navigation-container', true, 20, 'LuShield', true),
      (4, 'group.platform.administration', 'module.platform', 'Administration', '/platform/administration', 'navigation-container', true, 30, 'LuSettings', false),
      (5, 'module.operations', 'group.platform.administration', 'Admin Tools', '/platform/admin-tools', 'navigation-container', true, 20, 'LuWrench', true),
      (6, 'group.platform.billing', 'module.platform', 'Billing', '/platform/billing-overview', 'navigation-container', true, 40, 'LuReceipt', false),
      (7, 'nav2.perch.reports', 'module.analyze', 'Executions', '/platform/executions', 'analyze', false, 10, 'LuActivity', true),
      (8, 'nav2.perch.logs', 'module.analyze', 'Logs', '/platform/logs', 'analyze', false, 20, 'LuList', true),
      (9, 'nav2.perch.dashboard', 'module.analyze', 'Dashboard', '/platform/dashboard', 'analyze', false, 30, 'LuGauge', true),
      (10, 'nav2.security.users', 'module.security', 'Users', '/platform/users', 'security', false, 10, 'LuUsers', true),
      (11, 'nav2.security.roles', 'module.security', 'Roles', '/platform/roles', 'security', false, 20, 'LuBadgeCheck', true),
      (12, 'nav2.security.applications', 'module.security', 'Applications', '/platform/applications', 'security', false, 30, 'LuAppWindow', true),
      (13, 'nav2.security.api-keys', 'module.security', 'API Keys', '/platform/api-keys', 'security', false, 40, 'LuKeyRound', true),
      (14, 'nav2.security.user-roles', 'module.security', 'Access Assignments', '/platform/user-roles', 'security', false, 50, 'LuUsers', true),
      (15, 'module.connections', 'group.platform.administration', 'Connections', '/platform/connections', 'connections', false, 10, 'LuPlug', true),
      (16, 'nav2.operations.builder', 'module.operations', 'Development Mode', '/platform/development-mode', 'builder', false, 10, 'LuCode', true),
      (17, 'nav2.platform.export', 'module.operations', 'Export', '/platform/export', 'coming-soon', false, 20, 'LuDownload', false),
      (18, 'nav2.platform.deployment', 'module.operations', 'Deployment / Docker Settings', '/platform/deployment-settings', 'coming-soon', false, 30, 'LuContainer', false),
      (19, 'nav2.operations.billing', 'group.platform.billing', 'Billing History', '/platform/billing', 'billing', false, 10, 'LuReceipt', true)
    ) AS entries(sequence, item_key, parent_key, label, path, component, is_group, menu_order, icon, must_exist)
    ORDER BY sequence
    LOOP
      SELECT zi.id, zi.route_id INTO item_uuid, route_uuid
        FROM console.zone_item zi JOIN console.console_zone z ON z.id=zi.console_zone_id
        WHERE z.console_id=target_console AND zi.zone_item_key=entry.item_key;
      IF item_uuid IS NULL AND entry.must_exist THEN
        RAISE EXCEPTION 'Platform navigation prerequisite missing: %', entry.item_key;
      END IF;
      IF item_uuid IS NULL THEN item_uuid := gen_random_uuid(); END IF;
      SELECT route_path INTO previous_path FROM console.console_route WHERE id=route_uuid;
      IF route_uuid IS NULL THEN route_uuid := gen_random_uuid(); END IF;
      parent_uuid := NULL;
      IF entry.parent_key IS NOT NULL THEN
        SELECT zi.id INTO STRICT parent_uuid FROM console.zone_item zi
          JOIN console.console_zone z ON z.id=zi.console_zone_id
          WHERE z.console_id=target_console AND zi.zone_item_key=entry.parent_key;
      END IF;

      INSERT INTO console.console_route(id, console_id, route_key, route_path, component_key,
        page_title, is_default, metadata, created_at, updated_at, is_active_row)
      VALUES(route_uuid, target_console, 'route.' || entry.item_key, entry.path, entry.component,
        entry.label, false, '{}', now(), now(), true)
      ON CONFLICT(id) DO UPDATE SET route_path=EXCLUDED.route_path,
        component_key=EXCLUDED.component_key, page_title=EXCLUDED.page_title, updated_at=now();

      INSERT INTO console.zone_item(id, console_zone_id, parent_zone_item_id, route_id,
        zone_item_key, item_kind, display_name, icon_key, component_key, display_order,
        is_auth_protected, onboarding_required, layout_override, metadata, created_at, updated_at, is_active_row)
      VALUES(item_uuid, CASE WHEN entry.parent_key IS NULL THEN primary_zone ELSE secondary_zone END,
        parent_uuid, route_uuid, entry.item_key, CASE WHEN entry.is_group THEN 'GROUP' ELSE 'ROUTE' END,
        entry.label, entry.icon, entry.component, entry.menu_order, true, false, '{"hasNav2":true}',
        jsonb_build_object('target_kind', CASE WHEN entry.is_group THEN 'NAVIGATION_GROUP' ELSE 'ROUTE' END),
        now(), now(), true)
      ON CONFLICT(id) DO UPDATE SET console_zone_id=EXCLUDED.console_zone_id,
        parent_zone_item_id=EXCLUDED.parent_zone_item_id, route_id=EXCLUDED.route_id,
        item_kind=EXCLUDED.item_kind, display_name=EXCLUDED.display_name,
        component_key=EXCLUDED.component_key, display_order=EXCLUDED.display_order,
        layout_override=COALESCE(console.zone_item.layout_override, '{}'::jsonb) || EXCLUDED.layout_override,
        metadata=COALESCE(console.zone_item.metadata, '{}'::jsonb) || EXCLUDED.metadata, updated_at=now();

      IF previous_path IS NOT NULL AND previous_path<>entry.path AND previous_path<>'/operations' THEN
        UPDATE console.zone_item SET metadata=jsonb_set(metadata, '{route_aliases}',
          COALESCE(metadata->'route_aliases','[]'::jsonb) || jsonb_build_array(previous_path))
          WHERE id=item_uuid AND NOT COALESCE(metadata->'route_aliases','[]'::jsonb) ? previous_path;
      END IF;
    END LOOP;

    -- Historical deep links remain metadata-owned, including old query-based Perch views.
    FOR entry IN SELECT * FROM (VALUES
      ('module.platform', '["/operations"]'::jsonb),
      ('module.analyze', '["/analyze","/perch"]'::jsonb),
      ('nav2.perch.reports', '["/analyze/reports","/perch/reports","/analyze?view=calendar","/analyze?view=operations"]'::jsonb),
      ('nav2.perch.logs', '["/analyze/logs","/perch/logs","/analyze?view=job-data"]'::jsonb),
      ('nav2.perch.dashboard', '["/analyze/dashboard","/perch/dashboard","/analyze?view=dashboard"]'::jsonb),
      ('module.connections', '["/connections","/operations/connections"]'::jsonb),
      ('nav2.operations.builder', '["/operations/builder"]'::jsonb),
      ('nav2.operations.billing', '["/operations/billing"]'::jsonb)
    ) AS aliases(item_key, paths)
    LOOP
      UPDATE console.zone_item zi SET metadata=jsonb_set(zi.metadata, '{route_aliases}',
        (SELECT jsonb_agg(DISTINCT value) FROM jsonb_array_elements(
          COALESCE(zi.metadata->'route_aliases','[]'::jsonb) || entry.paths))), updated_at=now()
        FROM console.console_zone z WHERE z.id=zi.console_zone_id AND z.console_id=target_console
          AND zi.zone_item_key=entry.item_key;
    END LOOP;
END
$migration$;
COMMIT;
