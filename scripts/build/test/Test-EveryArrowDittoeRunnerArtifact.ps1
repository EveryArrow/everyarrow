# Build subsystem runtime artifact gate.
[CmdletBinding()]
param(
    [Parameter(Mandatory)][string]$ArtifactDirectory,
    [Parameter(Mandatory)][string]$ReleaseVersion,
    [Parameter(Mandatory)][string]$ResultPath
)

$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest

Import-Module (Join-Path $PSScriptRoot '..\lib\EveryArrowDittoeRunnerArtifact.psm1') -Force

$verified = Assert-EveryArrowDittoeRunnerArtifact `
    -Directory $ArtifactDirectory `
    -ReleaseVersion $ReleaseVersion

$result = [ordered]@{
    schemaVersion = 1
    issue = 92
    status = 'SUCCESS'
    operation = 'VALIDATE_DITTOE_RUNNER_ARTIFACT'
    releaseVersion = $verified.releaseVersion
    artifactDirectory = $verified.directory
    artifactPath = $verified.artifactPath
    manifestPath = $verified.manifestPath
    checksumPath = $verified.checksumPath
    sha256 = $verified.sha256
    packageSha256 = $verified.packageSha256
    packageFileCount = $verified.packageFiles.Count
    packageChecksumPath = $verified.packageChecksumPath
    sizeBytes = $verified.sizeBytes
}

$destination = [IO.Path]::GetFullPath($ResultPath)
New-Item -ItemType Directory -Path (Split-Path -Parent $destination) -Force | Out-Null
[IO.File]::WriteAllText($destination, "$(($result | ConvertTo-Json -Depth 10))`n", [Text.UTF8Encoding]::new($false))
Write-Host "[summary] verified canonical DITTOE Runner artifact $($verified.releaseVersion): $($verified.sha256)"
