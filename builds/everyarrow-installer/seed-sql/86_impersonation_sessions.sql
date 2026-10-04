-- Security-owned session state. Apply before enabling EA_SECURITY_IMPERSONATION_ENABLED.
-- No grants, target credentials or service registry entries are created here.
CREATE TABLE IF NOT EXISTS app_security.impersonation_session (
    id uuid PRIMARY KEY,
    administrator_id uuid NOT NULL REFERENCES app_security.principal(id),
    effective_principal_id uuid NOT NULL REFERENCES app_security.principal(id),
    customer_id uuid NOT NULL REFERENCES app_security.customer(id),
    credential_binding text NOT NULL,
    created_at timestamptz NOT NULL DEFAULT clock_timestamp(),
    expires_at timestamptz NOT NULL DEFAULT (clock_timestamp() + interval '10 minutes'),
    revoked_at timestamptz,
    ended_at timestamptz,
    CHECK (administrator_id <> effective_principal_id),
    CHECK (expires_at > created_at AND expires_at <= created_at + interval '10 minutes 1 second')
);
CREATE UNIQUE INDEX IF NOT EXISTS impersonation_one_outstanding_actor
    ON app_security.impersonation_session(administrator_id) WHERE ended_at IS NULL;
CREATE TABLE IF NOT EXISTS app_security.impersonation_audit (
    id uuid PRIMARY KEY,
    session_id uuid REFERENCES app_security.impersonation_session(id),
    administrator_id uuid,
    effective_principal_id uuid,
    operation text NOT NULL,
    request_id uuid,
    parent_call_id uuid,
    recorded_at timestamptz NOT NULL DEFAULT clock_timestamp(),
    outcome text NOT NULL CHECK (outcome IN ('STARTED','ENDED','STATUS','DENIED','DISPATCHED','SUCCEEDED','FAILED'))
);
CREATE UNIQUE INDEX IF NOT EXISTS impersonation_request_once
    ON app_security.impersonation_audit(session_id,request_id)
    WHERE outcome='DISPATCHED';
REVOKE ALL ON app_security.impersonation_session, app_security.impersonation_audit FROM PUBLIC;
