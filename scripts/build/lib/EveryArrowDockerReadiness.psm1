# Build subsystem module; canonical location is scripts/build/lib.
Set-StrictMode -Version Latest

function Get-EveryArrowExpectedReplicaCounts {
    param(
        [Parameter(Mandatory)]$ComposeConfiguration,
        [Parameter(Mandatory)][string[]]$Services
    )

    $counts = [ordered]@{}
    foreach ($service in $Services) {
        $serviceProperty = $ComposeConfiguration.services.PSObject.Properties[$service]
        if ($null -eq $serviceProperty) {
            throw "Resolved Compose configuration does not contain required service '$service'."
        }
        $replicas = 1
        $deployProperty = $serviceProperty.Value.PSObject.Properties['deploy']
        if ($null -ne $deployProperty -and $null -ne $deployProperty.Value) {
            $replicasProperty = $deployProperty.Value.PSObject.Properties['replicas']
            if ($null -ne $replicasProperty -and $null -ne $replicasProperty.Value) {
                $replicas = [int]$replicasProperty.Value
            }
        }
        if ($replicas -lt 1) {
            throw "Resolved Compose service '$service' must declare at least one replica."
        }
        $counts[$service] = $replicas
    }
    return [pscustomobject]$counts
}

function Assert-EveryArrowApplicationComposeStartupContract {
    param(
        [Parameter(Mandatory)]$Descriptor,
        [Parameter(Mandatory)]$ComposeConfiguration
    )

    foreach ($service in @($Descriptor.services)) {
        $serviceProperty = $ComposeConfiguration.services.PSObject.Properties[$service]
        if ($null -eq $serviceProperty) {
            throw "Resolved Compose configuration does not contain required service '$service'."
        }
        $serviceConfiguration = $serviceProperty.Value
        if ([string]$serviceConfiguration.image -ne [string]$Descriptor.images[$service]) {
            throw "Resolved Compose service '$service' does not use the candidate image."
        }
        if ([string]$serviceConfiguration.restart -ne 'always') {
            throw "Resolved Compose service '$service' must use restart: always."
        }
    }

    $eventManager = $ComposeConfiguration.services.'event-manager'
    foreach ($network in @('release-app', 'base-default', 'base-broker')) {
        if ($null -eq $eventManager.networks.PSObject.Properties[$network]) {
            throw "Resolved Event Manager startup is missing network '$network'."
        }
    }
    foreach ($target in @('/opt/everyarrow/event-manager/config', '/workspace')) {
        if (@($eventManager.volumes | Where-Object { [string]$_.target -eq $target }).Count -ne 1) {
            throw "Resolved Event Manager startup is missing required mount '$target'."
        }
    }

    if (@($Descriptor.services) -contains 'console-ui') {
        $console = $ComposeConfiguration.services.'console-ui'
        if ($null -eq $console.networks.PSObject.Properties['release-app']) {
            throw 'Resolved Console startup is missing the release application network.'
        }
        $consoleCommand = @($console.command) -join ' '
        if ($consoleCommand -notmatch '/release/console\.tar\.gz' -or $consoleCommand -notmatch '/runtime/config\.js') {
            throw 'Resolved Console startup does not install its packaged bundle and runtime configuration.'
        }
    }

    if (@($Descriptor.services) -contains 'dittoe-runner') {
        $runner = $ComposeConfiguration.services.'dittoe-runner'
        $runnerCommand = @($runner.command) -join ' '
        if ($runnerCommand -ne '/bin/sh -c mkdir -p /workspace/.tmp/dittoe-runner && exec java -jar dittoe-runner.jar') {
            throw 'Resolved DITTOE Runner startup does not initialize the canonical working directory before Java starts.'
        }
        if ([string]$runner.working_dir -ne '/opt/everyarrow/runner') {
            throw 'Resolved DITTOE Runner startup uses an unexpected image working directory.'
        }
        foreach ($network in @('release-app', 'base-default', 'base-broker')) {
            if ($null -eq $runner.networks.PSObject.Properties[$network]) {
                throw "Resolved DITTOE Runner startup is missing network '$network'."
            }
        }
        if (@($runner.volumes | Where-Object { [string]$_.target -eq '/workspace' }).Count -ne 1) {
            throw 'Resolved DITTOE Runner startup is missing its writable workspace mount.'
        }
        if ([string]$runner.environment.DITTOE_ALLOWED_FILE_ROOTS -ne '/workspace' -or
            [string]$runner.environment.DITTOE_TEMP_DIR -ne '/workspace/.tmp') {
            throw 'Resolved DITTOE Runner startup does not constrain file access to the mounted workspace.'
        }
        foreach ($dependency in @('artemis', 'event-manager')) {
            if ($null -eq $runner.depends_on.PSObject.Properties[$dependency]) {
                throw "Resolved DITTOE Runner startup is missing dependency '$dependency'."
            }
        }
    }

    return Get-EveryArrowExpectedReplicaCounts `
        -ComposeConfiguration $ComposeConfiguration `
        -Services @($Descriptor.services)
}

function Get-EveryArrowComposeContainerStates {
    param(
        [Parameter(Mandatory)][string[]]$ComposeArguments,
        [Parameter(Mandatory)][string[]]$Services,
        [Parameter(Mandatory)][scriptblock]$CommandInvoker,
        [string]$Label = 'docker:read-release-services'
    )

    $states = [Collections.Generic.List[object]]::new()
    foreach ($service in $Services) {
        $containerIds = @(& $CommandInvoker "$Label-list-$service" ($ComposeArguments + @('ps', '-q', $service)) |
            ForEach-Object { ([string]$_).Trim() } |
            Where-Object { $_ })
        foreach ($containerId in $containerIds) {
            $inspection = @(& $CommandInvoker `
                "$Label-inspect-$service" `
                @('inspect', '--format', '{{json .State}}|{{.RestartCount}}|{{.Image}}|{{.Config.Image}}', $containerId) |
                Select-Object -First 1)
            if ($inspection.Count -ne 1) {
                throw "Docker did not return runtime state for service '$service' container '$containerId'."
            }
            $parts = ([string]$inspection[0]) -split '\|', 4
            if ($parts.Count -ne 4) {
                throw "Docker returned an invalid runtime state for service '$service' container '$containerId'."
            }
            try {
                $state = $parts[0] | ConvertFrom-Json
                $restartCount = [int]$parts[1]
            } catch {
                throw "Docker returned an unreadable runtime state for service '$service' container '$containerId': $($_.Exception.Message)"
            }
            $states.Add([pscustomobject]@{
                service = $service
                containerId = $containerId
                status = [string]$state.Status
                running = [bool]$state.Running
                restarting = [bool]$state.Restarting
                restartCount = $restartCount
                startedAt = [string]$state.StartedAt
                imageId = [string]$parts[2]
                imageTag = [string]$parts[3]
            })
        }
    }
    return @($states)
}

function Assert-EveryArrowReleaseImageIdentity {
    param(
        [Parameter(Mandatory)][object[]]$ManifestImages,
        [Parameter(Mandatory)][object[]]$ContainerStates
    )

    $summaries = [Collections.Generic.List[object]]::new()
    foreach ($image in $ManifestImages) {
        $service = [string]$image.service
        $tag = [string]$image.tag
        $imageId = [string]$image.id
        if ([string]::IsNullOrWhiteSpace($service) -or
            [string]::IsNullOrWhiteSpace($tag) -or
            [string]::IsNullOrWhiteSpace($imageId)) {
            throw 'Successful release manifest contains an incomplete image identity.'
        }
        $serviceStates = @($ContainerStates | Where-Object { [string]$_.service -eq $service })
        if ($serviceStates.Count -eq 0) {
            throw "No running container identity was available for release service '$service'."
        }
        $mismatches = @($serviceStates | Where-Object {
            [string]$_.imageTag -ne $tag -or [string]$_.imageId -ne $imageId
        })
        if ($mismatches.Count -gt 0) {
            $details = @($mismatches | ForEach-Object {
                "$([string]$_.containerId):tag=$([string]$_.imageTag),id=$([string]$_.imageId)"
            }) -join '; '
            throw "Running service '$service' does not use the image recorded in the successful release manifest (tag=$tag,id=$imageId): $details"
        }
        $summaries.Add([pscustomobject]@{
            service = $service
            tag = $tag
            imageId = $imageId
            replicas = $serviceStates.Count
        })
    }
    return @($summaries)
}

function Assert-EveryArrowContainerRestartCountsUnchanged {
    param(
        [Parameter(Mandatory)][object[]]$InitialStates,
        [Parameter(Mandatory)][object[]]$StableStates
    )

    $initialById = @{}
    foreach ($state in $InitialStates) {
        $initialById[[string]$state.containerId] = $state
    }
    if ($initialById.Count -ne $StableStates.Count) {
        throw "Application container membership changed during readiness observation: initial=$($initialById.Count), stable=$($StableStates.Count)."
    }
    foreach ($state in $StableStates) {
        $containerId = [string]$state.containerId
        if (!$initialById.ContainsKey($containerId)) {
            throw "Application container '$containerId' appeared during readiness observation."
        }
        $initial = $initialById[$containerId]
        if ([string]$initial.service -ne [string]$state.service) {
            throw "Application container '$containerId' changed service identity during readiness observation."
        }
        if ([int]$initial.restartCount -ne [int]$state.restartCount) {
            throw "Application container '$containerId' restarted during readiness observation: $([int]$initial.restartCount) -> $([int]$state.restartCount)."
        }
    }
    return [pscustomobject]@{
        containers = $StableStates.Count
        restartCountsUnchanged = $true
    }
}

function Assert-EveryArrowDittoeRunnerQueueReadiness {
    param(
        [Parameter(Mandatory)][object[]]$ContainerStates,
        [Parameter(Mandatory)][scriptblock]$CommandInvoker
    )

    $summaries = [Collections.Generic.List[object]]::new()
    foreach ($runnerState in @($ContainerStates | Where-Object { [string]$_.service -eq 'dittoe-runner' })) {
        $startedAt = [string]$runnerState.startedAt
        if ([string]::IsNullOrWhiteSpace($startedAt)) {
            throw "DITTOE Runner container '$([string]$runnerState.containerId)' has no Docker start timestamp for queue-readiness verification."
        }
        $logs = @(& $CommandInvoker `
            'docker:verify-dittoe-runner-queue-readiness' `
            @('logs', '--since', $startedAt, [string]$runnerState.containerId))
        if (($logs -join "`n") -notmatch 'Listening for messages on queue') {
            throw "DITTOE Runner container '$([string]$runnerState.containerId)' is running but did not establish its queue consumer."
        }
        $summaries.Add([pscustomobject]@{
            containerId = [string]$runnerState.containerId
            queueConsumerReady = $true
        })
    }
    return @($summaries)
}

function Wait-EveryArrowHttpEndpoint {
    param(
        [Parameter(Mandatory)][string]$Uri,
        [Parameter(Mandatory)][string]$Label,
        [ValidateRange(0, 3600)][int]$TimeoutSeconds = 180,
        [scriptblock]$RequestInvoker
    )

    $deadline = [DateTime]::UtcNow.AddSeconds($TimeoutSeconds)
    $attempts = 0
    $lastFailure = 'No response was received.'
    do {
        $attempts += 1
        try {
            $response = if ($null -ne $RequestInvoker) {
                & $RequestInvoker $Uri
            } else {
                Invoke-WebRequest -Uri $Uri -UseBasicParsing -TimeoutSec 10
            }
            $statusCode = [int]$response.StatusCode
            if ($statusCode -ge 200 -and $statusCode -lt 400) {
                return [pscustomobject]@{ uri = $Uri; statusCode = $statusCode; attempts = $attempts }
            }
            $lastFailure = "HTTP $statusCode"
        } catch {
            $lastFailure = $_.Exception.Message
        }
        if ([DateTime]::UtcNow -ge $deadline) { break }
        Start-Sleep -Seconds 2
    } while ($true)
    throw "$Label did not become available at $Uri within $TimeoutSeconds second(s): $lastFailure"
}

Export-ModuleMember -Function @(
    'Assert-EveryArrowApplicationComposeStartupContract',
    'Assert-EveryArrowContainerRestartCountsUnchanged',
    'Assert-EveryArrowDittoeRunnerQueueReadiness',
    'Assert-EveryArrowReleaseImageIdentity',
    'Get-EveryArrowComposeContainerStates',
    'Get-EveryArrowExpectedReplicaCounts',
    'Wait-EveryArrowHttpEndpoint'
)
