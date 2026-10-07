Set-StrictMode -Version Latest

function Assert-EveryArrowBuildDiskSpace {
    param([Parameter(Mandatory)][object[]]$Volumes)
    foreach ($volume in $Volumes) {
        if (!$volume.Ready -or $null -eq $volume.FreeBytes) {
            throw "Cannot determine available build space on $($volume.Name). Build stopped."
        }
        if ([long]$volume.FreeBytes -lt 100GB) {
            throw ('Insufficient build space on {0}: {1:N1} GiB free; at least 100 GiB required. Reclaim space separately before retrying; no cleanup was performed.' -f $volume.Name, ($volume.FreeBytes / 1GB))
        }
        Write-Host ('[preflight] {0}: {1:N1} GiB free (minimum 100 GiB).' -f $volume.Name, ($volume.FreeBytes / 1GB))
    }
}

function Test-EveryArrowBuildStorage {
    param([Parameter(Mandatory)][string[]]$Paths)
    $volumes = foreach ($root in @($Paths | ForEach-Object {
        if ([string]::IsNullOrWhiteSpace($_) -or ![IO.Path]::IsPathRooted($_)) {
            throw 'Build storage checks require absolute paths.'
        }
        [IO.Path]::GetPathRoot([IO.Path]::GetFullPath($_))
    } | Sort-Object -Unique)) {
        $drive = [IO.DriveInfo]::new($root)
        [pscustomobject]@{
            Name = $root
            Ready = $drive.IsReady
            FreeBytes = $(if ($drive.IsReady) { $drive.AvailableFreeSpace } else { $null })
        }
    }
    Assert-EveryArrowBuildDiskSpace -Volumes @($volumes)
}

function Assert-EveryArrowDockerResponsive {
    param([Parameter(Mandatory)][string]$DockerPath)
    $info = [Diagnostics.ProcessStartInfo]::new()
    $info.FileName = $DockerPath
    $info.Arguments = 'info'
    $info.UseShellExecute = $false
    $info.CreateNoWindow = $true
    $info.RedirectStandardOutput = $true
    $info.RedirectStandardError = $true
    $process = [Diagnostics.Process]::new()
    $process.StartInfo = $info
    try {
        if (!$process.Start()) { throw 'Could not start the Docker health check.' }
        # Drain both pipes concurrently so verbose diagnostics cannot block exit.
        $output = $process.StandardOutput.ReadToEndAsync()
        $errors = $process.StandardError.ReadToEndAsync()
        if (!$process.WaitForExit(30000)) {
            try { $process.Kill() } catch { }
            throw 'Docker did not respond within 30 seconds. Build stopped; check Docker Desktop before retrying.'
        }
        if ($process.ExitCode -ne 0) {
            throw 'Docker engine health check failed. Build stopped; check Docker Desktop before retrying.'
        }
        Write-Host '[preflight] Docker engine responded successfully.'
    } finally {
        $process.Dispose()
    }
}

Export-ModuleMember -Function Assert-EveryArrowBuildDiskSpace,Test-EveryArrowBuildStorage,Assert-EveryArrowDockerResponsive
