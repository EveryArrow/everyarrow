[CmdletBinding()]
param(
    [Parameter(Mandatory)][string]$InstallRoot,
    [string]$DockerPath = "",
    [ValidateRange(1, 20)][int]$RetentionCount = 2,
    [string]$ResultPath = ""
)

$ErrorActionPreference = "Stop"
Set-StrictMode -Version Latest

$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot '..\..')).Path
Import-Module (Join-Path $PSScriptRoot "lib\EveryArrowDockerRepackage.psm1") -Force
Import-Module (Join-Path $PSScriptRoot "lib\EveryArrowDockerRelease.psm1") -Force

$InstallRoot = Assert-GeneratedInstallRoot -InstallRoot $InstallRoot
if ([string]::IsNullOrWhiteSpace($DockerPath)) { $DockerPath = (Get-Command docker.exe -ErrorAction Stop).Source }
$releaseRoot = Join-Path $InstallRoot "docker\application-releases"
$composePath = Join-Path $InstallRoot "docker-compose.yml"
$successful = @()
foreach ($directory in Get-ChildItem -LiteralPath $releaseRoot -Directory -ErrorAction SilentlyContinue) {
    $manifestPath = Join-Path $directory.FullName "release.json"
    if (!(Test-Path -LiteralPath $manifestPath -PathType Leaf)) { continue }
    $manifest = Get-Content -LiteralPath $manifestPath -Raw | ConvertFrom-Json
    if ([string]$manifest.status -eq "SUCCESS") { $successful += $manifest }
}
$candidates = @(Get-EveryArrowApplicationReleaseRetentionCandidates -SuccessfulReleases $successful -RetentionCount $RetentionCount)
$removed = @()
$failures = @()
foreach ($release in $candidates) {
    try {
        $composeArguments = @(
            "compose", "-p", [string]$release.projectName,
            "-f", $composePath,
            "-f", [string]$release.composeOverridePath,
            "down", "--remove-orphans"
        )
        & $DockerPath @composeArguments
        if ($LASTEXITCODE -ne 0) { throw "Compose cleanup failed with exit code $LASTEXITCODE." }
        foreach ($image in @($release.images)) {
            & $DockerPath image rm ([string]$image.tag)
            if ($LASTEXITCODE -ne 0) { throw "Image cleanup failed for $([string]$image.tag) with exit code $LASTEXITCODE." }
        }
        $directory = Split-Path -Parent ([string]$release.composeOverridePath)
        Assert-PathWithinRoot -Root $releaseRoot -Path $directory | Out-Null
        Remove-Item -LiteralPath $directory -Recurse -Force
        $removed += [string]$release.releaseId
    } catch {
        $failures += [ordered]@{ releaseId = [string]$release.releaseId; failure = $_.Exception.Message }
    }
}
$result = [ordered]@{
    schemaVersion = 1
    status = if ($failures.Count -eq 0) { "SUCCESS" } else { "FAILED" }
    retentionCount = $RetentionCount
    removedReleaseIds = $removed
    failures = $failures
}
if (![string]::IsNullOrWhiteSpace($ResultPath)) {
    New-Item -ItemType Directory -Force -Path (Split-Path -Parent $ResultPath) | Out-Null
    [IO.File]::WriteAllText($ResultPath, "$(($result | ConvertTo-Json -Depth 10))`n", [Text.UTF8Encoding]::new($false))
}
if ($failures.Count -gt 0) {
    throw "Release retention failed for $($failures.Count) release(s). Result: $ResultPath"
}
$result | ConvertTo-Json -Compress
