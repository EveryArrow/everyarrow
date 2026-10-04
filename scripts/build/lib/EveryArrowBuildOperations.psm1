# Shared side-effect primitives for the build and invoke call trees.
Set-StrictMode -Version Latest

function Invoke-EveryArrowDockerCommand {
    [CmdletBinding()]
    param(
        [Parameter(Mandatory)][string]$DockerPath,
        [Parameter(Mandatory)][string[]]$Arguments,
        [string]$WorkingDirectory = '',
        [string]$Label = 'docker',
        [switch]$CaptureOutput,
        [switch]$PassThruResult,
        [string]$LogPath = '',
        [switch]$IgnoreFailure,
        [switch]$RedactArguments
    )

    $displayArguments = if ($RedactArguments) { '<arguments withheld>' } else { $Arguments -join ' ' }
    Write-Host "[$Label] docker $displayArguments"
    if (![string]::IsNullOrWhiteSpace($WorkingDirectory)) { Push-Location $WorkingDirectory }
    try {
        $previousErrorActionPreference = $ErrorActionPreference
        try {
            # BuildKit and Compose use stderr for normal progress. Native exit
            # status, rather than the PowerShell error stream, owns success.
            $ErrorActionPreference = 'Continue'
            if (![string]::IsNullOrWhiteSpace($LogPath) -or $CaptureOutput) {
                $output = @(& $DockerPath @Arguments 2>&1 | ForEach-Object { [string]$_ })
                $exitCode = $LASTEXITCODE
            } else {
                & $DockerPath @Arguments
                $output = @()
                $exitCode = $LASTEXITCODE
            }
        } finally {
            $ErrorActionPreference = $previousErrorActionPreference
        }
    } finally {
        if (![string]::IsNullOrWhiteSpace($WorkingDirectory)) { Pop-Location }
    }
    if (![string]::IsNullOrWhiteSpace($LogPath)) {
        New-Item -ItemType Directory -Force -Path (Split-Path -Parent $LogPath) | Out-Null
        [IO.File]::WriteAllLines($LogPath, [string[]]$output, [Text.UTF8Encoding]::new($false))
        $output | ForEach-Object { Write-Host $_ }
    }
    if ($exitCode -ne 0 -and !$IgnoreFailure) { throw "$Label failed with exit code $exitCode." }
    if ($PassThruResult) {
        return [pscustomobject]@{
            succeeded = $exitCode -eq 0
            exitCode = $exitCode
            output = @($output)
        }
    }
    if ($CaptureOutput) { return @($output) }
}

function Write-EveryArrowBuildJsonFile {
    [CmdletBinding()]
    param(
        [Parameter(Mandatory)]$Value,
        [Parameter(Mandatory)][string]$Path,
        [ValidateRange(1, 100)][int]$Depth = 20
    )

    $destination = [IO.Path]::GetFullPath($Path)
    New-Item -ItemType Directory -Force -Path (Split-Path -Parent $destination) | Out-Null
    [IO.File]::WriteAllText(
        $destination,
        "$(($Value | ConvertTo-Json -Depth $Depth))`n",
        [Text.UTF8Encoding]::new($false))
    return $destination
}

function Resolve-EveryArrowSafeChildPath {
    [CmdletBinding()]
    param(
        [Parameter(Mandatory)][string]$Root,
        [Parameter(Mandatory)][string]$RelativePath
    )

    if ([IO.Path]::IsPathRooted($RelativePath) -or $RelativePath -match '(^|[\\/])\.\.([\\/]|$)') {
        throw "Unsafe child path: $RelativePath"
    }
    $portableRelativePath = $RelativePath.Replace(
        '\', [string][IO.Path]::DirectorySeparatorChar).Replace(
        '/', [string][IO.Path]::DirectorySeparatorChar)
    $canonicalRoot = [IO.Path]::GetFullPath($Root).TrimEnd(
        [IO.Path]::DirectorySeparatorChar,
        [IO.Path]::AltDirectorySeparatorChar)
    $candidate = [IO.Path]::GetFullPath((Join-Path $canonicalRoot $portableRelativePath))
    $prefix = $canonicalRoot + [IO.Path]::DirectorySeparatorChar
    if (!$candidate.StartsWith($prefix, [StringComparison]::OrdinalIgnoreCase)) {
        throw "Child path escapes its root: $RelativePath"
    }
    return $candidate
}

Export-ModuleMember -Function @(
    'Invoke-EveryArrowDockerCommand',
    'Resolve-EveryArrowSafeChildPath',
    'Write-EveryArrowBuildJsonFile'
)
