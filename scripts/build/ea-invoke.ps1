<#
.SYNOPSIS
Starts one previously built EveryArrow control plane and runner combination.

.EXAMPLE
.\scripts\build\ea-invoke.ps1 -Invoke DOCKER -Runner DOCKER
#>
[CmdletBinding()]
param(
    [Parameter(Mandatory)][Alias('Target', 'Environment')][ValidateSet('LOCAL', 'DOCKER', 'EC2')][string]$Invoke,
    [Alias('RunnerTarget')][ValidateSet('NONE', 'DOCKER', 'EC2')][string]$Runner = 'NONE',
    [ValidateSet('Start', 'Stop', 'Status', 'Ready', 'ResetDemoTarget')][string]$Action = 'Start',
    [switch]$RequireCleanDemoTarget
)

$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest
$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot '..\..')).Path
Import-Module (Join-Path $PSScriptRoot 'lib\EveryArrowBuildEnvironment.psm1') -Force

if ($Invoke -eq 'LOCAL') {
    throw 'This product entrypoint operates the customer Docker distribution. Native development startup is outside this release flow.'
}
if ($Invoke -ne 'LOCAL' -and $Runner -eq 'NONE') {
    throw "$Invoke requires one explicit swarm runner: -Runner DOCKER or -Runner EC2."
}
if ($RequireCleanDemoTarget -and $Action -notin @('Start', 'Ready')) {
    throw 'RequireCleanDemoTarget is supported only with Action Start or Ready.'
}

$environmentPath = Get-EveryArrowBuildEnvironmentPath
$configuration = Read-EveryArrowBuildEnvironment -Path $environmentPath -RepositoryRoot $repoRoot
$values = $configuration.values
function Get-InvokeValue { param([Parameter(Mandatory)][string]$Name); Get-EveryArrowBuildValue -Values $values -Name $Name }

function Resolve-NativeCommand {
    param(
        [Parameter(Mandatory)][string]$ConfiguredPath,
        [Parameter(Mandatory)][string[]]$Names,
        [Parameter(Mandatory)][string]$MissingMessage
    )
    if (![string]::IsNullOrWhiteSpace($ConfiguredPath)) { return $ConfiguredPath }
    foreach ($name in $Names) {
        $command = Get-Command $name -ErrorAction SilentlyContinue
        if ($null -ne $command) { return $command.Source }
    }
    throw $MissingMessage
}

function Invoke-NativePreflight {
    param(
        [Parameter(Mandatory)][string]$Command,
        [Parameter(Mandatory)][string[]]$Arguments,
        [Parameter(Mandatory)][string]$FailureMessage
    )
    $previousErrorActionPreference = $ErrorActionPreference
    try {
        $ErrorActionPreference = 'Continue'
        $null = @(& $Command @Arguments 2>&1)
        $exitCode = $LASTEXITCODE
    } finally {
        $ErrorActionPreference = $previousErrorActionPreference
    }
    if ($exitCode -ne 0) { throw $FailureMessage }
}

$required = [Collections.Generic.List[string]]::new()
@('EA_BUILD_RELEASE_VERSION', 'EA_BUILD_INSTALL_ROOT') | ForEach-Object { $required.Add($_) }
if ($Invoke -eq 'EC2') { $required.Add('EA_BUILD_ARCHIVE_DIRECTORY') }
$requiresAws = $Invoke -eq 'EC2' -or $Runner -eq 'EC2'
if ($requiresAws) {
    @('EA_BUILD_AWS_PROFILE', 'EA_BUILD_AWS_REGION') | ForEach-Object { $required.Add($_) }
}
Assert-EveryArrowBuildRequirements -Values $values -RequiredNames $required.ToArray() -EnvironmentPath $environmentPath

$dockerPath = Resolve-NativeCommand -ConfiguredPath (Get-InvokeValue 'EA_BUILD_DOCKER_PATH') `
    -Names @('docker.exe', 'docker') -MissingMessage 'Docker invocation is selected but no Docker command is available.'
Invoke-NativePreflight -Command $dockerPath -Arguments @('info') `
    -FailureMessage 'Docker invocation is selected but its engine is not available.'

if ($requiresAws) {
    $awsPath = Resolve-NativeCommand -ConfiguredPath (Get-InvokeValue 'EA_BUILD_AWS_PATH') `
        -Names @('aws.exe', 'aws') -MissingMessage 'EC2 invocation is selected but no AWS CLI command is available.'
    Invoke-NativePreflight -Command $awsPath -Arguments @(
        'sts', 'get-caller-identity', '--profile', (Get-InvokeValue 'EA_BUILD_AWS_PROFILE'),
        '--region', (Get-InvokeValue 'EA_BUILD_AWS_REGION'), '--output', 'json'
    ) -FailureMessage 'EC2 invocation is selected but AWS identity preflight failed.'
}

$releaseVersion = Get-InvokeValue 'EA_BUILD_RELEASE_VERSION'
$installRoot = Get-InvokeValue 'EA_BUILD_INSTALL_ROOT'
$releaseId = $releaseVersion.Replace('.', '-')
$installedManifestPath = Join-Path $installRoot "docker\application-releases\$releaseId\release.json"
if (!(Test-Path -LiteralPath $installedManifestPath -PathType Leaf)) {
    $archiveDirectory = if ($Invoke -eq 'EC2') {
        Get-InvokeValue 'EA_BUILD_ARCHIVE_DIRECTORY'
    } else {
        $archiveRoot = Get-InvokeValue 'EA_BUILD_ARCHIVE_ROOT'
        if ([string]::IsNullOrWhiteSpace($archiveRoot)) { $null } else { Join-Path $archiveRoot $releaseVersion }
    }
    if ([string]::IsNullOrWhiteSpace($archiveDirectory) -or !(Test-Path -LiteralPath $archiveDirectory -PathType Container)) {
        throw "Release $releaseVersion is not installed and no matching archive is available for invocation."
    }
    $archiveManifestPath = Join-Path $archiveDirectory 'release.json'
    if (!(Test-Path -LiteralPath $archiveManifestPath -PathType Leaf)) {
        throw "Invocation archive does not contain release.json: $archiveManifestPath"
    }
    $archiveManifest = Get-Content -LiteralPath $archiveManifestPath -Raw | ConvertFrom-Json
    if ([string]$archiveManifest.releaseVersion -ne $releaseVersion -or [string]$archiveManifest.runnerTarget -ne $Runner) {
        throw "Invocation archive does not match release $releaseVersion with runner $Runner."
    }
    & (Join-Path $PSScriptRoot 'Install-EveryArrowDockerRelease.ps1') `
        -ArchiveDirectory $archiveDirectory -InstallRoot $installRoot -DockerPath $dockerPath
}

$installedRelease = Get-Content -LiteralPath $installedManifestPath -Raw | ConvertFrom-Json
if ([string]$installedRelease.releaseVersion -ne $releaseVersion -or [string]$installedRelease.runnerTarget -ne $Runner) {
    throw "Installed release does not match release $releaseVersion with runner $Runner."
}
& (Join-Path $PSScriptRoot 'Invoke-EveryArrowDockerReleaseLifecycle.ps1') `
    -Action $Action -InstallRoot $installRoot -ReleaseVersion $releaseVersion -DockerPath $dockerPath `
    -RequireCleanDemoTarget:$RequireCleanDemoTarget
