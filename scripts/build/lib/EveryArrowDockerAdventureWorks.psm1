# Build subsystem module; canonical location is scripts/build/lib.
Set-StrictMode -Version Latest

function Assert-EveryArrowAdventureWorksIdentifier {
    param([Parameter(Mandatory)][string]$Value, [Parameter(Mandatory)][string]$Label)

    if ($Value -notmatch '^[a-z][a-z0-9_]*$') {
        throw "$Label '$Value' is not a supported PostgreSQL identifier."
    }
}

function Get-EveryArrowAdventureWorksSeedPackage {
    param([Parameter(Mandatory)][string]$PackageRoot)

    $root = [IO.Path]::GetFullPath($PackageRoot)
    $supportFiles = @('README.md', 'LICENSE-MICROSOFT.txt', 'LICENSE-POSTGRES-CONVERSION.txt')
    foreach ($fileName in $supportFiles) {
        if (!(Test-Path -LiteralPath (Join-Path $root $fileName) -PathType Leaf)) {
            throw "AdventureWorks provenance or license file is missing: $fileName"
        }
    }
    $manifestPath = Join-Path $root 'manifest.json'
    if (!(Test-Path -LiteralPath $manifestPath -PathType Leaf)) {
        throw "AdventureWorks seed manifest was not found: $manifestPath"
    }

    $manifest = Get-Content -LiteralPath $manifestPath -Raw | ConvertFrom-Json
    $seedFile = [string]$manifest.artifact.file
    if (
        [int]$manifest.schemaVersion -ne 1 -or
        [string]$manifest.dataset -ne 'AdventureWorks' -or
        $seedFile -ne 'adventureworks_postgresql.sql.gz' -or
        [string]$manifest.artifact.compression -ne 'gzip'
    ) {
        throw 'AdventureWorks seed manifest does not describe the supported PostgreSQL release fixture.'
    }

    $expectedHash = ([string]$manifest.artifact.compressedSha256).ToLowerInvariant()
    if ($expectedHash -notmatch '^[a-f0-9]{64}$') {
        throw 'AdventureWorks seed manifest has an invalid compressed SHA-256 digest.'
    }
    $seedPath = Join-Path $root $seedFile
    if (!(Test-Path -LiteralPath $seedPath -PathType Leaf)) {
        throw "AdventureWorks seed artifact was not found: $seedPath"
    }
    $actualHash = (Get-FileHash -LiteralPath $seedPath -Algorithm SHA256).Hash.ToLowerInvariant()
    if ($actualHash -ne $expectedHash) {
        throw "AdventureWorks seed checksum mismatch: expected $expectedHash, got $actualHash."
    }

    $expectedTableCount = [int]$manifest.expected.tableCount
    $expectedRowCount = [long]$manifest.expected.rowCount
    $tables = @($manifest.tables)
    if ($expectedTableCount -ne 68 -or $expectedRowCount -ne 759240 -or $tables.Count -ne $expectedTableCount) {
        throw 'AdventureWorks seed manifest does not contain the required 68-table, 759,240-row release fixture.'
    }
    $seen = @{}
    foreach ($table in $tables) {
        $schema = [string]$table.schema
        $name = [string]$table.name
        Assert-EveryArrowAdventureWorksIdentifier -Value $schema -Label 'AdventureWorks schema'
        Assert-EveryArrowAdventureWorksIdentifier -Value $name -Label 'AdventureWorks table'
        $key = "$schema.$name"
        if ($seen.ContainsKey($key)) {
            throw "AdventureWorks seed manifest contains duplicate table '$key'."
        }
        $seen[$key] = $true
        if ([long]$table.rowCount -lt 0) {
            throw "AdventureWorks seed manifest contains a negative row count for '$key'."
        }
    }
    $manifestRowCount = [long](($tables | Measure-Object -Property rowCount -Sum).Sum)
    if ($manifestRowCount -ne $expectedRowCount) {
        throw "AdventureWorks seed table counts total $manifestRowCount instead of $expectedRowCount."
    }

    return [pscustomobject]@{
        root = $root
        manifestPath = $manifestPath
        seedPath = $seedPath
        seedFile = $seedFile
        compressedSha256 = $expectedHash
        expected = $manifest.expected
        tables = $tables
        supportFiles = $supportFiles
    }
}

function Publish-EveryArrowAdventureWorksSeedPackage {
    param(
        [Parameter(Mandatory)][string]$ProductRoot,
        [Parameter(Mandatory)][string]$InstallRoot
    )

    $sourceRoot = Join-Path ([IO.Path]::GetFullPath($ProductRoot)) 'builds\everyarrow-installer\seed-data\adventureworks'
    $source = Get-EveryArrowAdventureWorksSeedPackage -PackageRoot $sourceRoot
    $install = [IO.Path]::GetFullPath($InstallRoot).TrimEnd('\')
    $dockerRoot = Join-Path $install 'docker'
    if (!(Test-Path -LiteralPath $dockerRoot -PathType Container)) {
        throw "Generated Docker staging directory was not found: $dockerRoot"
    }

    $demoRoot = Join-Path $dockerRoot 'demo'
    New-Item -ItemType Directory -Force -Path $demoRoot | Out-Null
    $packageRoot = Join-Path $demoRoot 'adventureworks'
    $nextRoot = Join-Path $demoRoot ("adventureworks.next-" + [guid]::NewGuid().ToString('N'))
    $previousRoot = Join-Path $demoRoot ("adventureworks.previous-" + [guid]::NewGuid().ToString('N'))
    New-Item -ItemType Directory -Path $nextRoot | Out-Null
    try {
        Copy-Item -LiteralPath $source.seedPath -Destination (Join-Path $nextRoot $source.seedFile)
        Copy-Item -LiteralPath $source.manifestPath -Destination (Join-Path $nextRoot 'manifest.json')
        foreach ($fileName in $source.supportFiles) {
            Copy-Item -LiteralPath (Join-Path $source.root $fileName) -Destination (Join-Path $nextRoot $fileName)
        }
        $null = Get-EveryArrowAdventureWorksSeedPackage -PackageRoot $nextRoot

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

    return Get-EveryArrowAdventureWorksSeedPackage -PackageRoot $packageRoot
}

function New-EveryArrowAdventureWorksTableInventorySql {
    param([Parameter(Mandatory)]$SeedPackage)

    $values = @($SeedPackage.tables | ForEach-Object {
        "('$([string]$_.schema)', '$([string]$_.name)')"
    }) -join ",`n        "
    $schemas = @($SeedPackage.tables | ForEach-Object { [string]$_.schema } | Sort-Object -Unique)
    $schemaList = @($schemas | ForEach-Object { "'$_'" }) -join ', '
    return @"
WITH expected(schema_name, table_name) AS (
    VALUES $values
), actual AS (
    SELECT schemaname, tablename
    FROM pg_catalog.pg_tables
    WHERE schemaname IN ($schemaList)
)
SELECT (SELECT count(*) FROM actual) || '|' ||
       (SELECT count(*) FROM expected e JOIN actual a
          ON a.schemaname = e.schema_name AND a.tablename = e.table_name);
"@
}

function New-EveryArrowAdventureWorksRowCountSql {
    param([Parameter(Mandatory)]$SeedPackage)

    $queries = @($SeedPackage.tables | ForEach-Object {
        "SELECT count(*)::bigint AS row_count FROM `"$([string]$_.schema)`".`"$([string]$_.name)`""
    }) -join "`nUNION ALL`n"
    return @"
SELECT COALESCE(sum(row_count), 0)
FROM (
$queries
) AS adventureworks_rows;
"@
}

function New-EveryArrowAdventureWorksReadinessSql {
    param(
        [Parameter(Mandatory)]$SeedPackage,
        [Parameter(Mandatory)][string]$Database,
        [Parameter(Mandatory)][string]$Role
    )

    Assert-EveryArrowAdventureWorksIdentifier -Value $Database -Label 'AdventureWorks database'
    Assert-EveryArrowAdventureWorksIdentifier -Value $Role -Label 'AdventureWorks runtime role'
    $values = @($SeedPackage.tables | ForEach-Object {
        "('$([string]$_.schema)', '$([string]$_.name)')"
    }) -join ",`n        "
    $schemas = @($SeedPackage.tables | ForEach-Object { [string]$_.schema } | Sort-Object -Unique)
    $schemaList = @($schemas | ForEach-Object { "'$_'" }) -join ', '
    $rowQueries = @($SeedPackage.tables | ForEach-Object {
        "SELECT count(*)::bigint AS row_count FROM `"$([string]$_.schema)`".`"$([string]$_.name)`""
    }) -join "`nUNION ALL`n"

    return @"
WITH expected(schema_name, table_name) AS (
    VALUES $values
), actual AS (
    SELECT schemaname, tablename
    FROM pg_catalog.pg_tables
    WHERE schemaname IN ($schemaList)
), row_counts AS (
$rowQueries
), permissions AS (
    SELECT
        EXISTS (SELECT 1 FROM pg_roles WHERE rolname = '$Role') AS role_exists,
        has_database_privilege('$Role', '$Database', 'CONNECT') AS database_connect,
        bool_and(has_schema_privilege('$Role', schema_name, 'USAGE')) AS schema_usage,
        bool_and(has_schema_privilege('$Role', schema_name, 'CREATE')) AS schema_create,
        bool_and(has_table_privilege('$Role', format('%I.%I', schema_name, table_name), 'SELECT')) AS table_select
    FROM expected
)
SELECT
    (SELECT count(*) FROM actual) || '|' ||
    (SELECT count(*) FROM expected e JOIN actual a
       ON a.schemaname = e.schema_name AND a.tablename = e.table_name) || '|' ||
    (SELECT COALESCE(sum(row_count), 0) FROM row_counts) || '|' ||
    CASE WHEN role_exists THEN 't' ELSE 'f' END || '|' ||
    CASE WHEN database_connect THEN 't' ELSE 'f' END || '|' ||
    CASE WHEN schema_usage THEN 't' ELSE 'f' END || '|' ||
    CASE WHEN schema_create THEN 't' ELSE 'f' END || '|' ||
    CASE WHEN table_select THEN 't' ELSE 'f' END
FROM permissions;
"@
}

function ConvertFrom-EveryArrowAdventureWorksReadinessRow {
    param(
        [Parameter(Mandatory)][string]$Row,
        [Parameter(Mandatory)]$SeedPackage
    )

    $parts = $Row.Trim() -split '\|', 8
    if ($parts.Count -ne 8 -or
        $parts[0] -notmatch '^\d+$' -or
        $parts[1] -notmatch '^\d+$' -or
        $parts[2] -notmatch '^\d+$' -or
        @($parts[3..7] | Where-Object { $_ -notin @('t', 'f', 'true', 'false') }).Count -gt 0) {
        throw "AdventureWorks readiness query returned an invalid row: $Row"
    }

    $result = [pscustomobject]@{
        databaseExists = $true
        tableCount = [int]$parts[0]
        matchedTableCount = [int]$parts[1]
        rowCount = [long]$parts[2]
        roleExists = $parts[3] -in @('t', 'true')
        databaseConnect = $parts[4] -in @('t', 'true')
        schemaUsage = $parts[5] -in @('t', 'true')
        schemaCreate = $parts[6] -in @('t', 'true')
        tableSelect = $parts[7] -in @('t', 'true')
        expectedTableCount = [int]$SeedPackage.expected.tableCount
        expectedRowCount = [long]$SeedPackage.expected.rowCount
        ready = $false
    }
    $result.ready =
        $result.tableCount -eq $result.expectedTableCount -and
        $result.matchedTableCount -eq $result.expectedTableCount -and
        $result.rowCount -ge $result.expectedRowCount -and
        $result.roleExists -and
        $result.databaseConnect -and
        $result.schemaUsage -and
        $result.schemaCreate -and
        $result.tableSelect
    return $result
}

function Assert-EveryArrowAdventureWorksRuntimeReadiness {
    param(
        [Parameter(Mandatory)]$SeedPackage,
        [Parameter(Mandatory)][string]$Database,
        [Parameter(Mandatory)][string]$Role,
        [Parameter(Mandatory)][scriptblock]$QueryInvoker
    )

    $query = New-EveryArrowAdventureWorksReadinessSql `
        -SeedPackage $SeedPackage `
        -Database $Database `
        -Role $Role
    $rows = @(& $QueryInvoker $query | ForEach-Object { ([string]$_).Trim() } | Where-Object {
        $_ -match '^\d+\|\d+\|\d+\|(t|f|true|false)\|(t|f|true|false)\|(t|f|true|false)\|(t|f|true|false)\|(t|f|true|false)$'
    })
    if ($rows.Count -ne 1) {
        throw "AdventureWorks readiness returned $($rows.Count) result rows."
    }
    $readiness = ConvertFrom-EveryArrowAdventureWorksReadinessRow `
        -Row $rows[0] `
        -SeedPackage $SeedPackage
    if (!$readiness.ready) {
        throw "AdventureWorks is not release-ready: tables=$($readiness.tableCount)/$($readiness.expectedTableCount), matched=$($readiness.matchedTableCount), rows=$($readiness.rowCount)/$($readiness.expectedRowCount), role=$($readiness.roleExists), connect=$($readiness.databaseConnect), schemaUsage=$($readiness.schemaUsage), schemaCreate=$($readiness.schemaCreate), tableSelect=$($readiness.tableSelect)."
    }
    return $readiness
}

Export-ModuleMember -Function @(
    'Assert-EveryArrowAdventureWorksRuntimeReadiness',
    'ConvertFrom-EveryArrowAdventureWorksReadinessRow',
    'Get-EveryArrowAdventureWorksSeedPackage',
    'New-EveryArrowAdventureWorksReadinessSql',
    'New-EveryArrowAdventureWorksRowCountSql',
    'New-EveryArrowAdventureWorksTableInventorySql',
    'Publish-EveryArrowAdventureWorksSeedPackage'
)
