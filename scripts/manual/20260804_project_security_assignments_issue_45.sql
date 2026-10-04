\set ON_ERROR_STOP on

BEGIN;

ALTER TABLE app_security.principal_role_assignment
    ADD COLUMN IF NOT EXISTS project_id uuid;

DO $constraints$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conname = 'principal_role_assignment_scope_check'
          AND conrelid = 'app_security.principal_role_assignment'::regclass
    ) THEN
        ALTER TABLE app_security.principal_role_assignment
            ADD CONSTRAINT principal_role_assignment_scope_check CHECK (
                (scope_kind = 'PROJECT' AND project_id IS NOT NULL
                    AND customer_id IS NOT NULL AND console_id IS NULL
                    AND resource_namespace IS NULL)
                OR (scope_kind = 'CONSOLE' AND project_id IS NULL
                    AND customer_id IS NOT NULL AND console_id IS NOT NULL)
                OR (scope_kind = 'CUSTOMER' AND project_id IS NULL
                    AND customer_id IS NOT NULL AND console_id IS NULL)
                OR ((scope_kind IS NULL OR scope_kind NOT IN ('PROJECT', 'CONSOLE', 'CUSTOMER'))
                    AND project_id IS NULL)
            );
    END IF;

    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conname = 'app_security_assignment_project_customer_fk'
          AND conrelid = 'app_security.principal_role_assignment'::regclass
    ) THEN
        ALTER TABLE app_security.principal_role_assignment
            ADD CONSTRAINT app_security_assignment_project_customer_fk
            FOREIGN KEY (project_id, customer_id)
            REFERENCES event_manager.project(id, customer_id) ON DELETE RESTRICT;
    END IF;
END
$constraints$;

CREATE INDEX IF NOT EXISTS app_security_principal_role_assignment_project_idx
    ON app_security.principal_role_assignment (project_id, is_active_row, created_at DESC)
    WHERE project_id IS NOT NULL;

CREATE UNIQUE INDEX IF NOT EXISTS app_security_project_role_assignment_active_unique_idx
    ON app_security.principal_role_assignment (project_id, principal_id, role_id)
    WHERE is_active_row AND scope_kind = 'PROJECT';

CREATE OR REPLACE VIEW app_security.active_principal_role AS
SELECT assignment.id AS assignment_id,
       assignment.principal_id,
       assignment.role_id,
       COALESCE(assignment.customer_id, role_row.customer_id) AS customer_id,
       assignment.customer_id AS assignment_customer_id,
       role_row.customer_id AS role_customer_id,
       assignment.console_id,
       role_row.console_id AS role_console_id,
       assignment.scope_kind,
       assignment.resource_namespace,
       assignment.created_at,
       assignment.updated_at,
       assignment.created_by_id,
       assignment.last_updated_by_id,
       assignment.is_active_row,
       assignment.source_reference,
       role_row.role_name,
       role_row.role_description,
       role_row.scope AS role_scope,
       role_row.role_template_id,
       role_row.is_system_role,
       role_row.is_assignable_in_ux,
       role_row.is_mutable_in_ux,
       role_row.role_origin,
       role_row.client_role_id,
       role_row.built_in_role_key,
       role_row.template_key,
       role_row.template_display_name,
       role_row.template_scope,
       role_row.template_system_managed,
       role_row.template_ux_visible,
       role_row.template_assignable_in_ux,
       role_row.template_mutable_in_ux,
       role_row.template_max_active_assignments,
       assignment.project_id
FROM app_security.principal_role_assignment assignment
JOIN app_security.active_role role_row ON role_row.role_id = assignment.role_id
WHERE assignment.is_active_row;

CREATE OR REPLACE VIEW app_security.effective_principal_capability AS
SELECT principal_role.assignment_id,
       principal_role.principal_id,
       principal_role.role_id,
       principal_role.customer_id,
       principal_role.console_id,
       principal_role.scope_kind,
       principal_role.resource_namespace,
       principal_role.role_name,
       principal_role.template_key,
       role_capability.id AS role_capability_mapping_id,
       role_capability.customer_id AS capability_customer_id,
       role_capability.console_id AS capability_console_id,
       role_capability.source_secured_item AS mapping_source_secured_item,
       capability.id AS capability_id,
       capability.capability_name,
       capability.capability_namespace,
       capability.source_secured_object_type_name,
       COALESCE(capability.source_secured_item, role_capability.source_secured_item) AS source_secured_item,
       capability.scope AS capability_scope,
       capability.description AS capability_description,
       principal_role.project_id
FROM app_security.active_principal_role principal_role
JOIN app_security.role_capability_mapping role_capability
  ON role_capability.role_id = principal_role.role_id
 AND role_capability.is_active_row
JOIN app_security.capability capability
  ON capability.id = role_capability.capability_id
 AND capability.is_active_row;

\ir 20260804_project_security_assignments_issue_45_functions.sql

COMMIT;
