-- EveryArrow/ea-internals#125: compact function-first label; preserve Foundry subtitle.
BEGIN;
DO $migration$
DECLARE
    item_id uuid;
    item_route_id uuid;
BEGIN
    SELECT zi.id, zi.route_id INTO STRICT item_id, item_route_id
      FROM console.zone_item zi JOIN console.console_zone z ON z.id=zi.console_zone_id
      WHERE z.console_id='f3dd66fa-7dd8-4ef7-ab5c-71a7bf60d9a8'::uuid
        AND zi.zone_item_key='module.foundry';
    UPDATE console.zone_item SET display_name='Event Mgmt', updated_at=now()
      WHERE id=item_id;
    UPDATE console.console_route SET page_title='Event Mgmt', updated_at=now()
      WHERE id=item_route_id;
END
$migration$;
COMMIT;
