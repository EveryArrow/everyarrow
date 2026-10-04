[CmdletBinding()]
param(
    [Parameter(Mandatory)][string]$StartupEnvFile,
    [Parameter(Mandatory)][string]$ResultPath,
    [string]$ManifestPath = (Join-Path $PSScriptRoot '..\database-upgrades\everyarrow-docker-manifest.json'),
    [string]$PsqlPath = '',
    [string]$PgDumpPath = '',
    [switch]$Quiet
)

$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest

$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot '..\..')).Path
$manifestPath = (Resolve-Path -LiteralPath $ManifestPath).Path
$startupEnvFile = (Resolve-Path -LiteralPath $StartupEnvFile).Path
$resultPath = [IO.Path]::GetFullPath($ResultPath)
$resultDirectory = Split-Path -Parent $resultPath
New-Item -ItemType Directory -Force -Path $resultDirectory | Out-Null

Import-Module (Join-Path $PSScriptRoot 'lib\EveryArrowDockerDatabaseUpgrade.psm1') -Force

function Read-LocalUpgradeEnvironment {
    param([Parameter(Mandatory)][string]$Path)

    $values = @{}
    foreach ($line in Get-Content -LiteralPath $Path) {
        $trimmed = $line.Trim()
        if ([string]::IsNullOrWhiteSpace($trimmed) -or $trimmed.StartsWith('#') -or !$trimmed.Contains('=')) {
            continue
        }
        $separator = $trimmed.IndexOf('=')
        $key = $trimmed.Substring(0, $separator).Trim()
        $value = $trimmed.Substring($separator + 1).Trim()
        if ($value.Length -ge 2 -and
                (($value.StartsWith('"') -and $value.EndsWith('"')) -or
                 ($value.StartsWith("'") -and $value.EndsWith("'")))) {
            $value = $value.Substring(1, $value.Length - 2)
        }
        $values[$key] = $value
    }
    return $values
}

function Get-RequiredDatabaseValue {
    param(
        [Parameter(Mandatory)][Collections.IDictionary]$Values,
        [Parameter(Mandatory)][string]$Key
    )

    if ($Values.Contains($Key) -and ![string]::IsNullOrWhiteSpace([string]$Values[$Key])) {
        return [string]$Values[$Key]
    }
    throw "Generated startup environment is missing required database value '$Key'."
}

function Resolve-PostgresTool {
    param(
        [Parameter(Mandatory)][string]$Name,
        [string]$ExplicitPath = ''
    )

    if (![string]::IsNullOrWhiteSpace($ExplicitPath)) {
        $resolved = [IO.Path]::GetFullPath($ExplicitPath)
        if (!(Test-Path -LiteralPath $resolved -PathType Leaf)) {
            throw "$Name was not found: $resolved"
        }
        return $resolved
    }

    foreach ($candidateName in @("$Name.exe", $Name)) {
        $command = Get-Command $candidateName -ErrorAction SilentlyContinue
        if ($null -ne $command) {
            return $command.Source
        }
    }

    $postgresRoot = 'C:\Program Files\PostgreSQL'
    if (Test-Path -LiteralPath $postgresRoot -PathType Container) {
        $candidate = Get-ChildItem -LiteralPath $postgresRoot -Directory |
            Sort-Object { if ($_.Name -match '^\d+$') { [int]$_.Name } else { -1 } } -Descending |
            ForEach-Object { Join-Path $_.FullName "bin\$Name.exe" } |
            Where-Object { Test-Path -LiteralPath $_ -PathType Leaf } |
            Select-Object -First 1
        if (![string]::IsNullOrWhiteSpace($candidate)) {
            return $candidate
        }
    }

    throw "$Name was not found. Install PostgreSQL client tools or pass its explicit path."
}

function Invoke-PostgresChecked {
    param(
        [Parameter(Mandatory)][string]$Tool,
        [Parameter(Mandatory)][string[]]$Arguments,
        [string]$Label = 'PostgreSQL command'
    )

    # PostgreSQL writes NOTICE/WARNING diagnostics to stderr even on success.
    # Windows PowerShell represents native stderr as error records, so keep
    # those diagnostics non-terminating and trust the process exit code.
    $previousErrorActionPreference = $ErrorActionPreference
    try {
        $ErrorActionPreference = 'Continue'
        $output = @(& $Tool @Arguments 2>&1)
        $exitCode = $LASTEXITCODE
    } finally {
        $ErrorActionPreference = $previousErrorActionPreference
    }
    if ($exitCode -ne 0) {
        throw "$Label failed with exit code $exitCode."
    }
    return $output
}

$startedAt = (Get-Date).ToUniversalTime()
$appliedNow = [Collections.Generic.List[string]]::new()
$pending = @()
$backupPath = $null
$previousPassword = [Environment]::GetEnvironmentVariable('PGPASSWORD', 'Process')

try {
    $values = Read-LocalUpgradeEnvironment -Path $startupEnvFile
    $hostName = Get-RequiredDatabaseValue -Values $values -Key 'DB_HOST'
    $port = if ($values.Contains('DB_PORT')) { [string]$values['DB_PORT'] } else { '5432' }
    $database = Get-RequiredDatabaseValue -Values $values -Key 'DB_NAME'
    $username = Get-RequiredDatabaseValue -Values $values -Key 'DB_USERNAME'
    $password = Get-RequiredDatabaseValue -Values $values -Key 'DB_PASSWORD'

    if (![string]::Equals($database, 'EveryArrow', [StringComparison]::Ordinal)) {
        throw "Local platform upgrades may target only the EveryArrow database, not '$database'."
    }

    $psql = Resolve-PostgresTool -Name 'psql' -ExplicitPath $PsqlPath
    $pgDump = Resolve-PostgresTool -Name 'pg_dump' -ExplicitPath $PgDumpPath
    $definition = Get-EveryArrowDatabaseUpgradeDefinition -ManifestPath $manifestPath -RepositoryRoot $repoRoot
    $package = [pscustomobject]@{
        database = $definition.database
        ledgerTable = $definition.ledgerTable
        migrations = @($definition.migrations | ForEach-Object {
            [pscustomobject]@{
                id = $_.id
                file = $_.file
                path = $_.sourcePath
                transactionMode = $_.transactionMode
                sha256 = $_.sha256
            }
        })
    }

    [Environment]::SetEnvironmentVariable('PGPASSWORD', $password, 'Process')
    $connectionArguments = @('-X', '-v', 'ON_ERROR_STOP=1', '-h', $hostName, '-p', $port, '-U', $username, '-d', $database)
    Invoke-PostgresChecked -Tool $psql `
        -Arguments @($connectionArguments + @('-c', (New-EveryArrowMigrationLedgerSql))) `
        -Label 'Migration ledger initialization' | Out-Null

    $ledgerRows = @(Invoke-PostgresChecked -Tool $psql -Arguments @($connectionArguments + @('-At', '-c', "SELECT migration_id || '|' || btrim(sha256) FROM event_manager.release_schema_migration ORDER BY migration_id;")) -Label 'Migration ledger read')
    $applied = ConvertFrom-EveryArrowMigrationLedgerRows -Rows $ledgerRows
    $pending = @(Resolve-EveryArrowPendingDatabaseUpgrades -Package $package -AppliedMigrations $applied)

    if ($pending.Count -gt 0) {
        $backupRoot = Join-Path $repoRoot 'target\local-database-backups'
        New-Item -ItemType Directory -Force -Path $backupRoot | Out-Null
        $backupPath = Join-Path $backupRoot ("EveryArrow-before-" + $startedAt.ToString('yyyyMMdd-HHmmss') + '.dump')
        Invoke-PostgresChecked -Tool $pgDump `
            -Arguments @('-Fc', '-h', $hostName, '-p', $port, '-U', $username, '-d', $database, '-f', $backupPath) `
            -Label 'Pre-migration database backup' | Out-Null

        foreach ($migration in $pending) {
            if (!$Quiet) { Write-Host "[database] Applying $($migration.id)" }
            $transactionArguments = if ($migration.transactionMode -eq 'psql') { @('--single-transaction') } else { @() }
            Invoke-PostgresChecked -Tool $psql `
                -Arguments @($connectionArguments + $transactionArguments + @('-f', $migration.path)) `
                -Label "Migration '$($migration.id)'" | Out-Null
            Invoke-PostgresChecked -Tool $psql `
                -Arguments @($connectionArguments + @('-c', (New-EveryArrowMigrationRecordSql -MigrationId $migration.id -Sha256 $migration.sha256))) `
                -Label "Migration ledger record '$($migration.id)'" | Out-Null
            $appliedNow.Add($migration.id)
        }
    }

    $schemaContractPath = Join-Path $PSScriptRoot '..\database-upgrades\everyarrow-project-schema-contract.sql'
    if (!(Test-Path -LiteralPath $schemaContractPath -PathType Leaf)) {
        throw "EveryArrow project schema contract was not found: $schemaContractPath"
    }
    $schemaFailures = @(Invoke-PostgresChecked -Tool $psql -Arguments @($connectionArguments + @('-At', '-f', $schemaContractPath)) -Label 'EveryArrow project schema contract query')
    $schemaFailures = @($schemaFailures | ForEach-Object { ([string]$_).Trim() } | Where-Object { $_ })
    if ($schemaFailures.Count -gt 0) {
        throw "EveryArrow project schema contract failed: $($schemaFailures -join ', ')"
    }

    $result = [ordered]@{
        schemaVersion = 1
        issue = 46
        status = 'SUCCESS'
        database = $database
        manifest = $manifestPath
        packaged = @($package.migrations).Count
        pending = @($pending).Count
        applied = @($appliedNow)
        backup = $backupPath
        projectSchemaContract = 'PASS'
        startedAt = $startedAt.ToString('o')
        finishedAt = (Get-Date).ToUniversalTime().ToString('o')
    }
    [IO.File]::WriteAllText($resultPath, (($result | ConvertTo-Json -Depth 8) + "`n"), [Text.UTF8Encoding]::new($false))
    if (!$Quiet) { Write-Host "Local EveryArrow database upgrades completed. Applied: $($appliedNow.Count)." }
} catch {
    $result = [ordered]@{
        schemaVersion = 1
        issue = 46
        status = 'FAILED'
        failure = $_.Exception.Message
        applied = @($appliedNow)
        backup = $backupPath
        startedAt = $startedAt.ToString('o')
        finishedAt = (Get-Date).ToUniversalTime().ToString('o')
    }
    [IO.File]::WriteAllText($resultPath, (($result | ConvertTo-Json -Depth 8) + "`n"), [Text.UTF8Encoding]::new($false))
    throw
} finally {
    [Environment]::SetEnvironmentVariable('PGPASSWORD', $previousPassword, 'Process')
}
