# Dedicated Docker image stage. It builds one selected release image and does
# not activate, archive, or retain releases.
[CmdletBinding()]
param(
    [Parameter(Mandatory)][string]$InstallRoot,
    [Parameter(Mandatory)][string]$DockerPath,
    [Parameter(Mandatory)][ValidatePattern('^\d+\.\d+\.\d+$')][string]$ReleaseVersion,
    [Parameter(Mandatory)][string]$SourceProvenancePath,
    [Parameter(Mandatory)][string]$ResultPath,
    [ValidateSet('DOCKER', 'EC2')][string]$RunnerTarget = 'DOCKER',
    [Parameter(Mandatory)][ValidateSet('infrastructure', 'event-manager', 'console-ui', 'dittoe-runner')][string]$BuildComponent,
    [string]$RunnerArtifactDirectory = ''
)

$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest
$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot '..\..')).Path
$libRoot = Join-Path $PSScriptRoot 'lib'
Import-Module (Join-Path $libRoot 'EveryArrowBuildOperations.psm1') -Force
Import-Module (Join-Path $libRoot 'EveryArrowDockerRepackage.psm1') -Force
Import-Module (Join-Path $libRoot 'EveryArrowDockerRelease.psm1') -Force
Import-Module (Join-Path $libRoot 'EveryArrowDockerSourceBuild.psm1') -Force
Import-Module (Join-Path $libRoot 'EveryArrowDittoeRunnerArtifact.psm1') -Force

$InstallRoot = Assert-GeneratedInstallRoot -InstallRoot $InstallRoot
$sourceManifestPath = (Resolve-Path -LiteralPath $SourceProvenancePath -ErrorAction Stop).Path
$sourceManifest = Get-Content -LiteralPath $sourceManifestPath -Raw | ConvertFrom-Json
if ([int]$sourceManifest.sourceBuild.schemaVersion -ne 2) { throw 'Regenerate the source plan from the canonical everyarrow checkout; this build requires single-repository inputs.' }
$composePath = Join-Path $InstallRoot 'docker-compose.yml'
$composeOutput = @(Invoke-EveryArrowDockerCommand -DockerPath $DockerPath -WorkingDirectory $InstallRoot `
    -Label 'docker:read-image-build-compose' -Arguments @('compose', '-f', $composePath, 'config', '--format', 'json') -CaptureOutput)
$composeConfiguration = ($composeOutput -join "`n") | ConvertFrom-Json
$descriptor = Get-EveryArrowApplicationReleaseDescriptor -ReleaseVersion $ReleaseVersion `
    -AvailableServices @($composeConfiguration.services.PSObject.Properties.Name) `
    -IncludeDockerRunner ($RunnerTarget -eq 'DOCKER')
if ($BuildComponent -ne 'infrastructure' -and @($descriptor.services) -notcontains $BuildComponent) {
    throw "Image component '$BuildComponent' is not part of runner target $RunnerTarget."
}

$sourceBuild = $sourceManifest.sourceBuild
if ($null -eq $sourceBuild -or [string]$sourceBuild.owner -ne 'docker-buildkit') {
    throw 'The source manifest is not owned by the canonical Docker BuildKit source plan.'
}
$repositoryByName = @{}
foreach ($repository in @($sourceManifest.repositories)) {
    $repositoryByName[[string]$repository.name] = $repository
}
$trustProfile = Get-EveryArrowBuildTrustProfile -SourceBuild $sourceBuild
if ($trustProfile -eq 'Development') {
    foreach ($service in @($descriptor.images.Keys)) {
        $descriptor.images[$service] = Get-EveryArrowBuildImageTag -Tag ([string]$descriptor.images[$service]) -Profile Development
    }
    if ($BuildComponent -eq 'infrastructure') { throw 'Development compile uses existing infrastructure; it does not replace the Keycloak image.' }
}

foreach ($requiredRepository in @('everyarrow')) {
    if (!$repositoryByName.ContainsKey($requiredRepository)) {
        throw "Source manifest is missing repository provenance for '$requiredRepository'."
    }
}

$buildRoot = Join-Path $repoRoot "target\local-docker-application-release\$($descriptor.releaseId)"
if ($trustProfile -eq 'Development') { $buildRoot += '-development' }
Assert-PathWithinRoot -Root $repoRoot -Path $buildRoot | Out-Null
$componentRoot = Join-Path $buildRoot $BuildComponent
if (Test-Path -LiteralPath $componentRoot) { Remove-Item -LiteralPath $componentRoot -Recurse -Force }
New-Item -ItemType Directory -Force -Path $componentRoot | Out-Null
$buildLog = Join-Path $buildRoot "$BuildComponent-build.log"
$runTests = if ([bool]$sourceBuild.runTests) { 'true' } else { 'false' }

function Copy-RequiredFile {
    param([Parameter(Mandatory)][string]$Source, [Parameter(Mandatory)][string]$Destination)
    if (!(Test-Path -LiteralPath $Source -PathType Leaf)) { throw "Required release artifact was not found: $Source" }
    New-Item -ItemType Directory -Force -Path (Split-Path -Parent $Destination) | Out-Null
    Copy-Item -LiteralPath $Source -Destination $Destination -Force
}

switch ($BuildComponent) {
    'infrastructure' {
        $imageTag = 'everyarrow-keycloak:local'
        $inspection = Invoke-EveryArrowDockerCommand -DockerPath $DockerPath -WorkingDirectory $InstallRoot `
            -Label 'docker:inspect-keycloak-image' -Arguments @('image', 'inspect', $imageTag) `
            -CaptureOutput -PassThruResult -IgnoreFailure
        if (!$inspection.succeeded) {
            Invoke-EveryArrowDockerCommand -DockerPath $DockerPath -WorkingDirectory $InstallRoot `
                -Label 'docker:build-keycloak-image' `
                -Arguments @('compose', '-f', $composePath, 'build', 'keycloak') -LogPath $buildLog
        }
    }
    'event-manager' {
        $dockerfile = Join-Path $componentRoot 'Dockerfile'
        [IO.File]::WriteAllText($dockerfile, (Get-EveryArrowEventManagerDockerfile `
            -Plugins @($sourceBuild.plugins) `
            -CoreRevision ([string]$repositoryByName['everyarrow'].sha) `
            -InternalsRevision ([string]$repositoryByName['everyarrow'].sha) `
            -SurfaceId ([string]$sourceManifest.surfaceId) `
            -ReleaseVersion $ReleaseVersion), [Text.UTF8Encoding]::new($false))
        $arguments = @(
            'build', '--progress=plain', '--build-arg', "RUN_TESTS=$runTests",
            '--build-context', "product=$([string]$sourceBuild.snapshots.product)"
        )
        foreach ($plugin in @($sourceBuild.plugins)) {
            $contextName = ConvertTo-DockerContextName -Value "plugin-$([string]$plugin.runtimeId)"
            $arguments += @('--build-context', "$contextName=$([string]$plugin.snapshotPath)")
        }
        $arguments += @('--file', $dockerfile, '--tag', [string]$descriptor.images.'event-manager', $componentRoot)
        Invoke-EveryArrowDockerCommand -DockerPath $DockerPath -WorkingDirectory $InstallRoot `
            -Label 'docker:build-release-event-manager' -Arguments $arguments -LogPath $buildLog

        $manifestOutput = @(Invoke-EveryArrowDockerCommand -DockerPath $DockerPath -WorkingDirectory $InstallRoot `
            -Label 'docker:verify-event-manager-plugin-packaging' -Arguments @(
                'run', '--rm', '--entrypoint', 'cat', [string]$descriptor.images.'event-manager',
                '/opt/everyarrow/event-manager/plugin-jars/plugin-integrity.json') -CaptureOutput)
        if ($manifestOutput.Count -eq 0) { throw 'The Event Manager image returned an empty plugin-integrity manifest.' }
        try { $integrityManifest = ($manifestOutput -join "`n") | ConvertFrom-Json }
        catch { throw "The Event Manager image returned an invalid plugin-integrity manifest: $($_.Exception.Message)" }
        Assert-EveryArrowPackagedPluginSet `
            -ExpectedPluginIds @($sourceBuild.plugins | ForEach-Object { [string]$_.runtimeId }) `
            -IntegrityManifest $integrityManifest | Out-Null
    }
    'console-ui' {
        Copy-RequiredFile -Source (Join-Path $InstallRoot 'docker\console\config.js') `
            -Destination (Join-Path $componentRoot 'config.js')
        $apiService = if (@($composeConfiguration.services.PSObject.Properties.Name) -contains 'cloud-api-proxy') {
            'cloud-api-proxy'
        } else { 'event-manager' }
        $nginxTemplate = Join-Path ([string]$sourceBuild.snapshots.product) 'builds\everyarrow-installer\lib\console-nginx.conf.template'
        [IO.File]::WriteAllText((Join-Path $componentRoot 'default.conf'),
            (Get-EveryArrowConsoleNginxConfiguration -TemplatePath $nginxTemplate -ApiService $apiService),
            [Text.UTF8Encoding]::new($false))
        $dockerfile = Join-Path $componentRoot 'Dockerfile'
        [IO.File]::WriteAllText($dockerfile, (Get-EveryArrowConsoleDockerfile `
            -UiRevision ([string]$repositoryByName['everyarrow'].sha) `
            -ReleaseVersion $ReleaseVersion), [Text.UTF8Encoding]::new($false))
        Invoke-EveryArrowDockerCommand -DockerPath $DockerPath -WorkingDirectory $InstallRoot `
            -Label 'docker:build-release-console' -Arguments @(
                'build', '--progress=plain', '--build-arg', "RUN_TESTS=$runTests",
                '--build-context', "console-source=$([string]$sourceBuild.snapshots.console)",
                '--file', $dockerfile, '--tag', [string]$descriptor.images.'console-ui', $componentRoot) -LogPath $buildLog
    }
    'dittoe-runner' {
        if ($RunnerTarget -ne 'DOCKER') { throw 'An EC2 runner release must not build a Docker runner image.' }
        if ([string]::IsNullOrWhiteSpace($RunnerArtifactDirectory)) {
            throw 'RunnerArtifactDirectory is required for the DITTOE runner image.'
        }
        $runner = Assert-EveryArrowDittoeRunnerArtifact -Directory $RunnerArtifactDirectory -ReleaseVersion $ReleaseVersion
        $runnerTrustProperty = $runner.manifest.build.PSObject.Properties['trustProfile']
        $runnerTrustProfile = if ($null -eq $runnerTrustProperty) { 'Production' } else { [string]$runnerTrustProperty.Value }
        if ($runnerTrustProfile -ne $trustProfile) { throw 'Runner artifact and image source trust profiles differ.' }
        if ($trustProfile -eq 'Development' -and [string]$runner.manifest.build.developmentTrustSha256 -ne [string]$sourceBuild.developmentTrustSha256) {
            throw 'Runner artifact and image source development trust differ.'
        }
        Copy-RequiredFile -Source (Join-Path $InstallRoot 'docker\runner\dittoe-runner.json') `
            -Destination (Join-Path $componentRoot 'dittoe-runner.json')
        foreach ($file in $runner.packageFiles) {
            Copy-RequiredFile -Source (Join-Path $runner.directory ([string]$file.path)) `
                -Destination (Join-Path $componentRoot ([string]$file.path))
        }
        foreach ($control in @($runner.manifestPath, $runner.checksumPath, $runner.packageChecksumPath)) {
            Copy-RequiredFile -Source $control -Destination (Join-Path $componentRoot (Split-Path -Leaf $control))
        }
        $dockerfile = Join-Path $componentRoot 'Dockerfile'
        [IO.File]::WriteAllText($dockerfile, (Get-EveryArrowDittoeRunnerDockerfile `
            -CoreRevision ([string]$repositoryByName['everyarrow'].sha) `
            -InternalsRevision ([string]$repositoryByName['everyarrow'].sha) `
            -ReleaseVersion $ReleaseVersion), [Text.UTF8Encoding]::new($false))
        Invoke-EveryArrowDockerCommand -DockerPath $DockerPath -WorkingDirectory $InstallRoot `
            -Label 'docker:build-release-runner' -Arguments @(
                'build', '--progress=plain', '--file', $dockerfile,
                '--tag', [string]$descriptor.images.'dittoe-runner', $componentRoot) -LogPath $buildLog

        $runnerFiles = @(Invoke-EveryArrowDockerCommand -DockerPath $DockerPath -WorkingDirectory $InstallRoot `
            -Label 'docker:verify-dittoe-runner-packaging' -Arguments @(
                'run', '--rm', '--entrypoint', 'find', [string]$descriptor.images.'dittoe-runner',
                '/opt/everyarrow/runner', '-maxdepth', '1', '-type', 'f', '-print') -CaptureOutput |
            ForEach-Object { Split-Path -Leaf ([string]$_) })
        $runnerJars = @($runnerFiles | Where-Object { $_ -like '*.jar' })
        if ($runnerJars.Count -ne 1 -or $runnerJars[0] -ne 'dittoe-runner.jar' -or
            $runnerFiles -notcontains 'dittoe-runner.json') {
            throw 'The DITTOE runner image does not contain the canonical JAR and configuration file set.'
        }
        foreach ($forbidden in @('runner.jar', 'tap-runner.jar', 'tap-runner.json')) {
            if ($runnerFiles -contains $forbidden) { throw "The DITTOE runner image contains retired artifact $forbidden." }
        }

        $identityRoot = Join-Path $repoRoot "target\dittoe-runner-image-identity\$($descriptor.releaseId)"
        if (Test-Path -LiteralPath $identityRoot) { Remove-Item -LiteralPath $identityRoot -Recurse -Force }
        New-Item -ItemType Directory -Path $identityRoot -Force | Out-Null
        $containerId = @(Invoke-EveryArrowDockerCommand -DockerPath $DockerPath -WorkingDirectory $InstallRoot `
            -Label 'docker:create-dittoe-runner-identity-container' `
            -Arguments @('create', [string]$descriptor.images.'dittoe-runner') -CaptureOutput | Select-Object -Last 1)
        if ($containerId.Count -ne 1 -or [string]::IsNullOrWhiteSpace([string]$containerId[0])) {
            throw 'Docker did not return a container identity for DITTOE Runner artifact verification.'
        }
        try {
            Invoke-EveryArrowDockerCommand -DockerPath $DockerPath -WorkingDirectory $InstallRoot `
                -Label 'docker:copy-dittoe-runner-for-identity' `
                -Arguments @('cp', "$([string]$containerId[0]):/opt/everyarrow/runner/dittoe-runner.jar", (Join-Path $identityRoot 'dittoe-runner.jar'))
            if ((Get-EveryArrowSha256 -Path (Join-Path $identityRoot 'dittoe-runner.jar')) -ne $runner.sha256) {
                throw 'DITTOE Runner image artifact does not match the canonical runner artifact.'
            }
        } finally {
            if ($containerId.Count -eq 1) {
                Invoke-EveryArrowDockerCommand -DockerPath $DockerPath -WorkingDirectory $InstallRoot `
                    -Label 'docker:remove-dittoe-runner-identity-container' `
                    -Arguments @('rm', '-f', [string]$containerId[0]) -IgnoreFailure
            }
            if (Test-Path -LiteralPath $identityRoot) { Remove-Item -LiteralPath $identityRoot -Recurse -Force }
        }
        $configurationOutput = @(Invoke-EveryArrowDockerCommand -DockerPath $DockerPath -WorkingDirectory $InstallRoot `
            -Label 'docker:verify-dittoe-runner-configuration' -Arguments @(
                'run', '--rm', '--entrypoint', 'cat', [string]$descriptor.images.'dittoe-runner',
                '/opt/everyarrow/runner/dittoe-runner.json') -CaptureOutput)
        try { $runnerConfiguration = ($configurationOutput -join "`n") | ConvertFrom-Json }
        catch { throw "The DITTOE runner image contains invalid configuration JSON: $($_.Exception.Message)" }
        if ([string]::IsNullOrWhiteSpace([string]$runnerConfiguration.runnerId) -or
            [string]$runnerConfiguration.provider -ne 'DOCKER' -or
            $null -eq $runnerConfiguration.PSObject.Properties['consoleSocketAddress'] -or
            [string]$runnerConfiguration.consoleSocketAddress -ne 'event-manager' -or
            [string]$runnerConfiguration.runnerWorkingDirectory -ne '/workspace/.tmp/dittoe-runner' -or
            [string]$runnerConfiguration.amq.brokerUrl -ne 'tcp://artemis:61616' -or
            [string]::IsNullOrWhiteSpace([string]$runnerConfiguration.amq.userName) -or
            [string]::IsNullOrWhiteSpace([string]$runnerConfiguration.amq.password) -or
            [string]$runnerConfiguration.db.serverName -ne 'postgres') {
            throw 'The DITTOE runner image configuration does not match the Docker runtime contract.'
        }
        Invoke-EveryArrowDockerCommand -DockerPath $DockerPath -WorkingDirectory $InstallRoot `
            -Label 'docker:validate-dittoe-runner-runtime' -Arguments @(
                # Validate packaged appenders without depending on Compose DNS or live services.
                # This alias is local to the disposable check, not the deployed runner.
                'run', '--rm', '--network', 'none', '--add-host', 'event-manager:127.0.0.1',
                '--tmpfs', '/workspace:rw,noexec,nosuid,nodev', '--entrypoint', '/bin/sh',
                [string]$descriptor.images.'dittoe-runner', '-c',
                'mkdir -p /workspace/.tmp/dittoe-runner && exec java -jar dittoe-runner.jar --validate-runtime')
    }
}

$imageTag = if ($BuildComponent -eq 'infrastructure') { 'everyarrow-keycloak:local' } else { [string]$descriptor.images[$BuildComponent] }
$imageId = @(Invoke-EveryArrowDockerCommand -DockerPath $DockerPath -WorkingDirectory $InstallRoot `
    -Label "docker:inspect-image-$BuildComponent" `
    -Arguments @('image', 'inspect', '--format', '{{.Id}}', $imageTag) -CaptureOutput | Select-Object -First 1)
if ($imageId.Count -ne 1 -or [string]$imageId[0] -notmatch '^sha256:') {
    throw "Built image identity is missing for $BuildComponent."
}
Write-EveryArrowBuildJsonFile -Path $ResultPath -Value ([ordered]@{
    schemaVersion = 1
    issue = 96
    status = 'SUCCESS'
    releaseVersion = $ReleaseVersion
    runnerTarget = $RunnerTarget
    trustProfile = $trustProfile
    component = $BuildComponent
    image = [ordered]@{ tag = $imageTag; id = [string]$imageId[0] }
    buildLog = $buildLog
}) | Out-Null
