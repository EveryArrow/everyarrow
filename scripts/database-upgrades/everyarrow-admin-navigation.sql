-- EveryArrow/ea-internals#125; EveryArrow/everyarrow-ui#218.
-- Forward-only composition correction; preserve item IDs, descendants and grants.
BEGIN;
DO $migration$
DECLARE
    target_console constant uuid := 'f3dd66fa-7dd8-4ef7-ab5c-71a7bf60d9a8';
    primary_zone uuid;
    root_id uuid;
    entry record;
    destination record;
    new_path text;
BEGIN
    SELECT id INTO STRICT primary_zone FROM console.console_zone
      WHERE console_id=target_console AND zone_kind='NAV_LEVEL_1' AND is_active_row;

    FOR entry IN SELECT * FROM (VALUES
      ('module.projects', 'Projects', 'EveryArrow', 10),
      ('module.foundry', 'Event Services', 'Foundry', 20),
      ('module.pipelines', 'Pipeline', 'DITTOE', 30),
      ('module.analyze', 'Monitoring', 'Perch', 50),
      ('module.security', 'Security', 'SAFE', 60),
      ('module.platform', 'Admin', 'Platform', 70)
    ) AS roots(item_key, label, subtitle, menu_order)
    LOOP
      SELECT zi.id INTO STRICT root_id FROM console.zone_item zi
        JOIN console.console_zone z ON z.id=zi.console_zone_id
        WHERE z.console_id=target_console AND zi.zone_item_key=entry.item_key;
      UPDATE console.zone_item SET console_zone_id=primary_zone,
        parent_zone_item_id=NULL, display_name=entry.label,
        metadata=COALESCE(metadata,'{}'::jsonb) || jsonb_build_object('navigation_subtitle', entry.subtitle),
        display_order=entry.menu_order, updated_at=now() WHERE id=root_id;
      UPDATE console.console_route SET page_title=entry.label, updated_at=now()
        WHERE id=(SELECT route_id FROM console.zone_item WHERE id=root_id);
    END LOOP;

    -- Derive destinations from retained hierarchy, not a duplicate submenu catalog.
    FOR destination IN
      WITH RECURSIVE descendants AS (
        SELECT zi.id, zi.route_id,
          CASE zi.zone_item_key WHEN 'module.analyze' THEN '/monitoring'
            WHEN 'module.security' THEN '/security' ELSE '/admin' END AS prefix,
          true AS is_root, ARRAY[zi.id] AS ancestors
        FROM console.zone_item zi JOIN console.console_zone z ON z.id=zi.console_zone_id
        WHERE z.console_id=target_console
          AND zi.zone_item_key IN ('module.analyze', 'module.security', 'module.platform')
        UNION ALL
        SELECT child.id, child.route_id, parent.prefix, false, parent.ancestors || child.id
        FROM descendants parent JOIN console.zone_item child ON child.parent_zone_item_id=parent.id
          JOIN console.console_zone z ON z.id=child.console_zone_id
        WHERE z.console_id=target_console AND NOT child.id=ANY(parent.ancestors)
      )
      SELECT d.*, r.route_path FROM descendants d
        JOIN console.console_route r ON r.id=d.route_id AND r.console_id=target_console
    LOOP
      new_path := CASE WHEN destination.is_root THEN destination.prefix
        WHEN destination.route_path LIKE '/platform/%'
          THEN destination.prefix || substring(destination.route_path FROM length('/platform')+1)
        ELSE destination.route_path END;
      IF new_path<>destination.route_path THEN
        UPDATE console.zone_item SET metadata=jsonb_set(COALESCE(metadata,'{}'::jsonb), '{route_aliases}',
          (SELECT jsonb_agg(DISTINCT value) FROM jsonb_array_elements(
            COALESCE(metadata->'route_aliases','[]'::jsonb) || jsonb_build_array(destination.route_path)))),
          updated_at=now() WHERE id=destination.id;
        UPDATE console.console_route SET route_path=new_path, updated_at=now() WHERE id=destination.route_id;
      END IF;
    END LOOP;
END
$migration$;
COMMIT;
