[CmdletBinding()]
param(
    [Parameter(Mandatory)][string]$InstallRoot,
    [Parameter(Mandatory)][string]$LegacyReleaseId,
    [Parameter(Mandatory)][string]$ReleaseVersion,
    [string]$DockerPath = "",
    [ValidateRange(1, 3600)][int]$HealthTimeoutSeconds = 240
)

$ErrorActionPreference = "Stop"
Set-StrictMode -Version Latest

$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot "../..")).Path
Import-Module (Join-Path $repoRoot "scripts\build\lib\EveryArrowDockerRepackage.psm1") -Force
Import-Module (Join-Path $repoRoot "scripts\build\lib\EveryArrowDockerRelease.psm1") -Force

$InstallRoot = Assert-GeneratedInstallRoot -InstallRoot $InstallRoot
if ([string]::IsNullOrWhiteSpace($DockerPath)) {
    $DockerPath = (Get-Command docker.exe -ErrorAction Stop).Source
}

$composePath = Join-Path $InstallRoot "docker-compose.yml"
$releaseRoot = Join-Path $InstallRoot "docker\application-releases"
$sourceDirectory = Join-Path $releaseRoot $LegacyReleaseId
$sourceManifestPath = Join-Path $sourceDirectory "release.json"
Assert-PathWithinRoot -Root $releaseRoot -Path $sourceDirectory | Out-Null
if (!(Test-Path -LiteralPath $sourceManifestPath -PathType Leaf)) {
    throw "Legacy application release manifest was not found: $sourceManifestPath"
}

function Invoke-DockerCommand {
    param(
        [Parameter(Mandatory)][string]$Label,
        [Parameter(Mandatory)][string[]]$Arguments,
        [switch]$CaptureOutput,
        [switch]$IgnoreFailure
    )

    Write-Host "[$Label] docker $($Arguments -join ' ')"
    Push-Location $InstallRoot
    try {
        if ($CaptureOutput) {
            $output = @(& $DockerPath @Arguments)
        } else {
            & $DockerPath @Arguments
            $output = @()
        }
        $exitCode = $LASTEXITCODE
    } finally {
        Pop-Location
    }
    if ($exitCode -ne 0 -and !$IgnoreFailure) {
        throw "$Label failed with exit code $exitCode."
    }
    if ($CaptureOutput) {
        return @($output)
    }
}

function Get-ComposeArguments {
    param($Manifest)

    return @(
        "compose", "-p", [string]$Manifest.projectName,
        "-f", $composePath,
        "-f", [string]$Manifest.composeOverridePath
    )
}

function Write-JsonFile {
    param([Parameter(Mandatory)]$Value, [Parameter(Mandatory)][string]$Path)

    New-Item -ItemType Directory -Force -Path (Split-Path -Parent $Path) | Out-Null
    [IO.File]::WriteAllText(
        $Path,
        "$($Value | ConvertTo-Json -Depth 12)`n",
        [Text.UTF8Encoding]::new($false)
    )
}

function Wait-HttpEndpoint {
    param([Parameter(Mandatory)][string]$Uri, [Parameter(Mandatory)][string]$Label)

    $deadline = [DateTime]::UtcNow.AddSeconds($HealthTimeoutSeconds)
    $attempts = 0
    $lastFailure = "No response was received."
    do {
        $attempts += 1
        try {
            $response = Invoke-WebRequest -Uri $Uri -UseBasicParsing -TimeoutSec 10
            $statusCode = [int]$response.StatusCode
            if ($statusCode -ge 200 -and $statusCode -lt 400) {
                return [pscustomobject]@{ uri = $Uri; statusCode = $statusCode; attempts = $attempts }
            }
            $lastFailure = "HTTP $statusCode"
        } catch {
            $lastFailure = $_.Exception.Message
        }
        if ([DateTime]::UtcNow -ge $deadline) { break }
        Start-Sleep -Seconds 2
    } while ($true)
    throw "$Label did not become available at $Uri within $HealthTimeoutSeconds second(s): $lastFailure"
}

$sourceManifest = Get-Content -LiteralPath $sourceManifestPath -Raw | ConvertFrom-Json
if ([string]$sourceManifest.status -ne "SUCCESS") {
    throw "Only a successful legacy application release can be renamed."
}
if ($sourceManifest.PSObject.Properties['releaseVersion']) {
    throw "Application release $LegacyReleaseId already has release version $($sourceManifest.releaseVersion)."
}

$configurationJson = Invoke-DockerCommand -Label "docker:read-compose" -Arguments @("compose", "config", "--format", "json") -CaptureOutput
$composeConfiguration = ($configurationJson -join "`n") | ConvertFrom-Json
$availableServices = @($composeConfiguration.services.PSObject.Properties.Name)
$descriptor = Get-EveryArrowApplicationReleaseDescriptor -ReleaseVersion $ReleaseVersion -AvailableServices $availableServices
$targetDirectory = Join-Path $releaseRoot ([string]$descriptor.releaseId)
Assert-PathWithinRoot -Root $releaseRoot -Path $targetDirectory | Out-Null
if (Test-Path -LiteralPath $targetDirectory) {
    throw "Target application release already exists: $($descriptor.releaseVersion)"
}

$sourceArguments = @(Get-ComposeArguments -Manifest $sourceManifest)
$runningSourceServices = @(Invoke-DockerCommand `
    -Label "docker:verify-legacy-release" `
    -Arguments ($sourceArguments + @("ps", "--status", "running", "--services")) `
    -CaptureOutput | ForEach-Object { ([string]$_).Trim() } | Where-Object { $_ })
$missingSourceServices = @($sourceManifest.services | Where-Object { $_ -notin $runningSourceServices })
if ($missingSourceServices.Count -gt 0) {
    throw "Legacy release is not fully running: $($missingSourceServices -join ', ')."
}

$targetOverridePath = Join-Path $targetDirectory "compose.release.yml"
$targetManifestPath = Join-Path $targetDirectory "release.json"
$targetImages = @()
try {
    foreach ($service in $descriptor.services) {
        $targetTag = [string]$descriptor.images[$service]
        $existingTargetImage = @(Invoke-DockerCommand `
            -Label "docker:check-version-tag-$service" `
            -Arguments @("image", "ls", "--quiet", $targetTag) `
            -CaptureOutput | Where-Object { ![string]::IsNullOrWhiteSpace([string]$_) })
        if ($existingTargetImage.Count -gt 0) {
            throw "Target image tag already exists: $targetTag"
        }
    }

    New-Item -ItemType Directory -Force -Path $targetDirectory | Out-Null
    $override = New-EveryArrowApplicationReleaseComposeOverride `
        -Descriptor $descriptor `
        -BaseDefaultNetwork ([string]$composeConfiguration.networks.default.name) `
        -BaseBrokerNetwork ([string]$composeConfiguration.networks.'broker-internal'.name) `
        -BaseIdentityNetwork ([string]$composeConfiguration.networks.'identity-internal'.name) `
        -BasePostgresVolume ([string]$composeConfiguration.volumes.'postgres-data'.name) `
        -BaseKeycloakPostgresVolume ([string]$composeConfiguration.volumes.'keycloak-postgres-data'.name) `
        -BaseArtemisVolume ([string]$composeConfiguration.volumes.'artemis-data'.name)
    [IO.File]::WriteAllText($targetOverridePath, $override, [Text.UTF8Encoding]::new($false))

    foreach ($service in $descriptor.services) {
        $sourceImage = @($sourceManifest.images | Where-Object { [string]$_.service -eq $service } | Select-Object -First 1)
        if ($sourceImage.Count -eq 0) {
            throw "Legacy release does not identify an image for $service."
        }
        $targetTag = [string]$descriptor.images[$service]
        Invoke-DockerCommand -Label "docker:tag-$service" -Arguments @("image", "tag", [string]$sourceImage[0].tag, $targetTag)
        $targetImages += [ordered]@{
            service = $service
            tag = $targetTag
            id = [string]$sourceImage[0].id
        }
    }

    $targetManifest = [ordered]@{
        schemaVersion = 1
        issue = 46
        releaseId = [string]$descriptor.releaseId
        releaseVersion = [string]$descriptor.releaseVersion
        status = "CANDIDATE"
        createdAt = [string]$sourceManifest.createdAt
        activatedAt = $null
        renamedAt = (Get-Date).ToUniversalTime().ToString("o")
        renamedFromReleaseId = $LegacyReleaseId
        projectName = [string]$descriptor.projectName
        composeOverridePath = $targetOverridePath
        services = @($descriptor.services)
        images = @($targetImages)
        repositories = @($sourceManifest.repositories)
        health = $null
        retentionCount = [int]$sourceManifest.retentionCount
        removedReleaseIds = @($sourceManifest.removedReleaseIds)
        retentionFailures = @($sourceManifest.retentionFailures)
        failure = ""
    }
    Write-JsonFile -Value $targetManifest -Path $targetManifestPath
} catch {
    $preparationFailure = $_.Exception.Message
    foreach ($image in $targetImages) {
        Invoke-DockerCommand -Label "docker:remove-incomplete-version-tag" -Arguments @("image", "rm", [string]$image.tag) -IgnoreFailure
    }
    if (Test-Path -LiteralPath $targetDirectory) {
        Remove-Item -LiteralPath $targetDirectory -Recurse -Force
    }
    throw "Could not prepare versioned Docker release: $preparationFailure"
}

$targetArguments = @(Get-ComposeArguments -Manifest $targetManifest)
$sourceStopped = $false
$targetStarted = $false
try {
    Invoke-DockerCommand -Label "docker:validate-versioned-release" -Arguments ($targetArguments + @("config", "--quiet"))

    $infrastructureServices = @($availableServices | Where-Object { $_ -notin @($descriptor.services) })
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

    $keycloakHealth = Wait-HttpEndpoint `
        -Uri (Get-EveryArrowKeycloakOpenIdConfigurationUri -InstallRoot $InstallRoot) `
        -Label "Keycloak OpenID configuration"

    Invoke-DockerCommand -Label "docker:stop-legacy-release" -Arguments ($sourceArguments + @("stop") + @($sourceManifest.services))
    $sourceStopped = $true
    Invoke-DockerCommand -Label "docker:start-versioned-release" -Arguments ($targetArguments + @("up", "-d", "--no-deps", "--no-build") + @($descriptor.services))
    $targetStarted = $true

    $eventManagerHealth = Wait-EveryArrowEventManagerHealth `
        -Uri (Get-EveryArrowEventManagerHealthUri -InstallRoot $InstallRoot) `
        -TimeoutSeconds $HealthTimeoutSeconds
    $consoleHealth = $null
    if (@($descriptor.services) -contains "console-ui") {
        $consolePort = Get-DotEnvValue -Path (Join-Path $InstallRoot ".env") -Name "CONSOLE_PORT"
        $consoleHealth = Wait-HttpEndpoint -Uri "http://127.0.0.1:$consolePort/" -Label "Console"
    }

    $runningTargetServices = @(Invoke-DockerCommand `
        -Label "docker:verify-versioned-release" `
        -Arguments ($targetArguments + @("ps", "--status", "running", "--services")) `
        -CaptureOutput | ForEach-Object { ([string]$_).Trim() } | Where-Object { $_ })
    $missingTargetServices = @($descriptor.services | Where-Object { $_ -notin $runningTargetServices })
    if ($missingTargetServices.Count -gt 0) {
        throw "Versioned release services are not running: $($missingTargetServices -join ', ')."
    }

    $targetManifest.status = "SUCCESS"
    $targetManifest.activatedAt = (Get-Date).ToUniversalTime().ToString("o")
    $targetManifest.health = [ordered]@{
        keycloak = $keycloakHealth
        eventManager = $eventManagerHealth
        console = $consoleHealth
        runningServices = @($runningTargetServices)
    }
    Write-JsonFile -Value $targetManifest -Path $targetManifestPath
} catch {
    $failure = $_.Exception.Message
    if ($targetStarted) {
        Invoke-DockerCommand -Label "docker:remove-failed-versioned-release" -Arguments ($targetArguments + @("down", "--remove-orphans")) -IgnoreFailure
    }
    if ($sourceStopped) {
        Invoke-DockerCommand -Label "docker:restore-legacy-release" -Arguments ($sourceArguments + @("up", "-d", "--no-deps", "--no-build") + @($sourceManifest.services)) -IgnoreFailure
    }
    foreach ($image in $targetImages) {
        Invoke-DockerCommand -Label "docker:remove-failed-version-tag" -Arguments @("image", "rm", [string]$image.tag) -IgnoreFailure
    }
    if (Test-Path -LiteralPath $targetDirectory) {
        Remove-Item -LiteralPath $targetDirectory -Recurse -Force
    }
    throw "Could not rename Docker application release: $failure"
}

Invoke-DockerCommand -Label "docker:remove-legacy-release" -Arguments ($sourceArguments + @("down", "--remove-orphans"))
foreach ($image in $sourceManifest.images) {
    Invoke-DockerCommand -Label "docker:remove-legacy-image-tag" -Arguments @("image", "rm", [string]$image.tag) -IgnoreFailure
}
Remove-Item -LiteralPath $sourceDirectory -Recurse -Force

Write-Host "Renamed Docker application release $LegacyReleaseId to $($descriptor.releaseVersion)."
Write-Host "Docker Desktop project: $($descriptor.projectName)"
Write-Host "Image tags:"
foreach ($image in $targetImages) {
    Write-Host "  $($image.tag)"
}
