# Build subsystem module; canonical location is scripts/build/lib.
Set-StrictMode -Version Latest

function Resolve-EveryArrowReleasePhase {
    param(
        [Parameter(Mandatory)]
        [ValidateSet("All", "Pre", "Post")]
        [string]$Phase
    )

    return [pscustomobject]@{
        runPre = $Phase -in @("All", "Pre")
        runPost = $Phase -in @("All", "Post")
    }
}

function Resolve-EveryArrowReleaseInstallRoot {
    param(
        [string]$InstallRoot = "",
        [Parameter(Mandatory)][string]$ConfigurationPath,
        [string]$CurrentDirectory = (Get-Location).Path
    )

    if (![string]::IsNullOrWhiteSpace($InstallRoot)) {
        return [IO.Path]::GetFullPath($InstallRoot)
    }
    if (
        (Test-Path -LiteralPath (Join-Path $CurrentDirectory "docker-compose.yml") -PathType Leaf) -and
        (Test-Path -LiteralPath (Join-Path $CurrentDirectory ".env") -PathType Leaf)
    ) {
        return [IO.Path]::GetFullPath($CurrentDirectory)
    }
    if (![string]::IsNullOrWhiteSpace($env:EVERYARROW_INSTALL_ROOT)) {
        return [IO.Path]::GetFullPath($env:EVERYARROW_INSTALL_ROOT)
    }
    if (Test-Path -LiteralPath $ConfigurationPath -PathType Leaf) {
        $configuration = Get-Content -LiteralPath $ConfigurationPath -Raw | ConvertFrom-Json
        if ($null -ne $configuration.installRoot -and ![string]::IsNullOrWhiteSpace([string]$configuration.installRoot)) {
            return [IO.Path]::GetFullPath([string]$configuration.installRoot)
        }
    }
    throw "EveryArrow install root is not the current directory and is not configured. Run from the generated installation, pass -InstallRoot once, or set EVERYARROW_INSTALL_ROOT."
}

function Save-EveryArrowReleaseConfiguration {
    param(
        [Parameter(Mandatory)][string]$InstallRoot,
        [Parameter(Mandatory)][string]$ConfigurationPath
    )

    $parent = Split-Path -Parent $ConfigurationPath
    if (![string]::IsNullOrWhiteSpace($parent)) {
        New-Item -ItemType Directory -Force -Path $parent | Out-Null
    }
    [ordered]@{
        schemaVersion = 1
        installRoot = [IO.Path]::GetFullPath($InstallRoot)
    } | ConvertTo-Json | Set-Content -LiteralPath $ConfigurationPath -Encoding UTF8
}

function Get-DotEnvValue {
    param(
        [Parameter(Mandatory)][string]$Path,
        [Parameter(Mandatory)][string]$Name
    )

    if (!(Test-Path -LiteralPath $Path -PathType Leaf)) {
        throw "Environment file was not found: $Path"
    }

    foreach ($line in Get-Content -LiteralPath $Path) {
        $trimmed = $line.Trim()
        if ([string]::IsNullOrWhiteSpace($trimmed) -or $trimmed.StartsWith("#")) {
            continue
        }
        $separator = $trimmed.IndexOf('=')
        if ($separator -le 0) {
            continue
        }
        if ($trimmed.Substring(0, $separator).Trim() -eq $Name) {
            return $trimmed.Substring($separator + 1).Trim().Trim('"').Trim("'")
        }
    }
    throw "Required environment setting '$Name' was not found in $Path."
}

function Get-EveryArrowEventManagerHealthUri {
    param([Parameter(Mandatory)][string]$InstallRoot)

    $portText = Get-DotEnvValue -Path (Join-Path $InstallRoot ".env") -Name "EVENT_MANAGER_PORT"
    $port = 0
    if (![int]::TryParse($portText, [ref]$port) -or $port -lt 1 -or $port -gt 65535) {
        throw "EVENT_MANAGER_PORT must be an integer from 1 through 65535; found '$portText'."
    }
    return "http://127.0.0.1:$port/ready"
}

function Get-EveryArrowKeycloakOpenIdConfigurationUri {
    param([Parameter(Mandatory)][string]$InstallRoot)

    $environmentPath = Join-Path $InstallRoot ".env"
    $portText = Get-DotEnvValue -Path $environmentPath -Name "KEYCLOAK_PORT"
    $port = 0
    if (![int]::TryParse($portText, [ref]$port) -or $port -lt 1 -or $port -gt 65535) {
        throw "KEYCLOAK_PORT must be an integer from 1 through 65535; found '$portText'."
    }
    $realm = Get-DotEnvValue -Path $environmentPath -Name "KEYCLOAK_REALM"
    if ([string]::IsNullOrWhiteSpace($realm)) {
        throw "KEYCLOAK_REALM must not be empty."
    }
    return "http://127.0.0.1:$port/realms/$([Uri]::EscapeDataString($realm))/.well-known/openid-configuration"
}

function ConvertTo-EveryArrowReleaseVersion {
    param([Parameter(Mandatory)][string]$ReleaseVersion)

    [Version]$parsed = $null
    if (
        ![Version]::TryParse($ReleaseVersion, [ref]$parsed) -or
        $parsed.Build -lt 0 -or
        $parsed.Revision -ge 0
    ) {
        throw "Release version must contain exactly three numeric components, for example 0.6.1; found '$ReleaseVersion'."
    }
    return $parsed.ToString(3)
}

function Get-EveryArrowNextApplicationReleaseVersion {
    param(
        [Parameter(Mandatory)][AllowEmptyCollection()][object[]]$SuccessfulReleases,
        [Parameter(Mandatory)][string]$BaselineVersion
    )

    [Version]$latest = ConvertTo-EveryArrowReleaseVersion -ReleaseVersion $BaselineVersion
    foreach ($release in $SuccessfulReleases) {
        $versionProperty = $release.PSObject.Properties['releaseVersion']
        $candidateText = if ($null -eq $versionProperty) { "" } else { [string]$versionProperty.Value }
        if ([string]::IsNullOrWhiteSpace($candidateText)) {
            continue
        }
        [Version]$candidate = ConvertTo-EveryArrowReleaseVersion -ReleaseVersion $candidateText
        if ($candidate -gt $latest) {
            $latest = $candidate
        }
    }
    return "$($latest.Major).$($latest.Minor).$($latest.Build + 1)"
}

function Get-EveryArrowApplicationReleaseDescriptor {
    param(
        [Parameter(Mandatory)][string]$ReleaseVersion,
        [Parameter(Mandatory)][string[]]$AvailableServices,
        [bool]$IncludeDockerRunner = $true
    )

    $ReleaseVersion = ConvertTo-EveryArrowReleaseVersion -ReleaseVersion $ReleaseVersion
    $releaseId = $ReleaseVersion.Replace('.', '-')

    if ($AvailableServices -notcontains "event-manager") {
        throw "The generated Compose project does not declare the required event-manager service."
    }

    $services = [Collections.Generic.List[string]]::new()
    $services.Add("event-manager")
    foreach ($optionalService in @("console-ui")) {
        if ($AvailableServices -contains $optionalService) {
            $services.Add($optionalService)
        }
    }
    if ($IncludeDockerRunner -and $AvailableServices -contains 'dittoe-runner') {
        $services.Add('dittoe-runner')
    }

    return [pscustomobject]@{
        releaseId = $releaseId
        releaseVersion = $ReleaseVersion
        projectName = "everyarrow-release-$releaseId"
        services = @($services)
        images = [ordered]@{
            "event-manager" = "everyarrow/event-manager:$ReleaseVersion"
            "console-ui" = "everyarrow/console-ui:$ReleaseVersion"
            "dittoe-runner" = "everyarrow/dittoe-runner:$ReleaseVersion"
        }
    }
}

function Get-EveryArrowRollbackImageTag {
    param(
        [Parameter(Mandatory)][string]$ReleaseId,
        [Parameter(Mandatory)][string]$Service
    )

    if ($ReleaseId -notmatch '^[a-z0-9][a-z0-9.-]*$' -or $Service -notmatch '^[a-z0-9][a-z0-9.-]*$') {
        throw 'Rollback image tags require normalized release and service identifiers.'
    }
    return "everyarrow/release-rollback:$ReleaseId-$Service"
}

function ConvertTo-SingleQuotedYamlValue {
    param([Parameter(Mandatory)][string]$Value)

    return "'$($Value.Replace("'", "''"))'"
}

function Get-EveryArrowRestartableInfrastructureServices {
    param([Parameter(Mandatory)][string[]]$AvailableServices)

    return @(
        "postgres",
        "keycloak-postgres",
        "keycloak",
        "artemis"
    ) | Where-Object { $_ -in $AvailableServices }
}

function New-EveryArrowSharedInfrastructureComposeOverride {
    param([Parameter(Mandatory)][string[]]$AvailableServices)

    $services = @(Get-EveryArrowRestartableInfrastructureServices -AvailableServices $AvailableServices)
    if ($services.Count -eq 0) {
        throw "The generated Compose project does not declare any restartable shared infrastructure services."
    }

    $lines = [Collections.Generic.List[string]]::new()
    $lines.Add("services:")
    foreach ($service in $services) {
        $lines.Add("  $service`:")
        $lines.Add("    restart: always")
    }
    return ($lines -join "`n") + "`n"
}

function New-EveryArrowApplicationReleaseComposeOverride {
    param(
        [Parameter(Mandatory)]$Descriptor,
        [Parameter(Mandatory)][string]$BaseDefaultNetwork,
        [Parameter(Mandatory)][string]$BaseBrokerNetwork,
        [Parameter(Mandatory)][string]$BaseIdentityNetwork,
        [Parameter(Mandatory)][string]$BasePostgresVolume,
        [Parameter(Mandatory)][string]$BaseKeycloakPostgresVolume,
        [Parameter(Mandatory)][string]$BaseArtemisVolume,
        [Parameter(Mandatory)][string]$BaseEventManagerIdentityVolume,
        [Parameter(Mandatory)][string]$BaseRunnerIdentityVolume,
        [string]$RunnerArtifactSha256,
        [ValidateRange(1, 86400)][int]$RunnerShutdownAllowanceSeconds = 380
    )

    $sharedResourceNames = @(
        $BaseDefaultNetwork,
        $BaseBrokerNetwork,
        $BaseIdentityNetwork,
        $BasePostgresVolume,
        $BaseKeycloakPostgresVolume,
        $BaseArtemisVolume,
        $BaseEventManagerIdentityVolume,
        $BaseRunnerIdentityVolume
    )
    if (@($sharedResourceNames | Where-Object { [string]::IsNullOrWhiteSpace($_) }).Count -gt 0) {
        throw "The generated Compose project must expose all shared network and volume names."
    }
    if ($BaseEventManagerIdentityVolume -eq $BaseRunnerIdentityVolume -or
        $BaseEventManagerIdentityVolume -in @($BasePostgresVolume, $BaseKeycloakPostgresVolume, $BaseArtemisVolume) -or
        $BaseRunnerIdentityVolume -in @($BasePostgresVolume, $BaseKeycloakPostgresVolume, $BaseArtemisVolume)) {
        throw 'Event Manager and Runner require separate identity volumes, distinct from product data volumes.'
    }

    $releaseId = [string]$Descriptor.releaseId
    $services = @($Descriptor.services)
    $lines = [Collections.Generic.List[string]]::new()
    $lines.Add("services:")
    $lines.Add("  event-manager:")
    $lines.Add("    image: $(ConvertTo-SingleQuotedYamlValue ([string]$Descriptor.images.'event-manager'))")
    # Five files, including the current log, retain approximately 20 GiB total.
    $lines.Add("    logging:")
    $lines.Add("      driver: json-file")
    $lines.Add("      options:")
    $lines.Add('        max-size: "4g"')
    $lines.Add('        max-file: "5"')
    $lines.Add("    labels:")
    $lines.Add("      com.everyarrow.local-release: 'true'")
    $lines.Add("      com.everyarrow.release-id: $(ConvertTo-SingleQuotedYamlValue $releaseId)")
    $lines.Add("      com.everyarrow.release-version: $(ConvertTo-SingleQuotedYamlValue ([string]$Descriptor.releaseVersion))")
    $lines.Add("    restart: always")
    $lines.Add("    environment:")
    $lines.Add("      EVERYARROW_RELEASE_VERSION: $(ConvertTo-SingleQuotedYamlValue ([string]$Descriptor.releaseVersion))")
    if (![string]::IsNullOrWhiteSpace($RunnerArtifactSha256)) {
        $lines.Add("      DITTOE_RUNNER_ARTIFACT_SHA256: $(ConvertTo-SingleQuotedYamlValue $RunnerArtifactSha256)")
    }
    if ($services -contains "dittoe-runner") {
        $lines.Add("      SWARM_RUNNER_PROVIDER: 'DOCKER'")
        $lines.Add('      SWARM_DOCKER_RUNNER_ID: ${EVERYARROW_LOCAL_RUNNER_ID:-everyarrow-local-runner}')
    }
    $lines.Add('      EA_CONNECTION_AWS_ACCESS_KEY_ID: ${EA_CONNECTION_AWS_ACCESS_KEY_ID:-}')
    $lines.Add('      EA_CONNECTION_AWS_SECRET_ACCESS_KEY: ${EA_CONNECTION_AWS_SECRET_ACCESS_KEY:-}')
    $lines.Add('      EA_CONNECTION_AWS_SESSION_TOKEN: ${EA_CONNECTION_AWS_SESSION_TOKEN:-}')
    $lines.Add('      EA_CONNECTION_AWS_REGION: ${EA_CONNECTION_AWS_REGION:-}')
    $lines.Add('      EA_CONNECTION_DEMO_S3_BUCKET: ${EA_CONNECTION_DEMO_S3_BUCKET:-}')
    $lines.Add('      EA_CONNECTION_DEMO_S3_PREFIX: ${EA_CONNECTION_DEMO_S3_PREFIX:-}')
    $lines.Add('      EA_CONNECTION_BIGQUERY_PROJECT: ${EA_CONNECTION_BIGQUERY_PROJECT:-}')
    $lines.Add('      EA_CONNECTION_BIGQUERY_SERVICE_ACCOUNT_KEY: ${EA_CONNECTION_BIGQUERY_SERVICE_ACCOUNT_KEY:-}')
    $lines.Add("    volumes: !override")
    $lines.Add("      - type: volume")
    $lines.Add("        source: event-manager-identity")
    $lines.Add("        target: /var/lib/everyarrow/identity")
    $lines.Add("      - type: bind")
    $lines.Add("        source: ./docker/config")
    $lines.Add("        target: /opt/everyarrow/event-manager/config")
    $lines.Add("        read_only: true")
    $lines.Add("      - type: bind")
    $lines.Add("        source: ./everyarrow-workspace")
    $lines.Add("        target: /workspace")
    $lines.Add("    networks: !override")
    $lines.Add("      release-app:")
    $lines.Add("        aliases: [event-manager]")
    $lines.Add("      base-default:")
    $lines.Add("        aliases: [event-manager-$releaseId]")
    $lines.Add("      base-broker:")
    $lines.Add("        aliases: [event-manager-$releaseId]")

    if ($services -contains "console-ui") {
        $lines.Add("  console-ui:")
        $lines.Add("    image: $(ConvertTo-SingleQuotedYamlValue ([string]$Descriptor.images.'console-ui'))")
        $lines.Add("    labels:")
        $lines.Add("      com.everyarrow.local-release: 'true'")
        $lines.Add("      com.everyarrow.release-id: $(ConvertTo-SingleQuotedYamlValue $releaseId)")
        $lines.Add("      com.everyarrow.release-version: $(ConvertTo-SingleQuotedYamlValue ([string]$Descriptor.releaseVersion))")
        $lines.Add("    restart: always")
        $lines.Add("    volumes: !override []")
        $lines.Add("    networks: !override")
        $lines.Add("      release-app: {}")
    }

    if ($services -contains "dittoe-runner") {
        $lines.Add("  dittoe-runner:")
        $lines.Add("    image: $(ConvertTo-SingleQuotedYamlValue ([string]$Descriptor.images.'dittoe-runner'))")
        $lines.Add("    working_dir: /opt/everyarrow/runner")
        $lines.Add("    command: ['/bin/sh', '-c', 'mkdir -p /workspace/.tmp/dittoe-runner && exec java -jar dittoe-runner.jar']")
        $lines.Add("    stop_signal: SIGTERM")
        $lines.Add("    stop_grace_period: $($RunnerShutdownAllowanceSeconds)s")
        $lines.Add("    labels:")
        $lines.Add("      com.everyarrow.local-release: 'true'")
        $lines.Add("      com.everyarrow.release-id: $(ConvertTo-SingleQuotedYamlValue $releaseId)")
        $lines.Add("      com.everyarrow.release-version: $(ConvertTo-SingleQuotedYamlValue ([string]$Descriptor.releaseVersion))")
        $lines.Add("    restart: always")
        $lines.Add("    volumes: !override")
        $lines.Add("      - type: volume")
        $lines.Add("        source: dittoe-runner-identity")
        $lines.Add("        target: /var/lib/everyarrow/identity")
        $lines.Add("      - type: bind")
        $lines.Add("        source: ./everyarrow-workspace")
        $lines.Add("        target: /workspace")
        $lines.Add("    networks: !override")
        $lines.Add("      release-app: {}")
        $lines.Add("      base-default: {}")
        $lines.Add("      base-broker: {}")
    }

    $lines.Add("networks:")
    $lines.Add("  default:")
    $lines.Add("    external: true")
    $lines.Add("    name: $(ConvertTo-SingleQuotedYamlValue $BaseDefaultNetwork)")
    $lines.Add("  broker-internal:")
    $lines.Add("    external: true")
    $lines.Add("    name: $(ConvertTo-SingleQuotedYamlValue $BaseBrokerNetwork)")
    $lines.Add("  identity-internal:")
    $lines.Add("    external: true")
    $lines.Add("    name: $(ConvertTo-SingleQuotedYamlValue $BaseIdentityNetwork)")
    $lines.Add("  release-app:")
    $lines.Add("    name: $(ConvertTo-SingleQuotedYamlValue ("everyarrow-release-$releaseId-app"))")
    $lines.Add("  base-default:")
    $lines.Add("    external: true")
    $lines.Add("    name: $(ConvertTo-SingleQuotedYamlValue $BaseDefaultNetwork)")
    $lines.Add("  base-broker:")
    $lines.Add("    external: true")
    $lines.Add("    name: $(ConvertTo-SingleQuotedYamlValue $BaseBrokerNetwork)")
    $lines.Add("volumes:")
    $lines.Add("  postgres-data:")
    $lines.Add("    external: true")
    $lines.Add("    name: $(ConvertTo-SingleQuotedYamlValue $BasePostgresVolume)")
    $lines.Add("  keycloak-postgres-data:")
    $lines.Add("    external: true")
    $lines.Add("    name: $(ConvertTo-SingleQuotedYamlValue $BaseKeycloakPostgresVolume)")
    $lines.Add("  artemis-data:")
    $lines.Add("    external: true")
    $lines.Add("    name: $(ConvertTo-SingleQuotedYamlValue $BaseArtemisVolume)")
    $lines.Add("  event-manager-identity:")
    $lines.Add("    external: true")
    $lines.Add("    name: $(ConvertTo-SingleQuotedYamlValue $BaseEventManagerIdentityVolume)")
    $lines.Add("  dittoe-runner-identity:")
    $lines.Add("    external: true")
    $lines.Add("    name: $(ConvertTo-SingleQuotedYamlValue $BaseRunnerIdentityVolume)")
    return ($lines -join "`n") + "`n"
}

function Get-EveryArrowDittoeRunnerShutdownAllowanceSeconds {
    param([Parameter(Mandatory)]$Config)

    # Existing installations omit these fields. Match the effective getters in
    # dittoe-runner Config.java, including their non-positive-value defaults.
    $policy = @{
        shutdownGraceSeconds = [int64]300
        shutdownTerminationWaitSeconds = [int64]15
        processForcedTerminationWaitSeconds = [int64]15
        processStreamJoinWaitSeconds = [int64]5
    }
    foreach ($name in @($policy.Keys)) {
        $property = $Config.PSObject.Properties[$name]
        if ($null -ne $property -and $null -ne $property.Value) {
            $value = [int64]$property.Value
            if ($value -gt 0) { $policy[$name] = $value }
        }
    }
    $grace = $policy.shutdownGraceSeconds
    $terminationWait = $policy.shutdownTerminationWaitSeconds
    $forcedTerminationWait = $policy.processForcedTerminationWaitSeconds
    $streamJoinWait = $policy.processStreamJoinWaitSeconds
    $boundedProcessCleanup = [Math]::Max($terminationWait, 2 * $streamJoinWait)
    return $grace + $terminationWait + $forcedTerminationWait + $boundedProcessCleanup + (2 * $terminationWait) + 5
}

function Get-EveryArrowApplicationReleaseRetentionCandidates {
    param(
        [Parameter(Mandatory)][object[]]$SuccessfulReleases,
        [ValidateRange(1, 20)][int]$RetentionCount = 5
    )

    $ordered = @($SuccessfulReleases | Sort-Object -Property @{ Expression = {
        if ($_.activatedAt -is [datetime]) { $_.activatedAt } else { [datetime]::Parse([string]$_.activatedAt) }
    }; Descending = $true }, @{ Expression = { [string]$_.releaseId }; Descending = $true })
    if ($ordered.Count -le $RetentionCount) {
        return @()
    }
    return @($ordered[$RetentionCount..($ordered.Count - 1)])
}

function Wait-EveryArrowEventManagerHealth {
    param(
        [Parameter(Mandatory)][string]$Uri,
        [ValidateRange(0, 3600)][int]$TimeoutSeconds = 180,
        [ValidateRange(0, 60)][int]$PollIntervalSeconds = 3,
        [scriptblock]$RequestInvoker
    )

    $deadline = [DateTime]::UtcNow.AddSeconds($TimeoutSeconds)
    $attempts = 0
    $lastFailure = "No response was received."
    do {
        $attempts += 1
        try {
            if ($null -ne $RequestInvoker) {
                $response = & $RequestInvoker $Uri
            } else {
                $response = Invoke-WebRequest -Uri $Uri -UseBasicParsing -TimeoutSec 10
            }
            $statusCode = [int]$response.StatusCode
            if ($statusCode -ge 200 -and $statusCode -lt 300) {
                $contentProperty = $response.PSObject.Properties['Content']
                $content = if ($null -eq $contentProperty) { '' } else { [string]$contentProperty.Value }
                try {
                    $readiness = $content | ConvertFrom-Json
                    if ($null -ne $readiness -and $readiness.ready -eq $true) {
                        return [pscustomobject]@{
                            uri = $Uri
                            statusCode = $statusCode
                            attempts = $attempts
                            ready = $true
                        }
                    }
                    $lastFailure = "HTTP $statusCode reported ready=false"
                } catch {
                    $lastFailure = "HTTP $statusCode returned an invalid readiness document: $($_.Exception.Message)"
                }
            } else {
                $lastFailure = "HTTP $statusCode"
            }
        } catch {
            $lastFailure = $_.Exception.Message
        }

        if ([DateTime]::UtcNow -ge $deadline) {
            break
        }
        if ($PollIntervalSeconds -gt 0) {
            Start-Sleep -Seconds $PollIntervalSeconds
        }
    } while ($true)

    throw "Event Manager did not become healthy at $Uri within $TimeoutSeconds second(s): $lastFailure"
}

function Assert-EveryArrowPackagedPluginSet {
    param(
        [Parameter(Mandatory)][string[]]$ExpectedPluginIds,
        [Parameter(Mandatory)]$IntegrityManifest
    )

    $jarsProperty = $IntegrityManifest.PSObject.Properties['jars']
    if ($null -eq $jarsProperty -or $null -eq $jarsProperty.Value) {
        throw 'The Event Manager image plugin-integrity manifest does not contain a jars object.'
    }

    $expected = @($ExpectedPluginIds | ForEach-Object { ([string]$_).Trim() } | Where-Object { $_ } | Sort-Object -Unique)
    $packaged = @($jarsProperty.Value.PSObject.Properties.Name | ForEach-Object {
        $segments = ([string]$_) -split '/', 2
        if ($segments.Count -ne 2 -or [string]::IsNullOrWhiteSpace($segments[0])) {
            throw "Invalid plugin-integrity JAR path: $_"
        }
        $segments[0]
    } | Sort-Object -Unique)

    $missing = @($expected | Where-Object { $_ -notin $packaged })
    $unexpected = @($packaged | Where-Object { $_ -notin $expected })
    if ($missing.Count -gt 0 -or $unexpected.Count -gt 0) {
        throw "Event Manager image plugin set does not match the selected surface. Missing: $($missing -join ', '); unexpected: $($unexpected -join ', ')."
    }

    return [pscustomobject]@{
        pluginIds = @($packaged)
        jarCount = @($jarsProperty.Value.PSObject.Properties).Count
    }
}

function Assert-EveryArrowStableContainerSet {
    param(
        [Parameter(Mandatory)]$ExpectedReplicaCounts,
        [Parameter(Mandatory)][object[]]$ContainerStates,
        [switch]$AllowExistingRestarts
    )

    $summaries = [Collections.Generic.List[object]]::new()
    foreach ($serviceProperty in @($ExpectedReplicaCounts.PSObject.Properties)) {
        $service = [string]$serviceProperty.Name
        $expectedCount = [int]$serviceProperty.Value
        if ($expectedCount -lt 1) {
            throw "Application service '$service' must declare at least one replica."
        }

        $serviceStates = @($ContainerStates | Where-Object { [string]$_.service -eq $service })
        if ($serviceStates.Count -ne $expectedCount) {
            throw "Application service '$service' has $($serviceStates.Count) container(s); expected $expectedCount."
        }

        $unstable = @($serviceStates | Where-Object {
            ![bool]$_.running -or
            [bool]$_.restarting -or
            [string]$_.status -ne 'running' -or
            (!$AllowExistingRestarts -and [int]$_.restartCount -ne 0)
        })
        if ($unstable.Count -gt 0) {
            $details = @($unstable | ForEach-Object {
                "$([string]$_.containerId):status=$([string]$_.status),running=$([bool]$_.running),restarting=$([bool]$_.restarting),restarts=$([int]$_.restartCount)"
            }) -join '; '
            throw "Application service '$service' did not remain stable: $details"
        }

        $summaries.Add([pscustomobject]@{
            service = $service
            replicas = $serviceStates.Count
            containerIds = @($serviceStates | ForEach-Object { [string]$_.containerId })
        })
    }

    return @($summaries)
}

function Resolve-EveryArrowRunningRelease {
    param(
        [Parameter(Mandatory)][string]$RunningReleaseId,
        [object[]]$SuccessfulReleases = @(),
        [AllowNull()]$CandidateManifest,
        [AllowNull()]$ReplacedSuccessfulManifest,
        [switch]$ResumeCandidate
    )

    $successful = @($SuccessfulReleases | Where-Object {
        [string]$_.releaseId -eq $RunningReleaseId
    } | Select-Object -First 1)
    if ($successful.Count -eq 1) {
        return [pscustomobject]@{
            disposition = 'SUCCESSFUL_RELEASE'
            manifest = $successful[0]
        }
    }

    if ($null -ne $ReplacedSuccessfulManifest -and
        [string]$ReplacedSuccessfulManifest.releaseId -eq $RunningReleaseId) {
        return [pscustomobject]@{
            disposition = 'REPLACED_SUCCESSFUL_RELEASE'
            manifest = $ReplacedSuccessfulManifest
        }
    }

    if ($ResumeCandidate -and $null -ne $CandidateManifest -and
        [string]$CandidateManifest.releaseId -eq $RunningReleaseId) {
        return [pscustomobject]@{
            disposition = 'RESUMED_CANDIDATE'
            manifest = $CandidateManifest
        }
    }

    throw "A managed application release is running without a successful manifest: $RunningReleaseId"
}

Export-ModuleMember -Function @(
    "Assert-EveryArrowStableContainerSet",
    "Assert-EveryArrowPackagedPluginSet",
    "ConvertTo-EveryArrowReleaseVersion",
    "Get-DotEnvValue",
    "Get-EveryArrowApplicationReleaseDescriptor",
    "Get-EveryArrowDittoeRunnerShutdownAllowanceSeconds",
    "Get-EveryArrowApplicationReleaseRetentionCandidates",
    "Get-EveryArrowNextApplicationReleaseVersion",
    "Get-EveryArrowRollbackImageTag",
    "Get-EveryArrowEventManagerHealthUri",
    "Get-EveryArrowKeycloakOpenIdConfigurationUri",
    "Get-EveryArrowRestartableInfrastructureServices",
    "New-EveryArrowApplicationReleaseComposeOverride",
    "New-EveryArrowSharedInfrastructureComposeOverride",
    "Resolve-EveryArrowReleaseInstallRoot",
    "Resolve-EveryArrowReleasePhase",
    "Resolve-EveryArrowRunningRelease",
    "Save-EveryArrowReleaseConfiguration",
    "Wait-EveryArrowEventManagerHealth"
)
