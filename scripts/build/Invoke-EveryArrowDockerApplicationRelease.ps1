[CmdletBinding()]
param(
    [Parameter(Mandatory)][string]$InstallRoot,
    [string]$DockerPath = "",
    [string]$ReleaseVersion = "",
    [string]$BaselineVersion = "0.6.0",
    [string]$SourceProvenancePath = "",
    [string]$RunnerArtifactDirectory = "",
    [string]$ResultPath = "",
    [ValidateSet('DOCKER', 'EC2')][string]$RunnerTarget = 'DOCKER',
    [ValidateRange(0, 3600)][int]$HealthTimeoutSeconds = 180,
    [ValidateRange(1, 60)][int]$ContainerStabilitySeconds = 10,
    [switch]$ResumeCandidate,
    [switch]$ReplaceSuccessfulRelease,
    [switch]$ActivateOnly
)

$ErrorActionPreference = "Stop"
Set-StrictMode -Version Latest

$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot '..\..')).Path
Import-Module (Join-Path $PSScriptRoot "lib\EveryArrowDockerRepackage.psm1") -Force
Import-Module (Join-Path $PSScriptRoot "lib\EveryArrowDockerRelease.psm1") -Force
Import-Module (Join-Path $PSScriptRoot "lib\EveryArrowDockerReadiness.psm1") -Force
Import-Module (Join-Path $PSScriptRoot "lib\EveryArrowDockerAdventureWorks.psm1") -Force
Import-Module (Join-Path $PSScriptRoot "lib\EveryArrowDittoeRunnerArtifact.psm1") -Force
Import-Module (Join-Path $PSScriptRoot "lib\EveryArrowBuildOperations.psm1") -Force
Import-Module (Join-Path $PSScriptRoot "lib\EveryArrowProcessLifecycle.psm1") -Force

$InstallRoot = Assert-GeneratedInstallRoot -InstallRoot $InstallRoot
if ([string]::IsNullOrWhiteSpace($DockerPath)) {
    $DockerPath = (Get-Command docker.exe -ErrorAction Stop).Source
}
$composePath = Join-Path $InstallRoot "docker-compose.yml"
$releaseRoot = Join-Path $InstallRoot "docker\application-releases"
Assert-PathWithinRoot -Root $InstallRoot -Path $releaseRoot | Out-Null
New-Item -ItemType Directory -Force -Path $releaseRoot | Out-Null

function Invoke-DockerCommand {
    param(
        [Parameter(Mandatory)][string]$Label,
        [Parameter(Mandatory)][string[]]$Arguments,
        [switch]$CaptureOutput,
        [string]$LogPath = "",
        [switch]$IgnoreFailure,
        [switch]$RedactArguments
    )

    return @(Invoke-EveryArrowDockerCommand -DockerPath $DockerPath -WorkingDirectory $InstallRoot `
        -Label $Label -Arguments $Arguments -CaptureOutput:$CaptureOutput -LogPath $LogPath `
        -IgnoreFailure:$IgnoreFailure -RedactArguments:$RedactArguments)
}

function Get-ReleaseComposeArguments {
    param($Manifest)

    return @(
        "compose", "-p", [string]$Manifest.projectName,
        "-f", $composePath,
        "-f", [string]$Manifest.composeOverridePath
    )
}

function Get-SuccessfulReleaseManifests {
    $manifests = @()
    foreach ($directory in Get-ChildItem -LiteralPath $releaseRoot -Directory -ErrorAction SilentlyContinue) {
        $manifestPath = Join-Path $directory.FullName "release.json"
        if (!(Test-Path -LiteralPath $manifestPath -PathType Leaf)) { continue }
        try {
            $manifest = Get-Content -LiteralPath $manifestPath -Raw | ConvertFrom-Json
            if ([string]$manifest.status -eq "SUCCESS") {
                $manifests += $manifest
            }
        } catch {
            Write-Warning "Ignoring unreadable application release manifest: $manifestPath"
        }
    }
    return @($manifests)
}

function Write-JsonFile {
    param([Parameter(Mandatory)]$Value, [Parameter(Mandatory)][string]$Path)

    Write-EveryArrowBuildJsonFile -Value $Value -Path $Path -Depth 12 | Out-Null
}

function Get-AdventureWorksDockerReadiness {
    $seedPackage = Get-EveryArrowAdventureWorksSeedPackage `
        -PackageRoot (Join-Path $InstallRoot 'docker\demo\adventureworks')
    $environmentPath = Join-Path $InstallRoot '.env'
    $database = Get-DotEnvValue -Path $environmentPath -Name 'EVERYARROW_DEMO_SOURCE_DB'
    $role = Get-DotEnvValue -Path $environmentPath -Name 'EVERYARROW_DB_DEMO_USER'
    $adminUser = Get-DotEnvValue -Path $environmentPath -Name 'POSTGRES_USER'
    if ($database -ne 'everyarrow_demo_source' -or $role -ne 'ea_demo_runtime') {
        throw 'Docker readiness is restricted to the installer-owned AdventureWorks database and runtime role.'
    }
    $queryInvoker = {
        param($Query)
        return @(Invoke-DockerCommand `
            -Label 'docker:verify-adventureworks-readiness' `
            -Arguments @(
                'compose', 'exec', '-T', 'postgres',
                'psql', '--no-psqlrc', '-X', '-v', 'ON_ERROR_STOP=1',
                '-U', $adminUser, '-d', $database, '-Atc', $Query
            ) `
            -CaptureOutput `
            -RedactArguments)
    }
    return Assert-EveryArrowAdventureWorksRuntimeReadiness `
        -SeedPackage $seedPackage `
        -Database $database `
        -Role $role `
        -QueryInvoker $queryInvoker
}

function Restore-ReleaseImageTags {
    param([Parameter(Mandatory)]$Manifest)

    foreach ($image in @($Manifest.images)) {
        $service = [string]$image.service
        $tag = [string]$image.tag
        $imageId = [string]$image.id
        if ([string]::IsNullOrWhiteSpace($tag) -or [string]::IsNullOrWhiteSpace($imageId)) {
            throw "Release '$($Manifest.releaseId)' cannot be restored because service '$service' is missing its immutable image tag or ID."
        }
        $rollbackTag = Get-EveryArrowRollbackImageTag -ReleaseId ([string]$Manifest.releaseId) -Service $service
        $rollbackInspection = Invoke-EveryArrowDockerCommand `
            -DockerPath $DockerPath -WorkingDirectory $InstallRoot `
            -Label "docker:verify-rollback-image-$service" `
            -Arguments @('image', 'inspect', '--format', '{{.Id}}', $rollbackTag) `
            -CaptureOutput -PassThruResult -IgnoreFailure
        $restoreSource = if ($rollbackInspection.succeeded) { $rollbackTag } else { $imageId }
        Invoke-DockerCommand `
            -Label "docker:restore-rollback-image-tag-$service" `
            -Arguments @('image', 'tag', $restoreSource, $tag)
    }
}

function Stop-Release {
    param([Parameter(Mandatory)]$Manifest)

    $arguments = @(Get-ReleaseComposeArguments -Manifest $Manifest) + @("stop") + @($Manifest.services)
    Invoke-DockerCommand -Label "docker:stop-release-$($Manifest.releaseId)" -Arguments $arguments
}

function Start-Release {
    param(
        [Parameter(Mandatory)]$Manifest,
        [string[]]$Services = @($Manifest.services)
    )

    $arguments = @(Get-ReleaseComposeArguments -Manifest $Manifest) + @("up", "-d", "--no-deps", "--no-build") + @($Services)
    Invoke-DockerCommand -Label "docker:start-release-$($Manifest.releaseId)" -Arguments $arguments
}

function Get-EveryArrowUriPort {
    param([AllowNull()][string]$Value)

    if ([string]::IsNullOrWhiteSpace($Value)) { return $null }
    try { return ([Uri]$Value).Port } catch { return $null }
}

function Stop-ConflictingTrackedHostEnvironments {
    param([Parameter(Mandatory)][AllowEmptyCollection()][int[]]$Ports)

    if ($Ports.Count -eq 0) { return @() }
    $stateRoot = Join-Path $repoRoot 'target\ea-start-environment'
    if (!(Test-Path -LiteralPath $stateRoot -PathType Container)) { return @() }

    $stopped = [Collections.Generic.List[object]]::new()
    foreach ($stateFile in Get-ChildItem -LiteralPath $stateRoot -Filter 'active-*.json' -File -ErrorAction SilentlyContinue) {
        try {
            $state = Get-Content -LiteralPath $stateFile.FullName -Raw | ConvertFrom-Json
        } catch {
            Write-Warning "Ignoring unreadable tracked host environment: $($stateFile.FullName)"
            continue
        }
        if ([string]$state.status -ne 'RUNNING') { continue }
        $statePorts = [Collections.Generic.List[int]]::new()
        foreach ($serviceName in @('eventManager', 'console')) {
            $serviceProperty = $state.PSObject.Properties[$serviceName]
            if ($null -eq $serviceProperty -or $null -eq $serviceProperty.Value) { continue }
            $urlProperty = $serviceProperty.Value.PSObject.Properties['url']
            if ($null -eq $urlProperty) { continue }
            $servicePort = Get-EveryArrowUriPort -Value ([string]$urlProperty.Value)
            if ($null -ne $servicePort) { $statePorts.Add([int]$servicePort) }
        }
        $conflicts = @($statePorts | Where-Object { $_ -in $Ports })
        if ($conflicts.Count -eq 0) { continue }

        Write-Host "Stopping tracked host environment '$([string]$state.type)' before Docker takes port(s) $($conflicts -join ', ')."
        $result = Stop-EveryArrowTrackedEnvironment `
            -Type ([string]$state.type) `
            -StatePath $stateFile.FullName
        $stopped.Add($result)
    }
    return @($stopped)
}

function Wait-EveryArrowApplicationPortsAvailable {
    param(
        [Parameter(Mandatory)][AllowEmptyCollection()][int[]]$Ports,
        [ValidateRange(1, 60)][int]$TimeoutSeconds = 15
    )

    if ($Ports.Count -eq 0) { return }
    $deadline = (Get-Date).AddSeconds($TimeoutSeconds)
    do {
        $listeningPorts = @(
            [Net.NetworkInformation.IPGlobalProperties]::GetIPGlobalProperties().GetActiveTcpListeners() |
                Where-Object { $_.Port -in $Ports } |
                Select-Object -ExpandProperty Port -Unique
        )
        if ($listeningPorts.Count -eq 0) { return }
        Start-Sleep -Milliseconds 250
    } while ((Get-Date) -lt $deadline)

    throw "Application port(s) remained in use after shutdown: $($listeningPorts -join ', ')."
}

$startedAt = (Get-Date).ToUniversalTime()
$candidateManifest = $null
$descriptor = $null
$releaseId = ""
$previousRunningReleases = @()
$replacedSuccessfulManifest = $null
$legacyApplicationExisted = $false
$legacyWasRunning = $false
$health = $null
$failureDiagnosticsPath = $null
$failedCandidateManifestPath = $null
$previousSuccessfulManifestPath = $null
$candidateStarted = $false
$applicationPorts = @()

try {
    $configurationJson = Invoke-DockerCommand -Label "docker:read-compose" -Arguments @("compose", "config", "--format", "json") -CaptureOutput
    $composeConfiguration = ($configurationJson -join "`n") | ConvertFrom-Json
    $availableServices = @($composeConfiguration.services.PSObject.Properties.Name)
    $sourceManifestPath = if ([string]::IsNullOrWhiteSpace($SourceProvenancePath)) {
        Join-Path $InstallRoot "docker\local-artifact-manifest.json"
    } else {
        [IO.Path]::GetFullPath($SourceProvenancePath)
    }
    if (!(Test-Path -LiteralPath $sourceManifestPath -PathType Leaf)) {
        throw "Local artifact manifest was not found: $sourceManifestPath"
    }
    $sourceManifest = Get-Content -LiteralPath $sourceManifestPath -Raw | ConvertFrom-Json
    $trustProfileProperty = $sourceManifest.sourceBuild.PSObject.Properties['trustProfile']
    if (($null -ne $trustProfileProperty -and [string]$trustProfileProperty.Value -ne 'Production') -or
        (Test-Path -LiteralPath (Join-Path $InstallRoot '.everyarrow-development-build'))) {
        throw 'Development build artifacts cannot enter the production activation/release controller.'
    }
    $productRepository = @($sourceManifest.repositories | Where-Object { [string]$_.name -eq "everyarrow" } | Select-Object -First 1)
    if ($productRepository.Count -eq 0 -or [string]::IsNullOrWhiteSpace([string]$productRepository[0].sha)) {
        throw "The local artifact manifest does not identify the canonical product source SHA."
    }
    if ([string]::IsNullOrWhiteSpace($ReleaseVersion)) {
        $ReleaseVersion = Get-EveryArrowNextApplicationReleaseVersion `
            -SuccessfulReleases @(Get-SuccessfulReleaseManifests) `
            -BaselineVersion $BaselineVersion
    }
    $descriptor = Get-EveryArrowApplicationReleaseDescriptor -ReleaseVersion $ReleaseVersion `
        -AvailableServices $availableServices -IncludeDockerRunner ($RunnerTarget -eq 'DOCKER')
    $releaseId = [string]$descriptor.releaseId
    $releaseDirectory = Join-Path $releaseRoot $releaseId
    $previousSuccessfulManifestPath = Join-Path $releaseDirectory 'previous-success.json'
    Assert-PathWithinRoot -Root $releaseRoot -Path $releaseDirectory | Out-Null
    if (Test-Path -LiteralPath $releaseDirectory) {
        $existingManifestPath = Join-Path $releaseDirectory "release.json"
        if ((!$ResumeCandidate -and !$ReplaceSuccessfulRelease) -or
            !(Test-Path -LiteralPath $existingManifestPath -PathType Leaf)) {
            throw "Application release already exists: $ReleaseVersion"
        }
        $existingManifest = Get-Content -LiteralPath $existingManifestPath -Raw | ConvertFrom-Json
        if ([string]$existingManifest.status -eq "SUCCESS" -and $ReplaceSuccessfulRelease) {
            $replacedSuccessfulManifest = $existingManifest
            Write-JsonFile -Value $replacedSuccessfulManifest -Path $previousSuccessfulManifestPath
            Write-Host "Replacing successful application release $ReleaseVersion with rebuilt versioned images."
        } elseif ([string]$existingManifest.status -notin @("FAILED", "CANDIDATE", "ACTIVE")) {
            throw "Application release $ReleaseVersion cannot be resumed from status '$([string]$existingManifest.status)'."
        } else {
            if (Test-Path -LiteralPath $previousSuccessfulManifestPath -PathType Leaf) {
                $preservedManifest = Get-Content -LiteralPath $previousSuccessfulManifestPath -Raw | ConvertFrom-Json
                if ([string]$preservedManifest.status -ne 'SUCCESS' -or
                    [string]$preservedManifest.releaseId -ne $releaseId) {
                    throw "Preserved successful release manifest is invalid: $previousSuccessfulManifestPath"
                }
                $replacedSuccessfulManifest = $preservedManifest
            }
            Write-Host "Resuming application candidate $ReleaseVersion with the existing versioned images."
        }
    } else {
        New-Item -ItemType Directory -Force -Path $releaseDirectory | Out-Null
    }
    $overridePath = Join-Path $releaseDirectory "compose.release.yml"
    $manifestPath = Join-Path $releaseDirectory "release.json"
    $releaseRunnerArtifact = Assert-EveryArrowDittoeRunnerArtifact `
        -ForDistribution `
        -Directory $RunnerArtifactDirectory `
        -ReleaseVersion ([string]$descriptor.releaseVersion)

    $baseDefaultNetwork = [string]$composeConfiguration.networks.default.name
    $baseBrokerNetwork = [string]$composeConfiguration.networks.'broker-internal'.name
    $runnerShutdownAllowanceSeconds = 380
    if (@($descriptor.services) -contains 'dittoe-runner') {
        $runnerConfigPath = Join-Path $InstallRoot 'docker\runner\dittoe-runner.json'
        if (!(Test-Path -LiteralPath $runnerConfigPath -PathType Leaf)) {
            throw "DITTOE Runner configuration is missing: $runnerConfigPath"
        }
        $runnerConfig = Get-Content -LiteralPath $runnerConfigPath -Raw | ConvertFrom-Json
        $runnerShutdownAllowanceSeconds = Get-EveryArrowDittoeRunnerShutdownAllowanceSeconds -Config $runnerConfig
    }
    $override = New-EveryArrowApplicationReleaseComposeOverride `
        -Descriptor $descriptor `
        -BaseDefaultNetwork $baseDefaultNetwork `
        -BaseBrokerNetwork $baseBrokerNetwork `
        -BaseIdentityNetwork ([string]$composeConfiguration.networks.'identity-internal'.name) `
        -BasePostgresVolume ([string]$composeConfiguration.volumes.'postgres-data'.name) `
        -BaseKeycloakPostgresVolume ([string]$composeConfiguration.volumes.'keycloak-postgres-data'.name) `
        -BaseArtemisVolume ([string]$composeConfiguration.volumes.'artemis-data'.name) `
        -BaseEventManagerIdentityVolume ([string]$composeConfiguration.volumes.'event-manager-identity'.name) `
        -BaseRunnerIdentityVolume ([string]$composeConfiguration.volumes.'dittoe-runner-identity'.name) `
        -RunnerArtifactSha256 ([string]$releaseRunnerArtifact.sha256) `
        -RunnerShutdownAllowanceSeconds $runnerShutdownAllowanceSeconds
    [IO.File]::WriteAllText($overridePath, $override, [Text.UTF8Encoding]::new($false))

    $candidateManifest = [ordered]@{
        schemaVersion = 1
        issue = 46
        releaseId = $releaseId
        releaseVersion = [string]$descriptor.releaseVersion
        runnerTarget = $RunnerTarget
        status = "CANDIDATE"
        createdAt = $startedAt.ToString("o")
        activatedAt = $null
        projectName = $descriptor.projectName
        composeOverridePath = $overridePath
        services = @($descriptor.services)
        images = @($descriptor.services | ForEach-Object {
            [ordered]@{ service = $_; tag = [string]$descriptor.images[$_]; id = $null }
        })
        repositories = @($sourceManifest.repositories)
        runnerArtifact = [ordered]@{
            manifestPath = $releaseRunnerArtifact.manifestPath
            artifactPath = $releaseRunnerArtifact.artifactPath
            sha256 = $releaseRunnerArtifact.sha256
            sizeBytes = $releaseRunnerArtifact.sizeBytes
            ec2PublicationStatus = 'NOT_PUBLISHED'
        }
        health = $null
        failure = ""
    }
    Write-JsonFile -Value $candidateManifest -Path $manifestPath

    foreach ($image in @($candidateManifest.images)) {
        $imageId = @(Invoke-DockerCommand `
            -Label "docker:inspect-candidate-image-$($image.service)" `
            -Arguments @('image', 'inspect', '--format', '{{.Id}}', [string]$image.tag) `
            -CaptureOutput | Select-Object -First 1)
        if ($imageId.Count -ne 1 -or [string]$imageId[0] -notmatch '^sha256:') {
            throw "Required release image has not been built: $([string]$image.tag)"
        }
        $image.id = [string]$imageId[0]
    }
    Write-JsonFile -Value $candidateManifest -Path $manifestPath
    $candidateComposeArguments = @(Get-ReleaseComposeArguments -Manifest $candidateManifest)
    $readinessDockerInvoker = {
        param($Label, $Arguments)
        return @(Invoke-DockerCommand -Label $Label -Arguments @($Arguments) -CaptureOutput)
    }
    Invoke-DockerCommand -Label "docker:validate-release-compose" -Arguments ($candidateComposeArguments + @("config", "--quiet"))
    $candidateConfigurationJson = @(Invoke-DockerCommand `
        -Label 'docker:read-release-compose' `
        -Arguments ($candidateComposeArguments + @('config', '--format', 'json')) `
        -CaptureOutput)
    $candidateComposeConfiguration = ($candidateConfigurationJson -join "`n") | ConvertFrom-Json
    $expectedApplicationReplicas = Assert-EveryArrowApplicationComposeStartupContract `
        -Descriptor $descriptor `
        -ComposeConfiguration $candidateComposeConfiguration

    $environmentPath = Join-Path $InstallRoot '.env'
    $applicationPorts = @([int](Get-DotEnvValue -Path $environmentPath -Name 'EVENT_MANAGER_PORT'))
    if (@($descriptor.services) -contains 'console-ui') {
        $applicationPorts += [int](Get-DotEnvValue -Path $environmentPath -Name 'CONSOLE_PORT')
    }
    $applicationPorts = @($applicationPorts | Sort-Object -Unique)
    Stop-ConflictingTrackedHostEnvironments -Ports $applicationPorts | Out-Null

    $infrastructureServices = @(Get-EveryArrowRestartableInfrastructureServices -AvailableServices $availableServices)
    if ($infrastructureServices.Count -gt 0) {
        $infrastructureOverridePath = Join-Path $releaseRoot "shared-infrastructure.compose.yml"
        [IO.File]::WriteAllText(
            $infrastructureOverridePath,
            (New-EveryArrowSharedInfrastructureComposeOverride -AvailableServices $availableServices),
            [Text.UTF8Encoding]::new($false)
        )
        Invoke-DockerCommand `
            -Label "docker:start-shared-infrastructure" `
            -Arguments (@("compose", "-f", $composePath, "-f", $infrastructureOverridePath, "up", "-d", "--no-build") + $infrastructureServices)
    }

    $keycloakHealth = Wait-EveryArrowHttpEndpoint `
        -Uri (Get-EveryArrowKeycloakOpenIdConfigurationUri -InstallRoot $InstallRoot) `
        -Label "Keycloak OpenID configuration" `
        -TimeoutSeconds $HealthTimeoutSeconds

    $runningContainerIds = @(Invoke-DockerCommand `
        -Label "docker:list-running-releases" `
        -Arguments @("ps", "-q", "--filter", "label=com.everyarrow.local-release=true") `
        -CaptureOutput | ForEach-Object { ([string]$_).Trim() } | Where-Object { $_ })
    $runningIds = @($runningContainerIds | ForEach-Object {
        $labelsJson = @(Invoke-DockerCommand `
            -Label "docker:inspect-running-release" `
            -Arguments @("inspect", "--format", "{{json .Config.Labels}}", $_) `
            -CaptureOutput | Select-Object -First 1)
        if ($labelsJson.Count -gt 0) {
            $labels = ([string]$labelsJson[0]) | ConvertFrom-Json
            [string]$labels.'com.everyarrow.release-id'
        }
    } | Where-Object { $_ } | Sort-Object -Unique)
    $successfulReleases = @(Get-SuccessfulReleaseManifests)
    foreach ($runningId in $runningIds) {
        $runningRelease = Resolve-EveryArrowRunningRelease `
            -RunningReleaseId $runningId `
            -SuccessfulReleases $successfulReleases `
            -CandidateManifest $candidateManifest `
            -ReplacedSuccessfulManifest $replacedSuccessfulManifest `
            -ResumeCandidate:$ResumeCandidate
        if ([string]$runningRelease.disposition -eq 'RESUMED_CANDIDATE') {
            Write-Host "Stopping the previously failed application candidate before retrying release $runningId."
            Stop-Release -Manifest $runningRelease.manifest
            continue
        }
        $previousRunningReleases += $runningRelease.manifest
        Stop-Release -Manifest $runningRelease.manifest
    }

    $legacyApplicationServices = @(Invoke-DockerCommand `
        -Label "docker:list-legacy-application-containers" `
        -Arguments @("compose", "ps", "-a", "--services") `
        -CaptureOutput | Where-Object { $_ -in @($descriptor.services) })
    $legacyApplicationExisted = $legacyApplicationServices.Count -gt 0
    $legacyRunningServices = @(Invoke-DockerCommand `
        -Label "docker:list-legacy-application-services" `
        -Arguments @("compose", "ps", "--status", "running", "--services") `
        -CaptureOutput | Where-Object { $_ -in @($descriptor.services) })
    $legacyWasRunning = $legacyRunningServices.Count -gt 0
    if ($legacyApplicationExisted) {
        Invoke-DockerCommand -Label "docker:stop-legacy-application" -Arguments (@("compose", "stop") + @($descriptor.services))
    }

    Wait-EveryArrowApplicationPortsAvailable -Ports $applicationPorts
    if ($availableServices -notcontains 'installation-identity-permissions') {
        throw 'Generated Docker deployment is missing the installation identity permissions service.'
    }
    # The base project owns these durable volumes; application releases only attach them.
    Invoke-DockerCommand -Label 'docker:prepare-installation-identity-volumes' `
        -Arguments @('compose', '-f', $composePath, 'run', '--rm', '--no-deps', 'installation-identity-permissions')
    $candidateStarted = $true
    Write-Host 'Starting Event Manager before dependent Console and DITTOE Runner services.'
    Start-Release -Manifest $candidateManifest -Services @('event-manager')
    $eventManagerHealth = Wait-EveryArrowEventManagerHealth `
        -Uri (Get-EveryArrowEventManagerHealthUri -InstallRoot $InstallRoot) `
        -TimeoutSeconds $HealthTimeoutSeconds
    $dependentServices = @($candidateManifest.services | Where-Object { [string]$_ -ne 'event-manager' })
    if ($dependentServices.Count -gt 0) {
        Start-Release -Manifest $candidateManifest -Services $dependentServices
    }
    if ($ActivateOnly) {
        $candidateManifest.status = "ACTIVE"
        $candidateManifest.activatedAt = (Get-Date).ToUniversalTime().ToString("o")
        Write-JsonFile -Value $candidateManifest -Path $manifestPath
        if (![string]::IsNullOrWhiteSpace($ResultPath)) {
            Write-JsonFile -Value ([ordered]@{
                schemaVersion = 1
                issue = 46
                runnerTarget = $RunnerTarget
                status = "ACTIVE"
                startedAt = $startedAt.ToString("o")
                finishedAt = (Get-Date).ToUniversalTime().ToString("o")
                releaseId = $releaseId
                releaseVersion = [string]$descriptor.releaseVersion
                projectName = $descriptor.projectName
                manifestPath = $manifestPath
                services = @($descriptor.services)
                images = @($candidateManifest.images)
                eventManagerStartup = $eventManagerHealth
                failure = ""
            }) -Path $ResultPath
        }
        Write-Host "Application release $($descriptor.releaseVersion) is active; readiness remains a separate health stage."
        return
    }
    $consoleHealth = $null
    if (@($descriptor.services) -contains "console-ui") {
        $consolePort = Get-DotEnvValue -Path (Join-Path $InstallRoot ".env") -Name "CONSOLE_PORT"
        $consoleHealth = Wait-EveryArrowHttpEndpoint `
            -Uri "http://127.0.0.1:$consolePort/" `
            -Label "Console" `
            -TimeoutSeconds $HealthTimeoutSeconds
    }
    $firstApplicationStates = @(Get-EveryArrowComposeContainerStates `
        -ComposeArguments $candidateComposeArguments `
        -Services @($descriptor.services) `
        -CommandInvoker $readinessDockerInvoker `
        -Label 'docker:verify-release-services-initial')
    Assert-EveryArrowStableContainerSet `
        -ExpectedReplicaCounts $expectedApplicationReplicas `
        -ContainerStates $firstApplicationStates | Out-Null
    Start-Sleep -Seconds $ContainerStabilitySeconds
    $stableApplicationStates = @(Get-EveryArrowComposeContainerStates `
        -ComposeArguments $candidateComposeArguments `
        -Services @($descriptor.services) `
        -CommandInvoker $readinessDockerInvoker `
        -Label 'docker:verify-release-services-stable')
    $stableApplicationServices = @(Assert-EveryArrowStableContainerSet `
        -ExpectedReplicaCounts $expectedApplicationReplicas `
        -ContainerStates $stableApplicationStates)
    $imageIdentity = @(Assert-EveryArrowReleaseImageIdentity `
        -ManifestImages @($candidateManifest.images) `
        -ContainerStates $stableApplicationStates)
    $runnerReadiness = if (@($descriptor.services) -contains 'dittoe-runner') {
        @(Assert-EveryArrowDittoeRunnerQueueReadiness `
            -ContainerStates $stableApplicationStates `
            -CommandInvoker $readinessDockerInvoker)
    } else { @() }
    $adventureWorksReadiness = Get-AdventureWorksDockerReadiness
    $health = [ordered]@{
        keycloak = $keycloakHealth
        eventManager = $eventManagerHealth
        console = $consoleHealth
        runningServices = @($stableApplicationServices | ForEach-Object { [string]$_.service })
        stableReplicas = @($stableApplicationServices)
        imageIdentity = @($imageIdentity)
        dittoeRunners = @($runnerReadiness)
        adventureWorks = $adventureWorksReadiness
        stabilitySeconds = $ContainerStabilitySeconds
    }

    $candidateManifest.status = "SUCCESS"
    $candidateManifest.activatedAt = (Get-Date).ToUniversalTime().ToString("o")
    $candidateManifest.health = $health
    foreach ($image in @($candidateManifest.images)) {
        $imageId = @(Invoke-DockerCommand -Label "docker:inspect-image-$($image.service)" -Arguments @("image", "inspect", "--format", "{{.Id}}", [string]$image.tag) -CaptureOutput | Select-Object -First 1)
        $image.id = if ($imageId.Count -eq 0) { $null } else { [string]$imageId[0] }
    }
    Write-JsonFile -Value $candidateManifest -Path $manifestPath
    if ($null -ne $previousSuccessfulManifestPath) {
        Remove-Item -LiteralPath $previousSuccessfulManifestPath -Force -ErrorAction SilentlyContinue
    }

    if ($legacyApplicationExisted) {
        Invoke-DockerCommand -Label "docker:remove-legacy-application" -Arguments (@("compose", "rm", "-f", "-s") + @($descriptor.services)) -IgnoreFailure
    }

    $result = [ordered]@{
        schemaVersion = 1
        issue = 46
        runnerTarget = $RunnerTarget
        status = "SUCCESS"
        startedAt = $startedAt.ToString("o")
        finishedAt = (Get-Date).ToUniversalTime().ToString("o")
        releaseId = $releaseId
        releaseVersion = [string]$descriptor.releaseVersion
        projectName = $descriptor.projectName
        manifestPath = $manifestPath
        composeOverridePath = $overridePath
        services = @($descriptor.services)
        images = @($candidateManifest.images)
        health = $health
        databaseChangedByApplicationRelease = $false
        failure = ""
    }
    if (![string]::IsNullOrWhiteSpace($ResultPath)) {
        Write-JsonFile -Value $result -Path $ResultPath
    }
    Write-Host "Application release $($descriptor.releaseVersion) is healthy and running."
    Write-Host "Docker Desktop project: $($descriptor.projectName)"
} catch {
    $failure = $_.Exception.Message
    if ($null -ne $candidateManifest) {
        try {
            $candidateArguments = @(Get-ReleaseComposeArguments -Manifest $candidateManifest)
            $candidateDirectory = Split-Path -Parent ([string]$candidateManifest.composeOverridePath)
            $failureDiagnosticsPath = Join-Path $candidateDirectory "failed-compose.log"
            $diagnosticLines = @(Invoke-DockerCommand `
                -Label "docker:capture-failed-candidate-logs" `
                -Arguments ($candidateArguments + @("logs", "--no-color", "--timestamps")) `
                -CaptureOutput `
                -IgnoreFailure)
            [IO.File]::WriteAllLines(
                $failureDiagnosticsPath,
                [string[]]$diagnosticLines,
                [Text.UTF8Encoding]::new($false)
            )
            if ($null -eq $health) {
                if ($candidateStarted) {
                    Invoke-DockerCommand -Label "docker:remove-failed-candidate" -Arguments ($candidateArguments + @("down", "--remove-orphans")) -IgnoreFailure
                }
                $candidateManifest.status = "FAILED"
            } else {
                Write-Warning "The candidate is healthy but a later release stage failed. Its containers and versioned images are being preserved for resume."
                $candidateManifest.status = "SUCCESS"
            }
            $candidateManifest.failure = $failure
            $candidateManifest.health = $health
            $candidateManifest | Add-Member -NotePropertyName failureDiagnosticsPath -NotePropertyValue $failureDiagnosticsPath -Force
            if ($null -eq $health -and $null -ne $replacedSuccessfulManifest) {
                $failedCandidateManifestPath = Join-Path $candidateDirectory "failed-candidate.json"
                Write-JsonFile -Value $candidateManifest -Path $failedCandidateManifestPath
                Write-JsonFile -Value $replacedSuccessfulManifest -Path (Join-Path $candidateDirectory "release.json")
            } else {
                Write-JsonFile -Value $candidateManifest -Path (Join-Path $candidateDirectory "release.json")
            }
        } catch {
            Write-Warning "Could not fully clean the failed application release: $($_.Exception.Message)"
        }
    }
    if ($null -eq $health) {
        $rollbackPortsAvailable = $true
        try {
            Wait-EveryArrowApplicationPortsAvailable -Ports $applicationPorts
        } catch {
            $rollbackPortsAvailable = $false
            Write-Warning "Could not restore the prior application because shutdown did not release its ports: $($_.Exception.Message)"
        }
        if ($null -ne $replacedSuccessfulManifest) {
            try {
                Restore-ReleaseImageTags -Manifest $replacedSuccessfulManifest
            } catch {
                Write-Warning "Could not restore immutable image tags for release $($replacedSuccessfulManifest.releaseId): $($_.Exception.Message)"
            }
        }
        foreach ($priorRelease in $previousRunningReleases) {
            if (!$rollbackPortsAvailable) { break }
            try { Start-Release -Manifest $priorRelease } catch { Write-Warning "Could not restart release $($priorRelease.releaseId): $($_.Exception.Message)" }
        }
        if ($rollbackPortsAvailable -and $legacyWasRunning -and $previousRunningReleases.Count -eq 0 -and $null -ne $candidateManifest) {
            try { Invoke-DockerCommand -Label "docker:restart-legacy-application" -Arguments (@("compose", "start") + @($candidateManifest.services)) } catch { Write-Warning "Could not restart the legacy application containers: $($_.Exception.Message)" }
        }
    }
    if (![string]::IsNullOrWhiteSpace($ResultPath)) {
        Write-JsonFile -Value ([ordered]@{
            schemaVersion = 1
            issue = 46
            status = "FAILED"
            startedAt = $startedAt.ToString("o")
            finishedAt = (Get-Date).ToUniversalTime().ToString("o")
            releaseId = $releaseId
            releaseVersion = if ($null -eq $descriptor) { $ReleaseVersion } else { [string]$descriptor.releaseVersion }
            databaseChangedByApplicationRelease = $false
            failureDiagnosticsPath = $failureDiagnosticsPath
            failedCandidateManifestPath = $failedCandidateManifestPath
            failure = $failure
        }) -Path $ResultPath
    }
    [Console]::Error.WriteLine($failure)
    exit 1
}
