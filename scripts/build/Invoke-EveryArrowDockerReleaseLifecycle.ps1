# Build subsystem release lifecycle.
[CmdletBinding()]
param(
    [Parameter(Mandatory)][ValidateSet('Start', 'Stop', 'Status', 'Ready', 'ResetDemoTarget')][string]$Action,
    [Parameter(Mandatory)][string]$InstallRoot,
    [string]$ReleaseVersion = '',
    [string]$DockerPath = '',
    [ValidateRange(0, 3600)][int]$HealthTimeoutSeconds = 180,
    [switch]$RequireCleanDemoTarget
)

$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest

$libRoot = Join-Path $PSScriptRoot 'lib'
Import-Module (Join-Path $libRoot 'EveryArrowDockerRepackage.psm1') -Force
Import-Module (Join-Path $libRoot 'EveryArrowBuildOperations.psm1') -Force
Import-Module (Join-Path $libRoot 'EveryArrowDockerDemoTarget.psm1') -Force
$InstallRoot = Assert-GeneratedInstallRoot -InstallRoot $InstallRoot
if ([string]::IsNullOrWhiteSpace($DockerPath)) {
    $dockerCommand = Get-Command docker.exe -ErrorAction SilentlyContinue
    if ($null -eq $dockerCommand) { $dockerCommand = Get-Command docker -ErrorAction Stop }
    $DockerPath = $dockerCommand.Source
}

$releaseRoot = Join-Path (Join-Path $InstallRoot 'docker') 'application-releases'
$sharedInfrastructureOverridePath = Join-Path $releaseRoot 'shared-infrastructure.compose.yml'
$manifests = @(Get-ChildItem -LiteralPath $releaseRoot -Filter release.json -File -Recurse -ErrorAction SilentlyContinue |
    ForEach-Object { try { Get-Content -LiteralPath $_.FullName -Raw | ConvertFrom-Json } catch { $null } } |
    Where-Object { $null -ne $_ -and [string]$_.status -eq 'SUCCESS' })
if (![string]::IsNullOrWhiteSpace($ReleaseVersion)) {
    $manifests = @($manifests | Where-Object { [string]$_.releaseVersion -eq $ReleaseVersion })
}
if ($manifests.Count -ne 1) {
    throw "Expected exactly one successful release manifest; found $($manifests.Count). Specify -ReleaseVersion when needed."
}
$release = $manifests[0]
$baseCompose = Join-Path $InstallRoot 'docker-compose.yml'
$sharedComposeArgs = @('compose', '-f', $baseCompose, '-f', $sharedInfrastructureOverridePath)
$sharedInfrastructureServices = @('postgres', 'keycloak-postgres', 'keycloak', 'artemis')
$composeArgs = @('compose', '-p', [string]$release.projectName, '-f', $baseCompose, '-f', [string]$release.composeOverridePath)
$services = @($release.services | ForEach-Object { [string]$_ })
if (!(Test-Path -LiteralPath $sharedInfrastructureOverridePath -PathType Leaf)) {
    throw "Shared infrastructure Compose override was not found: $sharedInfrastructureOverridePath"
}

function Invoke-Docker {
    param(
        [Parameter(Mandatory)][string[]]$Arguments,
        [string]$Label = 'lifecycle',
        [switch]$CaptureOutput,
        [switch]$RedactArguments
    )
    Invoke-EveryArrowDockerCommand -DockerPath $DockerPath -WorkingDirectory $InstallRoot `
        -Label $Label -Arguments $Arguments -CaptureOutput:$CaptureOutput -RedactArguments:$RedactArguments
}

function Invoke-PostgresSql {
    param(
        [Parameter(Mandatory)][string]$Database,
        [Parameter(Mandatory)][string]$AdminUser,
        [Parameter(Mandatory)][string]$Query,
        [Parameter(Mandatory)][string]$Label
    )

    return @(Invoke-Docker -Label $Label -CaptureOutput -RedactArguments -Arguments @(
        'compose', 'exec', '-T', 'postgres',
        'psql', '--no-psqlrc', '-X', '-v', 'ON_ERROR_STOP=1',
        '-U', $AdminUser, '-d', $Database, '-Atc', $Query
    ))
}

function Get-ReleaseScopedInfrastructureServices {
    return @(Invoke-Docker `
        -Label 'lifecycle:list-release-compose-services' `
        -CaptureOutput `
        -Arguments (@($composeArgs) + @('config', '--services')) |
        ForEach-Object { ([string]$_).Trim() } |
        Where-Object { $_ -and $_ -notin $services })
}

function Get-ReleaseScopedInfrastructureContainerIds {
    param([Parameter(Mandatory)][AllowEmptyCollection()][string[]]$InfrastructureServices)

    if ($InfrastructureServices.Count -eq 0) { return @() }
    return @(Invoke-Docker `
        -Label 'lifecycle:list-release-scoped-infrastructure' `
        -CaptureOutput `
        -Arguments (@($composeArgs) + @('ps', '--all', '--quiet') + $InfrastructureServices) |
        ForEach-Object { ([string]$_).Trim() } |
        Where-Object { $_ })
}

function Stop-SharedInfrastructure {
    Invoke-Docker `
        -Label 'lifecycle:stop-shared-infrastructure' `
        -Arguments (@($sharedComposeArgs) + @('stop') + $sharedInfrastructureServices)
}

function Remove-ReleaseScopedInfrastructureContainers {
    param([Parameter(Mandatory)][AllowEmptyCollection()][string[]]$InfrastructureServices)

    if ($InfrastructureServices.Count -eq 0) { return }

    # A release project owns application containers only. Remove exact
    # release-scoped infrastructure containers left by an interrupted or
    # historical start; shared volumes and the shared infrastructure project
    # are intentionally outside this command.
    Invoke-Docker `
        -Label 'lifecycle:remove-release-scoped-infrastructure' `
        -Arguments (@($composeArgs) + @('rm', '--stop', '--force') + $infrastructureServices)
}

switch ($Action) {
    'Start' {
        $keycloakDatabaseWasRunning = @(Invoke-Docker `
            -Label 'lifecycle:check-keycloak-database' `
            -CaptureOutput `
            -Arguments (@($sharedComposeArgs) + @('ps', '--status', 'running', '--quiet', 'keycloak-postgres')) |
            Where-Object { $_ }).Count -gt 0
        $keycloakWasRunning = @(Invoke-Docker `
            -Label 'lifecycle:check-keycloak' `
            -CaptureOutput `
            -Arguments (@($sharedComposeArgs) + @('ps', '--status', 'running', '--quiet', 'keycloak')) |
            Where-Object { $_ }).Count -gt 0
        $releaseScopedInfrastructureServices = @(Get-ReleaseScopedInfrastructureServices)
        $releaseScopedInfrastructureContainerIds = @(Get-ReleaseScopedInfrastructureContainerIds `
            -InfrastructureServices $releaseScopedInfrastructureServices)
        if ($releaseScopedInfrastructureContainerIds.Count -gt 0) {
            # Stop the legitimate database before removing a duplicate that may
            # have mounted the same named volume and lock file.
            Stop-SharedInfrastructure
            Remove-ReleaseScopedInfrastructureContainers `
                -InfrastructureServices $releaseScopedInfrastructureServices
        } elseif (!$keycloakDatabaseWasRunning -and $keycloakWasRunning) {
            # Do not restart Keycloak while Compose is starting its database;
            # stop it first so depends_on starts it once after PostgreSQL is
            # healthy and no bootstrap transaction is interrupted.
            Invoke-Docker `
                -Label 'lifecycle:stop-keycloak-before-database-recovery' `
                -Arguments (@($sharedComposeArgs) + @('stop', 'keycloak'))
        }
        Invoke-Docker -Arguments (@($sharedComposeArgs) + @('up', '-d', '--no-build') + $sharedInfrastructureServices)
        Invoke-Docker -Arguments (@($composeArgs) + @('up', '-d', '--no-deps', '--no-build') + $services)
        & (Join-Path (Join-Path $PSScriptRoot 'test') 'Test-EveryArrowDockerReadiness.ps1') -InstallRoot $InstallRoot `
            -ReleaseVersion ([string]$release.releaseVersion) -DockerPath $DockerPath -HealthTimeoutSeconds $HealthTimeoutSeconds `
            -RequireCleanDemoTarget:$RequireCleanDemoTarget
    }
    'Stop' {
        Invoke-Docker -Arguments (@($composeArgs) + @('stop') + $services)
        Stop-SharedInfrastructure
        Remove-ReleaseScopedInfrastructureContainers `
            -InfrastructureServices @(Get-ReleaseScopedInfrastructureServices)
    }
    'Status' { Invoke-Docker -Arguments (@($composeArgs) + @('ps')) }
    'Ready' {
        & (Join-Path (Join-Path $PSScriptRoot 'test') 'Test-EveryArrowDockerReadiness.ps1') -InstallRoot $InstallRoot `
            -ReleaseVersion ([string]$release.releaseVersion) -DockerPath $DockerPath -HealthTimeoutSeconds $HealthTimeoutSeconds `
            -RequireCleanDemoTarget:$RequireCleanDemoTarget
    }
    'ResetDemoTarget' {
        $environmentPath = Join-Path $InstallRoot '.env'
        $database = Get-DotEnvValue -Path $environmentPath -Name 'EVERYARROW_DEMO_TARGET_DB'
        $role = Get-DotEnvValue -Path $environmentPath -Name 'EVERYARROW_DB_DEMO_USER'
        $adminUser = Get-DotEnvValue -Path $environmentPath -Name 'POSTGRES_USER'
        Assert-EveryArrowDemoTargetBoundary -Database $database -Role $role

        $identity = Assert-EveryArrowDemoTargetRegistryIdentity -Rows @(
            Invoke-PostgresSql -Database 'EveryArrow' -AdminUser $adminUser `
                -Query (New-EveryArrowDemoTargetRegistryIdentitySql) -Label 'verify-demo-target-registry'
        )
        Invoke-PostgresSql -Database $database -AdminUser $adminUser `
            -Query (New-EveryArrowDemoTargetResetSql -Database $database -Role $role) `
            -Label 'reset-demo-target' | Out-Null
        $readiness = Assert-EveryArrowDemoTargetCleanReadiness -Database $database -Role $role -QueryInvoker {
            param($Query)
            Invoke-PostgresSql -Database $database -AdminUser $adminUser -Query $Query -Label 'verify-clean-demo-target'
        }
        [pscustomobject][ordered]@{
            action = 'ResetDemoTarget'
            status = 'SUCCESS'
            registryIdentity = $identity
            cleanReadiness = $readiness
        }
    }
}
