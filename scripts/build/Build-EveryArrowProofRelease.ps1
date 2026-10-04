<#
.SYNOPSIS
Builds one immutable EveryArrow release, publishes its canonical runner AMI,
and writes the proof-release identity consumed by every proof-matrix row.
#>
[CmdletBinding()]
param(
    [Parameter(Mandatory)][ValidatePattern('^\d+\.\d+\.\d+$')][string]$ReleaseVersion,
    [Parameter(Mandatory)][string]$InstallRoot,
    [Parameter(Mandatory)][string]$ArchiveRoot,
    [Parameter(Mandatory)][string]$ArtifactBucket,
    [Parameter(Mandatory)][string]$BaseAmiId,
    [Parameter(Mandatory)][string]$BuilderInstanceProfile,
    [Parameter(Mandatory)][string]$BuilderSecurityGroup,
    [Parameter(Mandatory)][string]$BuilderSubnetId,
    [string]$WorkspaceRoot = '',
    [string]$ProductRoot = '',
    [ValidateSet("everyarrow-public")]
    [string]$Surface = 'everyarrow-public',
    [string]$DockerPath = '',
    [string]$AwsPath = '',
    [string]$AwsProfile = 'default',
    [string]$AwsRegion = 'us-east-1',
    [string]$ArtifactPrefix = 'everyarrow/releases/dittoe-runner',
    [string]$BuilderInstanceType = 't3.small',
    [string]$ProofReleasePath = '',
    [ValidateRange(0, 3600)][int]$HealthTimeoutSeconds = 180,
    [int64]$MaximumImageArchiveBytes = 1200000000,
    [switch]$RunConsoleLint,
    [switch]$DetailedOutput,
    [switch]$NoCompletionTone
)

$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest
$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot '..\..')).Path
$libRoot = Join-Path $PSScriptRoot 'lib'
Import-Module (Join-Path $libRoot 'EveryArrowProofRelease.psm1') -Force
Import-Module (Join-Path $libRoot 'EveryArrowDittoeRunnerArtifact.psm1') -Force

function Send-ProofReleaseCompletionTone {
    param([Parameter(Mandatory)][bool]$Succeeded)
    if ($NoCompletionTone) { return }
    try { [Console]::Beep($(if ($Succeeded) { 880 } else { 440 }), 3000) } catch { }
}

$succeeded = $false
try {
    $ArchiveRoot = [IO.Path]::GetFullPath($ArchiveRoot)
    if ([string]::IsNullOrWhiteSpace($ProofReleasePath)) {
        $ProofReleasePath = Join-Path $ArchiveRoot "$ReleaseVersion.proof-release.json"
    }
    $amiResultPath = Join-Path $repoRoot "target\proof-releases\$($ReleaseVersion.Replace('.', '-'))\runner-ami-result.json"

    $releaseArguments = @{
        InstallRoot = $InstallRoot; ArchiveRoot = $ArchiveRoot; ReleaseVersion = $ReleaseVersion
        Surface = $Surface; RunnerTarget = 'EC2'; HealthTimeoutSeconds = $HealthTimeoutSeconds
        MaximumImageArchiveBytes = $MaximumImageArchiveBytes; NoCompletionTone = $true
    }
    foreach ($entry in @(
        @{ name = 'WorkspaceRoot'; value = $WorkspaceRoot },
        @{ name = 'ProductRoot'; value = $ProductRoot },
        @{ name = 'DockerPath'; value = $DockerPath }
    )) {
        if (![string]::IsNullOrWhiteSpace([string]$entry.value)) { $releaseArguments[$entry.name] = $entry.value }
    }
    if ($RunConsoleLint) { $releaseArguments.RunConsoleLint = $true }
    if ($DetailedOutput) { $releaseArguments.DetailedOutput = $true }
    & (Join-Path $PSScriptRoot 'ea-docker-local-release.ps1') @releaseArguments

    $archive = Join-Path $ArchiveRoot $ReleaseVersion
    $releasePath = Join-Path $archive 'release.json'
    $bundlePath = Join-Path $archive 'bundle.json'
    $release = Get-Content -LiteralPath $releasePath -Raw | ConvertFrom-Json
    $bundle = Get-Content -LiteralPath $bundlePath -Raw | ConvertFrom-Json
    if ([string]$release.status -ne 'SUCCESS' -or [string]$release.releaseVersion -ne $ReleaseVersion -or
        [string]$bundle.releaseVersion -ne $ReleaseVersion) {
        throw 'The Docker release archive did not produce the requested successful release.'
    }
    $runner = Assert-EveryArrowDittoeRunnerArtifact -Directory (Join-Path $archive 'dittoe-runner') -ReleaseVersion $ReleaseVersion
    if ([string]$release.runnerArtifact.sha256 -ne [string]$runner.sha256 -or
        [string]$bundle.runnerArtifact.sha256 -ne [string]$runner.sha256) {
        throw 'The Docker release and canonical runner identities differ.'
    }

    $amiArguments = @{
        ArtifactDirectory = (Join-Path $archive 'dittoe-runner'); ReleaseVersion = $ReleaseVersion
        ArtifactBucket = $ArtifactBucket; BaseAmiId = $BaseAmiId
        BuilderInstanceProfile = $BuilderInstanceProfile; BuilderSecurityGroup = $BuilderSecurityGroup
        BuilderSubnetId = $BuilderSubnetId; ArtifactPrefix = $ArtifactPrefix
        AwsProfile = $AwsProfile; AwsRegion = $AwsRegion; BuilderInstanceType = $BuilderInstanceType
        ResultPath = $amiResultPath; NoCompletionTone = $true
    }
    if (![string]::IsNullOrWhiteSpace($AwsPath)) { $amiArguments.AwsPath = $AwsPath }
    & (Join-Path $PSScriptRoot 'Publish-EveryArrowDittoeRunnerAmi.ps1') @amiArguments
    $ami = Get-Content -LiteralPath $amiResultPath -Raw | ConvertFrom-Json
    if ([string]$ami.status -ne 'SUCCESS' -or [string]$ami.releaseVersion -ne $ReleaseVersion -or
        [string]$ami.artifactSha256 -ne [string]$runner.sha256 -or
        [string]::IsNullOrWhiteSpace([string]$ami.aws.amiId)) {
        throw 'AMI publication did not produce the requested canonical runner identity.'
    }

    $document = [ordered]@{
        schemaVersion = 1; issue = 96; status = 'READY_FOR_MATRIX'
        createdAt = (Get-Date).ToUniversalTime().ToString('o')
        release = [ordered]@{
            version = $ReleaseVersion
            id = [string]$release.releaseId
            surface = $Surface
            runnerTarget = 'EC2'
        }
        images = @($release.images | ForEach-Object {
            [ordered]@{ service = [string]$_.service; tag = [string]$_.tag; id = [string]$_.id }
        })
        runnerArtifact = [ordered]@{ sha256 = [string]$runner.sha256; sizeBytes = [int64]$runner.sizeBytes }
        runnerAmi = [ordered]@{
            amiId = [string]$ami.aws.amiId; region = [string]$ami.aws.region
            name = [string]$ami.aws.amiName; artifactSha256 = [string]$ami.artifactSha256
        }
        repositories = @($release.repositories)
        archive = [ordered]@{
            releaseManifestSha256 = (Get-FileHash -LiteralPath $releasePath -Algorithm SHA256).Hash.ToLowerInvariant()
            bundleManifestSha256 = (Get-FileHash -LiteralPath $bundlePath -Algorithm SHA256).Hash.ToLowerInvariant()
        }
    }
    $published = Publish-EveryArrowProofReleaseDocument -Document $document -ProofReleasePath $ProofReleasePath
    $proof = Assert-EveryArrowProofReleaseDocument -ProofReleasePath $published.path
    $null = Assert-EveryArrowProofReleaseArchive -ProofRelease $proof -ArchiveDirectory $archive `
        -RunnerArtifactValidator { param($directory, $version) Assert-EveryArrowDittoeRunnerArtifact -Directory $directory -ReleaseVersion $version }
    $succeeded = $true
    Write-Host "[summary] proof release $ReleaseVersion is ready for all four matrix rows"
    Write-Host "[proof] $($published.path)"
    Write-Host "[sha256] $($published.sha256)"
} finally {
    Send-ProofReleaseCompletionTone -Succeeded $succeeded
}
