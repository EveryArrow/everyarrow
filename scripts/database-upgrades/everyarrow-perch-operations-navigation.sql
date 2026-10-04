-- EveryArrow/ea-internals#121; EveryArrow/everyarrow-ui#211.
BEGIN;
UPDATE console.zone_item SET layout_override=layout_override || '{"hasNav2":true}'::jsonb,
 updated_at=now() WHERE zone_item_key='module.analyze';
UPDATE console.zone_item SET component_key='analyze',
 display_name=CASE zone_item_key WHEN 'nav2.perch.reports' THEN 'Operations' ELSE display_name END,
 display_order=CASE zone_item_key WHEN 'nav2.perch.dashboard' THEN 10 WHEN 'nav2.perch.reports' THEN 20 ELSE 30 END,
 updated_at=now() WHERE zone_item_key IN ('nav2.perch.dashboard','nav2.perch.reports','nav2.perch.logs');
UPDATE console.console_route r SET route_path=replace(r.route_path,'/perch/','/analyze/'),
 component_key='analyze',page_title=z.display_name,updated_at=now()
 FROM console.zone_item z WHERE z.route_id=r.id AND z.zone_item_key IN ('nav2.perch.dashboard','nav2.perch.reports','nav2.perch.logs');
UPDATE console.zone_item SET is_active_row=false,updated_at=now()
 WHERE zone_item_key IN ('toolbar.perch.dashboard','toolbar.perch.operations','toolbar.perch.logs');
UPDATE console.zone_item c SET console_zone_id=n.id,parent_zone_item_id=o.id,
 item_kind='ROUTE',layout_override=c.layout_override || '{"hasNav2":true}'::jsonb,display_order=10,updated_at=now()
 FROM console.zone_item o JOIN console.console_zone n ON n.zone_kind='NAV_LEVEL_2'
 JOIN console.console_zone p ON p.console_id=n.console_id
 WHERE o.zone_item_key='module.operations' AND p.id=o.console_zone_id AND c.zone_item_key='module.connections';
UPDATE console.console_route r SET route_path='/operations/connections',updated_at=now()
 FROM console.zone_item z WHERE z.route_id=r.id AND z.zone_item_key='module.connections';
COMMIT;
