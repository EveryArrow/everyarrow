<#
.SYNOPSIS
Build the customer Docker distribution from one canonical product checkout.

.EXAMPLE
.\scripts\build\ea-build.ps1 -Build DOCKER -Runner DOCKER
#>
[CmdletBinding()]
param(
    [Parameter(Mandatory)][Alias('BuildTarget')][ValidateSet('DOCKER', 'EC2')][string]$Build,
    [Parameter(Mandatory)][Alias('RunnerTarget')][ValidateSet('DOCKER', 'EC2')][string]$Runner,
    [string]$DevelopmentAuthorityBundle = '',
    [string]$DevelopmentInstallRoot = '',
    [switch]$DevelopmentCompile
)

$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest
$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot '..\..')).Path
Import-Module (Join-Path $PSScriptRoot 'lib\EveryArrowBuildEnvironment.psm1') -Force

$environmentPath = Get-EveryArrowBuildEnvironmentPath
$configuration = Read-EveryArrowBuildEnvironment -Path $environmentPath -RepositoryRoot $repoRoot
$values = $configuration.values
if (!$PSBoundParameters.ContainsKey('DevelopmentCompile')) {
    $configuredCompile = Get-EveryArrowBuildValue -Values $values -Name 'EA_BUILD_DEVELOPMENT_COMPILE'
    if ($configuredCompile -and $configuredCompile -notin @('true','false')) { throw 'EA_BUILD_DEVELOPMENT_COMPILE must be true or false.' }
    $DevelopmentCompile = $configuredCompile -eq 'true'
}
if (!$PSBoundParameters.ContainsKey('DevelopmentInstallRoot')) {
    $DevelopmentInstallRoot = Get-EveryArrowBuildValue -Values $values -Name 'EA_BUILD_DEVELOPMENT_INSTALL_ROOT'
}
$prerequisiteScript = Get-EveryArrowBuildValue -Values $values -Name 'EA_BUILD_PREREQUISITE_SCRIPT'
if ($prerequisiteScript -and (![IO.Path]::IsPathRooted($prerequisiteScript) -or
    [IO.Path]::GetExtension($prerequisiteScript) -ne '.ps1' -or !(Test-Path -LiteralPath $prerequisiteScript -PathType Leaf))) {
    throw 'EA_BUILD_PREREQUISITE_SCRIPT must name an existing absolute local PowerShell script.'
}
if ($DevelopmentCompile -and $DevelopmentAuthorityBundle) { throw 'Choose -DevelopmentCompile or a provisioned development authority bundle, not both.' }
if ($DevelopmentCompile -or ![string]::IsNullOrWhiteSpace($DevelopmentAuthorityBundle)) {
    if ($Build -ne 'DOCKER' -or $Runner -ne 'DOCKER' -or [string]::IsNullOrWhiteSpace($DevelopmentInstallRoot)) {
        throw 'Development trust requires -Build DOCKER -Runner DOCKER and a separate -DevelopmentInstallRoot generated installation.'
    }
    $productionRoot = [IO.Path]::GetFullPath([string]$values['EA_BUILD_INSTALL_ROOT']).TrimEnd('\', '/')
    $developmentRoot = [IO.Path]::GetFullPath($DevelopmentInstallRoot).TrimEnd('\', '/')
    if ($developmentRoot -eq $productionRoot -or $developmentRoot.StartsWith($productionRoot + '\', [StringComparison]::OrdinalIgnoreCase) -or $productionRoot.StartsWith($developmentRoot + '\', [StringComparison]::OrdinalIgnoreCase)) {
        throw 'Development output must be separate from the configured release installation.'
    }
} elseif (![string]::IsNullOrWhiteSpace($DevelopmentInstallRoot)) { throw '-DevelopmentInstallRoot requires -DevelopmentAuthorityBundle.' }
function Get-BuildValue { param([Parameter(Mandatory)][string]$Name); Get-EveryArrowBuildValue -Values $values -Name $Name }

function Invoke-NativePreflight {
    param(
        [Parameter(Mandatory)][string]$Command,
        [Parameter(Mandatory)][string[]]$Arguments,
        [Parameter(Mandatory)][string]$FailureMessage
    )
    $previousErrorActionPreference = $ErrorActionPreference
    $exitCode = 1
    try {
        $ErrorActionPreference = 'Continue'
        $null = @(& $Command @Arguments 2>&1)
        $exitCode = $LASTEXITCODE
    } finally {
        $ErrorActionPreference = $previousErrorActionPreference
    }
    if ($exitCode -ne 0) { throw $FailureMessage }
}

$required = [System.Collections.Generic.List[string]]::new()
@('EA_BUILD_RELEASE_VERSION', 'EA_BUILD_INSTALL_ROOT', 'EA_BUILD_ARCHIVE_ROOT') |
    ForEach-Object { $required.Add($_) }
$requiresAws = $Build -eq 'EC2' -or $Runner -eq 'EC2'
if ($requiresAws) {
    @('EA_BUILD_AWS_PROFILE', 'EA_BUILD_AWS_REGION') | ForEach-Object { $required.Add($_) }
}
if ($Runner -eq 'EC2') {
    @(
        'EA_BUILD_ARTIFACT_BUCKET', 'EA_BUILD_BASE_AMI_ID',
        'EA_BUILD_BUILDER_INSTANCE_PROFILE', 'EA_BUILD_BUILDER_SECURITY_GROUP',
        'EA_BUILD_BUILDER_SUBNET_ID'
    ) | ForEach-Object { $required.Add($_) }
}
Assert-EveryArrowBuildRequirements -Values $values -RequiredNames $required.ToArray() -EnvironmentPath $environmentPath

$dockerPath = Get-BuildValue 'EA_BUILD_DOCKER_PATH'
if ([string]::IsNullOrWhiteSpace($dockerPath)) {
    $dockerCommand = Get-Command docker.exe -ErrorAction SilentlyContinue
    if ($null -eq $dockerCommand) { $dockerCommand = Get-Command docker -ErrorAction SilentlyContinue }
    if ($null -eq $dockerCommand) { throw 'Docker is selected but no Docker command is available.' }
    $dockerPath = $dockerCommand.Source
}
Invoke-NativePreflight -Command $dockerPath -Arguments @('info') `
    -FailureMessage 'Docker is selected but its engine is not available.'

$awsPath = Get-BuildValue 'EA_BUILD_AWS_PATH'
if ($requiresAws) {
    if ([string]::IsNullOrWhiteSpace($awsPath)) {
        $awsCommand = Get-Command aws.exe -ErrorAction SilentlyContinue
        if ($null -eq $awsCommand) { $awsCommand = Get-Command aws -ErrorAction SilentlyContinue }
        if ($null -eq $awsCommand) { throw 'EC2 is selected but no AWS CLI command is available.' }
        $awsPath = $awsCommand.Source
    }
    Invoke-NativePreflight -Command $awsPath -Arguments @(
        'sts', 'get-caller-identity', '--profile', (Get-BuildValue 'EA_BUILD_AWS_PROFILE'),
        '--region', (Get-BuildValue 'EA_BUILD_AWS_REGION'), '--output', 'json'
    ) -FailureMessage 'EC2 is selected but AWS identity preflight failed.'
}

$releaseVersion = Get-BuildValue 'EA_BUILD_RELEASE_VERSION'
if ($prerequisiteScript) {
    # Explicit machine-local operator configuration, never sourced from product metadata.
    & $prerequisiteScript
    if (!$?) { throw 'Configured build prerequisite failed; compilation was not started.' }
}
$arguments = @{
    InstallRoot = (Get-BuildValue 'EA_BUILD_INSTALL_ROOT')
    ArchiveRoot = (Get-BuildValue 'EA_BUILD_ARCHIVE_ROOT')
    ReleaseVersion = $releaseVersion
    Surface = $(if ([string]::IsNullOrWhiteSpace((Get-BuildValue 'EA_BUILD_SURFACE'))) { 'everyarrow-public' } else { Get-BuildValue 'EA_BUILD_SURFACE' })
    ProductRoot = (Get-BuildValue 'EA_BUILD_PRODUCT_ROOT')
    DockerPath = $dockerPath
    RunnerTarget = $Runner
}
if ($Runner -eq 'DOCKER') {
    if ($DevelopmentCompile -or ![string]::IsNullOrWhiteSpace($DevelopmentAuthorityBundle)) {
        $arguments.InstallRoot = $developmentRoot
        if ($DevelopmentCompile) {
            if (!(Test-Path -LiteralPath $developmentRoot)) {
                & node (Join-Path $repoRoot 'builds/everyarrow-installer/bin/create-everyarrow.mjs') init $developmentRoot --yes --configuration-only
                if ($LASTEXITCODE -ne 0) { throw 'Development installation generation failed.' }
            }
            foreach ($configurationFile in @('.env', 'docker-compose.yml', 'docker/config/ea.env')) {
                if (!(Test-Path -LiteralPath (Join-Path $developmentRoot $configurationFile) -PathType Leaf)) {
                    throw "Incomplete development configuration: $configurationFile is missing from $developmentRoot."
                }
            }
            if (!(Test-Path -LiteralPath (Join-Path $developmentRoot '.everyarrow-development-build'))) {
                New-Item -ItemType File -Path (Join-Path $developmentRoot '.everyarrow-development-build') | Out-Null
            }
            $arguments.DevelopmentCompile = $true
        } else { $arguments.DevelopmentAuthorityBundle = (Resolve-Path -LiteralPath $DevelopmentAuthorityBundle).Path }
    }
    & (Join-Path $PSScriptRoot 'ea-docker-local-release.ps1') @arguments
    return
}
$arguments.ArtifactBucket = Get-BuildValue 'EA_BUILD_ARTIFACT_BUCKET'
$arguments.BaseAmiId = Get-BuildValue 'EA_BUILD_BASE_AMI_ID'
$arguments.BuilderInstanceProfile = Get-BuildValue 'EA_BUILD_BUILDER_INSTANCE_PROFILE'
$arguments.BuilderSecurityGroup = Get-BuildValue 'EA_BUILD_BUILDER_SECURITY_GROUP'
$arguments.BuilderSubnetId = Get-BuildValue 'EA_BUILD_BUILDER_SUBNET_ID'
$arguments.AwsProfile = Get-BuildValue 'EA_BUILD_AWS_PROFILE'
$arguments.AwsRegion = Get-BuildValue 'EA_BUILD_AWS_REGION'
$arguments.AwsPath = $awsPath
$proofReleasePath = Get-BuildValue 'EA_BUILD_PROOF_RELEASE_PATH'
if (![string]::IsNullOrWhiteSpace($proofReleasePath)) { $arguments.ProofReleasePath = $proofReleasePath }
& (Join-Path $PSScriptRoot 'Build-EveryArrowProofRelease.ps1') @arguments
