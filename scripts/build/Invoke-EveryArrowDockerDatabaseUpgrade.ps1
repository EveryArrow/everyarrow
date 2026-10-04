# Build subsystem database stage.
[CmdletBinding()]
param(
    [Parameter(Mandatory)][string]$InstallRoot,
    [Parameter(Mandatory)][string]$DockerPath,
    [Parameter(Mandatory)][string]$RunId,
    [Parameter(Mandatory)][string]$ResultPath,
    [ValidateRange(0, 3600)][int]$ReadyTimeoutSeconds = 180
)

$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest

Import-Module (Join-Path $PSScriptRoot 'lib\EveryArrowDockerRepackage.psm1') -Force
Import-Module (Join-Path $PSScriptRoot 'lib\EveryArrowDockerDatabaseUpgrade.psm1') -Force
Import-Module (Join-Path $PSScriptRoot 'lib\EveryArrowDockerAdventureWorks.psm1') -Force
Import-Module (Join-Path $PSScriptRoot 'lib\EveryArrowBuildOperations.psm1') -Force

$InstallRoot = Assert-GeneratedInstallRoot -InstallRoot $InstallRoot
$ResultPath = [IO.Path]::GetFullPath($ResultPath)
$package = Get-EveryArrowDatabaseUpgradePackage `
    -PackageRoot (Join-Path $InstallRoot 'docker\database-upgrades')
$adventureWorksSeed = Get-EveryArrowAdventureWorksSeedPackage `
    -PackageRoot (Join-Path $InstallRoot 'docker\demo\adventureworks')
$resultDirectory = Split-Path -Parent $ResultPath
New-Item -ItemType Directory -Force -Path $resultDirectory | Out-Null
$containerRoot = "/tmp/everyarrow-release-$RunId"
$backupRoot = Join-Path $InstallRoot 'docker\database-backups'
New-Item -ItemType Directory -Force -Path $backupRoot | Out-Null
$appliedNow = [Collections.Generic.List[string]]::new()
$pending = @()
$backupPath = $null
$adventureWorksResult = $null
$containerPrepared = $false
$startedAt = (Get-Date).ToUniversalTime()

function Invoke-DockerChecked {
    param([Parameter(Mandatory)][string[]]$Arguments)

    Invoke-EveryArrowDockerCommand -DockerPath $DockerPath -WorkingDirectory $InstallRoot `
        -Label 'database' -Arguments $Arguments
}

function Invoke-DockerOutput {
    param([Parameter(Mandatory)][string[]]$Arguments)

    return @(Invoke-EveryArrowDockerCommand -DockerPath $DockerPath -WorkingDirectory $InstallRoot `
        -Label 'database' -Arguments $Arguments -CaptureOutput)
}

function Get-RequiredDotEnvValue {
    param([Parameter(Mandatory)][string]$Name)

    $environmentPath = Join-Path $InstallRoot '.env'
    foreach ($line in Get-Content -LiteralPath $environmentPath) {
        if ($line -match ('^' + [regex]::Escape($Name) + '=(.*)$')) {
            $value = ([string]$Matches[1]).Trim()
            if ($value.Length -ge 2 -and (
                ($value.StartsWith('"') -and $value.EndsWith('"')) -or
                ($value.StartsWith("'") -and $value.EndsWith("'"))
            )) {
                $value = $value.Substring(1, $value.Length - 2)
            }
            if (![string]::IsNullOrWhiteSpace($value)) { return $value }
        }
    }
    throw "Generated stack .env is missing $Name."
}

function Assert-PostgresIdentifier {
    param([Parameter(Mandatory)][string]$Value, [Parameter(Mandatory)][string]$Label)

    if ($Value -notmatch '^[a-z][a-z0-9_]*$') {
        throw "$Label '$Value' is not a supported PostgreSQL identifier."
    }
}

function Invoke-PostgresOutput {
    param(
        [Parameter(Mandatory)][string]$AdminUser,
        [Parameter(Mandatory)][string]$Database,
        [Parameter(Mandatory)][string[]]$Arguments
    )

    $dockerArguments = @(
        'compose', 'exec', '-T', 'postgres',
        'psql', '--no-psqlrc', '-X', '-v', 'ON_ERROR_STOP=1',
        '-U', $AdminUser, '-d', $Database
    ) + $Arguments
    return @(Invoke-DockerOutput -Arguments $dockerArguments)
}

function Get-AdventureWorksDatabaseState {
    param(
        [Parameter(Mandatory)][string]$AdminUser,
        [Parameter(Mandatory)][string]$Database,
        [Parameter(Mandatory)][string]$TableInventoryPath,
        [Parameter(Mandatory)][string]$RowCountPath
    )

    $databaseExists = @(Invoke-PostgresOutput `
        -AdminUser $AdminUser `
        -Database 'postgres' `
        -Arguments @('-Atc', "SELECT 1 FROM pg_database WHERE datname = '$Database';") |
        ForEach-Object { ([string]$_).Trim() } |
        Where-Object { $_ })
    if ($databaseExists -notcontains '1') {
        return [pscustomobject]@{ exists = $false; tableCount = 0; matchedTableCount = 0; rowCount = 0; ready = $false }
    }

    $inventoryOutput = @(Invoke-PostgresOutput `
        -AdminUser $AdminUser `
        -Database $Database `
        -Arguments @('-At', '-f', $TableInventoryPath) |
        ForEach-Object { ([string]$_).Trim() } |
        Where-Object { $_ -match '^\d+\|\d+$' })
    if ($inventoryOutput.Count -ne 1) {
        throw "AdventureWorks table inventory returned $($inventoryOutput.Count) result rows."
    }
    $inventory = $inventoryOutput[0].Split('|')
    $tableCount = [int]$inventory[0]
    $matchedTableCount = [int]$inventory[1]
    if (
        $tableCount -ne [int]$adventureWorksSeed.expected.tableCount -or
        $matchedTableCount -ne [int]$adventureWorksSeed.expected.tableCount
    ) {
        return [pscustomobject]@{
            exists = $true
            tableCount = $tableCount
            matchedTableCount = $matchedTableCount
            rowCount = 0
            ready = $false
        }
    }

    $rowOutput = @(Invoke-PostgresOutput `
        -AdminUser $AdminUser `
        -Database $Database `
        -Arguments @('-At', '-f', $RowCountPath) |
        ForEach-Object { ([string]$_).Trim() } |
        Where-Object { $_ -match '^\d+$' })
    if ($rowOutput.Count -ne 1) {
        throw "AdventureWorks row reconciliation returned $($rowOutput.Count) result rows."
    }
    $rowCount = [long]$rowOutput[0]
    return [pscustomobject]@{
        exists = $true
        tableCount = $tableCount
        matchedTableCount = $matchedTableCount
        rowCount = $rowCount
        # The committed seed defines the minimum fixture baseline. Demo activity is
        # expected to add rows, and must not make an otherwise healthy database look
        # corrupt and trigger a destructive restore.
        ready = $rowCount -ge [long]$adventureWorksSeed.expected.rowCount
    }
}

function Grant-AdventureWorksDemoAccess {
    param(
        [Parameter(Mandatory)][string]$AdminUser,
        [Parameter(Mandatory)][string]$Database,
        [Parameter(Mandatory)][string]$DemoRole
    )

    $grantFile = Join-Path $resultDirectory 'grant-adventureworks-access.sql'
    [IO.File]::WriteAllText(
        $grantFile,
        @"
REVOKE CONNECT ON DATABASE $Database FROM PUBLIC;
GRANT CONNECT ON DATABASE $Database TO $DemoRole;
REVOKE CREATE ON SCHEMA public FROM PUBLIC;
GRANT USAGE, CREATE ON SCHEMA humanresources, person, production, purchasing, sales TO $DemoRole;
GRANT SELECT, INSERT, UPDATE, DELETE, TRUNCATE, REFERENCES, TRIGGER ON ALL TABLES IN SCHEMA humanresources, person, production, purchasing, sales TO $DemoRole;
GRANT USAGE, SELECT, UPDATE ON ALL SEQUENCES IN SCHEMA humanresources, person, production, purchasing, sales TO $DemoRole;
ALTER DEFAULT PRIVILEGES IN SCHEMA humanresources, person, production, purchasing, sales
    GRANT SELECT, INSERT, UPDATE, DELETE, TRUNCATE, REFERENCES, TRIGGER ON TABLES TO $DemoRole;
ALTER DEFAULT PRIVILEGES IN SCHEMA humanresources, person, production, purchasing, sales
    GRANT USAGE, SELECT, UPDATE ON SEQUENCES TO $DemoRole;
DO `$$
DECLARE
    identity_column record;
BEGIN
    FOR identity_column IN
        SELECT
            table_namespace.nspname AS table_schema,
            table_class.relname AS table_name,
            table_attribute.attname AS column_name,
            pg_get_serial_sequence(
                format('%I.%I', table_namespace.nspname, table_class.relname),
                table_attribute.attname
            ) AS sequence_name
        FROM pg_class table_class
        JOIN pg_namespace table_namespace ON table_namespace.oid = table_class.relnamespace
        JOIN pg_attribute table_attribute ON table_attribute.attrelid = table_class.oid
        JOIN pg_attrdef column_default
          ON column_default.adrelid = table_class.oid
         AND column_default.adnum = table_attribute.attnum
        WHERE table_class.relkind = 'r'
          AND table_namespace.nspname IN ('humanresources', 'person', 'production', 'purchasing', 'sales')
          AND pg_get_expr(column_default.adbin, column_default.adrelid) LIKE 'nextval(%'
    LOOP
        EXECUTE format(
            'SELECT setval(%L::regclass, COALESCE(MAX(%I), 1), COUNT(*) > 0) FROM %I.%I',
            identity_column.sequence_name,
            identity_column.column_name,
            identity_column.table_schema,
            identity_column.table_name
        );
    END LOOP;
END
`$$;
"@,
        [Text.UTF8Encoding]::new($false)
    )
    $containerGrant = "$containerRoot/grant-adventureworks-access.sql"
    Invoke-DockerChecked -Arguments @('compose', 'cp', $grantFile, "postgres:$containerGrant")
    Invoke-PostgresOutput -AdminUser $AdminUser -Database $Database -Arguments @('-f', $containerGrant) | Out-Null
}

function Initialize-AdventureWorksDatabase {
    $sourceDatabase = Get-RequiredDotEnvValue -Name 'EVERYARROW_DEMO_SOURCE_DB'
    $demoRole = Get-RequiredDotEnvValue -Name 'EVERYARROW_DB_DEMO_USER'
    $adminUser = Get-RequiredDotEnvValue -Name 'POSTGRES_USER'
    foreach ($identifier in @(
        @{ value = $sourceDatabase; label = 'AdventureWorks source database' },
        @{ value = $demoRole; label = 'AdventureWorks runtime role' },
        @{ value = $adminUser; label = 'PostgreSQL administrator role' }
    )) {
        Assert-PostgresIdentifier -Value $identifier.value -Label $identifier.label
    }
    if ($sourceDatabase -ne 'everyarrow_demo_source' -or $demoRole -ne 'ea_demo_runtime') {
        throw 'AdventureWorks repair is restricted to the installer-owned everyarrow_demo_source database and ea_demo_runtime role.'
    }

    $roleExists = @(Invoke-PostgresOutput `
        -AdminUser $adminUser `
        -Database 'postgres' `
        -Arguments @('-Atc', "SELECT 1 FROM pg_roles WHERE rolname = '$demoRole';") |
        ForEach-Object { ([string]$_).Trim() } |
        Where-Object { $_ })
    if ($roleExists -notcontains '1') {
        throw "AdventureWorks runtime role '$demoRole' does not exist."
    }

    $tableInventoryFile = Join-Path $resultDirectory 'validate-adventureworks-tables.sql'
    $rowCountFile = Join-Path $resultDirectory 'validate-adventureworks-rows.sql'
    [IO.File]::WriteAllText(
        $tableInventoryFile,
        (New-EveryArrowAdventureWorksTableInventorySql -SeedPackage $adventureWorksSeed),
        [Text.UTF8Encoding]::new($false)
    )
    [IO.File]::WriteAllText(
        $rowCountFile,
        (New-EveryArrowAdventureWorksRowCountSql -SeedPackage $adventureWorksSeed),
        [Text.UTF8Encoding]::new($false)
    )
    $containerTableInventory = "$containerRoot/validate-adventureworks-tables.sql"
    $containerRowCount = "$containerRoot/validate-adventureworks-rows.sql"
    Invoke-DockerChecked -Arguments @('compose', 'cp', $tableInventoryFile, "postgres:$containerTableInventory")
    Invoke-DockerChecked -Arguments @('compose', 'cp', $rowCountFile, "postgres:$containerRowCount")

    $state = Get-AdventureWorksDatabaseState `
        -AdminUser $adminUser `
        -Database $sourceDatabase `
        -TableInventoryPath $containerTableInventory `
        -RowCountPath $containerRowCount
    if ($state.ready) {
        Grant-AdventureWorksDemoAccess `
            -AdminUser $adminUser `
            -Database $sourceDatabase `
            -DemoRole $demoRole
        return [pscustomobject]@{
            action = 'REUSED'
            database = $sourceDatabase
            tableCount = $state.tableCount
            rowCount = $state.rowCount
            compressedSha256 = $adventureWorksSeed.compressedSha256
        }
    }

    Write-Host "[database] Restoring the installer-owned AdventureWorks source because its current contents did not reconcile."
    $containerSeed = "$containerRoot/$($adventureWorksSeed.seedFile)"
    Invoke-DockerChecked -Arguments @('compose', 'cp', $adventureWorksSeed.seedPath, "postgres:$containerSeed")
    Invoke-DockerChecked -Arguments @('compose', 'exec', '-T', 'postgres', 'dropdb', '-U', $adminUser, '--if-exists', '--force', $sourceDatabase)
    Invoke-DockerChecked -Arguments @('compose', 'exec', '-T', 'postgres', 'createdb', '-U', $adminUser, '--template=template0', $sourceDatabase)
    $restoreCommand = "gunzip -c '$containerSeed' | psql --no-psqlrc -X -v ON_ERROR_STOP=1 -U '$adminUser' -d '$sourceDatabase'"
    Invoke-DockerChecked -Arguments @('compose', 'exec', '-T', 'postgres', 'sh', '-lc', $restoreCommand)

    Grant-AdventureWorksDemoAccess `
        -AdminUser $adminUser `
        -Database $sourceDatabase `
        -DemoRole $demoRole

    $restored = Get-AdventureWorksDatabaseState `
        -AdminUser $adminUser `
        -Database $sourceDatabase `
        -TableInventoryPath $containerTableInventory `
        -RowCountPath $containerRowCount
    if (!$restored.ready) {
        throw "AdventureWorks restore did not reconcile: expected $([int]$adventureWorksSeed.expected.tableCount) tables and $([long]$adventureWorksSeed.expected.rowCount) rows; found $($restored.tableCount) tables and $($restored.rowCount) rows."
    }
    return [pscustomobject]@{
        action = 'RESTORED'
        database = $sourceDatabase
        tableCount = $restored.tableCount
        rowCount = $restored.rowCount
        compressedSha256 = $adventureWorksSeed.compressedSha256
    }
}

function Write-UpgradeResult {
    param(
        [Parameter(Mandatory)][ValidateSet('SUCCESS', 'FAILED')][string]$Status,
        [string]$Failure = ''
    )

    $result = [ordered]@{
        schemaVersion = 1
        issues = @(46, 69)
        status = $Status
        failure = $Failure
        startedAt = $startedAt.ToString('o')
        finishedAt = (Get-Date).ToUniversalTime().ToString('o')
        database = $package.database
        packaged = @($package.migrations).Count
        pending = @($pending).Count
        applied = @($appliedNow)
        backup = $backupPath
        adventureWorks = $adventureWorksResult
    }
    $json = $result | ConvertTo-Json -Depth 8
    [IO.File]::WriteAllText($ResultPath, "$json`n", [Text.UTF8Encoding]::new($false))
}

try {
    $services = @(Invoke-DockerOutput -Arguments @('compose', 'config', '--services'))
    $services = @($services | ForEach-Object { ([string]$_).Trim() } | Where-Object { $_ })
    if ($services -notcontains 'postgres') {
        throw 'The generated Compose project does not declare the required postgres service.'
    }

    Invoke-DockerChecked -Arguments @('compose', 'up', '-d', 'postgres')
    $attempts = [Math]::Max(1, [Math]::Ceiling($ReadyTimeoutSeconds / 2))
    $readyCommand = 'for i in $(seq 1 ' + $attempts + '); do pg_isready -U "$POSTGRES_USER" -d "$POSTGRES_DB" >/dev/null 2>&1 && exit 0; sleep 2; done; exit 1'
    Invoke-DockerChecked -Arguments @('compose', 'exec', '-T', 'postgres', 'sh', '-lc', $readyCommand)

    Invoke-DockerChecked -Arguments @('compose', 'exec', '-T', 'postgres', 'mkdir', '-p', $containerRoot)
    $containerPrepared = $true
    $adventureWorksResult = Initialize-AdventureWorksDatabase
    $ledgerPath = Join-Path $resultDirectory 'release-schema-migration-ledger.sql'
    [IO.File]::WriteAllText($ledgerPath, (New-EveryArrowMigrationLedgerSql), [Text.UTF8Encoding]::new($false))
    Invoke-DockerChecked -Arguments @('compose', 'cp', $ledgerPath, "postgres:$containerRoot/ledger.sql")
    $ledgerQueryPath = Join-Path $resultDirectory 'read-release-schema-migration-ledger.sql'
    [IO.File]::WriteAllText(
        $ledgerQueryPath,
        "SELECT migration_id || '|' || btrim(sha256) FROM event_manager.release_schema_migration ORDER BY migration_id;`n",
        [Text.UTF8Encoding]::new($false)
    )
    Invoke-DockerChecked -Arguments @('compose', 'cp', $ledgerQueryPath, "postgres:$containerRoot/read-ledger.sql")
    $psqlPrefix = 'export PGPASSWORD="$POSTGRES_PASSWORD"; exec psql --no-psqlrc -X -v ON_ERROR_STOP=1 --echo-errors -U "$POSTGRES_USER" -d EveryArrow'
    Invoke-DockerChecked -Arguments @('compose', 'exec', '-T', 'postgres', 'sh', '-lc', "$psqlPrefix -f $containerRoot/ledger.sql")

    $appliedOutput = @(Invoke-DockerOutput -Arguments @(
        'compose', 'exec', '-T', 'postgres', 'sh', '-lc',
        "$psqlPrefix -At -f $containerRoot/read-ledger.sql"
    ))
    $applied = ConvertFrom-EveryArrowMigrationLedgerRows -Rows $appliedOutput
    $pending = @(Resolve-EveryArrowPendingDatabaseUpgrades -Package $package -AppliedMigrations $applied)

    if ($pending.Count -gt 0) {
        foreach ($migration in $pending) {
            Invoke-DockerChecked -Arguments @('compose', 'cp', $migration.path, "postgres:$containerRoot/$($migration.file)")
        }

        $backupName = "EveryArrow-before-$RunId.dump"
        $containerBackup = "/tmp/$backupName"
        $backupPath = Join-Path $backupRoot $backupName
        $backupCommand = 'export PGPASSWORD="$POSTGRES_PASSWORD"; exec pg_dump -Fc -U "$POSTGRES_USER" -d EveryArrow -f ' + $containerBackup
        Invoke-DockerChecked -Arguments @('compose', 'exec', '-T', 'postgres', 'sh', '-lc', $backupCommand)
        Invoke-DockerChecked -Arguments @('compose', 'cp', "postgres:$containerBackup", $backupPath)
        Invoke-DockerChecked -Arguments @('compose', 'exec', '-T', 'postgres', 'rm', '-f', $containerBackup)

        foreach ($migration in $pending) {
            $transactionArgument = if ($migration.transactionMode -eq 'psql') { ' --single-transaction' } else { '' }
            Invoke-DockerChecked -Arguments @(
                'compose', 'exec', '-T', 'postgres', 'sh', '-lc',
                "$psqlPrefix$transactionArgument -f $containerRoot/$($migration.file)"
            )

            $recordPath = Join-Path $resultDirectory ("record-$($migration.id).sql")
            [IO.File]::WriteAllText(
                $recordPath,
                (New-EveryArrowMigrationRecordSql -MigrationId $migration.id -Sha256 $migration.sha256),
                [Text.UTF8Encoding]::new($false)
            )
            Invoke-DockerChecked -Arguments @('compose', 'cp', $recordPath, "postgres:$containerRoot/record.sql")
            Invoke-DockerChecked -Arguments @('compose', 'exec', '-T', 'postgres', 'sh', '-lc', "$psqlPrefix -f $containerRoot/record.sql")
            $appliedNow.Add($migration.id)
        }
    }

    Write-UpgradeResult -Status 'SUCCESS'
    Write-Host "Docker database upgrades completed. Applied: $($appliedNow.Count)."
} catch {
    $failure = $_.Exception.Message
    Write-UpgradeResult -Status 'FAILED' -Failure $failure
    [Console]::Error.WriteLine("$failure Result: $ResultPath")
    exit 1
} finally {
    if ($containerPrepared) {
        try {
            Invoke-DockerChecked -Arguments @('compose', 'exec', '-T', 'postgres', 'rm', '-rf', $containerRoot)
        } catch {
            [Console]::Error.WriteLine("Could not remove Docker migration staging ${containerRoot}: $($_.Exception.Message)")
        }
    }
}
