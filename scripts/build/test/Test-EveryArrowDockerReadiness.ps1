<#
.SYNOPSIS
Verifies an already-running EveryArrow Docker release without rebuilding or changing it.

.DESCRIPTION
Use this after release activation or after restarting Docker Desktop. The script verifies
the successful release manifest, resolved Compose contract, exact running image IDs,
Keycloak/Event Manager/Console endpoints, stable application replicas, every DITTOE
Runner queue consumer, and the installer-owned 68-table AdventureWorks data and grants.

The script does not build images, start or stop services, repair data, run cloud transfers,
or display credentials. It writes a machine-readable JSON report and fails on the first
unmet readiness contract. S3 and BigQuery remain covered by the separate cloud preflight.
#>
# Build subsystem runtime readiness gate.
[CmdletBinding()]
param(
    [Parameter(Mandatory)][string]$InstallRoot,
    [string]$DockerPath = '',
    [string]$ReleaseVersion = '',
    [string]$ResultPath = '',
    [ValidateRange(0, 3600)][int]$HealthTimeoutSeconds = 60,
    [ValidateRange(1, 60)][int]$ContainerStabilitySeconds = 10,
    [switch]$RequireCleanDemoTarget,
    [switch]$AllowCandidate
)

$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest

$scriptsRoot = Split-Path -Parent $PSScriptRoot
$libRoot = Join-Path $scriptsRoot 'lib'
Import-Module (Join-Path $libRoot 'EveryArrowDockerRepackage.psm1') -Force
Import-Module (Join-Path $libRoot 'EveryArrowDockerRelease.psm1') -Force
Import-Module (Join-Path $libRoot 'EveryArrowDockerReadiness.psm1') -Force
Import-Module (Join-Path $libRoot 'EveryArrowDockerAdventureWorks.psm1') -Force
Import-Module (Join-Path $libRoot 'EveryArrowDockerDemoTarget.psm1') -Force

$InstallRoot = Assert-GeneratedInstallRoot -InstallRoot $InstallRoot
if ([string]::IsNullOrWhiteSpace($DockerPath)) {
    $dockerCommand = Get-Command docker.exe -ErrorAction SilentlyContinue
    if ($null -eq $dockerCommand) { $dockerCommand = Get-Command docker -ErrorAction Stop }
    $DockerPath = $dockerCommand.Source
}
if ([string]::IsNullOrWhiteSpace($ResultPath)) {
    $ResultPath = Join-Path (Join-Path (Join-Path $InstallRoot 'docker') 'readiness') 'latest.json'
}
$ResultPath = [IO.Path]::GetFullPath($ResultPath)
$composePath = Join-Path $InstallRoot 'docker-compose.yml'
$sharedInfrastructureOverridePath = Join-Path $InstallRoot 'docker\application-releases\shared-infrastructure.compose.yml'
$sharedComposeArguments = @('compose', '-f', $composePath, '-f', $sharedInfrastructureOverridePath)
if (!(Test-Path -LiteralPath $sharedInfrastructureOverridePath -PathType Leaf)) {
    throw "Shared infrastructure Compose override was not found: $sharedInfrastructureOverridePath"
}
$startedAt = (Get-Date).ToUniversalTime()

function Write-ReadinessResult {
    param([Parameter(Mandatory)]$Value)

    $parent = Split-Path -Parent $ResultPath
    if (![string]::IsNullOrWhiteSpace($parent)) {
        New-Item -ItemType Directory -Force -Path $parent | Out-Null
    }
    [IO.File]::WriteAllText(
        $ResultPath,
        "$(($Value | ConvertTo-Json -Depth 12))`n",
        [Text.UTF8Encoding]::new($false)
    )
}

function Invoke-DockerReadinessCommand {
    param(
        [Parameter(Mandatory)][string]$Label,
        [Parameter(Mandatory)][string[]]$Arguments,
        [switch]$RedactArguments
    )

    $displayArguments = if ($RedactArguments) { '<arguments withheld>' } else { $Arguments -join ' ' }
    Write-Host "[$Label] docker $displayArguments"
    Push-Location $InstallRoot
    try {
        $previousErrorActionPreference = $ErrorActionPreference
        try {
            $ErrorActionPreference = 'Continue'
            $output = @(& $DockerPath @Arguments 2>&1)
            $exitCode = $LASTEXITCODE
        } finally {
            $ErrorActionPreference = $previousErrorActionPreference
        }
    } finally {
        Pop-Location
    }
    if ($exitCode -ne 0) {
        $detail = @($output | Select-Object -Last 5 | ForEach-Object { [string]$_ }) -join ' '
        throw "$Label failed with exit code $exitCode. $detail"
    }
    return @($output)
}

function Get-ReleaseManifestForReadiness {
    $releaseRoot = Join-Path (Join-Path $InstallRoot 'docker') 'application-releases'
    $manifests = @()
    foreach ($directory in Get-ChildItem -LiteralPath $releaseRoot -Directory -ErrorAction SilentlyContinue) {
        $path = Join-Path $directory.FullName 'release.json'
        if (!(Test-Path -LiteralPath $path -PathType Leaf)) { continue }
        try {
            $manifest = Get-Content -LiteralPath $path -Raw | ConvertFrom-Json
            $acceptedStatuses = if ($AllowCandidate) { @('ACTIVE', 'SUCCESS') } else { @('SUCCESS') }
            if ([string]$manifest.status -in $acceptedStatuses) {
                $manifests += [pscustomobject]@{ path = $path; manifest = $manifest }
            }
        } catch {
            Write-Warning "Ignoring unreadable release manifest: $path"
        }
    }
    if (![string]::IsNullOrWhiteSpace($ReleaseVersion)) {
        $manifests = @($manifests | Where-Object { [string]$_.manifest.releaseVersion -eq $ReleaseVersion })
    }
    if ($manifests.Count -eq 0) {
        $label = if ([string]::IsNullOrWhiteSpace($ReleaseVersion)) { 'any version' } else { "version $ReleaseVersion" }
        $requiredStatus = if ($AllowCandidate) { 'active candidate or successful' } else { 'successful' }
        throw "No $requiredStatus EveryArrow Docker application release manifest was found for $label."
    }
    return @($manifests | Sort-Object -Property @{ Expression = {
        $timestamp = if (![string]::IsNullOrWhiteSpace([string]$_.manifest.activatedAt)) {
            [string]$_.manifest.activatedAt
        } else {
            [string]$_.manifest.createdAt
        }
        [datetime]::Parse($timestamp)
    }; Descending = $true } | Select-Object -First 1)[0]
}

function Get-AdventureWorksReadiness {
    $seedPackage = Get-EveryArrowAdventureWorksSeedPackage `
        -PackageRoot (Join-Path (Join-Path (Join-Path $InstallRoot 'docker') 'demo') 'adventureworks')
    $environmentPath = Join-Path $InstallRoot '.env'
    $database = Get-DotEnvValue -Path $environmentPath -Name 'EVERYARROW_DEMO_SOURCE_DB'
    $role = Get-DotEnvValue -Path $environmentPath -Name 'EVERYARROW_DB_DEMO_USER'
    $adminUser = Get-DotEnvValue -Path $environmentPath -Name 'POSTGRES_USER'
    if ($database -ne 'everyarrow_demo_source' -or $role -ne 'ea_demo_runtime') {
        throw 'Docker readiness is restricted to the installer-owned AdventureWorks database and runtime role.'
    }
    $queryInvoker = {
        param($Query)
        return @(Invoke-DockerReadinessCommand `
            -Label 'docker:verify-adventureworks-readiness' `
            -Arguments @(
                'compose', 'exec', '-T', 'postgres',
                'psql', '--no-psqlrc', '-X', '-v', 'ON_ERROR_STOP=1',
                '-U', $adminUser, '-d', $database, '-Atc', $Query
            ) `
            -RedactArguments)
    }
    return Assert-EveryArrowAdventureWorksRuntimeReadiness `
        -SeedPackage $seedPackage `
        -Database $database `
        -Role $role `
        -QueryInvoker $queryInvoker
}

function Get-DemoTargetCleanReadiness {
    $environmentPath = Join-Path $InstallRoot '.env'
    $database = Get-DotEnvValue -Path $environmentPath -Name 'EVERYARROW_DEMO_TARGET_DB'
    $role = Get-DotEnvValue -Path $environmentPath -Name 'EVERYARROW_DB_DEMO_USER'
    $adminUser = Get-DotEnvValue -Path $environmentPath -Name 'POSTGRES_USER'
    Assert-EveryArrowDemoTargetBoundary -Database $database -Role $role
    $queryInvoker = {
        param($Query)
        return @(Invoke-DockerReadinessCommand `
            -Label 'docker:verify-clean-demo-target' `
            -Arguments @(
                'compose', 'exec', '-T', 'postgres',
                'psql', '--no-psqlrc', '-X', '-v', 'ON_ERROR_STOP=1',
                '-U', $adminUser, '-d', $database, '-Atc', $Query
            ) `
            -RedactArguments)
    }
    return Assert-EveryArrowDemoTargetCleanReadiness `
        -Database $database -Role $role -QueryInvoker $queryInvoker
}

$manifestEntry = $null
try {
    $manifestEntry = Get-ReleaseManifestForReadiness
    $manifest = $manifestEntry.manifest
    $images = @{}
    foreach ($image in @($manifest.images)) {
        $images[[string]$image.service] = [string]$image.tag
    }
    $descriptor = [pscustomobject]@{
        services = @($manifest.services)
        images = $images
    }
    $composeArguments = @(
        'compose', '-p', [string]$manifest.projectName,
        '-f', $composePath,
        '-f', [string]$manifest.composeOverridePath
    )
    Invoke-DockerReadinessCommand -Label 'docker:validate-release-compose' -Arguments ($composeArguments + @('config', '--quiet')) | Out-Null
    $configurationJson = @(Invoke-DockerReadinessCommand `
        -Label 'docker:read-release-compose' `
        -Arguments ($composeArguments + @('config', '--format', 'json')))
    $composeConfiguration = ($configurationJson -join "`n") | ConvertFrom-Json
    $expectedReplicas = Assert-EveryArrowApplicationComposeStartupContract `
        -Descriptor $descriptor `
        -ComposeConfiguration $composeConfiguration

    Invoke-DockerReadinessCommand `
        -Label 'docker:verify-keycloak-database-readiness' `
        -Arguments ($sharedComposeArguments + @(
            'exec', '-T', 'keycloak-postgres',
            'pg_isready', '-U', 'keycloak', '-d', 'keycloak'
        )) | Out-Null
    $keycloak = Wait-EveryArrowHttpEndpoint `
        -Uri (Get-EveryArrowKeycloakOpenIdConfigurationUri -InstallRoot $InstallRoot) `
        -Label 'Keycloak OpenID configuration' `
        -TimeoutSeconds $HealthTimeoutSeconds
    $eventManager = Wait-EveryArrowEventManagerHealth `
        -Uri (Get-EveryArrowEventManagerHealthUri -InstallRoot $InstallRoot) `
        -TimeoutSeconds $HealthTimeoutSeconds
    $consolePort = Get-DotEnvValue -Path (Join-Path $InstallRoot '.env') -Name 'CONSOLE_PORT'
    $console = Wait-EveryArrowHttpEndpoint `
        -Uri "http://127.0.0.1:$consolePort/" `
        -Label 'Console' `
        -TimeoutSeconds $HealthTimeoutSeconds

    $commandInvoker = {
        param($Label, $Arguments)
        return @(Invoke-DockerReadinessCommand -Label $Label -Arguments @($Arguments))
    }
    $initialStates = @(Get-EveryArrowComposeContainerStates `
        -ComposeArguments $composeArguments `
        -Services @($manifest.services) `
        -CommandInvoker $commandInvoker `
        -Label 'docker:verify-release-services-initial')
    Assert-EveryArrowStableContainerSet `
        -ExpectedReplicaCounts $expectedReplicas `
        -ContainerStates $initialStates `
        -AllowExistingRestarts | Out-Null
    Start-Sleep -Seconds $ContainerStabilitySeconds
    $stableStates = @(Get-EveryArrowComposeContainerStates `
        -ComposeArguments $composeArguments `
        -Services @($manifest.services) `
        -CommandInvoker $commandInvoker `
        -Label 'docker:verify-release-services-stable')
    $stableReplicas = @(Assert-EveryArrowStableContainerSet `
        -ExpectedReplicaCounts $expectedReplicas `
        -ContainerStates $stableStates `
        -AllowExistingRestarts)
    $restartObservation = Assert-EveryArrowContainerRestartCountsUnchanged `
        -InitialStates $initialStates `
        -StableStates $stableStates
    $imageIdentity = @(Assert-EveryArrowReleaseImageIdentity `
        -ManifestImages @($manifest.images) `
        -ContainerStates $stableStates)
    $runnerReadiness = if (@($manifest.services) -contains 'dittoe-runner') {
        @(Assert-EveryArrowDittoeRunnerQueueReadiness `
            -ContainerStates $stableStates `
            -CommandInvoker $commandInvoker)
    } else { @() }
    $adventureWorks = Get-AdventureWorksReadiness
    $demoTarget = if ($RequireCleanDemoTarget) {
        Get-DemoTargetCleanReadiness
    } else {
        [pscustomobject]@{ required = $false; status = 'NOT_CHECKED' }
    }

    $result = [ordered]@{
        schemaVersion = 1
        issue = 69
        status = 'READY'
        startedAt = $startedAt.ToString('o')
        finishedAt = (Get-Date).ToUniversalTime().ToString('o')
        release = [ordered]@{
            version = [string]$manifest.releaseVersion
            id = [string]$manifest.releaseId
            projectName = [string]$manifest.projectName
            manifestPath = [string]$manifestEntry.path
        }
        endpoints = [ordered]@{
            keycloak = $keycloak
            eventManager = $eventManager
            console = $console
        }
        containers = [ordered]@{
            stableReplicas = @($stableReplicas)
            restartObservation = $restartObservation
            imageIdentity = @($imageIdentity)
            dittoeRunners = @($runnerReadiness)
            stabilitySeconds = $ContainerStabilitySeconds
        }
        adventureWorks = $adventureWorks
        demoTarget = $demoTarget
        cloudPreflight = 'NOT_RUN'
        functionalExecutionCanary = 'NOT_AVAILABLE_UNTIL_RUNTIME_HEALTH_CONTRACT'
        mutationsPerformed = $false
    }
    Write-ReadinessResult -Value $result
    Write-Host "EveryArrow Docker release $([string]$manifest.releaseVersion) is ready."
    Write-Host "Report: $ResultPath"
    [pscustomobject]$result
} catch {
    $failure = $_.Exception.Message
    $failedResult = [ordered]@{
        schemaVersion = 1
        issue = 69
        status = 'FAILED'
        startedAt = $startedAt.ToString('o')
        finishedAt = (Get-Date).ToUniversalTime().ToString('o')
        releaseVersion = if ($null -eq $manifestEntry) { $ReleaseVersion } else { [string]$manifestEntry.manifest.releaseVersion }
        failure = $failure
        mutationsPerformed = $false
    }
    Write-ReadinessResult -Value $failedResult
    throw
}
