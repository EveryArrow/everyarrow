# Build subsystem deployment step.
[CmdletBinding()]
param(
    [Parameter(Mandatory)][string]$ArchiveDirectory,
    [Parameter(Mandatory)][string]$InstallRoot,
    [string]$DockerPath = '',
    [string]$ResultPath = '',
    [switch]$ReplaceExisting
)

$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest

$libRoot = Join-Path $PSScriptRoot 'lib'
Import-Module (Join-Path $libRoot 'EveryArrowDockerRepackage.psm1') -Force
Import-Module (Join-Path $libRoot 'EveryArrowDittoeRunnerArtifact.psm1') -Force
Import-Module (Join-Path $libRoot 'EveryArrowBuildOperations.psm1') -Force
$archive = (Resolve-Path -LiteralPath $ArchiveDirectory -ErrorAction Stop).Path
$InstallRoot = Assert-GeneratedInstallRoot -InstallRoot $InstallRoot
$baseComposePath = Join-Path $InstallRoot 'docker-compose.yml'
if (!(Test-Path -LiteralPath $baseComposePath -PathType Leaf)) {
    throw "Generated installation is missing docker-compose.yml: $baseComposePath"
}

function Resolve-ArchiveChild {
    param([Parameter(Mandatory)][string]$RelativePath)
    return Resolve-EveryArrowSafeChildPath -Root $archive -RelativePath $RelativePath
}

$checksumsPath = Join-Path $archive 'checksums.sha256'
$bundlePath = Join-Path $archive 'bundle.json'
$releasePath = Join-Path $archive 'release.json'
foreach ($required in @($checksumsPath, $bundlePath, $releasePath)) {
    if (!(Test-Path -LiteralPath $required -PathType Leaf)) {
        throw "Release archive is missing required file: $required"
    }
}
foreach ($line in Get-Content -LiteralPath $checksumsPath) {
    if ($line -notmatch '^([0-9a-f]{64})  (.+)$') { throw "Invalid release checksum entry: $line" }
    $path = Resolve-ArchiveChild -RelativePath $Matches[2]
    if (!(Test-Path -LiteralPath $path -PathType Leaf)) { throw "Checksummed release file is missing: $($Matches[2])" }
    $actual = (Get-FileHash -LiteralPath $path -Algorithm SHA256).Hash.ToLowerInvariant()
    if ($actual -ne $Matches[1]) { throw "Release checksum mismatch: $($Matches[2])" }
}

$bundle = Get-Content -LiteralPath $bundlePath -Raw | ConvertFrom-Json
$release = Get-Content -LiteralPath $releasePath -Raw | ConvertFrom-Json
if ([int]$bundle.schemaVersion -ne 1 -or [int]$release.schemaVersion -ne 1) { throw 'Release archive has an unsupported manifest contract.' }
if ([string]$release.status -ne 'SUCCESS') { throw "Release manifest is not successful: $([string]$release.status)" }
if ([string]$bundle.releaseVersion -ne [string]$release.releaseVersion) { throw 'Bundle and release manifest versions do not match.' }

$imageArchive = Resolve-ArchiveChild -RelativePath ([string]$bundle.imageArchive)
$composeArchive = Resolve-ArchiveChild -RelativePath ([string]$bundle.composeOverride)
$runnerArchive = Resolve-ArchiveChild -RelativePath 'dittoe-runner'
if (!(Test-Path -LiteralPath $imageArchive -PathType Leaf)) { throw "Release image archive is missing: $imageArchive" }
if (!(Test-Path -LiteralPath $composeArchive -PathType Leaf)) { throw "Release Compose override is missing: $composeArchive" }
if (!(Test-Path -LiteralPath $runnerArchive -PathType Container)) { throw "Canonical runner artifact is missing: $runnerArchive" }
$runnerArtifact = Assert-EveryArrowDittoeRunnerArtifact `
    -ForDistribution `
    -Directory $runnerArchive `
    -ReleaseVersion ([string]$release.releaseVersion)
if ([string]$bundle.runnerArtifact.sha256 -ne [string]$runnerArtifact.sha256 -or
    [string]$release.runnerArtifact.sha256 -ne [string]$runnerArtifact.sha256) {
    throw 'Canonical runner identity differs across the archive manifests.'
}

if ([string]::IsNullOrWhiteSpace($DockerPath)) {
    $dockerCommand = Get-Command docker.exe -ErrorAction SilentlyContinue
    if ($null -eq $dockerCommand) { $dockerCommand = Get-Command docker -ErrorAction Stop }
    $DockerPath = $dockerCommand.Source
}

$releaseId = [string]$release.releaseId
$destinationRoot = Join-Path (Join-Path $InstallRoot 'docker') (Join-Path 'application-releases' $releaseId)
$temporaryRoot = "$destinationRoot.$PID.tmp"
$previousRoot = "$destinationRoot.previous"
if ((Test-Path -LiteralPath $destinationRoot) -and !$ReplaceExisting) {
    throw "Release $($release.releaseVersion) is already installed. Pass -ReplaceExisting for an intentional replacement."
}
foreach ($path in @($temporaryRoot, $previousRoot)) {
    if (Test-Path -LiteralPath $path) { throw "Safe release installation requires the staging path to be absent: $path" }
}

try {
    New-Item -ItemType Directory -Path $temporaryRoot -Force | Out-Null
    $installedCompose = Join-Path $temporaryRoot 'compose.release.yml'
    Copy-Item -LiteralPath $composeArchive -Destination $installedCompose
    $installedRunner = Join-Path $temporaryRoot 'dittoe-runner'
    Copy-Item -LiteralPath $runnerArchive -Destination $installedRunner -Recurse

    $release.composeOverridePath = Join-Path $destinationRoot 'compose.release.yml'
    $release.runnerArtifact.manifestPath = Join-Path (Join-Path $destinationRoot 'dittoe-runner') 'dittoe-runner.manifest.json'
    $release.runnerArtifact.artifactPath = Join-Path (Join-Path $destinationRoot 'dittoe-runner') 'dittoe-runner.jar'
    $release | Add-Member -NotePropertyName installedAt -NotePropertyValue ((Get-Date).ToUniversalTime().ToString('o')) -Force
    $release | Add-Member -NotePropertyName installedFrom -NotePropertyValue $archive -Force
    $installedManifest = Join-Path $temporaryRoot 'release.json'
    [IO.File]::WriteAllText($installedManifest, "$(($release | ConvertTo-Json -Depth 20))`n", [Text.UTF8Encoding]::new($false))

    & $DockerPath compose -p ([string]$release.projectName) -f $baseComposePath -f $installedCompose config --quiet
    if ($LASTEXITCODE -ne 0) { throw 'The archived release is not compatible with the generated installation.' }

    & $DockerPath image load --input $imageArchive
    if ($LASTEXITCODE -ne 0) { throw "Docker image load failed with exit code $LASTEXITCODE." }
    foreach ($image in @($release.images)) {
        $actualId = @(& $DockerPath image inspect --format '{{.Id}}' ([string]$image.tag) 2>$null) | Select-Object -First 1
        if ($LASTEXITCODE -ne 0 -or [string]$actualId -ne [string]$image.id) {
            throw "Installed image identity does not match release manifest for $([string]$image.service)."
        }
    }
    New-Item -ItemType Directory -Path (Split-Path -Parent $destinationRoot) -Force | Out-Null
    if (Test-Path -LiteralPath $destinationRoot) { Move-Item -LiteralPath $destinationRoot -Destination $previousRoot }
    try {
        Move-Item -LiteralPath $temporaryRoot -Destination $destinationRoot
    } catch {
        if (Test-Path -LiteralPath $previousRoot) { Move-Item -LiteralPath $previousRoot -Destination $destinationRoot }
        throw
    }
    if (Test-Path -LiteralPath $previousRoot) { Remove-Item -LiteralPath $previousRoot -Recurse -Force }

    if ([string]::IsNullOrWhiteSpace($ResultPath)) {
        $ResultPath = Join-Path (Join-Path (Join-Path $InstallRoot 'docker') 'deployments') (Join-Path $releaseId 'install-result.json')
    }
    $ResultPath = [IO.Path]::GetFullPath($ResultPath)
    New-Item -ItemType Directory -Path (Split-Path -Parent $ResultPath) -Force | Out-Null
    $result = [ordered]@{
        schemaVersion = 1; issue = 95; status = 'INSTALLED'
        releaseVersion = [string]$release.releaseVersion; releaseId = $releaseId
        projectName = [string]$release.projectName
        manifestPath = Join-Path $destinationRoot 'release.json'
        runnerArtifactSha256 = [string]$release.runnerArtifact.sha256
        images = @($release.images); installedAt = (Get-Date).ToUniversalTime().ToString('o')
    }
    [IO.File]::WriteAllText($ResultPath, "$(($result | ConvertTo-Json -Depth 12))`n", [Text.UTF8Encoding]::new($false))
    Write-Host "[summary] installed EveryArrow release $($release.releaseVersion) without rebuilding"
} finally {
    if (Test-Path -LiteralPath $temporaryRoot) { Remove-Item -LiteralPath $temporaryRoot -Recurse -Force }
}
