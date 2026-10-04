[CmdletBinding()]
param(
    [string]$InstallRoot = "",
    [string]$DevelopmentAuthorityBundle = '',
    [switch]$DevelopmentCompile,
    [ValidateSet("Auto", "Full")][string]$Mode = "Auto",
    [ValidateSet("All", "Pre", "Post")][string]$Phase = "All",
    [ValidateSet("everyarrow-public")]
    [string]$Surface = "everyarrow-public",
    [ValidateSet('DOCKER', 'EC2')][string]$RunnerTarget = 'DOCKER',
    [string]$WorkspaceRoot = "",
    [string]$ProductRoot = "",
    [string]$MavenPath = "",
    [string]$MavenRepository = "",
    [string]$DockerPath = "",
    [string]$ConfigurationPath = "",
    [string]$ReleaseVersion = "",
    [string]$ArchiveRoot = "",
    [int64]$MaximumImageArchiveBytes = 1200000000,
    [ValidateRange(0, 3600)][int]$HealthTimeoutSeconds = 180,
    [string[]]$RebuildStage = @(),
    [switch]$ListStages,
    [switch]$ResetState,
    [switch]$SkipBuild,
    [switch]$SkipTests,
    [switch]$SkipConsole,
    [switch]$RunConsoleLint,
    [switch]$QuickDev,
    [switch]$CandidateOnly,
    [switch]$DetailedOutput,
    [switch]$NoCompletionTone
)

$ErrorActionPreference = "Stop"
Set-StrictMode -Version Latest
$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot '..\..')).Path
Import-Module (Join-Path $PSScriptRoot "lib\EveryArrowDockerRepackage.psm1") -Force
Import-Module (Join-Path $PSScriptRoot "lib\EveryArrowDockerRelease.psm1") -Force

function Send-ReleaseCompletionTone {
    param([Parameter(Mandatory)][bool]$Succeeded)
    if ($NoCompletionTone -or $ListStages) { return }
    $frequency = if ($Succeeded) { 880 } else { 440 }
    # Use the Windows audio device; terminal/console beeps can be inaudible.
    $stream = [IO.MemoryStream]::new()
    $writer = [IO.BinaryWriter]::new($stream)
    $player = $null
    try {
        $sampleRate = 22050
        $sampleCount = $sampleRate * 3
        $dataBytes = $sampleCount * 2
        $writer.Write([Text.Encoding]::ASCII.GetBytes('RIFF'))
        $writer.Write([int](36 + $dataBytes))
        $writer.Write([Text.Encoding]::ASCII.GetBytes('WAVEfmt '))
        $writer.Write([int]16)
        $writer.Write([int16]1) # PCM
        $writer.Write([int16]1) # mono
        $writer.Write([int]$sampleRate)
        $writer.Write([int]($sampleRate * 2))
        $writer.Write([int16]2)
        $writer.Write([int16]16)
        $writer.Write([Text.Encoding]::ASCII.GetBytes('data'))
        $writer.Write([int]$dataBytes)
        for ($sample = 0; $sample -lt $sampleCount; $sample++) {
            $writer.Write([int16](6000 * [Math]::Sin(2 * [Math]::PI * $frequency * $sample / $sampleRate)))
        }
        $writer.Flush()
        $stream.Position = 0
        $player = [System.Media.SoundPlayer]::new($stream)
        $player.PlaySync()
    } catch {
        try { [Console]::Beep($frequency, 3000) }
        catch { Write-Warning 'Completion audio unavailable; check the build result above.' }
    } finally {
        if ($null -ne $player) { $player.Dispose() }
        $writer.Dispose()
        $stream.Dispose()
    }
}

if ($Phase -ne "All") { throw "The legacy -Phase Pre/Post split has been replaced by resumable named stages. Use -ListStages and -RebuildStage." }
if ($SkipConsole) { throw "-SkipConsole cannot create a complete customer release. Use -RebuildStage to limit work while preserving all release images." }
if ($SkipBuild) { Write-Warning "-SkipBuild is obsolete. Successful stages resume automatically; use -RebuildStage to invalidate one stage." }
if ($QuickDev) { Write-Warning "-QuickDev is obsolete for releases. BuildKit caches dependencies without mutable host build output." }
if (![string]::IsNullOrWhiteSpace($MavenPath) -or ![string]::IsNullOrWhiteSpace($MavenRepository)) {
    Write-Warning "Host Maven settings are ignored. Maven runs only inside the pinned Docker builder."
}

if ([string]::IsNullOrWhiteSpace($ConfigurationPath)) {
    $configName = if (!$DevelopmentCompile -and [string]::IsNullOrWhiteSpace($DevelopmentAuthorityBundle)) { 'ea-docker-local-release.json' } else { 'ea-docker-development-build.json' }
    $ConfigurationPath = Join-Path ([Environment]::GetFolderPath("LocalApplicationData")) "EveryArrow\$configName"
}
$InstallRoot = Resolve-EveryArrowReleaseInstallRoot -InstallRoot $InstallRoot -ConfigurationPath $ConfigurationPath
$InstallRoot = Assert-GeneratedInstallRoot -InstallRoot $InstallRoot
Save-EveryArrowReleaseConfiguration -InstallRoot $InstallRoot -ConfigurationPath $ConfigurationPath

$stagedReleasePath = Join-Path $PSScriptRoot "Invoke-EveryArrowDockerStagedRelease.ps1"
$stagedReleaseArguments = @{
    InstallRoot = $InstallRoot
    Surface = $Surface
    RunnerTarget = $RunnerTarget
    HealthTimeoutSeconds = $HealthTimeoutSeconds
}
foreach ($valueArgument in @(
    @{ name = "WorkspaceRoot"; value = $WorkspaceRoot },
    @{ name = "ProductRoot"; value = $ProductRoot },
    @{ name = "DevelopmentAuthorityBundle"; value = $DevelopmentAuthorityBundle },
    @{ name = "DockerPath"; value = $DockerPath },
    @{ name = "ReleaseVersion"; value = $ReleaseVersion },
    @{ name = "ArchiveRoot"; value = $ArchiveRoot }
)) {
    if (![string]::IsNullOrWhiteSpace([string]$valueArgument.value)) {
        $stagedReleaseArguments[$valueArgument.name] = [string]$valueArgument.value
    }
}
$stagedReleaseArguments["MaximumImageArchiveBytes"] = $MaximumImageArchiveBytes
if ($RebuildStage.Count -gt 0) { $stagedReleaseArguments["RebuildStage"] = @($RebuildStage) }
foreach ($switchArgument in @(
    @{ name = "ListStages"; enabled = $ListStages },
    @{ name = "DevelopmentCompile"; enabled = $DevelopmentCompile },
    @{ name = "ResetState"; enabled = $ResetState },
    @{ name = "SkipTests"; enabled = $SkipTests },
    @{ name = "RunConsoleLint"; enabled = $RunConsoleLint },
    @{ name = "CandidateOnly"; enabled = $CandidateOnly },
    @{ name = "DetailedOutput"; enabled = $DetailedOutput }
)) {
    if ($switchArgument.enabled) { $stagedReleaseArguments[$switchArgument.name] = $true }
}

$succeeded = $false
try {
    & $stagedReleasePath @stagedReleaseArguments
    $succeeded = $true
} finally {
    Send-ReleaseCompletionTone -Succeeded $succeeded
}
