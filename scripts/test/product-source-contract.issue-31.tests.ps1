# Exercises canonical source resolution and generated build inputs without builds or Git writes.
$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest
$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot '../..')).Path
Import-Module (Join-Path $repoRoot 'scripts/build/lib/EveryArrowDockerRepackage.psm1') -Force
Import-Module (Join-Path $repoRoot 'scripts/build/lib/EveryArrowDockerSourceBuild.psm1') -Force
Import-Module (Join-Path $repoRoot 'scripts/build/lib/EveryArrowBuildEnvironment.psm1') -Force

function Assert-True {
    param([bool]$Condition, [string]$Message)
    if (!$Condition) { throw $Message }
}

$surface = Resolve-EveryArrowSurface -ProductRoot $repoRoot -Surface 'everyarrow-public'
Assert-True ($surface.plugins.Count -eq 6) 'The selected customer surface must retain six plugins.'
foreach ($plugin in $surface.plugins) {
    Assert-True ([string]$plugin.source -like 'plugins/*') 'Plugin sources must be product-relative.'
    Assert-PathWithinRoot -Root $repoRoot -Path $plugin.root | Out-Null
}
$eventManager = Get-EveryArrowEventManagerDockerfile -Plugins $surface.plugins -CoreRevision 'product-sha' `
    -InternalsRevision 'product-sha' -SurfaceId 'everyarrow-public' -ReleaseVersion '0.6.1'
$runner = Get-EveryArrowDittoeRunnerArtifactDockerfile
$console = Get-EveryArrowConsoleDockerfile -UiRevision 'product-sha' -ReleaseVersion '0.6.1'
Assert-True ($eventManager -match 'COPY --from=product \. \.') 'Event Manager must build the canonical reactor.'
Assert-True ($eventManager -match 'COPY --from=product plugins/LICENSE /src/plugins/LICENSE') 'Plugin stages must receive their existing shared legal boundary.'
Assert-True ($eventManager -notmatch 'COPY --from=installation-authorization') 'The shared client must not be copied from a second source.'
Assert-True ($runner -match 'COPY --from=product installation-authorization/') 'Runner must build the same authorization source.'
Assert-True ($console -match 'console-source') 'Console must keep its isolated customer source context.'
foreach ($generated in @($eventManager, $runner, $console)) {
    Assert-True ($generated -notmatch 'everyarrow-private|everyarrow-ui|ea-internals|marketing|site/') 'Generated build inputs must not depend on excluded repositories or website code.'
}
$configuration = Read-EveryArrowBuildEnvironment -Path (Join-Path $repoRoot 'target/nonexistent-source-closure-test.env') -RepositoryRoot $repoRoot
Assert-True ($configuration.values.EA_BUILD_PRODUCT_ROOT -eq $repoRoot) 'Default build source must be the current checkout.'
Assert-True (!$configuration.values.ContainsKey('EA_BUILD_EVERYARROW_PRIVATE_ROOT')) 'A private core must not remain a second source owner.'
Assert-True (!$configuration.values.ContainsKey('EA_BUILD_EVERYARROW_UI_ROOT')) 'Console must not require a sibling UI repository.'
$invocationSource = Get-Content -LiteralPath (Join-Path $repoRoot 'scripts/build/ea-invoke.ps1') -Raw
Assert-True ($invocationSource -notmatch 'ea-start-environment\.ps1') 'Customer invocation must not require excluded native development startup.'
Assert-True ($invocationSource.Contains('Native development startup is outside this release flow.')) 'Unsupported native startup must fail explicitly.'
$environmentExample = Get-Content -LiteralPath (Join-Path $repoRoot 'scripts/build/ea-build.env.example') -Raw
Assert-True ($environmentExample.Contains('EA_BUILD_PRODUCT_ROOT=')) 'The environment example must expose the canonical product root.'
Assert-True ($environmentExample -notmatch 'EA_BUILD_EVERYARROW_PRIVATE_ROOT|EA_BUILD_EVERYARROW_UI_ROOT') 'The example must not recreate split source ownership.'

# Exercise the resolver on malformed manifests, using current plugin source as fixture input.
$temporaryRoot = Join-Path ([IO.Path]::GetTempPath()) ('everyarrow-source-closure-' + [Guid]::NewGuid().ToString('N'))
$manifestRoot = Join-Path $temporaryRoot 'builds/event-manager-surfaces'
New-Item -ItemType Directory -Path $manifestRoot -Force | Out-Null
try {
    foreach ($invalidSource in @('../ea-internals/plugins/security', 'plugins/../../outside')) {
        $manifest = @{ surfaceId = 'invalid'; plugins = @(@{ name = 'security'; artifactId = 'security-plugin'; source = $invalidSource; required = $true }) }
        $manifest | ConvertTo-Json -Depth 5 | Set-Content -LiteralPath (Join-Path $manifestRoot 'invalid.json')
        $rejected = $false
        try { Resolve-EveryArrowSurface -ProductRoot $temporaryRoot -Surface 'invalid' | Out-Null } catch { $rejected = $true }
        Assert-True $rejected 'The source resolver must reject an external repository or path traversal.'
    }
} finally {
    # Check the absolute target before recursive cleanup; use one shell end to end.
    $resolvedTemporary = [IO.Path]::GetFullPath($temporaryRoot)
    $temporaryParent = [IO.Path]::GetFullPath([IO.Path]::GetTempPath()).TrimEnd('\', '/') + [IO.Path]::DirectorySeparatorChar
    if (!$resolvedTemporary.StartsWith($temporaryParent, [StringComparison]::OrdinalIgnoreCase)) { throw 'Unsafe temporary cleanup target.' }
    Remove-Item -LiteralPath $resolvedTemporary -Recurse -Force
}
Write-Host 'Canonical source resolution and generated build-context checks passed; database/artifact closure is a separate release gate.'
