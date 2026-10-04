<#
.SYNOPSIS
Creates one private, portable archive of a successful EveryArrow Docker demo.

.DESCRIPTION
The export combines the existing three-image release bundle with consistent,
custom-format PostgreSQL dumps of the EveryArrow metadata database and the
installer-owned AdventureWorks source database. It does not build images,
start or stop services, change database contents, or remove volumes.

All work is staged under a temporary archive directory. An existing archive is
replaced only when -ReplaceExisting is supplied and after the image archive,
both database dumps, size limit, manifests, and checksums have succeeded.

Database dumps may contain protected or otherwise sensitive demo state. Keep
the generated archive private and never commit it to Git.
#>
[CmdletBinding()]
param(
    [Parameter(Mandatory)][string]$ReleaseManifestPath,
    [Parameter(Mandatory)][string]$InstallRoot,
    [Parameter(Mandatory)][string]$ArchiveRoot,
    [string]$DockerPath = '',
    [int64]$MaximumImageArchiveBytes = 1200000000,
    [int64]$MaximumDemoArchiveBytes = 2500000000,
    [switch]$PlanOnly,
    [switch]$ReplaceExisting
)

$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest

Import-Module (Join-Path $PSScriptRoot '..\build\lib\EveryArrowDockerRepackage.psm1') -Force
Import-Module (Join-Path $PSScriptRoot '..\build\lib\EveryArrowDockerRelease.psm1') -Force

if ($MaximumImageArchiveBytes -lt 1 -or $MaximumDemoArchiveBytes -lt 1) {
    throw 'Archive size limits must be positive.'
}
if ([string]::IsNullOrWhiteSpace($DockerPath)) {
    $DockerPath = (Get-Command docker.exe -ErrorAction Stop).Source
}
$InstallRoot = Assert-GeneratedInstallRoot -InstallRoot $InstallRoot
$manifestPath = (Resolve-Path -LiteralPath $ReleaseManifestPath -ErrorAction Stop).Path
$release = Get-Content -LiteralPath $manifestPath -Raw | ConvertFrom-Json
if ([string]$release.status -ne 'SUCCESS') {
    throw "Only a successful release can be preserved as a demo: $manifestPath"
}
$version = [string]$release.releaseVersion
if ($version -notmatch '^\d+\.\d+\.\d+$') { throw "Invalid release version: $version" }

$composePath = Join-Path $InstallRoot 'docker-compose.yml'
$environmentPath = Join-Path $InstallRoot '.env'
$root = [IO.Path]::GetFullPath($ArchiveRoot).TrimEnd('\')
if ($root -match '^[A-Za-z]:$') {
    throw 'A drive root is too broad for a private demo archive.'
}
$gitProbe = $root
while (![string]::IsNullOrWhiteSpace($gitProbe)) {
    if (Test-Path -LiteralPath (Join-Path $gitProbe '.git')) {
        throw "Private demo archives cannot be written inside a Git repository: $root"
    }
    $parent = Split-Path -Parent $gitProbe
    if ([string]::IsNullOrWhiteSpace($parent) -or $parent -eq $gitProbe) { break }
    $gitProbe = $parent
}
$destination = Join-Path $root $version
if ((Test-Path -LiteralPath $destination) -and !$ReplaceExisting) {
    throw "Demo archive already exists: $destination. Review it and pass -ReplaceExisting to replace it atomically."
}
$unique = [guid]::NewGuid().ToString('N')
$temporaryRoot = Join-Path $root ".$version-demo-$PID-$unique.tmp"
$previous = Join-Path $root ".$version-demo-$PID-$unique.previous"

function Assert-ArchiveChildPath {
    param([Parameter(Mandatory)][string]$Path)

    $fullPath = [IO.Path]::GetFullPath($Path)
    if (!$fullPath.StartsWith($root + '\', [StringComparison]::OrdinalIgnoreCase)) {
        throw "Demo archive working path escapes its configured root: $fullPath"
    }
    return $fullPath
}

$temporaryRoot = Assert-ArchiveChildPath -Path $temporaryRoot
$previous = Assert-ArchiveChildPath -Path $previous
$destination = Assert-ArchiveChildPath -Path $destination

function Invoke-DockerChecked {
    param([Parameter(Mandatory)][string]$Label, [Parameter(Mandatory)][string[]]$Arguments)

    Write-Host "[$Label] docker $($Arguments -join ' ')"
    Push-Location $InstallRoot
    try {
        & $DockerPath @Arguments
        if ($LASTEXITCODE -ne 0) { throw "$Label failed with exit code $LASTEXITCODE." }
    } finally {
        Pop-Location
    }
}

function Invoke-DockerOutput {
    param([Parameter(Mandatory)][string]$Label, [Parameter(Mandatory)][string[]]$Arguments)

    Write-Host "[$Label] docker $($Arguments -join ' ')"
    Push-Location $InstallRoot
    try {
        $output = @(& $DockerPath @Arguments)
        if ($LASTEXITCODE -ne 0) { throw "$Label failed with exit code $LASTEXITCODE." }
        return @($output)
    } finally {
        Pop-Location
    }
}

function Get-RequiredEnvironmentValue {
    param([Parameter(Mandatory)][string]$Name)

    $value = Get-DotEnvValue -Path $environmentPath -Name $Name
    if ([string]::IsNullOrWhiteSpace($value)) { throw "Generated stack .env is missing $Name." }
    return $value
}

$adminUser = Get-RequiredEnvironmentValue -Name 'POSTGRES_USER'
$metadataDatabase = Get-RequiredEnvironmentValue -Name 'POSTGRES_DB'
$sourceDatabase = Get-RequiredEnvironmentValue -Name 'EVERYARROW_DEMO_SOURCE_DB'
if ($adminUser -notmatch '^[A-Za-z_][A-Za-z0-9_]*$') {
    throw 'POSTGRES_USER is not a supported PostgreSQL identifier.'
}
if ($metadataDatabase -ne 'EveryArrow' -or $sourceDatabase -ne 'everyarrow_demo_source') {
    throw 'Demo export is restricted to the installer-owned EveryArrow and everyarrow_demo_source databases.'
}
if ($PlanOnly) {
    [pscustomobject]@{
        status = 'PLAN_ONLY'
        releaseVersion = $version
        archiveDirectory = $destination
        archiveRootInsideGit = $false
        replaceExisting = [bool]$ReplaceExisting
        imageCount = @($release.images).Count
        databases = @($sourceDatabase, $metadataDatabase)
        maximumImageArchiveBytes = $MaximumImageArchiveBytes
        maximumDemoArchiveBytes = $MaximumDemoArchiveBytes
        dockerContacted = $false
        liveDockerStateChanged = $false
    }
    return
}
New-Item -ItemType Directory -Force -Path $root | Out-Null

$postgresContainer = @(Invoke-DockerOutput `
    -Label 'docker:require-running-postgres' `
    -Arguments @('compose', '-f', $composePath, 'ps', '--status', 'running', '-q', 'postgres') |
    ForEach-Object { ([string]$_).Trim() } | Where-Object { $_ })
if ($postgresContainer.Count -ne 1) {
    throw 'The generated PostgreSQL service must already be running. Export did not start or change any service.'
}
foreach ($image in @($release.images)) {
    $expectedImageId = [string]$image.id
    $tag = [string]$image.tag
    if ([string]::IsNullOrWhiteSpace($expectedImageId) -or [string]::IsNullOrWhiteSpace($tag)) {
        throw 'Successful release manifest contains an incomplete image identity.'
    }
    $actualImageId = @(Invoke-DockerOutput `
        -Label "docker:verify-$([string]$image.service)-image" `
        -Arguments @('image', 'inspect', '--format', '{{.Id}}', $tag) |
        ForEach-Object { ([string]$_).Trim() } | Where-Object { $_ })
    if ($actualImageId.Count -ne 1 -or [string]$actualImageId[0] -ne $expectedImageId) {
        throw "Docker image '$tag' does not match the immutable image ID recorded by the successful release manifest."
    }
}

$containerRoot = "/tmp/everyarrow-demo-export-$PID-$unique"
if ($containerRoot -notmatch '^/tmp/everyarrow-demo-export-\d+-[a-f0-9]{32}$') {
    throw 'Unexpected temporary container export path.'
}
$containerPrepared = $false
$destinationInstalled = $false
New-Item -ItemType Directory -Path $temporaryRoot | Out-Null
try {
    $imageExporter = Join-Path $PSScriptRoot 'Export-EveryArrowDockerRelease.ps1'
    & $imageExporter `
        -ReleaseManifestPath $manifestPath `
        -ArchiveRoot $temporaryRoot `
        -DockerPath $DockerPath `
        -MaximumImageArchiveBytes $MaximumImageArchiveBytes | Out-Host
    $bundlePath = Join-Path $temporaryRoot $version
    if (!(Test-Path -LiteralPath $bundlePath -PathType Container)) {
        throw 'Image release exporter did not produce the expected candidate bundle.'
    }

    $demoStatePath = Join-Path $bundlePath 'demo-state'
    New-Item -ItemType Directory -Path $demoStatePath | Out-Null
    Invoke-DockerChecked `
        -Label 'docker:create-demo-export-directory' `
        -Arguments @('compose', '-f', $composePath, 'exec', '-T', 'postgres', 'mkdir', '-p', $containerRoot)
    $containerPrepared = $true

    $databaseDefinitions = @(
        [pscustomobject]@{ name = $sourceDatabase; file = 'adventureworks-source.dump'; purpose = 'ADVENTUREWORKS_SOURCE' },
        [pscustomobject]@{ name = $metadataDatabase; file = 'everyarrow-metadata.dump'; purpose = 'DEMO_METADATA' }
    )
    $databaseEvidence = [Collections.Generic.List[object]]::new()
    foreach ($database in $databaseDefinitions) {
        $containerDump = "$containerRoot/$([string]$database.file)"
        Invoke-DockerChecked `
            -Label "docker:dump-$([string]$database.name)" `
            -Arguments @(
                'compose', '-f', $composePath, 'exec', '-T', 'postgres',
                'pg_dump', '--format=custom', '--compress=9', '--no-owner',
                '-U', $adminUser, '-d', [string]$database.name, '-f', $containerDump
            )
        Invoke-DockerChecked `
            -Label "docker:validate-$([string]$database.name)-dump" `
            -Arguments @('compose', '-f', $composePath, 'exec', '-T', 'postgres', 'pg_restore', '--list', $containerDump)
        $hostDump = Join-Path $demoStatePath ([string]$database.file)
        Invoke-DockerChecked `
            -Label "docker:copy-$([string]$database.name)-dump" `
            -Arguments @('compose', '-f', $composePath, 'cp', "postgres:$containerDump", $hostDump)
        $dumpFile = Get-Item -LiteralPath $hostDump
        if ($dumpFile.Length -lt 1) { throw "Database dump is empty: $hostDump" }
        $databaseEvidence.Add([ordered]@{
            name = [string]$database.name
            purpose = [string]$database.purpose
            file = "demo-state/$([string]$database.file)"
            bytes = [int64]$dumpFile.Length
            sha256 = (Get-FileHash -LiteralPath $hostDump -Algorithm SHA256).Hash.ToLowerInvariant()
            format = 'PostgreSQL custom'
            ownerRestored = $false
        })
    }

    Copy-Item `
        -LiteralPath (Join-Path $PSScriptRoot 'Restore-EveryArrowDockerDemo.ps1') `
        -Destination (Join-Path $bundlePath 'Restore-EveryArrowDockerDemo.ps1')
    $demoManifest = [ordered]@{
        schemaVersion = 1
        issue = 69
        releaseVersion = $version
        releaseId = [string]$release.releaseId
        exportedAt = (Get-Date).ToUniversalTime().ToString('o')
        containsSensitiveDatabaseState = $true
        distribution = 'PRIVATE_ARCHIVE_ONLY'
        databases = @($databaseEvidence)
        imageBundle = 'bundle.json'
        restoreScript = 'Restore-EveryArrowDockerDemo.ps1'
        volumesIncluded = $false
        liveDockerStateChanged = $false
    }
    [IO.File]::WriteAllText(
        (Join-Path $bundlePath 'demo-bundle.json'),
        "$($demoManifest | ConvertTo-Json -Depth 10)`n",
        [Text.UTF8Encoding]::new($false)
    )

    $imageBundlePath = Join-Path $bundlePath 'bundle.json'
    $imageBundle = Get-Content -LiteralPath $imageBundlePath -Raw | ConvertFrom-Json
    $imageBundle | Add-Member -NotePropertyName demoBundle -NotePropertyValue 'demo-bundle.json' -Force
    [IO.File]::WriteAllText(
        $imageBundlePath,
        "$($imageBundle | ConvertTo-Json -Depth 12)`n",
        [Text.UTF8Encoding]::new($false)
    )

    $checksumPath = Join-Path $bundlePath 'checksums.sha256'
    Remove-Item -LiteralPath $checksumPath -Force -ErrorAction SilentlyContinue
    $archiveFiles = @(Get-ChildItem -LiteralPath $bundlePath -File -Recurse | Sort-Object FullName)
    $hashes = @($archiveFiles | ForEach-Object {
        $relativePath = $_.FullName.Substring($bundlePath.TrimEnd('\').Length + 1).Replace('\', '/')
        "$((Get-FileHash -Algorithm SHA256 -LiteralPath $_.FullName).Hash.ToLowerInvariant())  $relativePath"
    })
    [IO.File]::WriteAllLines($checksumPath, $hashes, [Text.UTF8Encoding]::new($false))
    $totalBytes = [int64]((Get-ChildItem -LiteralPath $bundlePath -File -Recurse | Measure-Object -Property Length -Sum).Sum)
    if ($totalBytes -gt $MaximumDemoArchiveBytes) {
        throw "Complete demo archive is $totalBytes bytes; maximum is $MaximumDemoArchiveBytes bytes."
    }

    if (Test-Path -LiteralPath $destination) {
        Move-Item -LiteralPath $destination -Destination $previous
    }
    try {
        Move-Item -LiteralPath $bundlePath -Destination $destination
        $destinationInstalled = $true
    } catch {
        if (Test-Path -LiteralPath $previous) {
            Move-Item -LiteralPath $previous -Destination $destination
        }
        throw
    }
    if (Test-Path -LiteralPath $previous) {
        Remove-Item -LiteralPath $previous -Recurse -Force
    }

    [pscustomobject]@{
        status = 'ARCHIVED'
        releaseVersion = $version
        archiveDirectory = $destination
        archiveBytes = $totalBytes
        maximumArchiveBytes = $MaximumDemoArchiveBytes
        databases = @($databaseEvidence | ForEach-Object { [string]$_.name })
        imageCount = @($release.images).Count
        liveDockerStateChanged = $false
        existingArchiveReplaced = [bool]$ReplaceExisting
    }
} finally {
    if ($containerPrepared) {
        try {
            Invoke-DockerChecked `
                -Label 'docker:remove-demo-export-directory' `
                -Arguments @('compose', '-f', $composePath, 'exec', '-T', 'postgres', 'rm', '-rf', $containerRoot)
        } catch {
            Write-Warning "Could not remove the temporary database export directory: $($_.Exception.Message)"
        }
    }
    if (Test-Path -LiteralPath $temporaryRoot) {
        Remove-Item -LiteralPath $temporaryRoot -Recurse -Force
    }
    if (!$destinationInstalled -and !(Test-Path -LiteralPath $destination) -and (Test-Path -LiteralPath $previous)) {
        Move-Item -LiteralPath $previous -Destination $destination
    }
}
