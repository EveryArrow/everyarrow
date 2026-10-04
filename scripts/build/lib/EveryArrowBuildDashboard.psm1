# Build subsystem module; canonical location is scripts/build/lib.
Set-StrictMode -Version Latest

$script:Dashboard = $null
$script:StageTicker = $null
$script:TickingStageName = $null

if (-not ('EveryArrow.BuildStageTicker' -as [type])) {
    Add-Type -TypeDefinition @'
using System;
using System.Threading;

namespace EveryArrow
{
    public sealed class BuildStageTicker : IDisposable
    {
        private readonly object sync = new object();
        private readonly string stageName;
        private readonly DateTimeOffset startedAt;
        private Timer timer;
        private bool disposed;

        public BuildStageTicker(string stageName, DateTimeOffset startedAt)
        {
            this.stageName = stageName;
            this.startedAt = startedAt;
        }

        public void Start()
        {
            Render();
            timer = new Timer(_ => Render(), null, 1000, 1000);
        }

        public void StopAndClear()
        {
            lock (sync)
            {
                if (disposed) return;
                disposed = true;
                if (timer != null)
                {
                    timer.Dispose();
                    timer = null;
                }
                ClearLine();
            }
        }

        private void Render()
        {
            lock (sync)
            {
                if (disposed) return;
                TimeSpan elapsed = DateTimeOffset.UtcNow - startedAt;
                string timerText = elapsed.TotalHours >= 1
                    ? string.Format("{0:00}:{1:00}:{2:00}", (int)elapsed.TotalHours, elapsed.Minutes, elapsed.Seconds)
                    : string.Format("{0:00}:{1:00}", (int)elapsed.TotalMinutes, elapsed.Seconds);
                string line = string.Format("[ ] {0,-34} {1,8}   RUNNING", stageName, timerText);
                ConsoleColor prior = Console.ForegroundColor;
                Console.ForegroundColor = ConsoleColor.Yellow;
                Console.Write("\r" + line);
                Console.ForegroundColor = prior;
            }
        }

        private static void ClearLine()
        {
            int width = 100;
            try
            {
                width = Math.Max(1, Math.Min(Console.WindowWidth - 1, 140));
            }
            catch
            {
            }
            Console.Write("\r" + new string(' ', width) + "\r");
        }

        public void Dispose()
        {
            StopAndClear();
        }
    }
}
'@
}

function Start-EveryArrowBuildDashboard {
    [CmdletBinding()]
    param(
        [Parameter(Mandatory)][string]$Title,
        [Parameter(Mandatory)][string[]]$Stages,
        [string]$JournalPath = ''
    )

    $records = [ordered]@{}
    foreach ($stage in $Stages) {
        $records[$stage] = [ordered]@{
            name = $stage
            status = 'WAITING'
            startedAtUtc = $null
            finishedAtUtc = $null
            elapsedSeconds = 0
            detail = $null
        }
    }
    $script:Dashboard = [ordered]@{
        title = $Title
        journalPath = $JournalPath
        interactive = [Environment]::UserInteractive -and
            $Host.Name -eq 'ConsoleHost' -and
            ![Console]::IsOutputRedirected
        records = $records
    }
    Stop-EveryArrowBuildStageTicker

    Write-Host $Title
    Write-Host 'Build stages'
    $number = 0
    foreach ($stage in $Stages) {
        $number++
        Write-Host ("  {0,2}. {1}" -f $number, $stage) -ForegroundColor DarkGray
    }
    Write-Host ''
}

function Update-EveryArrowBuildStage {
    [CmdletBinding()]
    param(
        [Parameter(Mandatory)][string]$Name,
        [Parameter(Mandatory)]
        [ValidateSet('WAITING', 'RUNNING', 'SUCCESS', 'FAILURE', 'CURRENT', 'RESUMED', 'SKIPPED')]
        [string]$Status,
        [string]$Detail = ''
    )

    if ($null -eq $script:Dashboard) {
        return
    }
    if (!$script:Dashboard.records.Contains($Name)) {
        $script:Dashboard.records[$Name] = [ordered]@{
            name = $Name
            status = 'WAITING'
            startedAtUtc = $null
            finishedAtUtc = $null
            elapsedSeconds = 0
            detail = $null
        }
    }

    $record = $script:Dashboard.records[$Name]
    $now = [DateTimeOffset]::UtcNow
    if ($Status -eq 'RUNNING' -and $null -eq $record.startedAtUtc) {
        $record.startedAtUtc = $now.ToString('O')
    }
    if ($Status -eq 'RUNNING' -and $null -ne $record.startedAtUtc) {
        $record.elapsedSeconds = [Math]::Round(
            ($now - [DateTimeOffset]::Parse([string]$record.startedAtUtc)).TotalSeconds,
            3)
    }
    if ($Status -in @('SUCCESS', 'FAILURE', 'CURRENT', 'RESUMED', 'SKIPPED')) {
        if ($null -eq $record.startedAtUtc) {
            $record.startedAtUtc = $now.ToString('O')
        }
        $record.finishedAtUtc = $now.ToString('O')
        $record.elapsedSeconds = [Math]::Round(
            ($now - [DateTimeOffset]::Parse([string]$record.startedAtUtc)).TotalSeconds,
            3)
    }
    $record.status = $Status
    if (![string]::IsNullOrWhiteSpace($Detail)) {
        $record.detail = $Detail.Trim()
    }

    Save-EveryArrowBuildDashboardJournal
    Write-EveryArrowBuildDashboardLine -Record $record
}

function Complete-EveryArrowBuildDashboard {
    [CmdletBinding()]
    param(
        [Parameter(Mandatory)][ValidateSet('SUCCESS', 'FAILURE')][string]$Status,
        [string]$Failure = ''
    )

    if ($null -eq $script:Dashboard) {
        return
    }
    if ($Status -eq 'FAILURE') {
        $runningStage = @($script:Dashboard.records.Values | Where-Object { [string]$_.status -eq 'RUNNING' } | Select-Object -Last 1)
        if ($runningStage.Count -gt 0) {
            Update-EveryArrowBuildStage -Name ([string]$runningStage[0].name) -Status FAILURE -Detail $Failure
        }
    }
    Stop-EveryArrowBuildStageTicker
    if ([string]::IsNullOrWhiteSpace([string]$script:Dashboard.journalPath)) {
        return
    }
    $journal = Read-EveryArrowBuildDashboardJournal
    $journal.status = $Status
    $journal.finishedAtUtc = [DateTimeOffset]::UtcNow.ToString('O')
    $journal.failure = if ([string]::IsNullOrWhiteSpace($Failure)) { $null } else { $Failure.Trim() }
    Write-EveryArrowBuildDashboardJournal -Journal $journal
}

function Save-EveryArrowBuildDashboardJournal {
    if ([string]::IsNullOrWhiteSpace([string]$script:Dashboard.journalPath)) {
        return
    }
    $journal = Read-EveryArrowBuildDashboardJournal
    $journal.stages = @($script:Dashboard.records.Values | ForEach-Object { [pscustomobject]$_ })
    Write-EveryArrowBuildDashboardJournal -Journal $journal
}

function Read-EveryArrowBuildDashboardJournal {
    $path = [string]$script:Dashboard.journalPath
    if (!(Test-Path -LiteralPath $path -PathType Leaf)) {
        throw "EveryArrow build journal was not found: $path"
    }
    return Get-Content -LiteralPath $path -Raw | ConvertFrom-Json
}

function Write-EveryArrowBuildDashboardJournal {
    param([Parameter(Mandatory)]$Journal)

    $path = [string]$script:Dashboard.journalPath
    $temporaryPath = "$path.tmp"
    $Journal | ConvertTo-Json -Depth 12 | Set-Content -LiteralPath $temporaryPath -Encoding UTF8
    Move-Item -LiteralPath $temporaryPath -Destination $path -Force
}

function Write-EveryArrowBuildDashboardLine {
    param([Parameter(Mandatory)]$Record)

    if ([bool]$script:Dashboard.interactive -and [string]$Record.status -eq 'RUNNING') {
        if ($script:TickingStageName -ne [string]$Record.name) {
            Stop-EveryArrowBuildStageTicker
            $script:StageTicker = [EveryArrow.BuildStageTicker]::new(
                [string]$Record.name,
                [DateTimeOffset]::Parse([string]$Record.startedAtUtc))
            $script:TickingStageName = [string]$Record.name
            $script:StageTicker.Start()
        }
        return
    }

    Stop-EveryArrowBuildStageTicker
    $indicator = switch ([string]$Record.status) {
        'SUCCESS' { "[$([char]0x2713)]" }
        'CURRENT' { "[$([char]0x2713)]" }
        'RESUMED' { "[$([char]0x2713)]" }
        'FAILURE' { "[$([char]0x2717)]" }
        'SKIPPED' { '[-]' }
        default { '[ ]' }
    }
    $color = switch ([string]$Record.status) {
        'SUCCESS' { 'Green' }
        'CURRENT' { 'Green' }
        'RESUMED' { 'Green' }
        'FAILURE' { 'Red' }
        'RUNNING' { 'Yellow' }
        'SKIPPED' { 'DarkYellow' }
        default { 'DarkGray' }
    }
    $elapsed = [TimeSpan]::FromSeconds([Math]::Max(0, [double]$Record.elapsedSeconds))
    $timer = if ([string]$Record.status -eq 'CURRENT') {
        '        '
    } elseif ($elapsed.TotalHours -ge 1) {
        $elapsed.ToString('hh\:mm\:ss')
    } else {
        $elapsed.ToString('mm\:ss')
    }
    $detail = if ([string]::IsNullOrWhiteSpace([string]$Record.detail)) { '' } else { " - $([string]$Record.detail)" }
    Write-Host ("{0} {1,-34} {2,8}   {3}{4}" -f $indicator, $Record.name, $timer, $Record.status, $detail) -ForegroundColor $color
}

function Stop-EveryArrowBuildStageTicker {
    if ($null -ne $script:StageTicker) {
        $script:StageTicker.StopAndClear()
        $script:StageTicker.Dispose()
    }
    $script:StageTicker = $null
    $script:TickingStageName = $null
}

Export-ModuleMember -Function @(
    'Start-EveryArrowBuildDashboard',
    'Update-EveryArrowBuildStage',
    'Complete-EveryArrowBuildDashboard'
)
