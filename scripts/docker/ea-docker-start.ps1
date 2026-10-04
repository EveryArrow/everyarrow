[CmdletBinding()]
param(
    [string]$InstallRoot = "",
    [string]$DockerPath = "",
    [string]$ConfigurationPath = "",

    [ValidateRange(1, 3600)]
    [int]$HealthTimeoutSeconds = 300,

    [uri]$ConsoleUri = "http://127.0.0.1:3000/"
)

$ErrorActionPreference = "Stop"
Set-StrictMode -Version Latest

$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot "../..")).Path
Import-Module (Join-Path $repoRoot "scripts\build\lib\EveryArrowDockerRepackage.psm1") -Force
Import-Module (Join-Path $repoRoot "scripts\build\lib\EveryArrowDockerRelease.psm1") -Force

if ([string]::IsNullOrWhiteSpace($ConfigurationPath)) {
    $ConfigurationPath = Join-Path `
        ([Environment]::GetFolderPath("LocalApplicationData")) `
        "EveryArrow\ea-docker-local-release.json"
}

$InstallRoot = Resolve-EveryArrowReleaseInstallRoot `
    -InstallRoot $InstallRoot `
    -ConfigurationPath $ConfigurationPath
$InstallRoot = Assert-GeneratedInstallRoot -InstallRoot $InstallRoot

if ([string]::IsNullOrWhiteSpace($DockerPath)) {
    $DockerPath = (Get-Command docker.exe -ErrorAction Stop).Source
}

Push-Location $InstallRoot
try {
    & $DockerPath compose config --quiet
    if ($LASTEXITCODE -ne 0) {
        throw "Docker Compose configuration validation failed with exit code $LASTEXITCODE."
    }

    & $DockerPath compose up -d
    if ($LASTEXITCODE -ne 0) {
        throw "EveryArrow Docker startup failed with exit code $LASTEXITCODE."
    }
} finally {
    Pop-Location
}

$eventManagerHealthUri = Get-EveryArrowEventManagerHealthUri `
    -InstallRoot $InstallRoot
Write-Host "Waiting for Event Manager at $eventManagerHealthUri ..."
$eventManagerHealth = Wait-EveryArrowEventManagerHealth `
    -Uri $eventManagerHealthUri `
    -TimeoutSeconds $HealthTimeoutSeconds

$deadline = [DateTime]::UtcNow.AddSeconds($HealthTimeoutSeconds)
$consoleStatusCode = $null
do {
    try {
        $response = Invoke-WebRequest `
            -Uri $ConsoleUri `
            -UseBasicParsing `
            -TimeoutSec 10
        $consoleStatusCode = [int]$response.StatusCode
    } catch {
        $consoleStatusCode = $null
        Start-Sleep -Seconds 2
    }
} while ($null -eq $consoleStatusCode -and [DateTime]::UtcNow -lt $deadline)

if ($null -eq $consoleStatusCode) {
    throw "EveryArrow Console did not become available at $ConsoleUri within $HealthTimeoutSeconds seconds."
}

Write-Host "EveryArrow is ready."
Write-Host "Console: $ConsoleUri"
Write-Host "Event Manager: HTTP $($eventManagerHealth.statusCode) at $eventManagerHealthUri"
