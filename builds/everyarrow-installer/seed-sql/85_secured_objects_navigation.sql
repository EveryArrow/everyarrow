-- ea-internals#134 / everyarrow-ui#225. Metadata only; creates no capabilities or grants.
BEGIN;
DO $migration$
DECLARE
    source_item record;
    route_uuid uuid;
    item_uuid uuid;
    requirement text;
BEGIN
    FOR source_item IN
        SELECT zi.*, z.console_id FROM console.zone_item zi
        JOIN console.console_zone z ON z.id=zi.console_zone_id
        WHERE zi.zone_item_key='nav2.security.applications' AND zi.is_active_row AND z.is_active_row
    LOOP
        route_uuid := md5(source_item.console_id::text || ':route.security.secured-objects')::uuid;
        item_uuid := md5(source_item.console_id::text || ':nav2.security.secured-objects')::uuid;
        INSERT INTO console.console_route(id,console_id,route_key,route_path,component_key,page_title,
            is_default,metadata,created_at,updated_at,is_active_row)
        VALUES(route_uuid,source_item.console_id,'route.security.secured-objects','/security/secured-objects',
            'secured-objects','Secured Objects',false,'{}',now(),now(),true)
        ON CONFLICT(id) DO NOTHING;
        INSERT INTO console.zone_item(id,console_zone_id,parent_zone_item_id,route_id,zone_item_key,item_kind,
            display_name,description,icon_key,component_key,display_order,is_auth_protected,
            onboarding_required,layout_override,metadata,created_at,updated_at,is_active_row)
        VALUES(item_uuid,source_item.console_zone_id,source_item.parent_zone_item_id,route_uuid,
            'nav2.security.secured-objects','ROUTE','Secured Objects','Inspect Console Zone Items and Registered Events.',
            'LuShield','secured-objects',COALESCE(source_item.display_order,30)+1,true,false,
            '{"hasNav2":true,"hasToolbar":false}',
            '{"surfaces":["everyarrow-public","everyarrow-internal"]}',now(),now(),true)
        ON CONFLICT(id) DO NOTHING;
        FOREACH requirement IN ARRAY ARRAY['everyarrow-platform.nav.security.applications','everyarrow-platform.nav.security.roles']
        LOOP
            INSERT INTO console.zone_item_capability_requirement(id,zone_item_id,capability_key,
                requirement_kind,authorization_effect,is_required,metadata,created_at,updated_at,is_active_row)
            VALUES(md5(item_uuid::text || ':' || requirement)::uuid,item_uuid,requirement,
                'DISPLAY','SHOW',true,'{}',now(),now(),true)
            ON CONFLICT(id) DO NOTHING;
        END LOOP;
    END LOOP;
    IF NOT FOUND THEN
        RAISE EXCEPTION 'Secured Objects navigation requires existing Security Console Navigation metadata';
    END IF;
END;
$migration$;
COMMIT;
