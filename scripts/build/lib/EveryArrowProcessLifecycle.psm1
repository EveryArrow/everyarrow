# Build subsystem module; canonical location is scripts/build/lib.
Set-StrictMode -Version Latest

function ConvertTo-EveryArrowUtcProcessStartTime {
    param([Parameter(Mandatory)]$Value)

    if ($Value -is [datetime]) {
        return $Value.ToUniversalTime()
    }
    if ($Value -is [datetimeoffset]) {
        return $Value.UtcDateTime
    }
    return [datetimeoffset]::Parse(
        [string]$Value,
        [Globalization.CultureInfo]::InvariantCulture
    ).UtcDateTime
}

function Test-EveryArrowTrackedProcess {
    param([AllowNull()][pscustomobject]$TrackedProcess)

    if ($null -eq $TrackedProcess -or $null -eq $TrackedProcess.processId) {
        return $false
    }
    $process = Get-Process -Id ([int]$TrackedProcess.processId) -ErrorAction SilentlyContinue
    if ($null -eq $process) {
        return $false
    }
    $trackedStartTimeUtc = ConvertTo-EveryArrowUtcProcessStartTime -Value $TrackedProcess.processStartTimeUtc
    return $process.StartTime.ToUniversalTime().Ticks -eq $trackedStartTimeUtc.Ticks
}

function Stop-EveryArrowTrackedProcess {
    param(
        [Parameter(Mandatory)][string]$Name,
        [AllowNull()][pscustomobject]$TrackedProcess,
        [switch]$Quiet
    )

    if ($null -eq $TrackedProcess -or $null -eq $TrackedProcess.processId) {
        return $null
    }
    $process = Get-Process -Id ([int]$TrackedProcess.processId) -ErrorAction SilentlyContinue
    if ($null -eq $process) {
        if (!$Quiet) { Write-Host "$Name is already stopped." }
        return $null
    }
    if (!(Test-EveryArrowTrackedProcess -TrackedProcess $TrackedProcess)) {
        if (!$Quiet) {
            Write-Warning "Refusing to stop PID $($process.Id) for $Name because its start time does not match the tracked process. The tracked PID has been reused; treating this service record as stale."
        }
        return $null
    }

    Stop-Process -Id $process.Id
    if (!$process.WaitForExit(10000)) {
        Stop-Process -Id $process.Id -Force
        $process.WaitForExit(5000) | Out-Null
    }
    if (!$Quiet) { Write-Host "Stopped $Name (PID $($process.Id))." }
    return $process.Id
}

function Stop-EveryArrowTrackedEnvironment {
    param(
        [Parameter(Mandatory)][string]$Type,
        [Parameter(Mandatory)][string]$StatePath,
        [switch]$Quiet
    )

    if (!(Test-Path -LiteralPath $StatePath -PathType Leaf)) {
        return [pscustomobject]@{
            type = $Type
            status = 'NOT_TRACKED'
            stoppedProcessIds = @()
            statePath = $StatePath
        }
    }

    $state = Get-Content -LiteralPath $StatePath -Raw | ConvertFrom-Json
    if ([string]$state.status -eq 'STOPPED') {
        return [pscustomobject]@{
            type = $Type
            status = 'STOPPED'
            stoppedProcessIds = @()
            statePath = $StatePath
        }
    }
    $stoppedProcessIds = [Collections.Generic.List[int]]::new()
    $consoleProcessId = Stop-EveryArrowTrackedProcess -Name 'Vite Console' -TrackedProcess $state.console -Quiet:$Quiet
    if ($null -ne $consoleProcessId) {
        $stoppedProcessIds.Add([int]$consoleProcessId)
    }
    $eventManagerProcessId = Stop-EveryArrowTrackedProcess -Name "$Type Event Manager" -TrackedProcess $state.eventManager -Quiet:$Quiet
    if ($null -ne $eventManagerProcessId) {
        $stoppedProcessIds.Add([int]$eventManagerProcessId)
    }

    $state.status = 'STOPPED'
    $state | Add-Member -NotePropertyName stoppedAtUtc -NotePropertyValue ([DateTimeOffset]::UtcNow.ToString('O')) -Force
    $state | Add-Member -NotePropertyName stoppedProcessIds -NotePropertyValue @($stoppedProcessIds) -Force
    $state | ConvertTo-Json -Depth 10 | Set-Content -LiteralPath $StatePath -Encoding UTF8

    return [pscustomobject]@{
        type = $Type
        status = 'STOPPED'
        stoppedProcessIds = @($stoppedProcessIds)
        statePath = $StatePath
    }
}

Export-ModuleMember -Function @(
    'Stop-EveryArrowTrackedEnvironment',
    'Stop-EveryArrowTrackedProcess',
    'Test-EveryArrowTrackedProcess'
)
