-- EveryArrow/ea-internals#120; EveryArrow/everyarrow-ui#210.
BEGIN;
-- Existing per-grid signals and capability requirements remain authoritative.
UPDATE console.zone_item
SET template_type = 3,
    display_name = CASE WHEN zone_item_key LIKE '%.new' THEN 'Insert' ELSE display_name END,
    updated_at = now()
WHERE zone_item_key LIKE 'toolbar.security.%' AND component_key = 'grid-button';

INSERT INTO console.zone_item (
    id, console_zone_id, parent_zone_item_id, zone_item_key, item_kind,
    display_name, capability_key, icon_key, component_key, template_type, signal_key,
    align, display_order, is_auth_protected, onboarding_required,
    layout_override, metadata, created_at, updated_at, is_active_row
) VALUES (
    '12000000-0000-4000-8000-000000000001', '8973a0ea-9415-47e3-a05f-d436665d8347',
    '0664041e-fde3-4186-89d8-8c87a1ea7aab', 'toolbar.security.applications.edit', 'TOOLBAR_ACTION',
    'Edit', 'everyarrow-platform.nav.security.applications', 'LuPenLine', 'grid-button', 3,
    'onAdminGridEdit', 'LEFT', 20, true, false, '{}', '{}', now(), now(), true
)
ON CONFLICT (id) DO UPDATE SET template_type=3, signal_key=EXCLUDED.signal_key,
    updated_at=now(), is_active_row=true;

INSERT INTO console.zone_item_capability_requirement (
    id, zone_item_id, capability_key, requirement_kind, authorization_effect,
    is_required, metadata, created_at, updated_at, is_active_row
) VALUES (
    '12000000-0000-4000-8000-000000000002', '12000000-0000-4000-8000-000000000001',
    'everyarrow-platform.nav.security.applications', 'DISPLAY', 'SHOW', true, '{}', now(), now(), true
)
ON CONFLICT (id) DO NOTHING;
COMMIT;
