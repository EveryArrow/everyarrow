-- EveryArrow/ea-internals#119; EveryArrow/everyarrow-ui#209.
-- Restore existing secured navigation, retaining row identities and route/capability contracts.
BEGIN;
UPDATE console.zone_item
SET layout_override = COALESCE(layout_override, '{}'::jsonb) || '{"hasNav2":true}'::jsonb,
    updated_at = now()
WHERE zone_item_key = 'module.security';

UPDATE console.zone_item
SET display_name = CASE zone_item_key
        WHEN 'nav2.security.applications' THEN 'Console Navigation'
        WHEN 'nav2.security.users' THEN 'Principals'
        WHEN 'nav2.security.user-roles' THEN 'Access Assignments'
        ELSE display_name END,
    updated_at = now()
WHERE zone_item_key IN ('nav2.security.applications', 'nav2.security.users', 'nav2.security.user-roles');

UPDATE console.console_route route
SET page_title = item.display_name, updated_at = now()
FROM console.zone_item item
WHERE item.route_id = route.id
  AND item.zone_item_key IN ('nav2.security.applications', 'nav2.security.users', 'nav2.security.user-roles');
COMMIT;
