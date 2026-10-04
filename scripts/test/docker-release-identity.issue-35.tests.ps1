# Generated Compose and command fixtures only; no Docker, build or Git operations.
$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest
$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot '../..')).Path
Import-Module (Join-Path $repoRoot 'scripts/build/lib/EveryArrowDockerRelease.psm1') -Force
$script:assertions = 0
function Assert-True([bool]$Condition, [string]$Message) {
    $script:assertions++
    if (!$Condition) { throw $Message }
}
function Get-ServiceBlock([string]$Compose, [string]$Service) {
    $match = [regex]::Match($Compose, "(?ms)^  $([regex]::Escape($Service)):\n(.*?)(?=^  [a-z][a-z-]*:|^networks:)")
    Assert-True $match.Success "Missing service $Service."
    return $match.Groups[1].Value
}
$resources = @{
    BaseDefaultNetwork = 'customer_default'
    BaseBrokerNetwork = 'customer_broker'
    BaseIdentityNetwork = 'customer_identity'
    BasePostgresVolume = 'customer_database'
    BaseKeycloakPostgresVolume = 'customer_auth_database'
    BaseArtemisVolume = 'customer_messages'
    BaseEventManagerIdentityVolume = 'customer_event-manager-identity'
    BaseRunnerIdentityVolume = 'customer_dittoe-runner-identity'
}
$composeByVersion = @{}
foreach ($version in @('1.2.3', '1.2.4')) {
    $descriptor = Get-EveryArrowApplicationReleaseDescriptor -ReleaseVersion $version `
        -AvailableServices @('event-manager', 'console-ui', 'dittoe-runner') -IncludeDockerRunner $true
    $compose = New-EveryArrowApplicationReleaseComposeOverride -Descriptor $descriptor @resources
    $composeByVersion[$version] = $compose
    $hostBlock = Get-ServiceBlock $compose 'event-manager'
    $workerBlock = Get-ServiceBlock $compose 'dittoe-runner'
    Assert-True ($hostBlock -match 'volumes: !override\n      - type: volume\n        source: event-manager-identity\n        target: /var/lib/everyarrow/identity') 'Host release must retain its private runtime identity mount.'
    Assert-True ($workerBlock -match 'volumes: !override\n      - type: volume\n        source: dittoe-runner-identity\n        target: /var/lib/everyarrow/identity') 'Worker release must retain its separate runtime identity mount.'
    Assert-True ($hostBlock -notmatch 'source: dittoe-runner-identity') 'Host must not consume worker keys.'
    Assert-True ($workerBlock -notmatch 'source: event-manager-identity') 'Worker must not consume host keys.'
    Assert-True ($hostBlock -match 'target: /opt/everyarrow/event-manager/config\n        read_only: true') 'Runtime config must stay read-only.'
    Assert-True ($workerBlock -match 'source: ./everyarrow-workspace\n        target: /workspace') 'Worker workspace must remain available.'
    Assert-True ($compose -match "(?m)^  event-manager-identity:\n    external: true\n    name: 'customer_event-manager-identity'") 'Release must reuse the base host volume.'
    Assert-True ($compose -match "(?m)^  dittoe-runner-identity:\n    external: true\n    name: 'customer_dittoe-runner-identity'") 'Release must reuse the base worker volume.'
}
Assert-True (($composeByVersion['1.2.3'] -split 'volumes:\n', 2)[1] -ceq ($composeByVersion['1.2.4'] -split 'volumes:\n', 2)[1]) 'Upgrade and rollback must resolve to the same durable volumes.'
$withoutWorker = Get-EveryArrowApplicationReleaseDescriptor -ReleaseVersion '1.2.3' `
    -AvailableServices @('event-manager', 'console-ui') -IncludeDockerRunner $false
$compose = New-EveryArrowApplicationReleaseComposeOverride -Descriptor $withoutWorker @resources
Assert-True ($compose -notmatch '(?ms)^services:.*?^  dittoe-runner:.*?^networks:') 'A deployment without a worker must not add a worker service.'
Assert-True ((Get-ServiceBlock $compose 'event-manager') -match 'source: event-manager-identity') 'Host identity is required even without a worker.'
foreach ($badResources in @(
    @{ BaseEventManagerIdentityVolume = 'customer_dittoe-runner-identity' },
    @{ BaseRunnerIdentityVolume = 'customer_database' },
    @{ BaseEventManagerIdentityVolume = '' },
    @{ BaseRunnerIdentityVolume = '' }
)) {
    $arguments = $resources.Clone()
    foreach ($key in $badResources.Keys) { $arguments[$key] = $badResources[$key] }
    $rejected = $false
    try { $null = New-EveryArrowApplicationReleaseComposeOverride -Descriptor $withoutWorker @arguments } catch { $rejected = $true }
    Assert-True $rejected 'Missing or shared identity resources must fail before deployment.'
}
# Execute the controller's real bounded preparation section with a recording transport.
$controller = Get-Content (Join-Path $repoRoot 'scripts/build/Invoke-EveryArrowDockerApplicationRelease.ps1') -Raw
$section = [regex]::Match($controller, "(?s)    if \(\`$availableServices -notcontains 'installation-identity-permissions'\).*?(?=    \`$candidateStarted = \`$true)")
Assert-True $section.Success 'Missing identity preparation before candidate startup.'
$prepare = [scriptblock]::Create($section.Value)
$script:commands = @()
function Invoke-DockerCommand([string]$Label, [string[]]$Arguments) {
    $script:commands += ,@($Arguments)
    if ($script:failPreparation) { throw 'fixture permissions failure' }
}
$composePath = 'fixture/docker-compose.yml'
$availableServices = @('installation-identity-permissions')
$script:failPreparation = $false
& $prepare
Assert-True (($script:commands[0] -join '|') -ceq "compose|-f|$composePath|run|--rm|--no-deps|installation-identity-permissions") 'Preparation must run synchronously in the base project, without Docker socket mounting or dependency startup.'
$script:failPreparation = $true
$rejected = $false
try { & $prepare } catch { $rejected = $_.Exception.Message -ceq 'fixture permissions failure' }
Assert-True $rejected 'Preparation failure must stop startup.'
$availableServices = @()
$script:commands = @()
$rejected = $false
try { & $prepare } catch { $rejected = $true }
Assert-True ($rejected -and $script:commands.Count -eq 0) 'An old deployment without the permissions owner must fail before a command is sent.'
Write-Output "PASS: $script:assertions Docker release identity assertions."
