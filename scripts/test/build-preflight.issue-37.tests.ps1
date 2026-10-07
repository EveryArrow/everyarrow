$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest
Import-Module (Join-Path $PSScriptRoot '../build/lib/EveryArrowBuildPreflight.psm1') -Force
$count = 0
foreach ($case in @(
    @{Ready=$true; FreeBytes=100GB; Reject=$false},
    @{Ready=$true; FreeBytes=(100GB-1); Reject=$true},
    @{Ready=$true; FreeBytes=7.2GB; Reject=$true},
    @{Ready=$false; FreeBytes=$null; Reject=$true},
    @{Ready=$true; FreeBytes=$null; Reject=$true}
)) {
    $rejected = $false
    try { Assert-EveryArrowBuildDiskSpace -Volumes @([pscustomobject]@{Name='synthetic';Ready=$case.Ready;FreeBytes=$case.FreeBytes}) }
    catch { $rejected = $true }
    if ($rejected -ne $case.Reject) { throw 'Incorrect storage gate result.' }
    $count++
}
$rejected = $false
try {
    Assert-EveryArrowBuildDiskSpace -Volumes @(
        [pscustomobject]@{Name='source';Ready=$true;FreeBytes=200GB},
        [pscustomobject]@{Name='docker';Ready=$true;FreeBytes=5GB}
    )
} catch { $rejected = $true }
if (!$rejected) { throw 'A full Docker volume must block a build even when source storage is healthy.' }
Write-Host "PASS: $($count+1) storage preflight checks. No Docker, build or cleanup executed."
