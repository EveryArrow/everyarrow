# Build subsystem host-profile authoring step.
[CmdletBinding(SupportsShouldProcess)]
param(
    [Parameter(Mandatory)][ValidatePattern('^[a-z][a-z0-9-]{1,39}$')][string]$Name,
    [Parameter(Mandatory)][ValidateSet('LAPTOP_DOCKER', 'EC2_DOCKER_HOST')][string]$ControlPlane,
    [Parameter(Mandatory)][string]$InstallRoot,
    [Parameter(Mandatory)][string]$ArchiveDirectory,
    [string]$EvidenceRoot = '',
    [string]$ConsoleUrl = 'http://localhost:3000',
    [string]$EventManagerUrl = 'http://localhost:8080',
    [string]$KeycloakUrl = 'http://localhost:8090',
    [string]$ProfileRoot = '',
    [switch]$Force
)

$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest
$modulePath = Join-Path $PSScriptRoot '..\lib\EveryArrowProofRelease.psm1'
Import-Module $modulePath -Force

$root = Get-EveryArrowProofMatrixProfileRoot -ProfileRoot $ProfileRoot
$path = Join-Path $root "$Name.json"
if ((Test-Path -LiteralPath $path) -and !$Force) {
    throw "Proof-matrix profile '$Name' already exists. Pass -Force to replace it."
}
if ([string]::IsNullOrWhiteSpace($EvidenceRoot)) {
    $EvidenceRoot = Join-Path (Split-Path -Parent $root) (Join-Path 'evidence' $Name)
}
foreach ($endpoint in @($ConsoleUrl, $EventManagerUrl, $KeycloakUrl)) {
    $uri = $null
    if (![Uri]::TryCreate($endpoint, [UriKind]::Absolute, [ref]$uri) -or
        $uri.Scheme -notin @('http', 'https') -or !$uri.UserInfo.Equals('') -or
        !$uri.Query.Equals('') -or !$uri.Fragment.Equals('')) {
        throw "Profile endpoints must be credential-free HTTP(S) base URLs: $endpoint"
    }
}
$document = [ordered]@{
    schemaVersion = 1
    name = $Name
    controlPlane = $ControlPlane
    installRoot = [IO.Path]::GetFullPath($InstallRoot)
    archiveDirectory = [IO.Path]::GetFullPath($ArchiveDirectory)
    evidenceRoot = [IO.Path]::GetFullPath($EvidenceRoot)
    endpoints = [ordered]@{
        consoleUrl = $ConsoleUrl
        eventManagerUrl = $EventManagerUrl
        keycloakUrl = $KeycloakUrl
    }
}

if ($PSCmdlet.ShouldProcess($path, 'Write proof-matrix host profile')) {
    Write-EveryArrowJsonFile -Value $document -Path $path | Out-Null
    $null = Resolve-EveryArrowProofMatrixProfile -Name $Name -ProfileRoot $root
    Write-Host "[summary] proof-matrix profile '$Name' -> $path"
}
