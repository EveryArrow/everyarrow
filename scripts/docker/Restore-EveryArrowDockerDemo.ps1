<#
.SYNOPSIS
Restores an EveryArrow Docker demo archive created by Export-EveryArrowDockerDemo.ps1.

.DESCRIPTION
This script is copied into each demo archive. It verifies every archived checksum,
loads the three application images, stops only the recorded application services,
and replaces the archived EveryArrow and AdventureWorks PostgreSQL databases.

Restoring databases is destructive. The command refuses to run without
-ConfirmReplaceDemo. It never removes Docker volumes or shared infrastructure.
Run it only from the root of a complete, private demo archive.
#>
[CmdletBinding()]
param(
    [Parameter(Mandatory)][string]$InstallRoot,
    [string]$DockerPath = '',
    [switch]$ConfirmReplaceDemo,
    [switch]$LeaveApplicationStopped
)

$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest

if (!$ConfirmReplaceDemo) {
    throw 'Restore replaces the EveryArrow and AdventureWorks demo databases. Review the archive and pass -ConfirmReplaceDemo to continue.'
}
if ([string]::IsNullOrWhiteSpace($DockerPath)) {
    $DockerPath = (Get-Command docker.exe -ErrorAction Stop).Source
}
$InstallRoot = [IO.Path]::GetFullPath($InstallRoot)
$composePath = Join-Path $InstallRoot 'docker-compose.yml'
$environmentPath = Join-Path $InstallRoot '.env'
foreach ($requiredPath in @($composePath, $environmentPath)) {
    if (!(Test-Path -LiteralPath $requiredPath -PathType Leaf)) {
        throw "Generated EveryArrow installation file was not found: $requiredPath"
    }
}

$bundleRoot = [IO.Path]::GetFullPath($PSScriptRoot)
$demoManifestPath = Join-Path $bundleRoot 'demo-bundle.json'
$releaseManifestPath = Join-Path $bundleRoot 'release.json'
$checksumPath = Join-Path $bundleRoot 'checksums.sha256'
$imageRestorePath = Join-Path $bundleRoot 'Restore-EveryArrowDockerRelease.ps1'
foreach ($requiredPath in @($demoManifestPath, $releaseManifestPath, $checksumPath, $imageRestorePath)) {
    if (!(Test-Path -LiteralPath $requiredPath -PathType Leaf)) {
        throw "Demo archive is incomplete: $requiredPath"
    }
}

foreach ($line in Get-Content -LiteralPath $checksumPath) {
    if ($line -notmatch '^([0-9a-f]{64})  (.+)$') {
        throw "Invalid checksum entry: $line"
    }
    $expectedHash = [string]$Matches[1]
    $relativePath = [string]$Matches[2]
    if ($relativePath -match '(^|/|\\)\.\.($|/|\\)' -or [IO.Path]::IsPathRooted($relativePath)) {
        throw "Unsafe checksum path: $relativePath"
    }
    $archivePath = [IO.Path]::GetFullPath((Join-Path $bundleRoot $relativePath))
    if (!$archivePath.StartsWith($bundleRoot.TrimEnd('\') + '\', [StringComparison]::OrdinalIgnoreCase)) {
        throw "Checksum path escapes the demo archive: $relativePath"
    }
    if (!(Test-Path -LiteralPath $archivePath -PathType Leaf)) {
        throw "Checksummed demo file was not found: $relativePath"
    }
    $actual = (Get-FileHash -Algorithm SHA256 -LiteralPath $archivePath).Hash.ToLowerInvariant()
    if ($actual -ne $expectedHash) {
        throw "Checksum mismatch: $relativePath"
    }
}

$demoManifest = Get-Content -LiteralPath $demoManifestPath -Raw | ConvertFrom-Json
$release = Get-Content -LiteralPath $releaseManifestPath -Raw | ConvertFrom-Json
if ([int]$demoManifest.schemaVersion -ne 1 -or [string]$demoManifest.releaseVersion -ne [string]$release.releaseVersion) {
    throw 'Demo archive manifest does not match the application release manifest.'
}
$expectedDatabases = @('everyarrow_demo_source', 'EveryArrow')
$databases = @($demoManifest.databases)
if ($databases.Count -ne 2 -or
    @($expectedDatabases | Where-Object { $_ -notin @($databases | ForEach-Object { [string]$_.name }) }).Count -ne 0) {
    throw 'Demo archive must contain exactly the EveryArrow and everyarrow_demo_source databases.'
}
foreach ($database in $databases) {
    if ([string]$database.name -notin $expectedDatabases -or
        [string]$database.file -notmatch '^demo-state/[A-Za-z0-9_.-]+\.dump$') {
        throw 'Demo archive contains an unsupported database or dump path.'
    }
}

function Get-DotEnvValue {
    param([Parameter(Mandatory)][string]$Name)

    foreach ($line in Get-Content -LiteralPath $environmentPath) {
        $trimmed = ([string]$line).Trim()
        if ($trimmed.StartsWith('#') -or $trimmed.IndexOf('=') -le 0) { continue }
        $separator = $trimmed.IndexOf('=')
        if ($trimmed.Substring(0, $separator).Trim() -eq $Name) {
            return $trimmed.Substring($separator + 1).Trim().Trim('"').Trim("'")
        }
    }
    throw "Generated stack .env is missing $Name."
}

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

$adminUser = Get-DotEnvValue -Name 'POSTGRES_USER'
if ($adminUser -notmatch '^[A-Za-z_][A-Za-z0-9_]*$') {
    throw 'POSTGRES_USER is not a supported PostgreSQL identifier.'
}
$postgresContainer = @(Invoke-DockerOutput `
    -Label 'docker:require-running-postgres' `
    -Arguments @('compose', '-f', $composePath, 'ps', '--status', 'running', '-q', 'postgres') |
    ForEach-Object { ([string]$_).Trim() } | Where-Object { $_ })
if ($postgresContainer.Count -ne 1) {
    throw 'The generated PostgreSQL service must already be running before restore. No service was started.'
}

$composeArguments = @(
    'compose', '-p', [string]$release.projectName,
    '-f', $composePath,
    '-f', (Join-Path $bundleRoot 'compose.release.yml')
)
$services = @($release.services | ForEach-Object { [string]$_ })
$runningServices = @(Invoke-DockerOutput `
    -Label 'docker:list-running-demo-application' `
    -Arguments ($composeArguments + @('ps', '--status', 'running', '--services')) |
    ForEach-Object { ([string]$_).Trim() } | Where-Object { $_ -in $services })

$containerRoot = "/tmp/everyarrow-demo-restore-$PID"
if ($containerRoot -notmatch '^/tmp/everyarrow-demo-restore-\d+$') {
    throw 'Unexpected temporary container restore path.'
}
$restored = $false
try {
    Invoke-DockerChecked `
        -Label 'docker:create-demo-restore-directory' `
        -Arguments @('compose', '-f', $composePath, 'exec', '-T', 'postgres', 'mkdir', '-p', $containerRoot)
    foreach ($database in $databases) {
        $dumpPath = Join-Path $bundleRoot ([string]$database.file).Replace('/', '\')
        $containerDump = "$containerRoot/$([IO.Path]::GetFileName([string]$database.file))"
        Invoke-DockerChecked `
            -Label "docker:copy-$([string]$database.name)-dump" `
            -Arguments @('compose', '-f', $composePath, 'cp', $dumpPath, "postgres:$containerDump")
        Invoke-DockerChecked `
            -Label "docker:validate-$([string]$database.name)-dump" `
            -Arguments @('compose', '-f', $composePath, 'exec', '-T', 'postgres', 'pg_restore', '--list', $containerDump)
    }

    if ($runningServices.Count -gt 0) {
        Invoke-DockerChecked `
            -Label 'docker:stop-demo-application-for-restore' `
            -Arguments ($composeArguments + @('stop') + $runningServices)
    }

    & $imageRestorePath -DockerPath $DockerPath
    foreach ($database in $databases) {
        $containerDump = "$containerRoot/$([IO.Path]::GetFileName([string]$database.file))"
        Invoke-DockerChecked `
            -Label "docker:drop-$([string]$database.name)" `
            -Arguments @('compose', '-f', $composePath, 'exec', '-T', 'postgres', 'dropdb', '-U', $adminUser, '--if-exists', '--force', [string]$database.name)
        Invoke-DockerChecked `
            -Label "docker:create-$([string]$database.name)" `
            -Arguments @('compose', '-f', $composePath, 'exec', '-T', 'postgres', 'createdb', '-U', $adminUser, '--template=template0', [string]$database.name)
        Invoke-DockerChecked `
            -Label "docker:restore-$([string]$database.name)" `
            -Arguments @('compose', '-f', $composePath, 'exec', '-T', 'postgres', 'pg_restore', '--exit-on-error', '--no-owner', '-U', $adminUser, '-d', [string]$database.name, $containerDump)
    }
    $restored = $true
} finally {
    try {
        Invoke-DockerChecked `
            -Label 'docker:remove-demo-restore-directory' `
            -Arguments @('compose', '-f', $composePath, 'exec', '-T', 'postgres', 'rm', '-rf', $containerRoot)
    } catch {
        Write-Warning "Could not remove the temporary database restore directory: $($_.Exception.Message)"
    }
    if ($restored -and !$LeaveApplicationStopped -and $runningServices.Count -gt 0) {
        Invoke-DockerChecked `
            -Label 'docker:restart-demo-application-after-restore' `
            -Arguments ($composeArguments + @('up', '-d', '--no-deps', '--no-build') + $runningServices)
    }
}

if (!$restored) {
    throw 'Demo database restore did not complete. The application was left stopped for diagnosis.'
}
[pscustomobject]@{
    status = 'RESTORED'
    releaseVersion = [string]$release.releaseVersion
    databases = @($databases | ForEach-Object { [string]$_.name })
    applicationRestarted = !$LeaveApplicationStopped -and $runningServices.Count -gt 0
    volumesRemoved = $false
}
