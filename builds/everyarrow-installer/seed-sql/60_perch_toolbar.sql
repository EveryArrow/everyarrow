-- Issue EveryArrow/everyarrow-ui#133: database-authored Perch toolbar.
-- This idempotent seed is also the forward migration for existing Docker installs.

BEGIN;

INSERT INTO console.zone_item (
    id, console_zone_id, parent_zone_item_id, route_id, zone_item_key,
    item_kind, display_name, description, capability_key, icon_key,
    component_key, template_type, signal_key, align, display_order,
    is_auth_protected, onboarding_required, layout_override, metadata,
    created_at, updated_at, is_active_row
) VALUES
    (
        '13320000-0000-4000-8000-000000000001',
        '8973a0ea-9415-47e3-a05f-d436665d8347',
        'f63e734c-d9b2-4f5f-93ac-88bc9584ba49', NULL,
        'toolbar.perch.dashboard', 'TOOLBAR_COMPONENT', 'Dashboard',
        'Show the Perch project dashboard.', 'everyarrow-platform.module.perch',
        'LuGauge', 'view-search-params-button', 24, 'dashboard', 'LEFT', 10,
        true, false, '{}', '{}', now(), now(), true
    ),
    (
        '13320000-0000-4000-8000-000000000002',
        '8973a0ea-9415-47e3-a05f-d436665d8347',
        'f63e734c-d9b2-4f5f-93ac-88bc9584ba49', NULL,
        'toolbar.perch.operations', 'TOOLBAR_COMPONENT', 'Operations',
        'Show Perch project operations.', 'everyarrow-platform.module.perch',
        'LuActivity', 'view-search-params-button', 24, 'calendar', 'LEFT', 20,
        true, false, '{}', '{}', now(), now(), true
    ),
    (
        '13320000-0000-4000-8000-000000000003',
        '8973a0ea-9415-47e3-a05f-d436665d8347',
        'f63e734c-d9b2-4f5f-93ac-88bc9584ba49', NULL,
        'toolbar.perch.logs', 'TOOLBAR_COMPONENT', 'Logs',
        'Show Perch project logs.', 'everyarrow-platform.module.perch',
        'LuList', 'view-search-params-button', 24, 'job-data', 'LEFT', 30,
        true, false, '{}', '{}', now(), now(), true
    ),
    (
        '13320000-0000-4000-8000-000000000004',
        '8973a0ea-9415-47e3-a05f-d436665d8347',
        'f63e734c-d9b2-4f5f-93ac-88bc9584ba49', NULL,
        'toolbar.perch.filters', 'TOOLBAR_COMPONENT', 'Filters',
        'Filter Perch telemetry.', 'everyarrow-platform.module.perch',
        'LuListFilter', 'perch-global-filters', 6, NULL, 'RIGHT', 100,
        true, false, '{}', '{}', now(), now(), true
    ),
    (
        '13320000-0000-4000-8000-000000000005',
        '8973a0ea-9415-47e3-a05f-d436665d8347',
        'f63e734c-d9b2-4f5f-93ac-88bc9584ba49', NULL,
        'toolbar.perch.hide-internal-traffic', 'TOOLBAR_COMPONENT',
        'Hide Internal Traffic', 'Exclude internal platform traffic from Perch telemetry.',
        'everyarrow-platform.module.perch', 'LuEyeOff',
        'perch-internal-traffic-toggle', NULL, NULL, 'RIGHT', 110,
        true, false, '{}', '{}', now(), now(), true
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

INSERT INTO console.zone_item_capability_requirement (
    id, zone_item_id, capability_key, requirement_kind,
    authorization_effect, is_required, metadata, created_at, updated_at,
    is_active_row
)
SELECT
    requirement.id,
    requirement.zone_item_id,
    'everyarrow-platform.module.perch',
    'DISPLAY',
    'SHOW',
    true,
    '{}',
    now(),
    now(),
    true
FROM (VALUES
    ('13321000-0000-4000-8000-000000000001'::uuid, '13320000-0000-4000-8000-000000000001'::uuid),
    ('13321000-0000-4000-8000-000000000002'::uuid, '13320000-0000-4000-8000-000000000002'::uuid),
    ('13321000-0000-4000-8000-000000000003'::uuid, '13320000-0000-4000-8000-000000000003'::uuid),
    ('13321000-0000-4000-8000-000000000004'::uuid, '13320000-0000-4000-8000-000000000004'::uuid),
    ('13321000-0000-4000-8000-000000000005'::uuid, '13320000-0000-4000-8000-000000000005'::uuid)
) AS requirement(id, zone_item_id)
ON CONFLICT (id) DO UPDATE
SET zone_item_id = EXCLUDED.zone_item_id,
    capability_key = EXCLUDED.capability_key,
    requirement_kind = EXCLUDED.requirement_kind,
    authorization_effect = EXCLUDED.authorization_effect,
    is_required = EXCLUDED.is_required,
    metadata = EXCLUDED.metadata,
    updated_at = now(),
    is_active_row = true;

COMMIT;
