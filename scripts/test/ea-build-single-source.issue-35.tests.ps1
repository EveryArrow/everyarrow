# Isolated command-binding and source-selection fixtures. Never invoke builds or tools.
$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest
$productCheckout = (Resolve-Path (Join-Path $PSScriptRoot '../..')).Path
$tokens = $null
$errors = $null
$entry = [Management.Automation.Language.Parser]::ParseFile(
    (Join-Path $productCheckout 'scripts/build/ea-build.ps1'), [ref]$tokens, [ref]$errors)
if ($errors.Count) { throw 'Build entrypoint does not parse.' }
$bindingOnly = [scriptblock]::Create($entry.ParamBlock.Extent.Text + "`n'accepted'")
if ((& $bindingOnly -Build DOCKER -Runner DOCKER) -ne 'accepted') { throw 'Existing Docker command was rejected.' }
foreach ($arguments in @(@{ Build = 'LOCAL'; Runner = 'DOCKER' }, @{ Build = 'DOCKER'; Runner = 'NONE' })) {
    $rejected = $false
    try { $null = & $bindingOnly @arguments } catch { $rejected = $true }
    if (!$rejected) { throw 'Unsupported build/runner target was accepted.' }
}

# Execute only the actual source-selection/fingerprint statements, with all I/O mocked.
$staged = [Management.Automation.Language.Parser]::ParseFile(
    (Join-Path $productCheckout 'scripts/build/Invoke-EveryArrowDockerStagedRelease.ps1'), [ref]$tokens, [ref]$errors)
if ($errors.Count) { throw 'Staged controller does not parse.' }
$repoRoot = Join-Path ([IO.Path]::GetTempPath()) 'ea-invoking-controller'
$ProductRoot = Join-Path ([IO.Path]::GetTempPath()) 'ea-selected-product'
$Surface = 'everyarrow-public'
$fingerprints = @{}
$script:surfaceReadRoot = $null
function Resolve-EveryArrowSurface {
    param([string]$ProductRoot, [string]$Surface)
    $script:surfaceReadRoot = $ProductRoot
    return [pscustomobject]@{ plugins = @([pscustomobject]@{
        runtimeId = 'security'; root = (Join-Path $ProductRoot 'plugins/security')
    }) }
}
function Get-EveryArrowRelativeChildPath {
    param([string]$ParentPath, [string]$ChildPath)
    $relative = [IO.Path]::GetRelativePath($ParentPath, $ChildPath)
    if ($relative -match '^\.\.') { throw 'Plugin selected from another checkout.' }
    return $relative
}
function Get-GitTreeFingerprint {
    param([string]$Repository, [string]$Path)
    return @{ repository = $Repository; path = $Path }
}
function Get-EveryArrowReleaseFingerprint {
    param([hashtable]$Definition)
    return $Definition
}
foreach ($pattern in @(
    '^\$surfaceDefinition = Resolve-EveryArrowSurface ',
    '^foreach \(\$plugin in \$surfaceDefinition\.plugins\)',
    '^\$fingerprints\["Database"\] ='
)) {
    $statements = @($staged.EndBlock.Statements | Where-Object { $_.Extent.Text -match $pattern })
    if ($statements.Count -ne 1) { throw "Expected one source-selection statement: $pattern" }
    . ([scriptblock]::Create($statements[0].Extent.Text))
}
if ($script:surfaceReadRoot -ne $ProductRoot) { throw 'Surface came from the invoking checkout.' }
foreach ($sourceAsset in @(
    $fingerprints['Plugin:security'].tree,
    $fingerprints['Plugin:security'].legalBoundary,
    $fingerprints.Database.migrations,
    $fingerprints.Database.manualMigrationInputs,
    $fingerprints.Database.platformSeeds,
    $fingerprints.Database.finance,
    $fingerprints.Database.packaging[1],
    $fingerprints.Database.adventureWorksSeed
)) {
    if ($sourceAsset.repository -ne $ProductRoot) { throw "Product asset read from another checkout: $($sourceAsset.path)" }
}
if ($fingerprints.Database.packaging[0].repository -ne $repoRoot) {
    throw 'Controller implementation provenance was lost.'
}
Write-Host 'Build command binding and selected-product source fixtures passed.'
