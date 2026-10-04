$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest

$repoRoot = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../..'))
Import-Module (Join-Path $repoRoot 'scripts/build/lib/EveryArrowDockerDatabaseUpgrade.psm1') -Force
Import-Module (Join-Path $repoRoot 'scripts/build/lib/EveryArrowReleaseStages.psm1') -Force
Import-Module (Join-Path $repoRoot 'scripts/build/lib/EveryArrowDockerAdventureWorks.psm1') -Force
$tempParent = [IO.Path]::GetFullPath([IO.Path]::GetTempPath()).TrimEnd('\')
$testRoot = [IO.Path]::GetFullPath((Join-Path $tempParent ('ea-db-package-' + [guid]::NewGuid().ToString('N'))))
if (!$testRoot.StartsWith("$tempParent\", [StringComparison]::OrdinalIgnoreCase)) {
    throw 'Test directory must remain below the system temporary directory.'
}
New-Item -ItemType Directory -Path $testRoot | Out-Null
$passed = 0

function Assert-True {
    param([bool]$Condition, [string]$Message)
    if (!$Condition) { throw $Message }
    $script:passed += 1
}

function Assert-Throws {
    param([scriptblock]$Action, [string]$ExpectedText)
    try { & $Action } catch {
        if (!$_.Exception.Message.Contains($ExpectedText)) { throw }
        $script:passed += 1
        return
    }
    throw "Expected failure containing '$ExpectedText'."
}

function Write-FixtureManifest {
    param([object[]]$Migrations)
    $manifest = @{ schemaVersion = 1; database = 'EveryArrow'; ledgerTable = 'event_manager.release_schema_migration'; migrations = $Migrations }
    $manifest | ConvertTo-Json -Depth 6 | Set-Content -LiteralPath $fixtureManifest -Encoding utf8
}

try {
    $manifest = Join-Path $repoRoot 'scripts/database-upgrades/everyarrow-docker-manifest.json'
    $definition = Get-EveryArrowDatabaseUpgradeDefinition -ManifestPath $manifest -RepositoryRoot $repoRoot
    Assert-True (@($definition.migrations).Count -eq 66) 'Expected 63 historical migrations plus three finance inputs.'
    $installRoot = Join-Path $testRoot 'install'
    New-Item -ItemType Directory -Path (Join-Path $installRoot 'docker') | Out-Null
    $adventureWorks = Publish-EveryArrowAdventureWorksSeedPackage -ProductRoot $repoRoot -InstallRoot $installRoot
    foreach ($fileName in $adventureWorks.supportFiles) {
        $sourceNotice = Join-Path $repoRoot "builds/everyarrow-installer/seed-data/adventureworks/$fileName"
        $stagedNotice = Join-Path $adventureWorks.root $fileName
        Assert-True ((Get-FileHash -LiteralPath $sourceNotice).Hash -eq (Get-FileHash -LiteralPath $stagedNotice).Hash) "AdventureWorks support file must retain its bytes: $fileName"
    }
    Remove-Item -LiteralPath (Join-Path $adventureWorks.root 'LICENSE-MICROSOFT.txt')
    Assert-Throws { Get-EveryArrowAdventureWorksSeedPackage -PackageRoot $adventureWorks.root } 'provenance or license file is missing'
    $package = Publish-EveryArrowDatabaseUpgradePackage -ManifestPath $manifest -RepositoryRoot $repoRoot -InstallRoot $installRoot
    Assert-True (@($package.migrations).Count -eq 66) 'Published package must contain every declared input.'
    foreach ($migration in $definition.migrations) {
        $copiedHash = (Get-FileHash -LiteralPath (Join-Path $package.root $migration.file) -Algorithm SHA256).Hash.ToLowerInvariant()
        Assert-True ($copiedHash -eq $migration.sha256) "Package bytes changed for $($migration.id)."
    }
    $applied = @{}
    $applied[$package.migrations[0].id] = $package.migrations[0].sha256
    $applied['20260825_job_application_worker_security_issue_64'] = 'historical-private-ledger-entry'
    $pending = @(Resolve-EveryArrowPendingDatabaseUpgrades -Package $package -AppliedMigrations $applied)
    Assert-True ($pending.Count -eq 65) 'Matching applied migrations must be skipped; excluded old ledger entries must remain untouched.'
    Assert-True ($applied.ContainsKey('20260825_job_application_worker_security_issue_64')) 'Packaging must not alter legacy ledger records.'
    $applied[$package.migrations[0].id] = ('0' * 64)
    Assert-Throws { Resolve-EveryArrowPendingDatabaseUpgrades -Package $package -AppliedMigrations $applied } 'checksum'
    Add-Content -LiteralPath (Join-Path $package.root $package.migrations[-1].file) -Value '-- tampered'
    Assert-Throws { Get-EveryArrowDatabaseUpgradePackage -PackageRoot $package.root } 'SHA-256 verification'

    $fixture = Join-Path $testRoot 'fixture'
    New-Item -ItemType Directory -Path $fixture | Out-Null
    $fixtureManifest = Join-Path $fixture 'manifest.json'
    Set-Content -LiteralPath (Join-Path $fixture 'parent.sql') -Value '\ir child.sql'
    Set-Content -LiteralPath (Join-Path $fixture 'child.sql') -Value 'SELECT 1;'
    $parent = @{ id = 'parent'; source = 'parent.sql'; transactionMode = 'psql' }
    $child = @{ id = 'child'; source = 'child.sql'; transactionMode = 'psql' }
    Write-FixtureManifest @($parent)
    Assert-Throws { Get-EveryArrowDatabaseUpgradeDefinition -ManifestPath $fixtureManifest -RepositoryRoot $fixture } 'not declared'
    Write-FixtureManifest @($parent, $child)
    Assert-True (@((Get-EveryArrowDatabaseUpgradeDefinition -ManifestPath $fixtureManifest -RepositoryRoot $fixture).migrations).Count -eq 2) 'Declared same-directory includes must resolve.'
    Set-Content -LiteralPath (Join-Path $fixture 'parent.sql') -Value '\ir ../child.sql'
    Assert-Throws { Get-EveryArrowDatabaseUpgradeDefinition -ManifestPath $fixtureManifest -RepositoryRoot $fixture } 'unsupported SQL include'
    Set-Content -LiteralPath (Join-Path $fixture 'parent.sql') -Value '\i child.sql'
    Assert-Throws { Get-EveryArrowDatabaseUpgradeDefinition -ManifestPath $fixtureManifest -RepositoryRoot $fixture } 'unsupported SQL include'
    Set-Content -LiteralPath (Join-Path $fixture 'parent.sql') -Value '\ir child.sql'
    New-Item -ItemType Directory -Path (Join-Path $fixture 'other') | Out-Null
    Copy-Item -LiteralPath (Join-Path $fixture 'child.sql') -Destination (Join-Path $fixture 'other/child.sql')
    Write-FixtureManifest @($parent, @{ id = 'child'; source = 'other/child.sql'; transactionMode = 'psql' })
    Assert-Throws { Get-EveryArrowDatabaseUpgradeDefinition -ManifestPath $fixtureManifest -RepositoryRoot $fixture } 'same-directory source'
    Write-FixtureManifest @($parent, $parent)
    Assert-Throws { Get-EveryArrowDatabaseUpgradeDefinition -ManifestPath $fixtureManifest -RepositoryRoot $fixture } 'Duplicate database migration id'
    Write-FixtureManifest @(@{ id = 'outside'; source = '../outside.sql'; transactionMode = 'psql' })
    Assert-Throws { Get-EveryArrowDatabaseUpgradeDefinition -ManifestPath $fixtureManifest -RepositoryRoot $fixture } 'outside the product repository'

    # Execute just the controller's fingerprint expression with in-memory Git
    # tree values. Do not invoke the controller or a release/build command.
    $controller = Get-Content -LiteralPath (Join-Path $repoRoot 'scripts/build/Invoke-EveryArrowDockerStagedRelease.ps1') -Raw
    $start = $controller.IndexOf('$fingerprints["Database"] = ')
    $end = $controller.IndexOf('$runnerArtifactDockerfileFingerprint = ', $start)
    Assert-True ($start -ge 0 -and $end -gt $start) 'Database fingerprint expression must be present.'
    $expression = [scriptblock]::Create($controller.Substring($start, $end - $start))
    $fingerprints = @{}
    $ProductRoot = $repoRoot
    $InstallRoot = $installRoot
    $changedPath = ''
    function Get-GitTreeFingerprint {
        param([string]$Repository, [string]$Path)
        if ($Path -eq $changedPath) { return 'changed-tree' }
        return "original-tree:$Path"
    }
    & $expression
    $originalFingerprint = $fingerprints['Database']
    foreach ($inputPath in @('database/finance', 'scripts/manual', 'builds/everyarrow-installer/seed-sql',
            'scripts/build/lib/EveryArrowDockerDatabaseUpgrade.psm1', 'builds/everyarrow-installer/lib/postgres-seed.mjs')) {
        $changedPath = $inputPath
        & $expression
        Assert-True ($fingerprints['Database'] -ne $originalFingerprint) "Database fingerprint must change with $inputPath."
    }
    Write-Output "PASS: $passed customer database-package assertions. No Git writes, build or SQL execution."
} finally {
    if (Test-Path -LiteralPath $testRoot) {
        $resolvedRoot = [IO.Path]::GetFullPath($testRoot)
        if (!$resolvedRoot.StartsWith("$tempParent\", [StringComparison]::OrdinalIgnoreCase)) { throw 'Unsafe test cleanup path.' }
        Remove-Item -LiteralPath $resolvedRoot -Recurse -Force
    }
}
