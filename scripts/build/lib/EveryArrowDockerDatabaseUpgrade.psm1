# Build subsystem module; canonical location is scripts/build/lib.
Set-StrictMode -Version Latest

function Assert-DatabaseUpgradeIdentifier {
    param([Parameter(Mandatory)][string]$Value, [Parameter(Mandatory)][string]$Label)

    if ($Value -notmatch '^[a-zA-Z0-9_]+$') {
        throw "$Label '$Value' contains unsupported characters."
    }
}

function Get-EveryArrowDatabaseUpgradeDefinition {
    param(
        [Parameter(Mandatory)][string]$ManifestPath,
        [Parameter(Mandatory)][string]$RepositoryRoot
    )

    $manifestFile = Get-Item -LiteralPath $ManifestPath -ErrorAction Stop
    $repository = [IO.Path]::GetFullPath($RepositoryRoot).TrimEnd('\')
    $manifest = Get-Content -LiteralPath $manifestFile.FullName -Raw | ConvertFrom-Json
    if ([int]$manifest.schemaVersion -ne 1) {
        throw "Unsupported database upgrade manifest schema version '$($manifest.schemaVersion)'."
    }
    if ([string]$manifest.database -ne 'EveryArrow') {
        throw "The Docker release manifest may target only the EveryArrow database."
    }
    if ([string]$manifest.ledgerTable -ne 'event_manager.release_schema_migration') {
        throw "Unsupported database upgrade ledger '$($manifest.ledgerTable)'."
    }

    $seenIds = @{}
    $seenFiles = @{}
    $migrations = [Collections.Generic.List[object]]::new()
    foreach ($migration in @($manifest.migrations)) {
        $id = [string]$migration.id
        Assert-DatabaseUpgradeIdentifier -Value $id -Label 'Migration id'
        if ($seenIds.ContainsKey($id)) {
            throw "Duplicate database migration id '$id'."
        }
        $seenIds[$id] = $true

        $mode = [string]$migration.transactionMode
        if ($mode -notin @('script', 'psql')) {
            throw "Migration '$id' has unsupported transaction mode '$mode'."
        }

        $sourcePath = [IO.Path]::GetFullPath((Join-Path $repository ([string]$migration.source)))
        if (!$sourcePath.StartsWith("$repository\", [StringComparison]::OrdinalIgnoreCase)) {
            throw "Migration '$id' resolves outside the product repository."
        }
        if (!(Test-Path -LiteralPath $sourcePath -PathType Leaf)) {
            throw "Migration '$id' source was not found: $sourcePath"
        }
        $fileName = [IO.Path]::GetFileName($sourcePath)
        if ($seenFiles.ContainsKey($fileName)) {
            throw "Duplicate packaged migration filename '$fileName'."
        }
        $seenFiles[$fileName] = $true
        $sha256 = (Get-FileHash -LiteralPath $sourcePath -Algorithm SHA256).Hash.ToLowerInvariant()
        $migrations.Add([pscustomobject]@{
            id = $id
            file = $fileName
            sourcePath = $sourcePath
            transactionMode = $mode
            sha256 = $sha256
        })
    }
    if ($migrations.Count -eq 0) {
        throw 'The database upgrade manifest must declare at least one migration.'
    }

    # The package is flat. Preserve reviewed same-directory \ir dependencies,
    # and require their own manifest entries so they are copied and checksummed.
    $sourcesByFile = @{}
    foreach ($migration in $migrations) {
        $sourcesByFile[$migration.file] = $migration.sourcePath
    }
    foreach ($migration in $migrations) {
        $sql = Get-Content -LiteralPath $migration.sourcePath -Raw
        foreach ($include in [regex]::Matches($sql, '(?m)^\s*\\(ir|i)\s+([^\r\n]+)')) {
            $includeFile = $include.Groups[2].Value.Trim()
            if ($include.Groups[1].Value -ne 'ir' -or $includeFile -notmatch '^[a-zA-Z0-9_.-]+\.sql$') {
                throw "Migration '$($migration.id)' has an unsupported SQL include '$includeFile'; only same-directory \ir filenames are supported."
            }
            if (!$sourcesByFile.ContainsKey($includeFile)) {
                throw "Migration '$($migration.id)' includes '$includeFile', which is not declared in the upgrade manifest."
            }
            $includedSource = [IO.Path]::GetFullPath((Join-Path ([IO.Path]::GetDirectoryName($migration.sourcePath)) $includeFile))
            if (![string]::Equals($includedSource, $sourcesByFile[$includeFile], [StringComparison]::OrdinalIgnoreCase)) {
                throw "Migration '$($migration.id)' include '$includeFile' does not resolve to its declared same-directory source."
            }
        }
    }

    return [pscustomobject]@{
        schemaVersion = 1
        database = 'EveryArrow'
        ledgerTable = 'event_manager.release_schema_migration'
        migrations = @($migrations)
    }
}

function Publish-EveryArrowDatabaseUpgradePackage {
    param(
        [Parameter(Mandatory)][string]$ManifestPath,
        [Parameter(Mandatory)][string]$RepositoryRoot,
        [Parameter(Mandatory)][string]$InstallRoot
    )

    $definition = Get-EveryArrowDatabaseUpgradeDefinition `
        -ManifestPath $ManifestPath `
        -RepositoryRoot $RepositoryRoot
    $install = [IO.Path]::GetFullPath($InstallRoot).TrimEnd('\')
    $dockerRoot = Join-Path $install 'docker'
    if (!(Test-Path -LiteralPath $dockerRoot -PathType Container)) {
        throw "Generated Docker staging directory was not found: $dockerRoot"
    }

    $packageRoot = Join-Path $dockerRoot 'database-upgrades'
    $nextRoot = Join-Path $dockerRoot ("database-upgrades.next-" + [guid]::NewGuid().ToString('N'))
    $previousRoot = Join-Path $dockerRoot ("database-upgrades.previous-" + [guid]::NewGuid().ToString('N'))
    New-Item -ItemType Directory -Path $nextRoot | Out-Null
    try {
        foreach ($migration in $definition.migrations) {
            Copy-Item -LiteralPath $migration.sourcePath -Destination (Join-Path $nextRoot $migration.file)
        }
        $packageManifest = [ordered]@{
            schemaVersion = 1
            database = $definition.database
            ledgerTable = $definition.ledgerTable
            generatedAt = (Get-Date).ToUniversalTime().ToString('o')
            migrations = @($definition.migrations | ForEach-Object {
                [ordered]@{
                    id = $_.id
                    file = $_.file
                    transactionMode = $_.transactionMode
                    sha256 = $_.sha256
                }
            })
        }
        $json = $packageManifest | ConvertTo-Json -Depth 8
        [IO.File]::WriteAllText(
            (Join-Path $nextRoot 'manifest.json'),
            "$json`n",
            [Text.UTF8Encoding]::new($false)
        )

        if (Test-Path -LiteralPath $packageRoot) {
            Move-Item -LiteralPath $packageRoot -Destination $previousRoot
        }
        Move-Item -LiteralPath $nextRoot -Destination $packageRoot
        if (Test-Path -LiteralPath $previousRoot) {
            Remove-Item -LiteralPath $previousRoot -Recurse -Force
        }
    } catch {
        if (!(Test-Path -LiteralPath $packageRoot) -and (Test-Path -LiteralPath $previousRoot)) {
            Move-Item -LiteralPath $previousRoot -Destination $packageRoot
        }
        throw
    } finally {
        foreach ($temporaryPath in @($nextRoot, $previousRoot)) {
            if (Test-Path -LiteralPath $temporaryPath) {
                Remove-Item -LiteralPath $temporaryPath -Recurse -Force
            }
        }
    }

    return Get-EveryArrowDatabaseUpgradePackage -PackageRoot $packageRoot
}

function Get-EveryArrowDatabaseUpgradePackage {
    param([Parameter(Mandatory)][string]$PackageRoot)

    $root = [IO.Path]::GetFullPath($PackageRoot)
    $manifestPath = Join-Path $root 'manifest.json'
    if (!(Test-Path -LiteralPath $manifestPath -PathType Leaf)) {
        throw "Packaged database upgrade manifest was not found: $manifestPath"
    }
    $manifest = Get-Content -LiteralPath $manifestPath -Raw | ConvertFrom-Json
    if ([int]$manifest.schemaVersion -ne 1 -or [string]$manifest.database -ne 'EveryArrow') {
        throw 'The packaged database upgrades do not target the supported EveryArrow schema.'
    }
    if ([string]$manifest.ledgerTable -ne 'event_manager.release_schema_migration') {
        throw "Unsupported packaged migration ledger '$($manifest.ledgerTable)'."
    }

    $seen = @{}
    $migrations = [Collections.Generic.List[object]]::new()
    foreach ($migration in @($manifest.migrations)) {
        $id = [string]$migration.id
        Assert-DatabaseUpgradeIdentifier -Value $id -Label 'Migration id'
        if ($seen.ContainsKey($id)) {
            throw "Duplicate packaged migration id '$id'."
        }
        $seen[$id] = $true
        $mode = [string]$migration.transactionMode
        if ($mode -notin @('script', 'psql')) {
            throw "Migration '$id' has unsupported transaction mode '$mode'."
        }
        $fileName = [string]$migration.file
        if ([IO.Path]::GetFileName($fileName) -ne $fileName -or $fileName -notmatch '^[a-zA-Z0-9_.-]+\.sql$') {
            throw "Migration '$id' has unsafe packaged filename '$fileName'."
        }
        $path = Join-Path $root $fileName
        if (!(Test-Path -LiteralPath $path -PathType Leaf)) {
            throw "Packaged migration '$id' was not found: $path"
        }
        $actualHash = (Get-FileHash -LiteralPath $path -Algorithm SHA256).Hash.ToLowerInvariant()
        $expectedHash = ([string]$migration.sha256).ToLowerInvariant()
        if ($expectedHash -notmatch '^[a-f0-9]{64}$' -or $actualHash -ne $expectedHash) {
            throw "Packaged migration '$id' failed SHA-256 verification."
        }
        $migrations.Add([pscustomobject]@{
            id = $id
            file = $fileName
            path = $path
            transactionMode = $mode
            sha256 = $expectedHash
        })
    }

    return [pscustomobject]@{
        root = $root
        database = 'EveryArrow'
        ledgerTable = 'event_manager.release_schema_migration'
        migrations = @($migrations)
    }
}

function Resolve-EveryArrowPendingDatabaseUpgrades {
    param(
        [Parameter(Mandatory)][object]$Package,
        [Parameter(Mandatory)][Collections.IDictionary]$AppliedMigrations
    )

    $pending = [Collections.Generic.List[object]]::new()
    foreach ($migration in @($Package.migrations)) {
        if (!$AppliedMigrations.Contains($migration.id)) {
            $pending.Add($migration)
            continue
        }
        $appliedHash = ([string]$AppliedMigrations[$migration.id]).ToLowerInvariant()
        if ($appliedHash -ne $migration.sha256) {
            throw "Applied migration '$($migration.id)' has checksum $appliedHash, but the package contains $($migration.sha256)."
        }
    }
    return @($pending)
}

function ConvertFrom-EveryArrowMigrationLedgerRows {
    param([AllowEmptyCollection()][string[]]$Rows)

    $applied = @{}
    foreach ($line in @($Rows)) {
        $text = ([string]$line).Trim()
        if ([string]::IsNullOrWhiteSpace($text)) { continue }
        $parts = $text.Split('|')
        if ($parts.Count -ne 2 -or $parts[0] -notmatch '^[a-zA-Z0-9_]+$' -or $parts[1] -notmatch '^[a-f0-9]{64}$') {
            throw "Unexpected migration ledger row '$text'."
        }
        if ($applied.ContainsKey($parts[0])) {
            throw "Duplicate migration ledger row '$($parts[0])'."
        }
        $applied[$parts[0]] = $parts[1]
    }
    return $applied
}

function New-EveryArrowMigrationLedgerSql {
    return @'
CREATE TABLE IF NOT EXISTS event_manager.release_schema_migration (
    migration_id text PRIMARY KEY,
    sha256 char(64) NOT NULL CHECK (sha256 ~ '^[a-f0-9]{64}$'),
    applied_at timestamptz NOT NULL DEFAULT now()
);
'@
}

function New-EveryArrowMigrationRecordSql {
    param(
        [Parameter(Mandatory)][string]$MigrationId,
        [Parameter(Mandatory)][string]$Sha256
    )
    Assert-DatabaseUpgradeIdentifier -Value $MigrationId -Label 'Migration id'
    $hash = $Sha256.ToLowerInvariant()
    if ($hash -notmatch '^[a-f0-9]{64}$') {
        throw "Migration '$MigrationId' has an invalid SHA-256 digest."
    }
    return "INSERT INTO event_manager.release_schema_migration (migration_id, sha256) VALUES ('$MigrationId', '$hash') ON CONFLICT (migration_id) DO NOTHING;"
}

Export-ModuleMember -Function @(
    'ConvertFrom-EveryArrowMigrationLedgerRows',
    'Get-EveryArrowDatabaseUpgradeDefinition',
    'Get-EveryArrowDatabaseUpgradePackage',
    'New-EveryArrowMigrationLedgerSql',
    'New-EveryArrowMigrationRecordSql',
    'Publish-EveryArrowDatabaseUpgradePackage',
    'Resolve-EveryArrowPendingDatabaseUpgrades'
)
