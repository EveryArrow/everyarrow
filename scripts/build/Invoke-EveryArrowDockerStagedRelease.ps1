[CmdletBinding()]
param(
    [Parameter(Mandatory)][string]$InstallRoot,
    [string]$DevelopmentAuthorityBundle = '',
    [switch]$DevelopmentCompile,
    [string]$WorkspaceRoot = "",
    [string]$ProductRoot = "",
    [ValidateSet("everyarrow-public")]
    [string]$Surface = "everyarrow-public",
    [string]$ReleaseVersion = "",
    [string]$DockerPath = "",
    [string]$ArchiveRoot = "",
    [ValidateSet('DOCKER', 'EC2')][string]$RunnerTarget = 'DOCKER',
    [int64]$MaximumImageArchiveBytes = 1200000000,
    [ValidateRange(0, 3600)][int]$HealthTimeoutSeconds = 180,
    [string[]]$RebuildStage = @(),
    [switch]$ListStages,
    [switch]$ResetState,
    [switch]$SkipTests,
    [switch]$RunConsoleLint,
    [switch]$CandidateOnly,
    [switch]$DetailedOutput
)

$ErrorActionPreference = "Stop"
Set-StrictMode -Version Latest

$script:releaseDashboardEnabled = $false
$script:releaseDashboardLabels = [ordered]@{}
$script:releaseDashboardSummaries = [Collections.Generic.List[string]]::new()

function Initialize-ReleaseDashboard {
    param([Parameter(Mandatory)][string]$Version)

    $script:releaseDashboardEnabled = !$DetailedOutput -and
        [Environment]::UserInteractive -and
        $Host.Name -eq 'ConsoleHost' -and
        ![Console]::IsOutputRedirected
    $script:releaseDashboardLabels = [ordered]@{
        'Installer' = 'Installer and source plan'
        'Artifact:dittoe-runner' = 'DITTOE Runner artifact'
        'Validate:dittoe-runner' = 'Validate runner artifact'
        'Database' = 'Database'
        'Image:infrastructure' = 'Infrastructure image'
        'Image:event-manager' = 'Event Manager image'
        'Image:console' = 'Console image'
    }
    if ($RunnerTarget -eq 'DOCKER') { $script:releaseDashboardLabels['Image:dittoe-runner'] = 'DITTOE Runner image' }
    $script:releaseDashboardLabels['Activate'] = 'Activate'
    $script:releaseDashboardLabels['Health'] = 'Health'
    $script:releaseDashboardLabels['Archive'] = 'Archive'
    $script:releaseDashboardLabels['Retention'] = 'Retention'
    if (!$script:releaseDashboardEnabled) { return }
    Start-EveryArrowBuildDashboard -Title "EveryArrow Docker Release $Version" `
        -Stages @($script:releaseDashboardLabels.Values)
}

function Update-ReleaseDashboardStage {
    param(
        [Parameter(Mandatory)][string]$Stage,
        [Parameter(Mandatory)][ValidateSet('WAITING', 'RUNNING', 'SUCCESS', 'FAILURE', 'RESUMED', 'SKIPPED')][string]$Status,
        [datetime]$StartedAt = [datetime]::MinValue,
        [double]$ElapsedSeconds = -1
    )

    if (!$script:releaseDashboardEnabled -or !$script:releaseDashboardLabels.Contains($Stage)) { return }
    Update-EveryArrowBuildStage -Name ([string]$script:releaseDashboardLabels[$Stage]) -Status $Status
}

function Write-ReleaseDashboardSummaries {
    if (!$script:releaseDashboardEnabled -or $script:releaseDashboardSummaries.Count -eq 0) { return }
    Write-Host "Stage summaries"
    foreach ($summary in $script:releaseDashboardSummaries) { Write-Host "  $summary" }
    Write-Host ""
}

function Get-ReleaseImageIdentitySignature {
    param([Parameter(Mandatory)]$Manifest)

    return @($Manifest.images | ForEach-Object {
        $service = [string]$_.service
        $imageId = [string]$_.id
        if ([string]::IsNullOrWhiteSpace($service) -or [string]::IsNullOrWhiteSpace($imageId)) {
            throw 'Release manifest contains an image without a service name or immutable image ID.'
        }
        "$service=$imageId"
    } | Sort-Object) -join '|'
}

function Test-ReleaseArchiveImageIdentity {
    param(
        [Parameter(Mandatory)][string]$LiveManifestPath,
        [Parameter(Mandatory)][string]$ArchivedManifestPath
    )

    if (!(Test-Path -LiteralPath $LiveManifestPath -PathType Leaf) -or
        !(Test-Path -LiteralPath $ArchivedManifestPath -PathType Leaf)) {
        return $false
    }
    try {
        $liveManifest = Get-Content -LiteralPath $LiveManifestPath -Raw | ConvertFrom-Json
        $archivedManifest = Get-Content -LiteralPath $ArchivedManifestPath -Raw | ConvertFrom-Json
        return (Get-ReleaseImageIdentitySignature -Manifest $liveManifest) -eq
            (Get-ReleaseImageIdentitySignature -Manifest $archivedManifest)
    } catch {
        return $false
    }
}

$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot '..\..')).Path
Import-Module (Join-Path $PSScriptRoot "lib\EveryArrowDockerRepackage.psm1") -Force
Import-Module (Join-Path $PSScriptRoot "lib\EveryArrowDockerRelease.psm1") -Force
Import-Module (Join-Path $PSScriptRoot "lib\EveryArrowDockerSourceBuild.psm1") -Force
Import-Module (Join-Path $PSScriptRoot "lib\EveryArrowDittoeRunnerArtifact.psm1") -Force
Import-Module (Join-Path $PSScriptRoot "lib\EveryArrowReleaseStages.psm1") -Force
Import-Module (Join-Path $PSScriptRoot "lib\EveryArrowBuildDashboard.psm1") -Force
Import-Module (Join-Path $PSScriptRoot "lib\EveryArrowBuildOperations.psm1") -Force

if ([string]::IsNullOrWhiteSpace($WorkspaceRoot)) { $WorkspaceRoot = Split-Path -Parent $repoRoot }
$WorkspaceRoot = Get-CanonicalPath -Path $WorkspaceRoot
$ProductRoot = if ([string]::IsNullOrWhiteSpace($ProductRoot)) { $repoRoot } else { Get-CanonicalPath -Path $ProductRoot }
$InstallRoot = Assert-GeneratedInstallRoot -InstallRoot $InstallRoot
if ($DevelopmentCompile -and $DevelopmentAuthorityBundle) { throw 'Choose unprovisioned compile or provisioned development trust.' }
$developmentBuild = $DevelopmentCompile -or ![string]::IsNullOrWhiteSpace($DevelopmentAuthorityBundle)
$trustProfile = if ($developmentBuild) { 'Development' } else { 'Production' }
$developmentTrustSha256 = ''
if ($developmentBuild) {
    if ($RunnerTarget -ne 'DOCKER') { throw 'Development trust is supported only by the local Docker runner.' }
    if (!(Test-Path -LiteralPath (Join-Path $InstallRoot '.everyarrow-development-build') -PathType Leaf)) {
        throw 'Use a separate generated installation marked with .everyarrow-development-build for a development compile.'
    }
    if ($DevelopmentCompile) { $developmentTrustSha256 = 'unprovisioned-development-compile-v1' } else {
    $DevelopmentAuthorityBundle = (Resolve-Path -LiteralPath $DevelopmentAuthorityBundle).Path
    Assert-EveryArrowInstallationAuthority -ModuleRoot (Join-Path $ProductRoot 'installation-authorization') -Profile Development -BundlePath $DevelopmentAuthorityBundle
    $developmentTrustSha256 = (Get-FileHash -LiteralPath $DevelopmentAuthorityBundle -Algorithm SHA256).Hash
    }
} elseif (Test-Path -LiteralPath (Join-Path $InstallRoot '.everyarrow-development-build')) {
    throw 'A development build directory cannot be used for a production release.'
}
if ([string]::IsNullOrWhiteSpace($DockerPath)) { $DockerPath = (Get-Command docker.exe -ErrorAction Stop).Source }
if ([string]::IsNullOrWhiteSpace($ArchiveRoot)) {
    $githubRoot = Split-Path -Parent (Split-Path -Parent $repoRoot)
    $ArchiveRoot = Join-Path $githubRoot "EveryArrow\prod\Docker"
}
$ArchiveRoot = [IO.Path]::GetFullPath($ArchiveRoot)
if ($MaximumImageArchiveBytes -lt 1) { throw 'MaximumImageArchiveBytes must be positive.' }

$repositories = [ordered]@{ "everyarrow" = $ProductRoot }
$releasePathspecs = [ordered]@{ "everyarrow" = @('.') }
$surfaceDefinition = Resolve-EveryArrowSurface -ProductRoot $ProductRoot -Surface $Surface
$pluginIds = @($surfaceDefinition.plugins | ForEach-Object { [string]$_.runtimeId })
$definitions = @(Get-EveryArrowReleaseStageDefinitions -PluginIds $pluginIds -RunnerTarget $RunnerTarget)

if ($ListStages) {
    $definitions | Select-Object name, description, @{ Name = 'dependsOn'; Expression = { @($_.dependsOn) -join ', ' } } | Format-Table -Wrap
    return
}

$aliases = @{
    "Console" = "Source:Console"
    "EventManager" = "Source:EventManager"
    "DITTOE" = "Source:DITTOE"
    "Utilities" = "Source:Utilities"
}
$normalizedRebuildStages = @($RebuildStage | ForEach-Object {
    if ($aliases.ContainsKey($_)) { $aliases[$_] } else { $_ }
})
$invalidated = if ($normalizedRebuildStages.Count -eq 0) {
    @()
} else {
    @(Get-EveryArrowReleaseInvalidatedStages -Definitions $definitions -RebuildStage $normalizedRebuildStages)
}

function Invoke-GitText {
    param([Parameter(Mandatory)][string]$Repository, [Parameter(Mandatory)][string[]]$Arguments)
    $output = @(& git.exe -C $Repository @Arguments)
    if ($LASTEXITCODE -ne 0) { throw "git $($Arguments -join ' ') failed in $Repository." }
    return (@($output | ForEach-Object { ([string]$_).Trim() } | Where-Object { $_ }) | Select-Object -First 1)
}

function Test-NativeCommand {
    param(
        [Parameter(Mandatory)][string]$FilePath,
        [Parameter(Mandatory)][string[]]$Arguments
    )

    $previousErrorActionPreference = $ErrorActionPreference
    try {
        $ErrorActionPreference = "Continue"
        & $FilePath @Arguments *> $null
        $succeeded = $LASTEXITCODE -eq 0
    } finally {
        $ErrorActionPreference = $previousErrorActionPreference
    }
    return $succeeded
}

function Get-GitTreeFingerprint {
    param([Parameter(Mandatory)][string]$Repository, [Parameter(Mandatory)][string]$Path)
    return Get-GitTreeFingerprintAtRevision -Repository $Repository -Revision 'HEAD' -Path $Path
}

function Get-GitTreeFingerprintAtRevision {
    param(
        [Parameter(Mandatory)][string]$Repository,
        [Parameter(Mandatory)][string]$Revision,
        [Parameter(Mandatory)][string]$Path
    )
    return Invoke-GitText -Repository $Repository -Arguments @("rev-parse", "${Revision}:$($Path.Replace('\', '/'))")
}

function Get-GitTreeFingerprintFromCandidatesAtRevision {
    param(
        [Parameter(Mandatory)][string]$Repository,
        [Parameter(Mandatory)][string]$Revision,
        [Parameter(Mandatory)][string[]]$Paths
    )
    foreach ($path in $Paths) {
        $revisionPath = "${Revision}:$($path.Replace('\', '/'))"
        if (Test-NativeCommand -FilePath 'git.exe' -Arguments @('-C', $Repository, 'cat-file', '-e', $revisionPath)) {
            return Get-GitTreeFingerprintAtRevision -Repository $Repository -Revision $Revision -Path $path
        }
    }
    throw "None of the expected committed paths exist in $Repository at revision ${Revision}: $($Paths -join ', ')"
}

function Get-DittoeSourceFingerprintAtRevisions {
    param(
        [Parameter(Mandatory)][string]$ProductRepository,
        [Parameter(Mandatory)][string]$ProductRevision
    )
    return Get-EveryArrowReleaseFingerprint @{
        authorization = Get-GitTreeFingerprintAtRevision -Repository $ProductRepository -Revision $ProductRevision -Path 'installation-authorization'
        utilities = Get-GitTreeFingerprintAtRevision -Repository $ProductRepository -Revision $ProductRevision -Path 'utilities'
        schema = Get-GitTreeFingerprintAtRevision -Repository $ProductRepository -Revision $ProductRevision -Path 'dittoe-schema'
        engine = Get-GitTreeFingerprintAtRevision -Repository $ProductRepository -Revision $ProductRevision -Path 'dittoe-engine'
        runner = Get-GitTreeFingerprintAtRevision -Repository $ProductRepository -Revision $ProductRevision -Path 'tools/Java/dittoe-runner'
        legal = @('LICENSE', 'NOTICE', 'LICENSES.md' | ForEach-Object {
            Get-GitTreeFingerprintAtRevision -Repository $ProductRepository -Revision $ProductRevision -Path $_
        })
    }
}

$repositoryState = [ordered]@{}
foreach ($entry in $repositories.GetEnumerator()) {
    $dirty = @(Get-EveryArrowGitDirtyFiles -Repository $entry.Value -Pathspec @('.'))
    $releaseDirty = @(Get-EveryArrowGitDirtyFiles -Repository $entry.Value -Pathspec $releasePathspecs[$entry.Key])
    $repositoryState[$entry.Key] = [ordered]@{
        root = $entry.Value
        branch = Invoke-GitText -Repository $entry.Value -Arguments @("branch", "--show-current")
        sha = Invoke-GitText -Repository $entry.Value -Arguments @("rev-parse", "HEAD")
        dirtyFiles = $dirty
        releaseDirtyFiles = $releaseDirty
    }
}

$successfulManifests = @()
$applicationReleaseRoot = Join-Path $InstallRoot "docker\application-releases"
foreach ($directory in Get-ChildItem -LiteralPath $applicationReleaseRoot -Directory -ErrorAction SilentlyContinue) {
    $path = Join-Path $directory.FullName "release.json"
    if (!(Test-Path -LiteralPath $path -PathType Leaf)) { continue }
    $manifest = Get-Content -LiteralPath $path -Raw | ConvertFrom-Json
    if ([string]$manifest.status -eq "SUCCESS") { $successfulManifests += $manifest }
}
if ([string]::IsNullOrWhiteSpace($ReleaseVersion)) {
    $ReleaseVersion = Get-EveryArrowNextApplicationReleaseVersion -SuccessfulReleases $successfulManifests -BaselineVersion "0.6.0"
}
$releaseVersionValue = ConvertTo-EveryArrowReleaseVersion -ReleaseVersion $ReleaseVersion
$releaseId = $releaseVersionValue.Replace('.', '-')
$stateRoot = Join-Path $InstallRoot "docker\release-state\$Surface"
$statePath = Join-Path $stateRoot "$releaseId.json"
if ($ResetState -and (Test-Path -LiteralPath $statePath)) {
    Remove-Item -LiteralPath $statePath -Force
}

$state = Read-EveryArrowReleaseState -Path $statePath
$stageRecords = [ordered]@{}
foreach ($property in @($state.stages.PSObject.Properties)) { $stageRecords[$property.Name] = $property.Value }
if ($stageRecords.Count -eq 0 -and (Test-Path -LiteralPath $stateRoot -PathType Container)) {
    $priorStatePath = @(Get-ChildItem -LiteralPath $stateRoot -Filter "*.json" -File |
        Where-Object { $_.FullName -ne $statePath } |
        Sort-Object LastWriteTimeUtc -Descending |
        Select-Object -First 1)
    if ($priorStatePath.Count -eq 1) {
        $priorState = Read-EveryArrowReleaseState -Path $priorStatePath[0].FullName
        foreach ($property in @($priorState.stages.PSObject.Properties)) { $stageRecords[$property.Name] = $property.Value }
    }
}
$stateDocument = [ordered]@{
    schemaVersion = 1
    issues = @(46, 51, 55, 60, 61, 69)
    releaseVersion = $releaseVersionValue
    releaseId = $releaseId
    surface = $Surface
    statePath = $statePath
    updatedAt = (Get-Date).ToUniversalTime().ToString("o")
    stages = $stageRecords
}

function Save-State {
    $stateDocument.updatedAt = (Get-Date).ToUniversalTime().ToString("o")
    Write-EveryArrowReleaseState -State $stateDocument -Path $statePath
}

function Get-StageRecord {
    param([Parameter(Mandatory)][string]$Name)
    if ($stageRecords.Contains($Name)) { return $stageRecords[$Name] }
    return $null
}

function Set-StageRecord {
    param(
        [Parameter(Mandatory)][string]$Name,
        [Parameter(Mandatory)][ValidateSet("SUCCESS", "FAILED", "RUNNING")][string]$Status,
        [Parameter(Mandatory)][string]$Fingerprint,
        [string[]]$Outputs = @(),
        [string[]]$Summaries = @(),
        [string]$LogPath = "",
        [string]$Failure = "",
        [datetime]$StartedAt = [datetime]::UtcNow
    )
    $stageRecords[$Name] = [ordered]@{
        status = $Status
        inputFingerprint = $Fingerprint
        outputs = @($Outputs)
        summaries = @($Summaries)
        startedAt = $StartedAt.ToUniversalTime().ToString("o")
        finishedAt = if ($Status -eq "RUNNING") { $null } else { (Get-Date).ToUniversalTime().ToString("o") }
        logPath = $LogPath
        failure = $Failure
    }
    Save-State
}

function Get-StageOutcomeSummaryLines {
    param(
        [Parameter(Mandatory)][object[]]$Output,
        [Parameter(Mandatory)][int]$ExitCode
    )

    $lines = @($Output | ForEach-Object {
        $line = ([string]$_).Trim()
        $line = $line -replace '^#\d+\s+(?:\d+(?:\.\d+)?\s+)?', ''
        $line = $line -replace '^\[(?:INFO|SUCCESS)\]\s*', ''
        $line.Trim()
    } | Where-Object { $_ })

    $summaries = [Collections.Generic.List[string]]::new()
    $testMatches = @($lines | ForEach-Object {
        if ($_ -match 'Tests run:\s*(?<run>\d+),\s*Failures:\s*(?<failures>\d+),\s*Errors:\s*(?<errors>\d+),\s*Skipped:\s*(?<skipped>\d+)') {
            [pscustomobject]@{
                run = [int]$Matches.run
                failures = [int]$Matches.failures
                errors = [int]$Matches.errors
                skipped = [int]$Matches.skipped
            }
        }
    })
    if ($testMatches.Count -gt 0) {
        # Maven prints class-level counts before the aggregate. Prefer its last
        # count so the terminal does not repeat every individual test class.
        $tests = $testMatches[-1]
        $testStatus = if ($ExitCode -eq 0 -and $tests.failures -eq 0 -and $tests.errors -eq 0) { 'SUCCESS' } else { 'FAILURE' }
        $summaries.Add("tests: $testStatus ($($tests.run) run, $($tests.failures) failed, $($tests.errors) errors, $($tests.skipped) skipped)")
    } else {
        $testRunnerMatches = @($lines | Where-Object { $_ -match '^\d+\s+(?:passed|failed|skipped)(?:\s|$)' })
        if ($testRunnerMatches.Count -gt 0) {
            $summaries.Add("tests: $($testRunnerMatches[-1])")
        }
    }

    $countedOutcomes = @($lines | Where-Object {
        $_ -match '\b\d+\s+(?:tables?|methods?|resources?|records?|plugins?|images?|containers?|checks?|files?|pipelines?|endpoints?)\b' -and
        $_ -match '\b(?:moved|copied|completed|generated|validated|verified|exported|imported|packaged|created|processed|passed|succeeded)\b'
    } | Select-Object -Unique -Last 3)
    foreach ($outcome in $countedOutcomes) {
        $summaries.Add($outcome)
    }

    return @($summaries | Select-Object -Unique -First 4)
}

function Write-StageResume {
    param(
        [Parameter(Mandatory)][string]$Stage,
        [Parameter(Mandatory)]$Record,
        [string]$Detail = ""
    )

    $finishedAt = if ([string]::IsNullOrWhiteSpace([string]$Record.finishedAt)) {
        "recorded earlier"
    } else {
        ([datetime]$Record.finishedAt).ToLocalTime().ToString("yyyy-MM-dd HH:mm:ss")
    }
    $suffix = if ([string]::IsNullOrWhiteSpace($Detail)) { "" } else { " ($Detail)" }
    $dashboardStage = if ($Stage -eq 'Installer/source plan') { 'Installer' } else { $Stage }
    if ($script:releaseDashboardEnabled) {
        Update-ReleaseDashboardStage -Stage $dashboardStage -Status 'RESUMED'
    } else {
        Write-Host "[resume] $Stage$suffix - prior SUCCESS at $finishedAt"
    }
    $summaryProperty = $Record.PSObject.Properties['summaries']
    $savedSummaries = if ($null -eq $summaryProperty) { @() } else { @($summaryProperty.Value) }
    foreach ($summary in $savedSummaries) {
        if (![string]::IsNullOrWhiteSpace([string]$summary)) {
            if ($script:releaseDashboardEnabled) {
                $script:releaseDashboardSummaries.Add("$Stage - $summary")
            } else {
                Write-Host "[summary] $Stage - $summary"
            }
        }
    }
}

function Invoke-StageProcess {
    param(
        [Parameter(Mandatory)][string]$Stage,
        [Parameter(Mandatory)][string]$Fingerprint,
        [Parameter(Mandatory)][string]$FilePath,
        [Parameter(Mandatory)][string[]]$Arguments,
        [Parameter(Mandatory)][string]$LogPath,
        [string[]]$Outputs = @()
    )
    $started = (Get-Date).ToUniversalTime()
    Set-StageRecord -Name $Stage -Status "RUNNING" -Fingerprint $Fingerprint -LogPath $LogPath -StartedAt $started
    Update-ReleaseDashboardStage -Stage $Stage -Status 'RUNNING' -StartedAt $started
    if (!$script:releaseDashboardEnabled) { Write-Host "[run] $Stage" }
    if ($DetailedOutput) {
        Write-Host "      $FilePath $($Arguments -join ' ')"
    }
    New-Item -ItemType Directory -Force -Path (Split-Path -Parent $LogPath) | Out-Null
    $previousErrorActionPreference = $ErrorActionPreference
    try {
        # Native tools such as Docker use stderr for ordinary progress. Capture it
        # for the stage log and let the process exit code determine success.
        $ErrorActionPreference = "Continue"
        if ($script:releaseDashboardEnabled) {
            $childInvocation = [pscustomobject]@{
                filePath = $FilePath
                arguments = @($Arguments)
                logPath = $LogPath
            }
            $job = Start-Job -ScriptBlock {
                param($ChildInvocation)
                [string[]]$childArguments = @($ChildInvocation.arguments)
                $writer = [IO.StreamWriter]::new(
                    [string]$ChildInvocation.logPath,
                    $false,
                    [Text.UTF8Encoding]::new($false)
                )
                $writer.AutoFlush = $true
                try {
                    $childOutput = @(& ([string]$ChildInvocation.filePath) @childArguments 2>&1 | ForEach-Object {
                        $line = [string]$_
                        $writer.WriteLine($line)
                        $line
                    })
                    [pscustomobject]@{ exitCode = $LASTEXITCODE; output = @($childOutput) }
                } finally {
                    $writer.Dispose()
                }
            } -ArgumentList $childInvocation
            try {
                while ($job.State -in @('NotStarted', 'Running')) {
                    Update-ReleaseDashboardStage -Stage $Stage -Status 'RUNNING'
                    Start-Sleep -Milliseconds 250
                }
                $jobResult = Receive-Job -Job $job -Wait
                if ($null -eq $jobResult) { throw "$Stage child process returned no result." }
                $output = @($jobResult.output)
                $exitCode = [int]$jobResult.exitCode
            } finally {
                Remove-Job -Job $job -Force -ErrorAction SilentlyContinue
            }
        } else {
            $output = @(& $FilePath @Arguments 2>&1)
            $exitCode = $LASTEXITCODE
        }
    } finally {
        $ErrorActionPreference = $previousErrorActionPreference
    }
    [IO.File]::WriteAllLines($LogPath, [string[]]$output, [Text.UTF8Encoding]::new($false))
    $outcomeSummaries = @(Get-StageOutcomeSummaryLines -Output $output -ExitCode $exitCode)
    foreach ($summary in $outcomeSummaries) {
        if ($script:releaseDashboardEnabled) {
            $script:releaseDashboardSummaries.Add("$Stage - $summary")
        } else {
            Write-Host "[summary] $Stage - $summary"
        }
    }
    if ($exitCode -ne 0) {
        $failure = "$Stage failed with exit code $exitCode."
        Set-StageRecord -Name $Stage -Status "FAILED" -Fingerprint $Fingerprint -LogPath $LogPath -Failure $failure -StartedAt $started
        $elapsed = [math]::Round(((Get-Date).ToUniversalTime() - $started).TotalSeconds, 1)
        Update-ReleaseDashboardStage -Stage $Stage -Status 'FAILURE' -ElapsedSeconds $elapsed
        Write-Host "[failed] $Stage (${elapsed}s): $failure" -ForegroundColor Red
        Write-Host "         Log: $LogPath" -ForegroundColor Red
        @($output | ForEach-Object { ([string]$_).TrimEnd() } | Where-Object { $_ } | Select-Object -Last 25) |
            ForEach-Object { Write-Host "         $_" -ForegroundColor Red }
        throw $failure
    }
    if ($DetailedOutput) {
        $output | ForEach-Object { Write-Host $_ }
    }
    Set-StageRecord -Name $Stage -Status "SUCCESS" -Fingerprint $Fingerprint -Outputs $Outputs -Summaries $outcomeSummaries -LogPath $LogPath -StartedAt $started
    $elapsed = [math]::Round(((Get-Date).ToUniversalTime() - $started).TotalSeconds, 1)
    Update-ReleaseDashboardStage -Stage $Stage -Status 'SUCCESS' -ElapsedSeconds $elapsed
    if (!$script:releaseDashboardEnabled) { Write-Host "[ok]  $Stage (${elapsed}s)" }
}

$fingerprints = [ordered]@{}
$fingerprints["Preflight"] = Get-EveryArrowReleaseFingerprint @{
    surface = $Surface
    repositories = @($repositoryState.GetEnumerator() | ForEach-Object { @{ name = $_.Key; sha = $_.Value.sha; dirty = @($_.Value.dirtyFiles).Count } })
}
$fingerprints["Source:Utilities"] = Get-EveryArrowReleaseFingerprint @{
    tree = Get-GitTreeFingerprint -Repository $repositories["everyarrow"] -Path "utilities"
}
$fingerprints["Source:DITTOE"] = Get-DittoeSourceFingerprintAtRevisions `
    -ProductRepository $repositories["everyarrow"] -ProductRevision 'HEAD'
$fingerprints["Source:EventManager"] = Get-EveryArrowReleaseFingerprint @{
    authorization = Get-GitTreeFingerprint -Repository $repositories["everyarrow"] -Path "installation-authorization"
    eventManager = Get-GitTreeFingerprint -Repository $repositories["everyarrow"] -Path "event-manager"
    utilities = $fingerprints["Source:Utilities"]
    reactor = Get-GitTreeFingerprint -Repository $repositories["everyarrow"] -Path "pom.xml"
}
foreach ($plugin in $surfaceDefinition.plugins) {
    $relative = Get-EveryArrowRelativeChildPath -ParentPath $ProductRoot -ChildPath ([string]$plugin.root)
    $fingerprints["Plugin:$([string]$plugin.runtimeId)"] = Get-EveryArrowReleaseFingerprint @{
        runtimeId = [string]$plugin.runtimeId
        tree = Get-GitTreeFingerprint -Repository $ProductRoot -Path $relative
        legalBoundary = Get-GitTreeFingerprint -Repository $ProductRoot -Path "plugins/LICENSE"
    }
}
$fingerprints["Source:Console"] = Get-EveryArrowReleaseFingerprint @{
    tree = Get-GitTreeFingerprint -Repository $repositories["everyarrow"] -Path "console"
}
$fingerprints["Installer"] = Get-EveryArrowReleaseFingerprint @{
    trustProfile = $trustProfile
    developmentTrust = $developmentTrustSha256
    surface = $Surface
    repositories = @($repositoryState.Values | ForEach-Object { $_.sha })
    tests = !$SkipTests
    lint = [bool]$RunConsoleLint
}
$fingerprints["Database"] = Get-EveryArrowReleaseFingerprint @{
    migrations = Get-GitTreeFingerprint -Repository $ProductRoot -Path "scripts/database-upgrades"
    manualMigrationInputs = Get-GitTreeFingerprint -Repository $ProductRoot -Path "scripts/manual"
    platformSeeds = Get-GitTreeFingerprint -Repository $ProductRoot -Path "builds/everyarrow-installer/seed-sql"
    finance = Get-GitTreeFingerprint -Repository $ProductRoot -Path "database/finance"
    packaging = @(
        Get-GitTreeFingerprint -Repository $repoRoot -Path "scripts/build/lib/EveryArrowDockerDatabaseUpgrade.psm1"
        Get-GitTreeFingerprint -Repository $ProductRoot -Path "builds/everyarrow-installer/lib/postgres-seed.mjs"
    )
    adventureWorksSeed = Get-GitTreeFingerprint -Repository $ProductRoot -Path "builds/everyarrow-installer/seed-data/adventureworks"
    adventureWorksSupport = @(
        Get-GitTreeFingerprint -Repository $repoRoot -Path "scripts/build/lib/EveryArrowDockerAdventureWorks.psm1"
        Get-GitTreeFingerprint -Repository $repoRoot -Path "scripts/build/Invoke-EveryArrowDockerDatabaseUpgrade.ps1"
    )
    installRoot = $InstallRoot
}

$runnerArtifactDockerfileFingerprint = Get-EveryArrowReleaseFingerprint @{
    dockerfile = Get-EveryArrowDittoeRunnerArtifactDockerfile
}
$eventManagerDockerfileFingerprint = Get-EveryArrowReleaseFingerprint @{
    dockerfile = Get-EveryArrowEventManagerDockerfile `
        -Plugins @($surfaceDefinition.plugins) `
        -CoreRevision 'source-revision' `
        -InternalsRevision 'source-revision' `
        -SurfaceId 'release-surface' `
        -ReleaseVersion 'release-version'
}
$consoleDockerfileFingerprint = Get-EveryArrowReleaseFingerprint @{
    dockerfile = Get-EveryArrowConsoleDockerfile `
        -UiRevision 'source-revision' `
        -ReleaseVersion 'release-version'
}
$runnerImageDockerfileFingerprint = Get-EveryArrowReleaseFingerprint @{
    dockerfile = Get-EveryArrowDittoeRunnerDockerfile `
        -CoreRevision 'source-revision' `
        -InternalsRevision 'source-revision' `
        -ReleaseVersion 'release-version'
}
$imageBuildCommandFingerprint = Get-GitTreeFingerprint -Repository $repoRoot -Path 'scripts/build/Invoke-EveryArrowDockerImageBuild.ps1'
$applicationReleaseCommandFingerprint = Get-GitTreeFingerprint -Repository $repoRoot -Path 'scripts/build/Invoke-EveryArrowDockerApplicationRelease.ps1'
$applicationHealthCommandFingerprint = Get-GitTreeFingerprint -Repository $repoRoot -Path 'scripts/build/test/Test-EveryArrowDockerReadiness.ps1'
$pluginHealthContractFingerprint = if ($pluginIds -contains 'plugin-health-monitor') {
    Get-EveryArrowReleaseFingerprint @{
        manifests = @($surfaceDefinition.plugins | ForEach-Object {
                $relative = Get-EveryArrowRelativeChildPath -ParentPath $repoRoot -ChildPath ([string]$_.document)
                Get-GitTreeFingerprint -Repository $repoRoot -Path $relative
            })
    }
} else { '' }
$runnerArtifactSupportFingerprint = Get-EveryArrowReleaseFingerprint @{
    dockerfile = $runnerArtifactDockerfileFingerprint
    artifact = Get-GitTreeFingerprint -Repository $repoRoot -Path 'scripts/build/lib/EveryArrowDittoeRunnerArtifact.psm1'
    command = Get-GitTreeFingerprint -Repository $repoRoot -Path 'scripts/build/Build-EveryArrowDittoeRunnerArtifact.ps1'
}
$fingerprints["Artifact:dittoe-runner"] = Get-EveryArrowReleaseFingerprint @{
    trustProfile = $trustProfile
    developmentTrust = $developmentTrustSha256
    releaseVersion = $releaseVersionValue
    dittoe = $fingerprints["Source:DITTOE"]
    tests = !$SkipTests
    support = $runnerArtifactSupportFingerprint
}
$fingerprints["Validate:dittoe-runner"] = Get-EveryArrowReleaseFingerprint @{
    artifact = $fingerprints["Artifact:dittoe-runner"]
    validation = Get-GitTreeFingerprint -Repository $repoRoot -Path 'scripts/build/test/Test-EveryArrowDittoeRunnerArtifact.ps1'
}
$fingerprints["Image:event-manager"] = Get-EveryArrowReleaseFingerprint @{
    trustProfile = $trustProfile
    developmentTrust = $developmentTrustSha256
    releaseVersion = $releaseVersionValue
    surface = $Surface
    eventManager = $fingerprints["Source:EventManager"]
    plugins = @($pluginIds | ForEach-Object { $fingerprints["Plugin:$_"] })
    pluginHealthContracts = $pluginHealthContractFingerprint
    tests = !$SkipTests
    dockerfile = $eventManagerDockerfileFingerprint
    command = $imageBuildCommandFingerprint
}
$fingerprints["Image:infrastructure"] = Get-EveryArrowReleaseFingerprint @{
    keycloak = Get-GitTreeFingerprint -Repository $repoRoot -Path 'builds/everyarrow-installer/keycloak'
    installRoot = $InstallRoot
    command = $imageBuildCommandFingerprint
}
$fingerprints["Image:console"] = Get-EveryArrowReleaseFingerprint @{
    trustProfile = $trustProfile
    releaseVersion = $releaseVersionValue
    console = $fingerprints["Source:Console"]
    nginxTemplate = Get-GitTreeFingerprint -Repository $repoRoot -Path "builds/everyarrow-installer/lib/console-nginx.conf.template"
    tests = !$SkipTests
    dockerfile = $consoleDockerfileFingerprint
    command = $imageBuildCommandFingerprint
}
if ($RunnerTarget -eq 'DOCKER') {
    $fingerprints["Image:dittoe-runner"] = Get-EveryArrowReleaseFingerprint @{
        releaseVersion = $releaseVersionValue
        artifact = $fingerprints["Validate:dittoe-runner"]
        dockerfile = $runnerImageDockerfileFingerprint
        command = $imageBuildCommandFingerprint
    }
}
$activationImages = @($fingerprints["Image:infrastructure"], $fingerprints["Image:event-manager"], $fingerprints["Image:console"])
if ($RunnerTarget -eq 'DOCKER') { $activationImages += $fingerprints["Image:dittoe-runner"] }
$fingerprints["Activate"] = Get-EveryArrowReleaseFingerprint @{
    version = $releaseVersionValue
    runnerTarget = $RunnerTarget
    images = $activationImages
    database = $fingerprints["Database"]
    startupTimeout = $HealthTimeoutSeconds
    command = $applicationReleaseCommandFingerprint
}
$fingerprints["Health"] = Get-EveryArrowReleaseFingerprint @{
    activate = $fingerprints["Activate"]
    timeout = $HealthTimeoutSeconds
    command = $applicationHealthCommandFingerprint
}
$fingerprints["Archive"] = Get-EveryArrowReleaseFingerprint @{
    health = $fingerprints["Health"]
    archiveRoot = $ArchiveRoot
    maximumImageArchiveBytes = $MaximumImageArchiveBytes
    exporter = Get-GitTreeFingerprint -Repository $repoRoot -Path 'scripts/build/docker/Export-EveryArrowDockerRelease.ps1'
    sizeSupport = Get-GitTreeFingerprint -Repository $repoRoot -Path 'scripts/build/lib/EveryArrowDockerSize.psm1'
}
$fingerprints["Retention"] = Get-EveryArrowReleaseFingerprint @{ archive = $fingerprints["Archive"]; count = 2 }

$runRoot = Join-Path $repoRoot "target\local-docker-staged-release\$Surface\$releaseId"
if ($developmentBuild) { $runRoot += '-development' }
Initialize-ReleaseDashboard -Version $releaseVersionValue
$sourceManifestPath = Join-Path $InstallRoot "docker\local-artifact-manifest.json"
$demoConnectionManifestPath = Join-Path $InstallRoot "demo\adventureworks-connections.json"
$adventureWorksSeedManifestPath = Join-Path $InstallRoot "docker\demo\adventureworks\manifest.json"
$adventureWorksSeedPath = Join-Path $InstallRoot "docker\demo\adventureworks\adventureworks_postgresql.sql.gz"
$installerOutputs = @(
    $sourceManifestPath,
    $demoConnectionManifestPath,
    $adventureWorksSeedManifestPath,
    $adventureWorksSeedPath
)
$sourceStages = @('Preflight', 'Source:Utilities', 'Source:DITTOE', 'Source:EventManager') + @($pluginIds | ForEach-Object { "Plugin:$_" }) + @('Source:Console', 'Installer')
$sourceManifestUsable =
    (Test-Path -LiteralPath $sourceManifestPath -PathType Leaf) -and
    (Test-Path -LiteralPath $demoConnectionManifestPath -PathType Leaf) -and
    (Test-Path -LiteralPath $adventureWorksSeedManifestPath -PathType Leaf) -and
    (Test-Path -LiteralPath $adventureWorksSeedPath -PathType Leaf)
if ($sourceManifestUsable) {
    try {
        $sourceManifestProbe = Get-Content -LiteralPath $sourceManifestPath -Raw | ConvertFrom-Json
        if ((Get-EveryArrowBuildTrustProfile -SourceBuild $sourceManifestProbe.sourceBuild) -ne $trustProfile) { $sourceManifestUsable = $false }
        foreach ($snapshotProperty in @($sourceManifestProbe.sourceBuild.snapshots.PSObject.Properties)) {
            if (!(Test-Path -LiteralPath ([string]$snapshotProperty.Value))) { $sourceManifestUsable = $false; break }
        }
    } catch { $sourceManifestUsable = $false }
}
$needSourcePlan = !$sourceManifestUsable
foreach ($stage in $sourceStages) {
    $expectedOutputs = if ($stage -eq 'Installer') {
        $installerOutputs
    } else {
        @($sourceManifestPath)
    }
    if ($stage -in $invalidated -or !(Test-EveryArrowReleaseStageReusable -StageState (Get-StageRecord $stage) -InputFingerprint $fingerprints[$stage] -ExpectedOutputs $expectedOutputs)) {
        $needSourcePlan = $true
    }
}
if ($needSourcePlan) {
    $dirtyRepositories = @($repositoryState.GetEnumerator() | Where-Object { @($_.Value.releaseDirtyFiles).Count -gt 0 })
    if ($dirtyRepositories.Count -gt 0) {
        $details = @($dirtyRepositories | ForEach-Object { "$($_.Key): $(@($_.Value.releaseDirtyFiles) -join ', ')" }) -join [Environment]::NewLine
        throw "Release source contains uncommitted changes. The release script does not commit automatically.$([Environment]::NewLine)$details"
    }
    $planLog = Join-Path $runRoot "Installer.log"
    $planArguments = @(
        "-NoProfile", "-ExecutionPolicy", "Bypass",
        "-File", (Join-Path $PSScriptRoot "Invoke-EveryArrowDockerRepackage.ps1"),
        "-InstallRoot", $InstallRoot,
        "-WorkspaceRoot", $WorkspaceRoot,
        "-ProductRoot", $ProductRoot,
        "-Surface", $Surface,
        "-ContinueWithDockerActivation"
    )
    if ($SkipTests) { $planArguments += "-SkipTests" }
    if ($DevelopmentCompile) { $planArguments += '-DevelopmentCompile' }
    elseif ($developmentBuild) { $planArguments += @('-DevelopmentAuthorityBundle', $DevelopmentAuthorityBundle) }
    if ($RunConsoleLint) { $planArguments += "-RunConsoleLint" }
    Invoke-StageProcess -Stage "Installer" -Fingerprint $fingerprints["Installer"] -FilePath (Get-Process -Id $PID).Path -Arguments $planArguments -LogPath $planLog -Outputs $installerOutputs
    foreach ($stage in $sourceStages | Where-Object { $_ -ne "Installer" }) {
        Set-StageRecord -Name $stage -Status "SUCCESS" -Fingerprint $fingerprints[$stage] -Outputs @($sourceManifestPath) -LogPath $planLog
    }
} else {
    Write-StageResume -Stage "Installer/source plan" -Record (Get-StageRecord "Installer") -Detail $sourceManifestPath
}

$builtSource = Get-Content -LiteralPath $sourceManifestPath -Raw | ConvertFrom-Json
if ((Get-EveryArrowBuildTrustProfile -SourceBuild $builtSource.sourceBuild) -ne $trustProfile) { throw 'Source trust profile does not match the requested build.' }
if ($developmentBuild -and !$DevelopmentCompile -and [string]$builtSource.sourceBuild.developmentTrustSha256 -ne $developmentTrustSha256) { throw 'Development trust changed during source preparation; rerun with a stable bundle.' }

$runnerArtifactDirectory = Join-Path $InstallRoot "docker\release-artifacts\$Surface\$releaseId\dittoe-runner"
$runnerArtifactBuildResultPath = Join-Path $runRoot 'dittoe-runner-artifact-result.json'
$runnerArtifactManifestPath = Join-Path $runnerArtifactDirectory 'dittoe-runner.manifest.json'
$runnerArtifactChecksumPath = Join-Path $runnerArtifactDirectory 'dittoe-runner.jar.sha256'
$runnerPackageChecksumPath = Join-Path $runnerArtifactDirectory 'dittoe-runner.package.sha256'
$runnerArtifactJarPath = Join-Path $runnerArtifactDirectory 'dittoe-runner.jar'
$runnerArtifactOutputs = @(
    $runnerArtifactBuildResultPath,
    $runnerArtifactManifestPath,
    $runnerArtifactChecksumPath,
    $runnerPackageChecksumPath,
    (Join-Path $runnerArtifactDirectory 'dittoe-runner.package.tar.gz'),
    (Join-Path $runnerArtifactDirectory 'dittoe-runner.package.tar.gz.sha256'),
    $runnerArtifactJarPath
)
$runnerArtifactReusable = Test-EveryArrowReleaseStageReusable `
    -StageState (Get-StageRecord 'Artifact:dittoe-runner') `
    -InputFingerprint $fingerprints['Artifact:dittoe-runner'] `
    -ExpectedOutputs $runnerArtifactOutputs
$runnerArtifactRecord = Get-StageRecord 'Artifact:dittoe-runner'
if (!$developmentBuild -and !$runnerArtifactReusable -and $null -ne $runnerArtifactRecord -and
    [string]$runnerArtifactRecord.status -eq 'SUCCESS' -and
    $null -eq $runnerArtifactRecord.PSObject.Properties['fingerprintSchema']) {
    if (Test-EveryArrowReleaseStageReusable -StageState $runnerArtifactRecord `
        -InputFingerprint ([string]$runnerArtifactRecord.inputFingerprint) `
        -ExpectedOutputs $runnerArtifactOutputs) {
        try {
            $verifiedLegacyArtifact = Assert-EveryArrowDittoeRunnerArtifact `
                -Directory $runnerArtifactDirectory `
                -ReleaseVersion $releaseVersionValue
            $artifactRevisions = @{}
            foreach ($repository in @($verifiedLegacyArtifact.manifest.repositories)) {
                $artifactRevisions[[string]$repository.name] = [string]$repository.sha
            }
            foreach ($requiredRepository in @('everyarrow')) {
                if (!$artifactRevisions.ContainsKey($requiredRepository) -or
                    [string]::IsNullOrWhiteSpace([string]$artifactRevisions[$requiredRepository])) {
                    throw "Legacy artifact provenance is missing $requiredRepository."
                }
            }
            $artifactDittoeFingerprint = Get-DittoeSourceFingerprintAtRevisions `
                -ProductRepository $repositories['everyarrow'] -ProductRevision $artifactRevisions['everyarrow']
            if ($artifactDittoeFingerprint -ne $fingerprints['Source:DITTOE']) {
                throw 'Legacy artifact DITTOE source trees do not match the current release inputs.'
            }
            $runnerArtifactRecord.inputFingerprint = $fingerprints['Artifact:dittoe-runner']
            $runnerArtifactRecord | Add-Member -NotePropertyName fingerprintSchema -NotePropertyValue 2 -Force
            Save-State
            $runnerArtifactReusable = $true
            Write-Host 'Migrated the validated DITTOE Runner artifact to the component-scoped fingerprint.'
        } catch {
            Write-Warning "The legacy DITTOE Runner artifact fingerprint could not be migrated: $($_.Exception.Message)"
        }
    }
}
if ($runnerArtifactReusable) {
    try {
        $null = Assert-EveryArrowDittoeRunnerArtifact -Directory $runnerArtifactDirectory -ReleaseVersion $releaseVersionValue
    } catch {
        $runnerArtifactReusable = $false
        Write-Warning "The recorded DITTOE Runner artifact cannot be reused: $($_.Exception.Message)"
    }
}
$runnerArtifactBuilt = $false
if ('Artifact:dittoe-runner' -in $invalidated -or !$runnerArtifactReusable) {
    Invoke-StageProcess -Stage 'Artifact:dittoe-runner' -Fingerprint $fingerprints['Artifact:dittoe-runner'] -FilePath (Get-Process -Id $PID).Path -Arguments @(
        '-NoProfile', '-ExecutionPolicy', 'Bypass',
        '-File', (Join-Path $PSScriptRoot 'Build-EveryArrowDittoeRunnerArtifact.ps1'),
        '-SourceProvenancePath', $sourceManifestPath,
        '-ReleaseVersion', $releaseVersionValue,
        '-OutputDirectory', $runnerArtifactDirectory,
        '-ResultPath', $runnerArtifactBuildResultPath,
        '-DockerPath', $DockerPath
    ) -LogPath (Join-Path $runRoot 'Artifact-dittoe-runner.log') -Outputs $runnerArtifactOutputs
    $stageRecords['Artifact:dittoe-runner']['fingerprintSchema'] = 2
    Save-State
    $runnerArtifactBuilt = $true
} else {
    Write-StageResume -Stage 'Artifact:dittoe-runner' -Record (Get-StageRecord 'Artifact:dittoe-runner') -Detail $runnerArtifactManifestPath
}

$runnerArtifactValidationResultPath = Join-Path $runRoot 'dittoe-runner-artifact-validation-result.json'
if ($runnerArtifactBuilt -or 'Validate:dittoe-runner' -in $invalidated -or
    !(Test-EveryArrowReleaseStageReusable -StageState (Get-StageRecord 'Validate:dittoe-runner') -InputFingerprint $fingerprints['Validate:dittoe-runner'] -ExpectedOutputs @($runnerArtifactValidationResultPath))) {
    Invoke-StageProcess -Stage 'Validate:dittoe-runner' -Fingerprint $fingerprints['Validate:dittoe-runner'] -FilePath (Get-Process -Id $PID).Path -Arguments @(
        '-NoProfile', '-ExecutionPolicy', 'Bypass',
        '-File', (Join-Path $PSScriptRoot 'test\Test-EveryArrowDittoeRunnerArtifact.ps1'),
        '-ArtifactDirectory', $runnerArtifactDirectory,
        '-ReleaseVersion', $releaseVersionValue,
        '-ResultPath', $runnerArtifactValidationResultPath
    ) -LogPath (Join-Path $runRoot 'Validate-dittoe-runner.log') -Outputs @($runnerArtifactValidationResultPath)
} else {
    Write-StageResume -Stage 'Validate:dittoe-runner' -Record (Get-StageRecord 'Validate:dittoe-runner') -Detail $runnerArtifactValidationResultPath
}

$databaseResultPath = Join-Path $runRoot "database-result.json"
if (!$developmentBuild) {
if ('Database' -in $invalidated -or !(Test-EveryArrowReleaseStageReusable -StageState (Get-StageRecord 'Database') -InputFingerprint $fingerprints['Database'] -ExpectedOutputs @($databaseResultPath))) {
    Invoke-StageProcess -Stage "Database" -Fingerprint $fingerprints["Database"] -FilePath (Get-Process -Id $PID).Path -Arguments @(
        "-NoProfile", "-ExecutionPolicy", "Bypass",
        "-File", (Join-Path $PSScriptRoot "Invoke-EveryArrowDockerDatabaseUpgrade.ps1"),
        "-InstallRoot", $InstallRoot,
        "-DockerPath", $DockerPath,
        "-RunId", $releaseId,
        "-ResultPath", $databaseResultPath,
        "-ReadyTimeoutSeconds", [string]$HealthTimeoutSeconds
    ) -LogPath (Join-Path $runRoot "Database.log") -Outputs @($databaseResultPath)
} else { Write-StageResume -Stage "Database" -Record (Get-StageRecord "Database") }
} else { Update-ReleaseDashboardStage -Stage 'Database' -Status 'SKIPPED' }

$configurationJson = @(& $DockerPath compose -f (Join-Path $InstallRoot "docker-compose.yml") config --format json)
if ($LASTEXITCODE -ne 0) { throw "Docker Compose configuration could not be read." }
$configuration = ($configurationJson -join "`n") | ConvertFrom-Json
$descriptor = Get-EveryArrowApplicationReleaseDescriptor -ReleaseVersion $releaseVersionValue `
    -AvailableServices @($configuration.services.PSObject.Properties.Name) -IncludeDockerRunner ($RunnerTarget -eq 'DOCKER')
$manifestPath = Join-Path $applicationReleaseRoot "$releaseId\release.json"
$imageStages = [ordered]@{
    'Image:infrastructure' = 'infrastructure'
    'Image:event-manager' = 'event-manager'
    'Image:console' = 'console-ui'
}
if ($RunnerTarget -eq 'DOCKER') { $imageStages['Image:dittoe-runner'] = 'dittoe-runner' }
foreach ($entry in $imageStages.GetEnumerator()) {
    $stage = [string]$entry.Key
    $component = [string]$entry.Value
    if ($developmentBuild -and $component -eq 'infrastructure') {
        Update-ReleaseDashboardStage -Stage $stage -Status 'SKIPPED'
        continue
    }
    $imageTag = if ($component -eq 'infrastructure') { 'everyarrow-keycloak:local' } else { [string]$descriptor.images[$component] }
    $imageTag = Get-EveryArrowBuildImageTag -Tag $imageTag -Profile $trustProfile
    $imageResult = Join-Path $runRoot "$($stage.Replace(':', '-'))-result.json"
    $record = Get-StageRecord $stage
    $imageExists = Test-NativeCommand -FilePath $DockerPath -Arguments @("image", "inspect", $imageTag)
    $reusable = $stage -notin $invalidated -and $null -ne $record -and [string]$record.status -eq 'SUCCESS' -and [string]$record.inputFingerprint -eq $fingerprints[$stage]
    if (!$developmentBuild -and !$reusable -and $component -eq 'console-ui' -and $imageExists -and
        $null -ne $record -and [string]$record.status -eq 'SUCCESS' -and
        $null -eq $record.PSObject.Properties['fingerprintSchema'] -and
        (Test-Path -LiteralPath $imageResult -PathType Leaf)) {
        try {
            $priorResult = Get-Content -LiteralPath $imageResult -Raw | ConvertFrom-Json
            $currentImageId = @(& $DockerPath image inspect --format '{{.Id}}' $imageTag | Select-Object -First 1)
            $uiRevision = @(& $DockerPath image inspect --format '{{ index .Config.Labels "org.opencontainers.image.revision" }}' $imageTag | Select-Object -First 1)
            $priorConsoleFingerprint = Get-EveryArrowReleaseFingerprint @{
                tree = Get-GitTreeFingerprintAtRevision `
                    -Repository $repositories['everyarrow'] `
                    -Revision ([string]$uiRevision[0]) `
                    -Path 'console'
            }
            if ($currentImageId.Count -eq 1 -and
                [string]$priorResult.image.id -eq [string]$currentImageId[0] -and
                $priorConsoleFingerprint -eq $fingerprints['Source:Console']) {
                $record.inputFingerprint = $fingerprints[$stage]
                $record | Add-Member -NotePropertyName fingerprintSchema -NotePropertyValue 2 -Force
                Save-State
                $reusable = $true
                Write-Host 'Migrated the validated Console image to the component-scoped fingerprint.'
            }
        } catch {
            Write-Warning "The legacy Console image fingerprint could not be migrated: $($_.Exception.Message)"
        }
    }
    if ($reusable -and !$imageExists) {
        $oldTagProperty = $record.PSObject.Properties['imageTag']
        if ($null -ne $oldTagProperty -and ![string]::IsNullOrWhiteSpace([string]$oldTagProperty.Value)) {
            $imageExists = Test-NativeCommand -FilePath $DockerPath -Arguments @("image", "tag", [string]$oldTagProperty.Value, $imageTag)
        }
    }
    # Activation rollback can retag the previous image without changing source
    # fingerprints. A present tag alone does not prove this candidate was built.
    if ($reusable -and $imageExists) {
        try {
            $builtResult = Get-Content -LiteralPath $imageResult -Raw -ErrorAction Stop | ConvertFrom-Json
            $taggedImageIds = @(& $DockerPath image inspect --format '{{.Id}}' $imageTag)
            $reusable = $LASTEXITCODE -eq 0 -and $taggedImageIds.Count -eq 1 -and
                ![string]::IsNullOrWhiteSpace([string]$builtResult.image.id) -and
                [string]$builtResult.image.id -eq [string]$taggedImageIds[0]
        } catch {
            $reusable = $false
        }
    }
    if (!$reusable -or !$imageExists) {
        if (!$developmentBuild -and $imageExists -and $component -ne 'infrastructure') {
            $rollbackTag = Get-EveryArrowRollbackImageTag -ReleaseId $releaseId -Service $component
            $rollbackExists = Test-NativeCommand -FilePath $DockerPath -Arguments @('image', 'inspect', $rollbackTag)
            if (!$rollbackExists) {
                if (!(Test-NativeCommand -FilePath $DockerPath -Arguments @('image', 'tag', $imageTag, $rollbackTag))) {
                    throw "Could not preserve $imageTag as rollback image $rollbackTag before rebuilding it."
                }
                Write-Host "Preserved rollback image: $rollbackTag"
            } else {
                Write-Host "Preserving existing last-known-good rollback checkpoint: $rollbackTag"
            }
        }
        Invoke-StageProcess -Stage $stage -Fingerprint $fingerprints[$stage] -FilePath (Get-Process -Id $PID).Path -Arguments @(
            "-NoProfile", "-ExecutionPolicy", "Bypass",
            "-File", (Join-Path $PSScriptRoot "Invoke-EveryArrowDockerImageBuild.ps1"),
            "-InstallRoot", $InstallRoot,
            "-DockerPath", $DockerPath,
            "-ReleaseVersion", $releaseVersionValue,
            "-SourceProvenancePath", $sourceManifestPath,
            "-RunnerArtifactDirectory", $runnerArtifactDirectory,
            "-ResultPath", $imageResult,
            "-RunnerTarget", $RunnerTarget,
            "-BuildComponent", $component
        ) -LogPath (Join-Path $runRoot "$($stage.Replace(':', '-')).log") -Outputs @($imageResult)
        $stageRecords[$stage]['fingerprintSchema'] = 2
        $stageRecords[$stage]["imageTag"] = $imageTag
        Save-State
    } else { Write-StageResume -Stage $stage -Record $record -Detail $imageTag }
}

if ($developmentBuild) {
    foreach ($stage in @('Activate', 'Health', 'Retention')) { Update-ReleaseDashboardStage -Stage $stage -Status 'SKIPPED' }
    $developmentImages = @($imageStages.GetEnumerator() | Where-Object { $_.Value -ne 'infrastructure' } | ForEach-Object {
        $imageResultPath = Join-Path $runRoot "$(([string]$_.Key).Replace(':', '-'))-result.json"
        $imageResultDocument = Get-Content -LiteralPath $imageResultPath -Raw | ConvertFrom-Json
        if ([string]$imageResultDocument.status -ne 'SUCCESS' -or [string]$imageResultDocument.trustProfile -ne 'Development') {
            throw "Development image evidence is incomplete: $imageResultPath"
        }
        $imageResultDocument.image
    })
    $developmentRunner = Assert-EveryArrowDittoeRunnerArtifact -Directory $runnerArtifactDirectory -ReleaseVersion $releaseVersionValue
    $archiveKey = Get-EveryArrowReleaseFingerprint ([ordered]@{
        version = $releaseVersionValue; images = $developmentImages
        runnerPackage = $developmentRunner.packageArchiveSha256
        repositories = @($builtSource.repositories | ForEach-Object { [ordered]@{ name = $_.name; sha = $_.sha } })
    })
    $developmentManifestPath = Join-Path $runRoot 'development-build.json'
    Write-EveryArrowBuildJsonFile -Path $developmentManifestPath -Value ([ordered]@{
        schemaVersion = 1; status = 'BUILT'; trustProfile = 'Development'
        releaseVersion = $releaseVersionValue; archiveKey = $archiveKey
        images = $developmentImages; repositories = @($builtSource.repositories)
        runnerArtifact = [ordered]@{ artifactPath = $runnerArtifactJarPath }
    }) | Out-Null
    $developmentArchiveDirectory = Join-Path $ArchiveRoot "development\$releaseVersionValue\$archiveKey"
    $developmentArchiveOutputs = @('bundle.json', 'build.json', 'checksums.sha256', 'everyarrow-images.tar', 'dittoe-runner.package.tar.gz') |
        ForEach-Object { Join-Path $developmentArchiveDirectory $_ }
    $developmentArchiveFingerprint = Get-EveryArrowReleaseFingerprint ([ordered]@{
        key = $archiveKey; root = $ArchiveRoot; maximumBytes = $MaximumImageArchiveBytes
        exporter = Get-GitTreeFingerprint -Repository $repoRoot -Path 'scripts/build/docker/Export-EveryArrowDockerRelease.ps1'
    })
    if ('Archive' -in $invalidated -or !(Test-EveryArrowReleaseStageReusable -StageState (Get-StageRecord 'Archive') `
            -InputFingerprint $developmentArchiveFingerprint -ExpectedOutputs $developmentArchiveOutputs)) {
        Invoke-StageProcess -Stage 'Archive' -Fingerprint $developmentArchiveFingerprint -FilePath (Get-Process -Id $PID).Path -Arguments @(
            '-NoProfile', '-ExecutionPolicy', 'Bypass',
            '-File', (Join-Path $PSScriptRoot 'docker\Export-EveryArrowDockerRelease.ps1'),
            '-ReleaseManifestPath', $developmentManifestPath, '-ArchiveRoot', $ArchiveRoot,
            '-DockerPath', $DockerPath, '-MaximumImageArchiveBytes', [string]$MaximumImageArchiveBytes,
            '-DevelopmentArchive', '-ReplaceExisting'
        ) -LogPath (Join-Path $runRoot 'Archive.log') -Outputs $developmentArchiveOutputs
    } else { Write-StageResume -Stage 'Archive' -Record (Get-StageRecord 'Archive') }
    if ($script:releaseDashboardEnabled) { Complete-EveryArrowBuildDashboard -Status SUCCESS }
    Write-ReleaseDashboardSummaries
    Write-Host 'Development images compiled and archived with -development tags. Activation and release retention remain skipped.'
    Write-Host "Development source manifest: $sourceManifestPath"
    Write-Host "Development archive: $developmentArchiveDirectory"
    return
}

$applicationResultPath = Join-Path $runRoot "application-release-result.json"
$healthResultPath = Join-Path $runRoot "application-health-result.json"
$activationNeeded = 'Activate' -in $invalidated -or
    !(Test-EveryArrowReleaseStageReusable -StageState (Get-StageRecord 'Activate') -InputFingerprint $fingerprints['Activate'] -ExpectedOutputs @($applicationResultPath, $manifestPath))
if ($activationNeeded) {
    $arguments = @(
        "-NoProfile", "-ExecutionPolicy", "Bypass",
        "-File", (Join-Path $PSScriptRoot "Invoke-EveryArrowDockerApplicationRelease.ps1"),
        "-InstallRoot", $InstallRoot,
        "-DockerPath", $DockerPath,
        "-ReleaseVersion", $releaseVersionValue,
        "-SourceProvenancePath", $sourceManifestPath,
        "-RunnerArtifactDirectory", $runnerArtifactDirectory,
        "-ResultPath", $applicationResultPath,
        "-RunnerTarget", $RunnerTarget,
        "-HealthTimeoutSeconds", [string]$HealthTimeoutSeconds,
        "-ActivateOnly"
    )
    if (Test-Path -LiteralPath $manifestPath -PathType Leaf) {
        $existingApplicationManifest = Get-Content -LiteralPath $manifestPath -Raw | ConvertFrom-Json
        if ([string]$existingApplicationManifest.status -eq 'SUCCESS') {
            $arguments += '-ReplaceSuccessfulRelease'
        } else {
            $arguments += '-ResumeCandidate'
        }
    }
    Invoke-StageProcess -Stage "Activate" -Fingerprint $fingerprints["Activate"] -FilePath (Get-Process -Id $PID).Path -Arguments $arguments -LogPath (Join-Path $runRoot "Activate.log") -Outputs @($applicationResultPath, $manifestPath)
} else {
    Write-StageResume -Stage "Activate" -Record (Get-StageRecord "Activate")
}

$healthNeeded = $activationNeeded -or 'Health' -in $invalidated -or
    !(Test-EveryArrowReleaseStageReusable -StageState (Get-StageRecord 'Health') -InputFingerprint $fingerprints['Health'] -ExpectedOutputs @($healthResultPath))
if ($healthNeeded) {
    Invoke-StageProcess -Stage "Health" -Fingerprint $fingerprints["Health"] -FilePath (Get-Process -Id $PID).Path -Arguments @(
        "-NoProfile", "-ExecutionPolicy", "Bypass",
        "-File", (Join-Path $PSScriptRoot "test\Test-EveryArrowDockerReadiness.ps1"),
        "-InstallRoot", $InstallRoot,
        "-DockerPath", $DockerPath,
        "-ReleaseVersion", $releaseVersionValue,
        "-ResultPath", $healthResultPath,
        "-HealthTimeoutSeconds", [string]$HealthTimeoutSeconds,
        "-AllowCandidate"
    ) -LogPath (Join-Path $runRoot "Health.log") -Outputs @($healthResultPath)

    try {
        $healthResult = Get-Content -LiteralPath $healthResultPath -Raw | ConvertFrom-Json
        $activeManifest = Get-Content -LiteralPath $manifestPath -Raw | ConvertFrom-Json
        $activeManifest.status = 'SUCCESS'
        $activeManifest.activatedAt = (Get-Date).ToUniversalTime().ToString('o')
        $activeManifest.health = $healthResult
        Write-EveryArrowBuildJsonFile -Value $activeManifest -Path $manifestPath -Depth 12 | Out-Null
        Remove-Item -LiteralPath (Join-Path (Split-Path -Parent $manifestPath) 'previous-success.json') `
            -Force -ErrorAction SilentlyContinue
        foreach ($service in @($descriptor.services)) {
            $rollbackTag = Get-EveryArrowRollbackImageTag -ReleaseId $releaseId -Service ([string]$service)
            Test-NativeCommand -FilePath $DockerPath -Arguments @('image', 'rm', $rollbackTag) | Out-Null
        }
    } catch {
        Set-StageRecord -Name 'Health' -Status 'FAILED' -Fingerprint $fingerprints['Health'] `
            -Outputs @($healthResultPath) -LogPath (Join-Path $runRoot 'Health.log') -Failure $_.Exception.Message
        Update-ReleaseDashboardStage -Stage 'Health' -Status 'FAILURE'
        throw
    }
} else {
    Write-StageResume -Stage "Health" -Record (Get-StageRecord "Health")
}

if ($CandidateOnly) {
    Update-ReleaseDashboardStage -Stage 'Archive' -Status 'SKIPPED'
    Update-ReleaseDashboardStage -Stage 'Retention' -Status 'SKIPPED'
    if ($script:releaseDashboardEnabled) { Complete-EveryArrowBuildDashboard -Status SUCCESS }
    Write-ReleaseDashboardSummaries
    Write-Host "EveryArrow Docker candidate is healthy: $releaseVersionValue"
    Write-Host "Archive and Retention were intentionally skipped pending demo evidence."
    Write-Host "State: $statePath"
    return
}

$archiveDirectory = Join-Path $ArchiveRoot $releaseVersionValue
$archiveSizeReportPath = Join-Path $archiveDirectory 'size-report.json'
$archivedReleaseManifestPath = Join-Path $archiveDirectory 'release.json'
$archiveIdentityMatches = Test-ReleaseArchiveImageIdentity -LiveManifestPath $manifestPath -ArchivedManifestPath $archivedReleaseManifestPath
$archiveStateReusable = Test-EveryArrowReleaseStageReusable -StageState (Get-StageRecord 'Archive') -InputFingerprint $fingerprints['Archive'] -ExpectedOutputs @($archiveDirectory, $archiveSizeReportPath, $archivedReleaseManifestPath)
if ('Archive' -in $invalidated -or !$archiveStateReusable -or !$archiveIdentityMatches) {
    $archiveExists = Test-Path -LiteralPath $archiveDirectory -PathType Container
    $archiveArguments = @(
        "-NoProfile", "-ExecutionPolicy", "Bypass",
        "-File", (Join-Path $PSScriptRoot "docker\Export-EveryArrowDockerRelease.ps1"),
        "-ReleaseManifestPath", $manifestPath,
        "-ArchiveRoot", $ArchiveRoot,
        "-DockerPath", $DockerPath,
        "-MaximumImageArchiveBytes", [string]$MaximumImageArchiveBytes
    )
    if ($archiveExists) { $archiveArguments += '-ReplaceExisting' }
    Invoke-StageProcess -Stage "Archive" -Fingerprint $fingerprints["Archive"] -FilePath (Get-Process -Id $PID).Path -Arguments $archiveArguments -LogPath (Join-Path $runRoot "Archive.log") -Outputs @($archiveDirectory, $archiveSizeReportPath, $archivedReleaseManifestPath)
    if (!(Test-ReleaseArchiveImageIdentity -LiveManifestPath $manifestPath -ArchivedManifestPath $archivedReleaseManifestPath)) {
        $failure = "Archive image identities do not match the activated release: $archiveDirectory"
        Set-StageRecord -Name 'Archive' -Status 'FAILED' -Fingerprint $fingerprints['Archive'] -Outputs @($archiveDirectory) -LogPath (Join-Path $runRoot "Archive.log") -Failure $failure
        Update-ReleaseDashboardStage -Stage 'Archive' -Status 'FAILURE'
        throw $failure
    }
} else { Write-StageResume -Stage "Archive" -Record (Get-StageRecord "Archive") }

$retentionResultPath = Join-Path $runRoot "retention-result.json"
if ('Retention' -in $invalidated -or !(Test-EveryArrowReleaseStageReusable -StageState (Get-StageRecord 'Retention') -InputFingerprint $fingerprints['Retention'] -ExpectedOutputs @($retentionResultPath))) {
    Invoke-StageProcess -Stage "Retention" -Fingerprint $fingerprints["Retention"] -FilePath (Get-Process -Id $PID).Path -Arguments @(
        "-NoProfile", "-ExecutionPolicy", "Bypass",
        "-File", (Join-Path $PSScriptRoot "Invoke-EveryArrowDockerReleaseRetention.ps1"),
        "-InstallRoot", $InstallRoot,
        "-DockerPath", $DockerPath,
        "-RetentionCount", "2",
        "-ResultPath", $retentionResultPath
    ) -LogPath (Join-Path $runRoot "Retention.log") -Outputs @($retentionResultPath)
} else { Write-StageResume -Stage "Retention" -Record (Get-StageRecord "Retention") }

if ($script:releaseDashboardEnabled) { Complete-EveryArrowBuildDashboard -Status SUCCESS }
Write-ReleaseDashboardSummaries
Write-Host "EveryArrow staged Docker release completed: $releaseVersionValue"
Write-Host "State: $statePath"
Write-Host "Archive: $archiveDirectory"
