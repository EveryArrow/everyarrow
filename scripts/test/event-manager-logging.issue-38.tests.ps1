# In-memory release generation and source contracts only. No Docker or builds.
$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest
$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot '../..')).Path
Import-Module (Join-Path $repoRoot 'scripts/build/lib/EveryArrowDockerRelease.psm1') -Force

function Get-EventManagerLogging([string]$Compose) {
    $service = [regex]::Match($Compose, '(?ms)^  event-manager:\r?\n(.*?)(?=^  [a-z][a-z-]*:|^networks:|\z)')
    if (!$service.Success) { throw 'Missing Event Manager service.' }
    $logging = [regex]::Match($service.Groups[1].Value,
        '(?m)^    logging:\s+driver: (?<driver>[^\r\n]+)\s+options:\s+max-size: "(?<size>[^"]+)"\s+max-file: "(?<count>[^"]+)"')
    if (!$logging.Success) { throw 'Missing bounded Event Manager Docker logging.' }
    return @{
        driver = $logging.Groups['driver'].Value
        size = $logging.Groups['size'].Value
        count = $logging.Groups['count'].Value
    }
}

$installer = Get-Content (Join-Path $repoRoot 'builds/everyarrow-installer/bin/create-everyarrow.mjs') -Raw
$baseLogging = Get-EventManagerLogging $installer
if ($baseLogging.driver -cne 'json-file' -or $baseLogging.size -cne '4g' -or $baseLogging.count -cne '5') {
    throw 'Base installation must retain five Event Manager logs of up to 4 GiB each.'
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
foreach ($includeRunner in @($false, $true)) {
    $descriptor = Get-EveryArrowApplicationReleaseDescriptor -ReleaseVersion '1.2.3' `
        -AvailableServices @('event-manager', 'console-ui', 'dittoe-runner') -IncludeDockerRunner $includeRunner
    $compose = New-EveryArrowApplicationReleaseComposeOverride -Descriptor $descriptor @resources
    $releaseLogging = Get-EventManagerLogging $compose
    foreach ($key in @('driver', 'size', 'count')) {
        if ($releaseLogging[$key] -cne $baseLogging[$key]) {
            throw "Staged release must preserve the base Event Manager log policy: $key."
        }
    }
    if ($compose -match '(?ms)^  dittoe-runner:\r?\n.*?^    logging:') {
        throw 'Event Manager logging must not override the independent Runner policy.'
    }
}
Write-Host 'Event Manager base/release logging contracts passed (issue #38).'
