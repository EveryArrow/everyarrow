-- EveryArrow/ea-internals#132 and everyarrow-ui#224: metadata-owned shared context.
BEGIN;
INSERT INTO console.zone_item (
    id, console_zone_id, parent_zone_item_id, zone_item_key, item_kind,
    display_name, description, component_key, align, display_order,
    is_auth_protected, onboarding_required, metadata, created_at, updated_at, is_active_row
)
SELECT '13220000-0000-4000-8000-000000000001'::uuid, zone.id, NULL,
    'toolbar.project-context', 'TOOLBAR_COMPONENT', 'Current project',
    'Show the authoritative project or platform scope and open the existing project selection flow.',
    'project-context', 'LEFT', -100, true, false, '{}'::jsonb, now(), now(), true
FROM console.console_zone zone
WHERE zone.console_id='f3dd66fa-7dd8-4ef7-ab5c-71a7bf60d9a8'::uuid
    AND zone.zone_kind='TOOLBAR' AND zone.is_active_row
ON CONFLICT (id) DO UPDATE SET console_zone_id=EXCLUDED.console_zone_id,
    parent_zone_item_id=NULL, component_key=EXCLUDED.component_key,
    display_name=EXCLUDED.display_name, description=EXCLUDED.description,
    align=EXCLUDED.align, display_order=EXCLUDED.display_order,
    is_auth_protected=true, is_active_row=true, updated_at=now();
COMMIT;
