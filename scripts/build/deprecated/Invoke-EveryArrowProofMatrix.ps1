<#
.SYNOPSIS
Plans or runs proof-matrix rows from one immutable proof release and one named host profile.
#>
[CmdletBinding()]
param(
    [Parameter(Mandatory)][ValidateSet('Plan', 'Run')][string]$Action,
    [Parameter(Mandatory)][string]$ProofReleasePath,
    [Parameter(Mandatory)][ValidatePattern('^[a-z][a-z0-9-]{1,39}$')][string]$Profile,
    [Parameter(Mandatory)][ValidateSet('DOCKER', 'EC2', 'ALL')][string]$RunnerProvider,
    [string]$ProfileRoot = '', [string]$DockerPath = '',
    [ValidateRange(0, 3600)][int]$HealthTimeoutSeconds = 180,
    [switch]$Headed, [switch]$SkipQaInstall
)

$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest
$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot '..\..\..')).Path
$buildRoot = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$libRoot = Join-Path $buildRoot 'lib'
Import-Module (Join-Path $libRoot 'EveryArrowProofRelease.psm1') -Force
Import-Module (Join-Path $libRoot 'EveryArrowDittoeRunnerArtifact.psm1') -Force
Import-Module (Join-Path $libRoot 'EveryArrowDockerRepackage.psm1') -Force

$proof = Assert-EveryArrowProofReleaseDocument -ProofReleasePath $ProofReleasePath
$profileResult = Resolve-EveryArrowProofMatrixProfile -Name $Profile -ProfileRoot $ProfileRoot
$hostProfile = $profileResult.document
$releaseVersion = [string]$proof.document.release.version
$releaseId = [string]$proof.document.release.id
$installRoot = [string]$hostProfile.installRoot
$archive = Assert-EveryArrowProofReleaseArchive -ProofRelease $proof `
    -ArchiveDirectory ([string]$hostProfile.archiveDirectory) `
    -RunnerArtifactValidator { param($directory, $version) Assert-EveryArrowDittoeRunnerArtifact -Directory $directory -ReleaseVersion $version }
$providers = if ($RunnerProvider -eq 'ALL') { @('DOCKER', 'EC2') } else { @($RunnerProvider) }
$installedReleaseRoot = Join-Path (Join-Path $installRoot 'docker') 'application-releases'
$installedManifestPath = Join-Path (Join-Path $installedReleaseRoot $releaseId) 'release.json'
$installationRequired = !(Test-Path -LiteralPath $installedManifestPath -PathType Leaf)

if ($Action -eq 'Run') {
    $installRoot = Assert-GeneratedInstallRoot -InstallRoot $installRoot
    if ($installationRequired) {
        $installArguments = @{ ArchiveDirectory = $archive.directory; InstallRoot = $installRoot }
        if (![string]::IsNullOrWhiteSpace($DockerPath)) { $installArguments.DockerPath = $DockerPath }
        & (Join-Path $buildRoot 'Install-EveryArrowDockerRelease.ps1') @installArguments
    }
    $installed = Get-Content -LiteralPath $installedManifestPath -Raw | ConvertFrom-Json
    if ([string]$installed.releaseId -ne $releaseId -or
        [string]$installed.runnerArtifact.sha256 -ne [string]$proof.document.runnerArtifact.sha256 -or
        @($installed.images).Count -ne @($proof.document.images).Count) {
        throw 'Installed release identity differs from the selected proof release.'
    }
    foreach ($expectedImage in @($proof.document.images)) {
        $match = @($installed.images | Where-Object { [string]$_.service -eq [string]$expectedImage.service })
        if ($match.Count -ne 1 -or [string]$match[0].id -ne [string]$expectedImage.id -or
            [string]$match[0].tag -ne [string]$expectedImage.tag) {
            throw "Installed image identity differs for $([string]$expectedImage.service)."
        }
    }
    if ($providers -contains 'EC2') {
        $runtimeEnvironmentPath = Join-Path (Join-Path (Join-Path $installRoot 'docker') 'config') 'ea.env'
        $runtimeValues = @{}
        foreach ($line in Get-Content -LiteralPath $runtimeEnvironmentPath) {
            if ($line -match '^\s*(?<name>[A-Z][A-Z0-9_]*)=(?<value>.*)$') {
                $runtimeValues[$Matches.name] = $Matches.value.Trim().Trim('"').Trim("'")
            }
        }
        if ([string]$runtimeValues.SWARM_EC2_AMI_ID -ne [string]$proof.document.runnerAmi.amiId -or
            [string]$runtimeValues.AWS_REGION -ne [string]$proof.document.runnerAmi.region) {
            throw 'Installed EC2 runner AMI or AWS region differs from the selected proof release.'
        }
    }
}

$qaScript = Join-Path $repoRoot 'tools\TypeScript\everyarrow-console-playwright\run-everyarrow-console-qa.ps1'
$lifecycleScript = Join-Path $buildRoot 'Invoke-EveryArrowDockerReleaseLifecycle.ps1'
foreach ($provider in $providers) {
    $rowId = "$([string]$hostProfile.controlPlane)-$provider".ToLowerInvariant().Replace('_', '-')
    $runId = "matrix-$rowId-$([DateTime]::UtcNow.ToString('yyyyMMddTHHmmssfffZ'))"
    $resultPath = Join-Path ([string]$hostProfile.evidenceRoot) "$runId.json"
    $qaArtifacts = Join-Path (Join-Path (Split-Path -Parent $qaScript) 'artifacts') $runId
    $document = [ordered]@{
        schemaVersion = 2; issue = 96
        status = if ($Action -eq 'Plan') { 'PLANNED' } else { 'RUNNING' }
        rowId = $rowId; profile = $Profile; controlPlane = [string]$hostProfile.controlPlane
        runnerProvider = $provider; releaseVersion = $releaseVersion; releaseId = $releaseId
        proofReleaseSha256 = [string]$proof.sha256
        runnerArtifactSha256 = [string]$proof.document.runnerArtifact.sha256
        runnerAmiId = if ($provider -eq 'EC2') { [string]$proof.document.runnerAmi.amiId } else { $null }
        installationRequired = $installationRequired
        readinessEvidence = Join-Path (Join-Path (Join-Path $installRoot 'docker') 'readiness') 'latest.json'
        qaRunId = $runId; qaArtifacts = $qaArtifacts
        startedAt = (Get-Date).ToUniversalTime().ToString('o'); finishedAt = $null; failure = $null
    }
    New-Item -ItemType Directory -Path (Split-Path -Parent $resultPath) -Force | Out-Null
    if ($Action -eq 'Plan') {
        $document.finishedAt = (Get-Date).ToUniversalTime().ToString('o')
        Write-EveryArrowJsonFile -Value $document -Path $resultPath | Out-Null
        Write-Host "[plan] $rowId -> install=$installationRequired, start/readiness, DITTOE $provider, Foundry, $resultPath"
        continue
    }

    try {
        $lifecycleArguments = @{ Action = 'Start'; InstallRoot = $installRoot; ReleaseVersion = $releaseVersion; HealthTimeoutSeconds = $HealthTimeoutSeconds }
        if (![string]::IsNullOrWhiteSpace($DockerPath)) { $lifecycleArguments.DockerPath = $DockerPath }
        & $lifecycleScript @lifecycleArguments

        $environment = @{
            EA_QA_INSTALL_ROOT = $installRoot; EA_QA_ARTIFACT_DIR = $qaArtifacts
            EA_QA_CONSOLE_URL = [string]$hostProfile.endpoints.consoleUrl
            EA_QA_EVENT_MANAGER_URL = [string]$hostProfile.endpoints.eventManagerUrl
            EA_QA_KEYCLOAK_URL = [string]$hostProfile.endpoints.keycloakUrl
        }
        $previous = @{}
        try {
            foreach ($name in $environment.Keys) {
                $previous[$name] = [Environment]::GetEnvironmentVariable($name, 'Process')
                [Environment]::SetEnvironmentVariable($name, $environment[$name], 'Process')
            }
            & $qaScript -Target Docker -Gate DITTOE -RunnerProvider $provider -RunId $runId -Headed:$Headed -SkipInstall:$SkipQaInstall
        } finally {
            foreach ($name in $environment.Keys) { [Environment]::SetEnvironmentVariable($name, $previous[$name], 'Process') }
        }
        $document.status = 'EXECUTION_GATE_PASSED'
    } catch {
        $document.status = 'FAILED'; $document.failure = $_.Exception.Message
        throw
    } finally {
        $document.finishedAt = (Get-Date).ToUniversalTime().ToString('o')
        Write-EveryArrowJsonFile -Value $document -Path $resultPath | Out-Null
        Write-Host "[evidence] $resultPath"
    }
}
