-- Issue EveryArrow/everyarrow-ui#137: database-authored Projects toolbar.
-- Idempotent for existing Docker installations and fresh installer databases.

BEGIN;

INSERT INTO console.zone_item (
    id, console_zone_id, parent_zone_item_id, route_id, zone_item_key,
    item_kind, display_name, description, capability_key, icon_key,
    component_key, template_type, signal_key, align, display_order,
    is_auth_protected, onboarding_required, layout_override, metadata,
    created_at, updated_at, is_active_row
) VALUES
    (
        '13700000-0000-4000-8000-000000000001',
        '8973a0ea-9415-47e3-a05f-d436665d8347',
        'd65f95e9-27c7-4db8-b4db-133000000001', NULL,
        'toolbar.projects.create', 'TOOLBAR_ACTION', 'Create',
        'Create a project workspace.', NULL, 'LuPlus', 'grid-button', 3,
        'onProjectsCreate', 'LEFT', 10, true, false, '{}', '{}',
        now(), now(), true
    ),
    (
        '13700000-0000-4000-8000-000000000002',
        '8973a0ea-9415-47e3-a05f-d436665d8347',
        'd65f95e9-27c7-4db8-b4db-133000000001', NULL,
        'toolbar.projects.archive', 'TOOLBAR_ACTION', 'Archive',
        'Archive the current non-default project.', NULL, 'LuArchive',
        'grid-button', 3, 'onProjectsArchive', 'LEFT', 20, true, false,
        '{}', '{}', now(), now(), true
    )
ON CONFLICT (id) DO UPDATE
SET console_zone_id = EXCLUDED.console_zone_id,
    parent_zone_item_id = EXCLUDED.parent_zone_item_id,
    route_id = EXCLUDED.route_id,
    zone_item_key = EXCLUDED.zone_item_key,
    item_kind = EXCLUDED.item_kind,
    display_name = EXCLUDED.display_name,
    description = EXCLUDED.description,
    capability_key = EXCLUDED.capability_key,
    icon_key = EXCLUDED.icon_key,
    component_key = EXCLUDED.component_key,
    template_type = EXCLUDED.template_type,
    signal_key = EXCLUDED.signal_key,
    align = EXCLUDED.align,
    display_order = EXCLUDED.display_order,
    is_auth_protected = EXCLUDED.is_auth_protected,
    onboarding_required = EXCLUDED.onboarding_required,
    layout_override = EXCLUDED.layout_override,
    metadata = EXCLUDED.metadata,
    updated_at = now(),
    is_active_row = true;

UPDATE console.zone_item
SET is_active_row = false,
    updated_at = now()
WHERE parent_zone_item_id = 'd65f95e9-27c7-4db8-b4db-133000000001'
  AND zone_item_key = 'toolbar.projects.refresh';

COMMIT;
