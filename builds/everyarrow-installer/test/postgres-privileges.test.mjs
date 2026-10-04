import assert from "node:assert/strict";
import fs from "node:fs/promises";
import path from "node:path";
import test from "node:test";
import { fileURLToPath } from "node:url";

const TEST_DIR = path.dirname(fileURLToPath(import.meta.url));
const INSTALLER_ROOT = path.resolve(TEST_DIR, "..");

test("defines the runtime and demo identities and removes PUBLIC platform access", async () => {
  const policy = await fs.readFile(
    path.join(INSTALLER_ROOT, "seed-sql", "30_everyarrow_privileges.sql"),
    "utf8",
  );

  for (const role of ["ea_runtime", "ea_demo_runtime"]) {
    assert.match(policy, new RegExp(`'${role}'`));
  }

  for (const runtimeRole of ["ea_runtime", "ea_demo_runtime"]) {
    assert.match(
      policy,
      new RegExp(
        `ALTER ROLE ${runtimeRole}\\s+NOSUPERUSER NOCREATEDB NOCREATEROLE NOREPLICATION NOBYPASSRLS;`,
      ),
    );
  }

  assert.match(policy, /WHERE rolname = current_user\s+AND rolsuper/);
  assert.match(policy, /ALTER DATABASE %I OWNER TO %I/);
  assert.match(policy, /ALTER SCHEMA %I OWNER TO %I/);
  assert.match(policy, /ALTER FUNCTION %s OWNER TO %I/);
  assert.match(
    policy,
    /REVOKE ALL PRIVILEGES\s+ON ALL FUNCTIONS IN SCHEMA[\s\S]+FROM PUBLIC, ea_runtime, ea_demo_runtime;/,
  );
  assert.match(
    policy,
    /REVOKE ALL PRIVILEGES ON DATABASE %I FROM ea_runtime, ea_demo_runtime/,
  );
  assert.match(
    policy,
    /ALTER DEFAULT PRIVILEGES FOR ROLE %I REVOKE EXECUTE ON FUNCTIONS FROM PUBLIC/,
  );
  assert.match(policy, /PUBLIC retains EXECUTE on an EveryArrow function/);
  assert.doesNotMatch(
    policy,
    /GRANT SELECT, INSERT, UPDATE, DELETE\s+ON ALL TABLES[\s\S]+TO ea_runtime;/,
  );
  assert.doesNotMatch(
    policy,
    /GRANT USAGE, SELECT, UPDATE\s+ON ALL SEQUENCES[\s\S]+TO ea_runtime;/,
  );
  assert.doesNotMatch(
    policy,
    /GRANT EXECUTE\s+ON ALL FUNCTIONS[\s\S]+TO ea_runtime;/,
  );
  assert.match(policy, /procedure\.pronargs = 1/);
  assert.match(
    policy,
    /procedure\.proargtypes\[0\] IN \(\s*'json'::regtype::oid,\s*'jsonb'::regtype::oid\s*\)/,
  );
  assert.match(policy, /ALTER FUNCTION %s SECURITY DEFINER/);
  assert.match(policy, /ALTER FUNCTION %s SET search_path TO %I, public/);
  assert.match(
    policy,
    /namespace\.nspname = 'app_security'[\s\S]+object\.relname IN \('principal', 'principal_identity'\)/,
  );
  assert.match(policy, /ea_runtime retains unauthorized direct access to an EveryArrow relation/);
  assert.match(policy, /ea_runtime retains direct access to an EveryArrow sequence/);
  assert.match(policy, /ea_runtime can execute a non-service EveryArrow function/);
  assert.match(policy, /An ea_runtime service function is not hardened/);
});

test("uses ea_runtime for registry and identity synchronization", async () => {
  const policy = await fs.readFile(
    path.join(INSTALLER_ROOT, "seed-sql", "30_everyarrow_privileges.sql"),
    "utf8",
  );

  assert.match(
    policy,
    /GRANT EXECUTE\s+ON FUNCTION event_manager\.load_registry_surface\(jsonb\)\s+TO ea_runtime;/,
  );
  assert.match(
    policy,
    /GRANT EXECUTE\s+ON FUNCTION event_manager\.refresh_registry_surface\(jsonb\)\s+TO ea_runtime;/,
  );
  assert.match(
    policy,
    /GRANT SELECT, UPDATE\s+ON TABLE app_security\.principal, app_security\.principal_identity\s+TO ea_runtime;/,
  );
});

test("keeps the PostgreSQL bootstrap account out of application services", async () => {
  const installerSource = await fs.readFile(
    path.join(INSTALLER_ROOT, "bin", "create-everyarrow.mjs"),
    "utf8",
  );

  assert.match(installerSource, /dbUser: "ea_admin"/);
  assert.doesNotMatch(installerSource, /everyarrow_local_password/);
  assert.match(installerSource, /dbRuntimeUser: DATABASE_ROLES\.runtime/);
  assert.match(installerSource, /dbDemoUser: DATABASE_ROLES\.demo/);

  assert.match(installerSource, /DB_USERNAME=\$\{a\.dbRuntimeUser\}/);
  assert.doesNotMatch(installerSource, /DB_USERNAME=\$\{a\.dbUser\}/);
  assert.match(
    installerSource,
    /127\.0\.0\.1:\\\$\{POSTGRES_PORT\}:5432/,
  );

  assert.match(
    installerSource,
    /PGUSER: \\\$\{EVERYARROW_DB_RUNTIME_USER\}/,
  );
  assert.match(
    installerSource,
    /database-access-bootstrap:[\s\S]+condition: service_completed_successfully/,
  );
  assert.match(
    installerSource,
    /pg_isready -h 127\.0\.0\.1 -U \\\${POSTGRES_USER} -d \\\${POSTGRES_DB}/,
  );
  assert.match(
    installerSource,
    /ALTER ROLE \$\{DATABASE_ROLES\.runtime\} LOGIN PASSWORD :'runtime_password';/,
  );
});

test("isolates bundled demo connections from the platform runtime identity", async () => {
  const installerSource = await fs.readFile(
    path.join(INSTALLER_ROOT, "bin", "create-everyarrow.mjs"),
    "utf8",
  );

  assert.match(
    installerSource,
    /'user', '\$\{sqlString\(a\.dbDemoUser\)\}'/,
  );
  assert.match(
    installerSource,
    /GRANT USAGE, CREATE ON SCHEMA humanresources, person, production, purchasing, sales TO \$\{DATABASE_ROLES\.demo\};/,
  );
  assert.match(
    installerSource,
    /GRANT SELECT, INSERT, UPDATE, DELETE, TRUNCATE, REFERENCES, TRIGGER ON ALL TABLES IN SCHEMA humanresources, person, production, purchasing, sales TO \$\{DATABASE_ROLES\.demo\};/,
  );
  assert.match(
    installerSource,
    /GRANT USAGE, SELECT, UPDATE ON ALL SEQUENCES IN SCHEMA humanresources, person, production, purchasing, sales TO \$\{DATABASE_ROLES\.demo\};/,
  );
  assert.match(
    installerSource,
    /ALTER DEFAULT PRIVILEGES IN SCHEMA humanresources, person, production, purchasing, sales\s+GRANT SELECT, INSERT, UPDATE, DELETE, TRUNCATE, REFERENCES, TRIGGER ON TABLES TO \$\{DATABASE_ROLES\.demo\};/,
  );
  assert.match(
    installerSource,
    /ALTER DEFAULT PRIVILEGES IN SCHEMA humanresources, person, production, purchasing, sales\s+GRANT USAGE, SELECT, UPDATE ON SEQUENCES TO \$\{DATABASE_ROLES\.demo\};/,
  );
  assert.match(
    installerSource,
    /pg_get_serial_sequence\([\s\S]*table_namespace\.nspname IN \('humanresources', 'person', 'production', 'purchasing', 'sales'\)[\s\S]*SELECT setval\(%L::regclass, COALESCE\(MAX\(%I\), 1\), COUNT\(\*\) > 0\)/,
  );
  assert.match(
    installerSource,
    /GRANT USAGE, CREATE ON SCHEMA public TO \$\{DATABASE_ROLES\.demo\};/,
  );
  assert.match(
    installerSource,
    /GRANT CONNECT, CREATE ON DATABASE \$\{LOCAL_DEMO_TARGET_DB\} TO \$\{DATABASE_ROLES\.demo\};/,
  );
  assert.match(
    installerSource,
    /DB_NAME=\$\{a\.dbName\}/,
  );
  assert.doesNotMatch(
    installerSource,
    /'user', '\$\{sqlString\(a\.dbUser\)\}'/,
  );
  assert.doesNotMatch(
    installerSource,
    /'user', '\$\{sqlString\(a\.dbRuntimeUser\)\}'/,
  );
});
