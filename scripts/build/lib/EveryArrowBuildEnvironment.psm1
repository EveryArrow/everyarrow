# Build subsystem environment contract. Values are parsed literally; the file is never executed.
Set-StrictMode -Version Latest

function Get-EveryArrowBuildEnvironmentPath {
    $override = [Environment]::GetEnvironmentVariable('EA_BUILD_ENV_FILE', 'Process')
    if (![string]::IsNullOrWhiteSpace($override)) { return [IO.Path]::GetFullPath($override) }
    $applicationData = [Environment]::GetFolderPath('LocalApplicationData')
    if ([string]::IsNullOrWhiteSpace($applicationData)) {
        $applicationData = [Environment]::GetFolderPath('ApplicationData')
    }
    if ([string]::IsNullOrWhiteSpace($applicationData)) {
        throw 'Set EA_BUILD_ENV_FILE because this host has no application-data directory.'
    }
    return Join-Path $applicationData 'EveryArrow\ea-build.env'
}

function Read-EveryArrowBuildEnvironment {
    param(
        [Parameter(Mandatory)][string]$Path,
        [Parameter(Mandatory)][string]$RepositoryRoot
    )

    $values = @{
        EA_BUILD_SURFACE = 'everyarrow-public'
        EA_BUILD_PRODUCT_ROOT = $RepositoryRoot
    }
    if (!(Test-Path -LiteralPath $Path -PathType Leaf)) {
        return [pscustomobject]@{ path = [IO.Path]::GetFullPath($Path); exists = $false; values = $values }
    }
    $seen = @{}
    $lineNumber = 0
    foreach ($line in Get-Content -LiteralPath $Path) {
        $lineNumber++
        $trimmed = $line.Trim()
        if ([string]::IsNullOrWhiteSpace($trimmed) -or $trimmed.StartsWith('#')) { continue }
        if ($trimmed -notmatch '^(?<name>[A-Z][A-Z0-9_]*)=(?<value>.*)$') {
            throw "Invalid ea-build.env entry at line $lineNumber. Expected NAME=VALUE."
        }
        $name = $Matches.name
        if ($seen.ContainsKey($name)) { throw "Duplicate ea-build.env key: $name" }
        $seen[$name] = $true
        $value = $Matches.value.Trim()
        if (($value.StartsWith('"') -and $value.EndsWith('"')) -or
            ($value.StartsWith("'") -and $value.EndsWith("'"))) {
            $value = $value.Substring(1, $value.Length - 2)
        }
        $values[$name] = $value
    }
    return [pscustomobject]@{ path = (Resolve-Path -LiteralPath $Path).Path; exists = $true; values = $values }
}

function Get-EveryArrowBuildValue {
    param(
        [Parameter(Mandatory)][hashtable]$Values,
        [Parameter(Mandatory)][string]$Name
    )

    if (!$Values.ContainsKey($Name)) { return $null }
    $value = ([string]$Values[$Name]).Trim()
    if ([string]::IsNullOrWhiteSpace($value) -or $value -eq 'NOT_AVAILABLE') { return $null }
    return $value
}

function Assert-EveryArrowBuildRequirements {
    param(
        [Parameter(Mandatory)][hashtable]$Values,
        [Parameter(Mandatory)][string[]]$RequiredNames,
        [Parameter(Mandatory)][string]$EnvironmentPath
    )

    $missing = @($RequiredNames | Where-Object {
        [string]::IsNullOrWhiteSpace([string](Get-EveryArrowBuildValue -Values $Values -Name $_))
    } | Sort-Object -Unique)
    if ($missing.Count -gt 0) {
        throw "Selected build requires unavailable settings in ${EnvironmentPath}: $($missing -join ', ')"
    }
}

Export-ModuleMember -Function @(
    'Assert-EveryArrowBuildRequirements',
    'Get-EveryArrowBuildEnvironmentPath',
    'Get-EveryArrowBuildValue',
    'Read-EveryArrowBuildEnvironment'
)
