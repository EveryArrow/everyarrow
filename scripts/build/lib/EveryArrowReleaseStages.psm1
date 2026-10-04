# Build subsystem module; canonical location is scripts/build/lib.
Set-StrictMode -Version Latest

function Get-EveryArrowReleaseStageDefinitions {
    param(
        [Parameter(Mandatory)][string[]]$PluginIds,
        [Parameter(Mandatory)][ValidateSet('DOCKER', 'EC2')][string]$RunnerTarget
    )

    $definitions = [Collections.Generic.List[object]]::new()
    $definitions.Add([pscustomobject]@{ name = 'Preflight'; dependsOn = @(); description = 'Validate repositories, release inputs, Docker, and the public-release boundary.' })
    $definitions.Add([pscustomobject]@{ name = 'Source:Utilities'; dependsOn = @('Preflight'); description = 'Select the committed Utilities source consumed by Docker.' })
    $definitions.Add([pscustomobject]@{ name = 'Source:DITTOE'; dependsOn = @('Source:Utilities'); description = 'Select the committed DITTOE source consumed by Docker.' })
    $definitions.Add([pscustomobject]@{ name = 'Source:EventManager'; dependsOn = @('Source:Utilities'); description = 'Select the committed Event Manager source consumed by Docker.' })
    foreach ($pluginId in @($PluginIds | Sort-Object -Unique)) {
        $definitions.Add([pscustomobject]@{
            name = "Plugin:$pluginId"
            dependsOn = @('Source:EventManager')
            description = "Select and validate the committed $pluginId plugin source."
        })
    }
    $definitions.Add([pscustomobject]@{ name = 'Source:Console'; dependsOn = @('Preflight'); description = 'Select the committed Console source consumed by Docker.' })
    $definitions.Add([pscustomobject]@{ name = 'Installer'; dependsOn = @('Source:DITTOE', 'Source:EventManager', 'Source:Console') + @($PluginIds | ForEach-Object { "Plugin:$_" }); description = 'Create the immutable source plan and installer metadata.' })
    $definitions.Add([pscustomobject]@{ name = 'Artifact:dittoe-runner'; dependsOn = @('Source:DITTOE'); description = 'Build the canonical tested DITTOE Runner JAR and immutable artifact manifest once.' })
    $definitions.Add([pscustomobject]@{ name = 'Validate:dittoe-runner'; dependsOn = @('Artifact:dittoe-runner'); description = 'Verify the canonical runner file set, manifest, checksum, size, and Java entrypoint.' })
    $definitions.Add([pscustomobject]@{ name = 'Database'; dependsOn = @('Preflight'); description = 'Validate and apply versioned database migrations and the packaged AdventureWorks release seed when its own inputs change.' })
    $definitions.Add([pscustomobject]@{ name = 'Image:infrastructure'; dependsOn = @('Installer'); description = 'Build the installer-owned Keycloak infrastructure image.' })
    $definitions.Add([pscustomobject]@{ name = 'Image:event-manager'; dependsOn = @('Source:Utilities', 'Source:EventManager') + @($PluginIds | ForEach-Object { "Plugin:$_" }); description = 'Compile Event Manager and selected plugins inside Docker.' })
    $definitions.Add([pscustomobject]@{ name = 'Image:console'; dependsOn = @('Source:Console'); description = 'Compile Console inside Docker.' })
    $activationDependencies = @('Database', 'Image:infrastructure', 'Image:event-manager', 'Image:console')
    if ($RunnerTarget -eq 'DOCKER') {
        $definitions.Add([pscustomobject]@{ name = 'Image:dittoe-runner'; dependsOn = @('Validate:dittoe-runner'); description = 'Package the canonical DITTOE Runner artifact into its Docker runtime image without recompiling it.' })
        $activationDependencies += 'Image:dittoe-runner'
    }
    $definitions.Add([pscustomobject]@{ name = 'Activate'; dependsOn = $activationDependencies; description = 'Activate the versioned Compose candidate.' })
    $definitions.Add([pscustomobject]@{ name = 'Health'; dependsOn = @('Activate'); description = 'Verify Event Manager, Console, Keycloak, and DITTOE runner state.' })
    $definitions.Add([pscustomobject]@{ name = 'Archive'; dependsOn = @('Health'); description = 'Export the portable GitHub release image bundle and checksums.' })
    $definitions.Add([pscustomobject]@{ name = 'Retention'; dependsOn = @('Archive'); description = 'Remove only superseded script-owned local releases.' })
    return @($definitions)
}

function Get-EveryArrowReleaseStageMap {
    param([Parameter(Mandatory)][object[]]$Definitions)

    $map = @{}
    foreach ($definition in $Definitions) {
        $name = [string]$definition.name
        if ($map.Contains($name)) { throw "Duplicate release stage '$name'." }
        $map[$name] = $definition
    }
    return $map
}

function Get-EveryArrowReleaseInvalidatedStages {
    param(
        [Parameter(Mandatory)][object[]]$Definitions,
        [Parameter(Mandatory)][string[]]$RebuildStage
    )

    $map = Get-EveryArrowReleaseStageMap -Definitions $Definitions
    $invalidated = [Collections.Generic.HashSet[string]]::new([StringComparer]::OrdinalIgnoreCase)
    foreach ($stage in $RebuildStage) {
        if (!$map.Contains($stage)) { throw "Unknown release stage '$stage'. Use -ListStages to see valid names." }
        $null = $invalidated.Add($stage)
    }
    $changed = $true
    while ($changed) {
        $changed = $false
        foreach ($definition in $Definitions) {
            if ($invalidated.Contains([string]$definition.name)) { continue }
            if (@($definition.dependsOn | Where-Object { $invalidated.Contains([string]$_) }).Count -gt 0) {
                $null = $invalidated.Add([string]$definition.name)
                $changed = $true
            }
        }
    }
    return @($Definitions | Where-Object { $invalidated.Contains([string]$_.name) } | ForEach-Object { [string]$_.name })
}

function Get-EveryArrowReleaseFingerprint {
    param([Parameter(Mandatory)]$Value)

    $json = $Value | ConvertTo-Json -Depth 30 -Compress
    $bytes = [Text.Encoding]::UTF8.GetBytes($json)
    $algorithm = [Security.Cryptography.SHA256]::Create()
    try {
        $hash = $algorithm.ComputeHash($bytes)
    } finally {
        $algorithm.Dispose()
    }
    return ([BitConverter]::ToString($hash) -replace '-', '').ToLowerInvariant()
}

function Test-EveryArrowReleaseStageReusable {
    param(
        [AllowNull()]$StageState,
        [Parameter(Mandatory)][string]$InputFingerprint,
        [string[]]$ExpectedOutputs = @()
    )

    if ($null -eq $StageState -or [string]$StageState.status -ne 'SUCCESS') { return $false }
    if ([string]$StageState.inputFingerprint -ne $InputFingerprint) { return $false }
    foreach ($output in $ExpectedOutputs) {
        if ([string]::IsNullOrWhiteSpace($output) -or !(Test-Path -LiteralPath $output)) { return $false }
    }
    return $true
}

function Read-EveryArrowReleaseState {
    param([Parameter(Mandatory)][string]$Path)

    if (!(Test-Path -LiteralPath $Path -PathType Leaf)) {
        return [pscustomobject]@{
            schemaVersion = 1
            stages = [pscustomobject]@{}
        }
    }
    return Get-Content -LiteralPath $Path -Raw | ConvertFrom-Json
}

function Write-EveryArrowReleaseState {
    param([Parameter(Mandatory)]$State, [Parameter(Mandatory)][string]$Path)

    $directory = Split-Path -Parent $Path
    New-Item -ItemType Directory -Force -Path $directory | Out-Null
    $temporary = "$Path.$PID.tmp"
    [IO.File]::WriteAllText($temporary, "$(($State | ConvertTo-Json -Depth 30))`n", [Text.UTF8Encoding]::new($false))
    Move-Item -LiteralPath $temporary -Destination $Path -Force
}

Export-ModuleMember -Function @(
    'Get-EveryArrowReleaseFingerprint',
    'Get-EveryArrowReleaseInvalidatedStages',
    'Get-EveryArrowReleaseStageDefinitions',
    'Get-EveryArrowReleaseStageMap',
    'Read-EveryArrowReleaseState',
    'Test-EveryArrowReleaseStageReusable',
    'Write-EveryArrowReleaseState'
)
