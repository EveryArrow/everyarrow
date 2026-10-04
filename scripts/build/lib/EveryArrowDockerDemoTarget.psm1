# Build subsystem module; canonical location is scripts/build/lib.
Set-StrictMode -Version Latest

function Assert-EveryArrowDemoTargetBoundary {
    param(
        [Parameter(Mandatory)][string]$Database,
        [Parameter(Mandatory)][string]$Role
    )

    if ($Database -ne 'everyarrow_demo_target' -or $Role -ne 'ea_demo_runtime') {
        throw 'Demo target operations are restricted to the installer-owned everyarrow_demo_target database and ea_demo_runtime role.'
    }
}

function New-EveryArrowDemoTargetRegistryIdentitySql {
    return @"
SELECT id || '|' || name || '|' || (connection_properties->>'database') || '|' || supported_server_id
FROM connector.customer_server
WHERE id = 900002;
"@
}

function Assert-EveryArrowDemoTargetRegistryIdentity {
    param([Parameter(Mandatory)][string[]]$Rows)

    $identityRows = @($Rows | ForEach-Object { ([string]$_).Trim() } | Where-Object {
        $_ -match '^900002\|'
    })
    if ($identityRows.Count -ne 1 -or
        $identityRows[0] -ne '900002|Demo PostgreSQL Clean Target|everyarrow_demo_target|22') {
        throw 'Registry connection 900002 is not the installer-owned Demo PostgreSQL Clean Target.'
    }

    return [pscustomobject]@{
        id = 900002
        name = 'Demo PostgreSQL Clean Target'
        database = 'everyarrow_demo_target'
        supportedServerId = 22
        verified = $true
    }
}

function New-EveryArrowDemoTargetReadinessSql {
    param(
        [Parameter(Mandatory)][string]$Database,
        [Parameter(Mandatory)][string]$Role
    )

    Assert-EveryArrowDemoTargetBoundary -Database $Database -Role $Role
    return @"
SELECT
    (SELECT count(*) FROM pg_catalog.pg_class c
       JOIN pg_catalog.pg_namespace n ON n.oid = c.relnamespace
       WHERE n.nspname !~ '^pg_' AND n.nspname <> 'information_schema'
         AND c.relkind IN ('r', 'p', 'v', 'm', 'S', 'f')) || '|' ||
    (SELECT count(*) FROM pg_catalog.pg_namespace
       WHERE nspname !~ '^pg_' AND nspname <> 'information_schema') || '|' ||
    CASE WHEN EXISTS (SELECT 1 FROM pg_roles WHERE rolname = '$Role') THEN 't' ELSE 'f' END || '|' ||
    CASE WHEN has_database_privilege('$Role', '$Database', 'CONNECT') THEN 't' ELSE 'f' END || '|' ||
    CASE WHEN has_database_privilege('$Role', '$Database', 'CREATE') THEN 't' ELSE 'f' END || '|' ||
    CASE WHEN has_schema_privilege('$Role', 'public', 'USAGE') THEN 't' ELSE 'f' END || '|' ||
    CASE WHEN has_schema_privilege('$Role', 'public', 'CREATE') THEN 't' ELSE 'f' END;
"@
}

function ConvertFrom-EveryArrowDemoTargetReadinessRow {
    param([Parameter(Mandatory)][string]$Row)

    $parts = $Row.Trim() -split '\|', 7
    if ($parts.Count -ne 7 -or
        $parts[0] -notmatch '^\d+$' -or
        $parts[1] -notmatch '^\d+$' -or
        @($parts[2..6] | Where-Object { $_ -notin @('t', 'f', 'true', 'false') }).Count -gt 0) {
        throw "Demo target readiness query returned an invalid row: $Row"
    }

    $result = [pscustomobject]@{
        database = 'everyarrow_demo_target'
        relationCount = [int]$parts[0]
        userSchemaCount = [int]$parts[1]
        roleExists = $parts[2] -in @('t', 'true')
        databaseConnect = $parts[3] -in @('t', 'true')
        databaseCreate = $parts[4] -in @('t', 'true')
        publicSchemaUsage = $parts[5] -in @('t', 'true')
        publicSchemaCreate = $parts[6] -in @('t', 'true')
        ready = $false
    }
    $result.ready =
        $result.relationCount -eq 0 -and
        $result.userSchemaCount -eq 1 -and
        $result.roleExists -and
        $result.databaseConnect -and
        $result.databaseCreate -and
        $result.publicSchemaUsage -and
        $result.publicSchemaCreate
    return $result
}

function Assert-EveryArrowDemoTargetCleanReadiness {
    param(
        [Parameter(Mandatory)][string]$Database,
        [Parameter(Mandatory)][string]$Role,
        [Parameter(Mandatory)][scriptblock]$QueryInvoker
    )

    $query = New-EveryArrowDemoTargetReadinessSql -Database $Database -Role $Role
    $rows = @(& $QueryInvoker $query | ForEach-Object { ([string]$_).Trim() } | Where-Object {
        $_ -match '^\d+\|\d+\|(t|f|true|false)\|(t|f|true|false)\|(t|f|true|false)\|(t|f|true|false)\|(t|f|true|false)$'
    })
    if ($rows.Count -ne 1) {
        throw "Demo target readiness returned $($rows.Count) result rows."
    }
    $readiness = ConvertFrom-EveryArrowDemoTargetReadinessRow -Row $rows[0]
    if (!$readiness.ready) {
        throw "Demo target is not clean and ready: relations=$($readiness.relationCount), userSchemas=$($readiness.userSchemaCount)/1, role=$($readiness.roleExists), connect=$($readiness.databaseConnect), databaseCreate=$($readiness.databaseCreate), publicUsage=$($readiness.publicSchemaUsage), publicCreate=$($readiness.publicSchemaCreate)."
    }
    return $readiness
}

function New-EveryArrowDemoTargetResetSql {
    param(
        [Parameter(Mandatory)][string]$Database,
        [Parameter(Mandatory)][string]$Role
    )

    Assert-EveryArrowDemoTargetBoundary -Database $Database -Role $Role
    return @"
REVOKE CONNECT ON DATABASE $Database FROM $Role;
SELECT pg_terminate_backend(pid)
FROM pg_catalog.pg_stat_activity
WHERE datname = '$Database' AND pid <> pg_backend_pid();
DO `$reset`$
DECLARE target_schema text;
BEGIN
    FOR target_schema IN
        SELECT nspname
        FROM pg_catalog.pg_namespace
        WHERE nspname !~ '^pg_' AND nspname <> 'information_schema'
    LOOP
        EXECUTE format('DROP SCHEMA %I CASCADE', target_schema);
    END LOOP;
END
`$reset`$;
CREATE SCHEMA public AUTHORIZATION pg_database_owner;
GRANT CONNECT, CREATE ON DATABASE $Database TO $Role;
GRANT USAGE, CREATE ON SCHEMA public TO $Role;
"@
}

Export-ModuleMember -Function @(
    'Assert-EveryArrowDemoTargetBoundary',
    'Assert-EveryArrowDemoTargetCleanReadiness',
    'Assert-EveryArrowDemoTargetRegistryIdentity',
    'ConvertFrom-EveryArrowDemoTargetReadinessRow',
    'New-EveryArrowDemoTargetReadinessSql',
    'New-EveryArrowDemoTargetRegistryIdentitySql',
    'New-EveryArrowDemoTargetResetSql'
)
