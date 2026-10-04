-- EveryArrow/ea-internals#118 and EveryArrow/everyarrow-ui#207.
-- Foundry consumes GridButton signals; Zone Items own all toolbar presentation.
BEGIN;

INSERT INTO console.zone_item (
    id, console_zone_id, parent_zone_item_id, zone_item_key, item_kind,
    display_name, capability_key, icon_key, component_key, template_type,
    signal_key, align, display_order, is_auth_protected, onboarding_required,
    layout_override, metadata, created_at, updated_at, is_active_row
)
SELECT action.id::uuid, '8973a0ea-9415-47e3-a05f-d436665d8347'::uuid,
    '90436258-d3b9-49a8-9346-dc27d5d5a7be'::uuid,
    action.item_key, 'TOOLBAR_ACTION', action.label,
    'everyarrow-platform.module.foundry', action.icon, 'grid-button', 3,
    action.signal, 'LEFT', action.position, true, false, '{}'::jsonb, '{}'::jsonb,
    now(), now(), true
FROM (VALUES
    ('11800000-0000-4000-8000-000000000001', 'toolbar.foundry.new', 'New', 'LuPlus', 'onFoundrySurfaceNew', 10),
    ('11800000-0000-4000-8000-000000000002', 'toolbar.foundry.edit', 'Edit', 'LuPenLine', 'onFoundrySurfaceEdit', 20),
    ('11800000-0000-4000-8000-000000000003', 'toolbar.foundry.delete', 'Delete', 'LuTrash2', 'onFoundrySurfaceDelete', 30),
    ('11800000-0000-4000-8000-000000000004', 'toolbar.foundry.postman', 'Postman Download', 'LuDownload', 'onFoundryPostmanDownload', 40)
) AS action(id, item_key, label, icon, signal, position)
ON CONFLICT (id) DO UPDATE SET
    console_zone_id = EXCLUDED.console_zone_id,
    parent_zone_item_id = EXCLUDED.parent_zone_item_id,
    zone_item_key = EXCLUDED.zone_item_key, item_kind = EXCLUDED.item_kind,
    display_name = EXCLUDED.display_name, capability_key = EXCLUDED.capability_key,
    icon_key = EXCLUDED.icon_key, component_key = EXCLUDED.component_key,
    template_type = EXCLUDED.template_type, signal_key = EXCLUDED.signal_key,
    align = EXCLUDED.align, display_order = EXCLUDED.display_order,
    is_auth_protected = EXCLUDED.is_auth_protected,
    onboarding_required = EXCLUDED.onboarding_required,
    layout_override = EXCLUDED.layout_override, metadata = EXCLUDED.metadata,
    updated_at = now(), is_active_row = true;

-- Inherit the module display permission; service-call authorization remains server-side.
INSERT INTO console.zone_item_capability_requirement (
    id, zone_item_id, capability_key, requirement_kind, authorization_effect,
    is_required, metadata, created_at, updated_at, is_active_row
)
SELECT md5(item.id::text || ':foundry-display')::uuid, item.id,
    'everyarrow-platform.module.foundry', 'DISPLAY', 'SHOW', true,
    '{}'::jsonb, now(), now(), true
FROM console.zone_item item
WHERE item.id IN (
    '11800000-0000-4000-8000-000000000001', '11800000-0000-4000-8000-000000000002',
    '11800000-0000-4000-8000-000000000003', '11800000-0000-4000-8000-000000000004'
)
ON CONFLICT (id) DO UPDATE SET capability_key = EXCLUDED.capability_key,
    requirement_kind = EXCLUDED.requirement_kind, authorization_effect = EXCLUDED.authorization_effect,
    is_required = EXCLUDED.is_required, updated_at = now(), is_active_row = true;
COMMIT;
