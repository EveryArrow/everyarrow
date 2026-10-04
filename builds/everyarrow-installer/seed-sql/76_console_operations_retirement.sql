-- everyarrow-ui #191 / ea-internals #98. Idempotent, no role grants or service-policy changes.
BEGIN;
DO $migration$
DECLARE
    target_console constant uuid := 'f3dd66fa-7dd8-4ef7-ab5c-71a7bf60d9a8';
    primary_zone uuid;
    secondary_zone uuid;
    parent_item uuid;
    route_uuid uuid;
    item_uuid uuid;
    entry record;
BEGIN
    SELECT id INTO STRICT primary_zone FROM console.console_zone
      WHERE console_id = target_console AND zone_kind = 'NAV_LEVEL_1' AND is_active_row;
    SELECT id INTO STRICT secondary_zone FROM console.console_zone
      WHERE console_id = target_console AND zone_kind = 'NAV_LEVEL_2' AND is_active_row;

    FOR entry IN SELECT * FROM (VALUES
      ('operations', '/operations', 'Operations', 'MdMiscellaneousServices', 70, NULL::varchar),
      ('billing', '/operations/billing', 'Billing History', 'MdReceipt', 10, NULL::varchar),
      ('builder', '/operations/builder', 'Builder', 'MdBuild', 20, 'everyarrow-platform.module.security')
    ) AS entries(component, path, label, icon, sort_order, capability)
    ORDER BY (component='operations') DESC, sort_order
    LOOP
      SELECT id INTO route_uuid FROM console.console_route
        WHERE console_id = target_console AND route_key = 'route.' || entry.component;
      IF route_uuid IS NULL THEN route_uuid := gen_random_uuid(); END IF;
      INSERT INTO console.console_route(id, console_id, route_key, route_path, component_key,
        page_title, capability_key, is_default, metadata, created_at, updated_at, is_active_row)
      VALUES(route_uuid, target_console, 'route.' || entry.component, entry.path, entry.component,
        entry.label, entry.capability, false, '{}', now(), now(), true)
      ON CONFLICT(id) DO UPDATE SET route_path=EXCLUDED.route_path, component_key=EXCLUDED.component_key,
        page_title=EXCLUDED.page_title, is_active_row=true, updated_at=now();

      SELECT id INTO item_uuid FROM console.zone_item
        WHERE console_zone_id IN (primary_zone, secondary_zone)
          AND zone_item_key = CASE WHEN entry.component='operations' THEN 'module.operations' ELSE 'nav2.operations.' || entry.component END;
      IF item_uuid IS NULL THEN item_uuid := gen_random_uuid(); END IF;
      INSERT INTO console.zone_item(id, console_zone_id, parent_zone_item_id, route_id,
        zone_item_key, item_kind, display_name, capability_key, icon_key, component_key,
        display_order, is_auth_protected, onboarding_required, layout_override, metadata,
        created_at, updated_at, is_active_row)
      VALUES(item_uuid, CASE WHEN entry.component='operations' THEN primary_zone ELSE secondary_zone END,
        CASE WHEN entry.component='operations' THEN NULL ELSE parent_item END, route_uuid,
        CASE WHEN entry.component='operations' THEN 'module.operations' ELSE 'nav2.operations.' || entry.component END,
        CASE WHEN entry.component='operations' THEN 'MODULE' ELSE 'ROUTE' END,
        entry.label, entry.capability, entry.icon, entry.component, entry.sort_order, true, false,
        CASE WHEN entry.component='operations' THEN '{"hasNav2":true}'::jsonb ELSE '{}'::jsonb END,
        '{"surfaces":["everyarrow-public","everyarrow-internal"]}', now(), now(), true)
      ON CONFLICT(id) DO UPDATE SET console_zone_id=EXCLUDED.console_zone_id,
        parent_zone_item_id=EXCLUDED.parent_zone_item_id, route_id=EXCLUDED.route_id,
        display_name=EXCLUDED.display_name, component_key=EXCLUDED.component_key,
        layout_override=EXCLUDED.layout_override, metadata=EXCLUDED.metadata,
        is_active_row=true, updated_at=now();
      IF entry.component='operations' THEN parent_item := item_uuid; END IF;
    END LOOP;

    -- Retire navigation without deleting historical metadata or business data.
    UPDATE console.console_route SET is_active_row=false, updated_at=now()
      WHERE console_id=target_console AND component_key IN
        ('models','model','pipelines-maintenance','complete-onboarding','upgrade-plan','ec2-status','service-data-store-demo');
    UPDATE console.zone_item SET is_active_row=false, updated_at=now()
      WHERE console_zone_id IN (SELECT id FROM console.console_zone WHERE console_id=target_console)
        AND (zone_item_key='module.model' OR zone_item_key LIKE 'nav2.model.%'
          OR route_id IN (SELECT id FROM console.console_route WHERE console_id=target_console AND NOT is_active_row));
END
$migration$;
COMMIT;
