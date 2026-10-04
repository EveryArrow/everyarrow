# Static customer build-contract checks: no builds, Git writes or live services.
$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest
$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot '..\..')).Path
Import-Module (Join-Path $repoRoot 'scripts/build/lib/EveryArrowDockerRepackage.psm1') -Force
Import-Module (Join-Path $repoRoot 'scripts/build/lib/EveryArrowDockerSourceBuild.psm1') -Force
$assertions = 0

function Assert-CustomerContract {
    param([bool]$Condition, [string]$Message)
    if (!$Condition) { throw $Message }
    $script:assertions += 1
}

$resolvedPublicSurface = Resolve-EveryArrowSurface -ProductRoot $repoRoot -Surface 'everyarrow-public'
$publicDockerfile = Get-EveryArrowEventManagerDockerfile -Plugins @($resolvedPublicSurface.plugins) `
    -CoreRevision 'core-sha' -InternalsRevision 'internals-sha' -SurfaceId 'everyarrow-public' -ReleaseVersion '0.6.1'
$contractCopies = @([regex]::Matches($publicDockerfile, 'COPY --from=plugin-\S+ src/main/resources/META-INF/everyarrow/plugin\.json'))
Assert-CustomerContract ($contractCopies.Count -eq ($resolvedPublicSurface.plugins.Count - 1)) 'The real customer surface must supply every selected cross-plugin health contract and no others.'
Assert-CustomerContract ($publicDockerfile -match '/src/plugins/everyarrow-console-plugin/pom\.xml') 'Resolved surface directory names must match committed snapshot directory names.'
Assert-CustomerContract ($publicDockerfile -match '/src/plugins/dittoe-swarm-controller-plugin/pom\.xml') 'The swarm runtime id must retain its canonical source directory.'
Assert-CustomerContract ($publicDockerfile -notmatch 'plugin-contracts|ea-operations|marketing|demo-webhook') 'The real customer surface must not require internal plugin manifests.'

$monitorOnly = @([pscustomobject]@{ runtimeId = 'plugin-health-monitor'; artifactId = 'plugin-health-monitor' })
$monitorDockerfile = Get-EveryArrowEventManagerDockerfile -Plugins $monitorOnly `
    -CoreRevision 'core-sha' -InternalsRevision 'internals-sha' -SurfaceId 'monitor-only' -ReleaseVersion '0.6.1'
Assert-CustomerContract ($monitorDockerfile -notmatch 'COPY --from=plugin-\S+ src/main/resources') 'A monitor-only selection must not add fallback external contracts.'
Assert-CustomerContract ($monitorDockerfile -match '-Deveryarrow\.health\.contractManifests=/src/plugins/plugin-health-monitor/src/main/resources/META-INF/everyarrow/plugin\.json test') 'A monitor-only selection must still test its own manifest.'

foreach ($invalidPlugin in @(
    [pscustomobject]@{ runtimeId = 'plugin-health-monitor'; artifactId = 'plugin-health-monitor'; sourceDirectory = '../marketing' },
    [pscustomobject]@{ runtimeId = 'plugin-health-monitor'; artifactId = 'plugin-health-monitor'; sourceDirectory = '..' },
    [pscustomobject]@{ runtimeId = 'bad;command'; artifactId = 'plugin-health-monitor' }
)) {
    $invalidPluginRejected = $false
    try {
        Get-EveryArrowEventManagerDockerfile -Plugins @($invalidPlugin) `
            -CoreRevision 'core-sha' -InternalsRevision 'internals-sha' -SurfaceId 'invalid' -ReleaseVersion '0.6.1' | Out-Null
    } catch {
        $invalidPluginRejected = $true
    }
    Assert-CustomerContract $invalidPluginRejected 'Traversal and command characters in plugin context/directory names must be rejected.'
}

$healthCoverage = Get-Content -LiteralPath (Join-Path $repoRoot 'plugins/plugin-health-monitor/src/test/java/com/everyarrow/eventengine/plugins/healthmonitor/PluginHealthManifestCoverageTest.java') -Raw
Assert-CustomerContract ($healthCoverage -match 'everyarrow\.health\.contractManifests') 'Health tests must consume the committed build selection.'
Assert-CustomerContract ($healthCoverage -match 'builds/event-manager-surfaces/everyarrow-public\.json') 'Local health tests must derive their selection from the canonical customer surface.'
Assert-CustomerContract ($healthCoverage -notmatch 'ea-operations|marketing|demo-webhook') 'Customer Java tests must not require internal plugin source.'

$selectedPaths = @($resolvedPublicSurface.plugins | ForEach-Object {
    '/src/plugins/' + (Split-Path -Leaf $_.root) + '/src/main/resources/META-INF/everyarrow/plugin.json'
})
$property = [regex]::Match($publicDockerfile, '-Deveryarrow\.health\.contractManifests=([^\s]+)')
Assert-CustomerContract $property.Success 'The customer health test must receive its exact committed selection.'
Assert-CustomerContract ($property.Groups[1].Value -ceq ($selectedPaths -join ',')) 'The Java health test input must match the resolved product surface exactly.'
foreach ($plugin in $resolvedPublicSurface.plugins) {
    $manifest = Get-Content -LiteralPath $plugin.document -Raw | ConvertFrom-Json
    Assert-CustomerContract ($manifest.plugin.id -ceq $plugin.runtimeId) 'Manifest identity must match the selected runtime id.'
    Assert-CustomerContract ($null -ne $manifest.plugin.health.PSObject.Properties['requiredServices']) 'Every selected customer plugin must declare requiredServices.'
    Assert-CustomerContract ($null -ne $manifest.plugin.health.PSObject.Properties['requiredConfig']) 'Every selected customer plugin must declare requiredConfig.'
}
$imageBuild = Get-Content -LiteralPath (Join-Path $repoRoot 'scripts/build/Invoke-EveryArrowDockerImageBuild.ps1') -Raw
Assert-CustomerContract ($imageBuild -notmatch '"plugin-contracts=|"ea-internals=') 'Event Manager health tests must not expose a broad private source context.'
$staged = Get-Content -LiteralPath (Join-Path $repoRoot 'scripts/build/Invoke-EveryArrowDockerStagedRelease.ps1') -Raw
Assert-CustomerContract ($staged -match 'manifests = @\(\$surfaceDefinition\.plugins') 'Health fingerprints must follow the selected surface.'
Write-Host "Customer plugin health-contract static checks passed: $assertions assertions."
