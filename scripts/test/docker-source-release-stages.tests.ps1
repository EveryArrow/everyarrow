$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest

$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot '..\..')).Path
Import-Module (Join-Path $repoRoot 'scripts\build\lib\EveryArrowDockerRepackage.psm1') -Force
Import-Module (Join-Path $repoRoot 'scripts\build\lib\EveryArrowDockerSourceBuild.psm1') -Force
Import-Module (Join-Path $repoRoot 'scripts\build\lib\EveryArrowReleaseStages.psm1') -Force

function Assert-True {
    param([bool]$Condition, [string]$Message)
    if (!$Condition) { throw $Message }
}

$dirtyScopeRoot = Join-Path ([IO.Path]::GetTempPath()) "everyarrow-release-dirty-scope-$PID"
try {
    New-Item -ItemType Directory -Force -Path (Join-Path $dirtyScopeRoot 'console') | Out-Null
    New-Item -ItemType Directory -Force -Path (Join-Path $dirtyScopeRoot 'site') | Out-Null
    Set-Content -LiteralPath (Join-Path $dirtyScopeRoot 'console\package.json') -Value '{}'
    Set-Content -LiteralPath (Join-Path $dirtyScopeRoot 'console\tracked.txt') -Value 'console'
    Set-Content -LiteralPath (Join-Path $dirtyScopeRoot 'site\page.tsx') -Value 'site'
    & git.exe -C $dirtyScopeRoot init --quiet
    & git.exe -C $dirtyScopeRoot config user.email 'release-test@example.invalid'
    & git.exe -C $dirtyScopeRoot config user.name 'Release Test'
    & git.exe -C $dirtyScopeRoot add .
    & git.exe -C $dirtyScopeRoot commit --quiet -m 'fixture'
    Assert-True ($LASTEXITCODE -eq 0) 'The release cleanliness fixture repository must initialize.'

    Set-Content -LiteralPath (Join-Path $dirtyScopeRoot 'site\page.tsx') -Value 'changed site'
    Assert-True (@(Get-EveryArrowGitDirtyFiles -Repository $dirtyScopeRoot -Pathspec @('console')).Count -eq 0) 'Site changes must not be Console release inputs.'
    Assert-True (@(Get-EveryArrowGitDirtyFiles -Repository $dirtyScopeRoot -Pathspec @('.')).Count -eq 1) 'Repository-wide provenance must retain unrelated dirty files.'
    Set-Content -LiteralPath (Join-Path $dirtyScopeRoot 'site\page.tsx') -Value 'site'

    Set-Content -LiteralPath (Join-Path $dirtyScopeRoot 'console\package.json') -Value '{"dirty":true}'
    Assert-True (@(Get-EveryArrowGitDirtyFiles -Repository $dirtyScopeRoot -Pathspec @('console')).Count -eq 1) 'A tracked Console root file must block the release.'
    Set-Content -LiteralPath (Join-Path $dirtyScopeRoot 'console\package.json') -Value '{}'

    Set-Content -LiteralPath (Join-Path $dirtyScopeRoot 'console\untracked.ts') -Value 'untracked'
    Assert-True (@(Get-EveryArrowGitDirtyFiles -Repository $dirtyScopeRoot -Pathspec @('console')).Count -eq 1) 'An untracked Console file must block the release.'
    Remove-Item -LiteralPath (Join-Path $dirtyScopeRoot 'console\untracked.ts') -Force

    & git.exe -C $dirtyScopeRoot mv 'console/tracked.txt' 'site/moved.txt'
    Assert-True ($LASTEXITCODE -eq 0) 'The rename cleanliness fixture must be created.'
    Assert-True (@(Get-EveryArrowGitDirtyFiles -Repository $dirtyScopeRoot -Pathspec @('console')).Count -gt 0) 'Moving a tracked file out of Console must still block the release.'

    $invalidPathspecRejected = $false
    try {
        Get-EveryArrowGitDirtyFiles -Repository $dirtyScopeRoot -Pathspec @($dirtyScopeRoot) | Out-Null
    } catch {
        $invalidPathspecRejected = $true
    }
    Assert-True $invalidPathspecRejected 'Absolute release pathspecs must be rejected.'
} finally {
    if (Test-Path -LiteralPath $dirtyScopeRoot) { Remove-Item -LiteralPath $dirtyScopeRoot -Recurse -Force }
}

$publicSurface = Get-Content -LiteralPath (Join-Path $repoRoot 'builds\event-manager-surfaces\everyarrow-public.json') -Raw | ConvertFrom-Json
$publicFoundry = @($publicSurface.plugins | Where-Object { [string]$_.name -eq 'foundry-plugin' })
Assert-True ($publicFoundry.Count -eq 1) 'The customer-facing public surface must package Foundry exactly once.'
Assert-True ([bool]$publicFoundry[0].required) 'Foundry must be required for public release readiness.'

$definitions = @(Get-EveryArrowReleaseStageDefinitions -PluginIds @('security', 'perch') -RunnerTarget DOCKER)
$consoleInvalidation = @(Get-EveryArrowReleaseInvalidatedStages -Definitions $definitions -RebuildStage 'Source:Console')
Assert-True ($consoleInvalidation -contains 'Image:console') 'Console source must invalidate the Console image.'
Assert-True ($consoleInvalidation -contains 'Activate') 'Console source must invalidate activation.'
Assert-True ($consoleInvalidation -notcontains 'Image:event-manager') 'Console source must not invalidate Event Manager.'
Assert-True ($consoleInvalidation -notcontains 'Image:dittoe-runner') 'Console source must not invalidate DITTOE runner.'
Assert-True ($consoleInvalidation -notcontains 'Database') 'Console source must not invalidate the database stage.'

$perchInvalidation = @(Get-EveryArrowReleaseInvalidatedStages -Definitions $definitions -RebuildStage 'Plugin:perch')
Assert-True ($perchInvalidation -contains 'Image:event-manager') 'Perch must invalidate the Event Manager image.'
Assert-True ($perchInvalidation -contains 'Health') 'Perch must invalidate downstream health.'
Assert-True ($perchInvalidation -notcontains 'Image:console') 'Perch must not invalidate Console.'
Assert-True ($perchInvalidation -notcontains 'Image:dittoe-runner') 'Perch must not invalidate DITTOE runner.'
Assert-True ($perchInvalidation -notcontains 'Database') 'A plugin source change must not invalidate the database stage.'

$dittoeInvalidation = @(Get-EveryArrowReleaseInvalidatedStages -Definitions $definitions -RebuildStage 'Source:DITTOE')
Assert-True ($dittoeInvalidation -contains 'Artifact:dittoe-runner') 'DITTOE source must invalidate the canonical runner artifact.'
Assert-True ($dittoeInvalidation -contains 'Validate:dittoe-runner') 'DITTOE source must invalidate runner artifact validation.'
Assert-True ($dittoeInvalidation -contains 'Image:dittoe-runner') 'DITTOE source must invalidate the DITTOE runner image.'
Assert-True ($dittoeInvalidation -notcontains 'Image:event-manager') 'DITTOE source must not invalidate Event Manager.'
Assert-True ($dittoeInvalidation -notcontains 'Image:console') 'DITTOE source must not invalidate Console.'
Assert-True ($dittoeInvalidation -notcontains 'Database') 'DITTOE source must not invalidate the database stage.'

$ec2Definitions = @(Get-EveryArrowReleaseStageDefinitions -PluginIds @('security', 'perch') -RunnerTarget EC2)
Assert-True (@($ec2Definitions | Where-Object { $_.name -eq 'Image:dittoe-runner' }).Count -eq 0) 'An EC2 runner release must not build a Docker runner image.'
$ec2Activate = @($ec2Definitions | Where-Object { $_.name -eq 'Activate' })
Assert-True ($ec2Activate.Count -eq 1 -and $ec2Activate[0].dependsOn -notcontains 'Image:dittoe-runner') 'EC2 activation must not depend on a Docker runner image.'

$imageInvalidation = @(Get-EveryArrowReleaseInvalidatedStages -Definitions $definitions -RebuildStage 'Image:event-manager')
Assert-True ($imageInvalidation -contains 'Archive') 'An Event Manager image rebuild must invalidate the archive.'
Assert-True ($imageInvalidation -notcontains 'Source:EventManager') 'A requested image rebuild must reuse its unchanged source checkpoint.'

$fingerprintOne = Get-EveryArrowReleaseFingerprint @{ source = 'a'; options = @(1, 2) }
$fingerprintTwo = Get-EveryArrowReleaseFingerprint @{ source = 'a'; options = @(1, 2) }
$fingerprintChanged = Get-EveryArrowReleaseFingerprint @{ source = 'b'; options = @(1, 2) }
Assert-True ($fingerprintOne -eq $fingerprintTwo) 'Equal stage inputs must produce equal fingerprints.'
Assert-True ($fingerprintOne -ne $fingerprintChanged) 'Changed stage inputs must change the fingerprint.'

$resumeRoot = Join-Path ([IO.Path]::GetTempPath()) "everyarrow-release-stage-test-$PID"
try {
    New-Item -ItemType Directory -Force -Path $resumeRoot | Out-Null
    $outputPath = Join-Path $resumeRoot 'image-result.json'
    Set-Content -LiteralPath $outputPath -Value '{}'
    $stageState = [pscustomobject]@{ status = 'SUCCESS'; inputFingerprint = $fingerprintOne }
    Assert-True (Test-EveryArrowReleaseStageReusable -StageState $stageState -InputFingerprint $fingerprintOne -ExpectedOutputs @($outputPath)) 'A matching successful stage with its outputs should resume.'
    Assert-True (!(Test-EveryArrowReleaseStageReusable -StageState $stageState -InputFingerprint $fingerprintChanged -ExpectedOutputs @($outputPath))) 'A fingerprint change must prevent resume.'
    Remove-Item -LiteralPath $outputPath -Force
    Assert-True (!(Test-EveryArrowReleaseStageReusable -StageState $stageState -InputFingerprint $fingerprintOne -ExpectedOutputs @($outputPath))) 'A missing expected output must prevent resume.'
} finally {
    if (Test-Path -LiteralPath $resumeRoot) { Remove-Item -LiteralPath $resumeRoot -Recurse -Force }
}

$plugins = @(
    [pscustomobject]@{ runtimeId = 'security'; artifactId = 'security-plugin' },
    [pscustomobject]@{ runtimeId = 'perch'; artifactId = 'perch-plugin' },
    [pscustomobject]@{ runtimeId = 'everyarrow-console'; artifactId = 'everyarrow-console-plugin'; sourceDirectory = 'everyarrow-console-plugin' },
    [pscustomobject]@{ runtimeId = 'foundry-plugin'; artifactId = 'foundry-plugin'; sourceDirectory = 'foundry-plugin' },
    [pscustomobject]@{ runtimeId = 'plugin-health-monitor'; artifactId = 'plugin-health-monitor'; sourceDirectory = 'plugin-health-monitor' }
)
$eventDockerfile = Get-EveryArrowEventManagerDockerfile `
    -Plugins $plugins `
    -CoreRevision 'core-sha' `
    -InternalsRevision 'internals-sha' `
    -SurfaceId 'everyarrow-public' `
    -ReleaseVersion '0.6.1'
Assert-True ($eventDockerfile -match 'COPY --from=product \. \.') 'Event Manager must consume a named committed-source context.'
Assert-True ($eventDockerfile -notmatch 'COPY --from=ea-internals (plugins|webhooks)') 'A plugin change must not invalidate the shared Event Manager builder.'
Assert-True ($eventDockerfile -match 'FROM core-builder AS built-security') 'Each selected plugin must build from the immutable Event Manager core stage.'
Assert-True ($eventDockerfile -match 'FROM core-builder AS built-perch') 'Unchanged plugin stages must not inherit from preceding plugin stages.'
Assert-True ($eventDockerfile -notmatch 'FROM built-security AS built-perch') 'Selected plugin stages must remain independent cache boundaries.'
Assert-True ($eventDockerfile -match 'FROM core-builder AS plugin-assembly') 'Plugin artifacts must be collected in a separate assembly stage.'
Assert-True ($eventDockerfile -match 'COPY --from=built-security /out/plugins/security/ /out/plugins/security/') 'The assembly stage must collect each exact plugin artifact.'
Assert-True ($eventDockerfile -match 'COPY --from=built-plugin-health-monitor /out/plugins/plugin-health-monitor/ /out/plugins/plugin-health-monitor/') 'The assembly stage must collect the final selected plugin without chaining builds.'
Assert-True ($eventDockerfile -match 'COPY --from=core-builder .*event-engine-1\.0\.jar') 'Runtime Event Manager JAR must come from the immutable core builder stage.'
Assert-True ($eventDockerfile -match 'COPY --from=plugin-assembly .* /out/plugins/ plugin-jars/') 'Runtime plugins must come from the dedicated assembly stage.'
Assert-True ($eventDockerfile -match '/out/plugins/plugin-integrity\.json') 'The image build must generate the required plugin-integrity manifest.'
Assert-True ($eventDockerfile -match 'sha256sum') 'The plugin-integrity manifest must hash the exact packaged plugin JARs.'
Assert-True ($eventDockerfile -match 'COPY --from=plugin-perch') 'Selected plugin source must enter through an explicit named context.'
Assert-True ($eventDockerfile -match 'COPY --from=plugin-everyarrow-console src/main/resources/META-INF/everyarrow/plugin\.json /src/plugins/everyarrow-console-plugin/') 'The health-monitor test must consume the selected Console context.'
Assert-True ($eventDockerfile -notmatch 'plugin-contracts|ea-operations|marketing|demo-webhook') 'Customer health-contract tests must not require excluded internal source contexts.'
Assert-True (@([regex]::Matches($eventDockerfile, 'COPY --from=plugin-\S+ src/main/resources/META-INF/everyarrow/plugin\.json')).Count -eq ($plugins.Count - 1)) 'Only the other selected plugin manifests may enter the health-monitor stage.'
Assert-True ($eventDockerfile -match '-Deveryarrow\.health\.contractManifests=/src/plugins/security/.+plugin\.json') 'The health-monitor test must receive the exact selected manifest paths.'
Assert-True ($eventDockerfile -match 'COPY --from=plugin-everyarrow-console \. /src/plugins/everyarrow-console-plugin') 'Plugin source must retain its repository directory name for cross-plugin tests.'
Assert-True ($eventDockerfile -notmatch 'ARG JAR_FILE|docker/event-manager/target') 'No host-built Event Manager JAR may enter the build.'
Assert-True ($eventDockerfile -match '--mount=type=cache,id=everyarrow-maven') 'Maven dependencies should use a BuildKit cache mount.'
Assert-True ($eventDockerfile -match 'cp -a /root/\.m2/repository/\. /opt/everyarrow-maven-repository/') 'The core build must snapshot its resolved Maven repository into the immutable builder layer.'
Assert-True ($eventDockerfile -match '-Dmaven\.repo\.local=/opt/everyarrow-maven-repository -f /src/plugins/security/pom\.xml') 'Plugin builds must resolve internal artifacts from the immutable core repository snapshot.'
Assert-True ($eventDockerfile -notmatch '--mount=type=cache,id=everyarrow-maven,target=/root/\.m2 mvn[^\r\n]+-f /src/plugins/') 'Plugin correctness must not depend on mutable BuildKit Maven cache contents.'

& (Join-Path $PSScriptRoot 'customer-plugin-health-contracts.issue-35.tests.ps1')

$consoleDockerfile = Get-EveryArrowConsoleDockerfile -UiRevision 'ui-sha' -ReleaseVersion '0.6.1'
Assert-True ($consoleDockerfile -match 'COPY --from=console-source') 'Console must be compiled from its source context.'
Assert-True ($consoleDockerfile -match 'npm ci') 'Console compilation must install locked dependencies inside Docker.'
Assert-True ($consoleDockerfile -match 'FROM dependencies AS test') 'Console tests must branch from the cached dependency stage.'
Assert-True ($consoleDockerfile -match 'FROM dependencies AS builder') 'Console production compilation must run independently from tests.'
Assert-True ($consoleDockerfile -match 'COPY --from=test /out/tests-passed') 'Console runtime assembly must require successful tests.'
Assert-True ($consoleDockerfile -match 'COPY --from=verified-builder /out/console\.tar\.gz') 'Console runtime output must move through the verified builder stage.'

$runnerArtifactDockerfile = Get-EveryArrowDittoeRunnerArtifactDockerfile
Assert-True ($runnerArtifactDockerfile -match 'COPY --from=dittoe-runner-source') 'The canonical runner artifact must compile from its committed source context.'
Assert-True ($runnerArtifactDockerfile -notmatch '(?m)^COPY --from=product \. \.$') 'The Runner artifact must not consume the complete private repository context.'
Assert-True ($runnerArtifactDockerfile -match 'COPY --from=product utilities/') 'The Runner artifact must consume Utilities explicitly.'
Assert-True ($runnerArtifactDockerfile -match 'COPY --from=product dittoe-schema/') 'The Runner artifact must consume DITTOE Schema explicitly.'
Assert-True ($runnerArtifactDockerfile -match 'COPY --from=product dittoe-engine/') 'The Runner artifact must consume DITTOE Engine explicitly.'
Assert-True ($runnerArtifactDockerfile -notmatch '-pl dittoe-engine -am') 'Runner tests must not construct the full private-repository reactor.'
Assert-True ($runnerArtifactDockerfile -notmatch 'event-manager') 'The Runner artifact must not build Event Manager.'
Assert-True ($runnerArtifactDockerfile -match 'mvn .*?/src/dittoe-runner/pom\.xml') 'The canonical artifact stage must own runner compilation.'
Assert-True ($runnerArtifactDockerfile -match 'FROM scratch AS artifact') 'The canonical artifact stage must export only its release payload.'
Assert-True ($runnerArtifactDockerfile -match 'cp .*dittoe-runner\.jar /out/dittoe-runner\.jar') 'The canonical artifact stage must export the named runner JAR.'
Assert-True ($runnerArtifactDockerfile -match 'cp -a /root/\.m2/repository/\. /opt/everyarrow-maven-repository/') 'The DITTOE core build must snapshot its resolved Maven repository into the immutable builder layer.'
Assert-True ($runnerArtifactDockerfile -match '-Dmaven\.repo\.local=/opt/everyarrow-maven-repository -f /src/dittoe-runner/pom\.xml') 'The DITTOE runner build must resolve internal artifacts from the immutable core repository snapshot.'

$runnerDockerfile = Get-EveryArrowDittoeRunnerDockerfile -CoreRevision 'core-sha' -InternalsRevision 'internals-sha' -ReleaseVersion '0.6.1'
Assert-True ($runnerDockerfile -notmatch 'mvn|JAVA_BUILDER_IMAGE|dittoe-runner-source|everyarrow-private') 'The DITTOE runtime image must package the canonical artifact without recompiling source.'
Assert-True ($runnerDockerfile -match 'COPY --chown=1000:1000 dittoe-runner\.jar ./dittoe-runner\.jar') 'The DITTOE runtime image must consume the canonical artifact from its build context.'
Assert-True (@([regex]::Matches($runnerDockerfile, 'COPY .*dittoe-runner\.jar\s')).Count -eq 1) 'The DITTOE runner payload must be copied into the runtime image exactly once.'
Assert-True ($runnerDockerfile -notmatch '/out/runner\.jar|\./runner\.jar') 'The runtime image must not contain a separate engine fat JAR.'
Assert-True ($runnerDockerfile -notmatch 'tap-runner\.jar') 'The runtime image must not expose the retired TAP runner JAR name.'
Assert-True ($runnerDockerfile -match 'dittoe-runner\.json') 'The runtime image must use the canonical DITTOE runner configuration name.'
Assert-True ($runnerDockerfile -notmatch 'tap-runner\.json') 'The runtime image must not use the retired TAP runner configuration name.'

$entrypoint = Get-Content -LiteralPath (Join-Path $repoRoot 'scripts\build\ea-docker-local-release.ps1') -Raw
Assert-True ($entrypoint -match '\$Surface\s*=\s*"everyarrow-public"') 'The ordinary release surface must default to everyarrow-public.'
Assert-True ($entrypoint -match '\$RebuildStage') 'The existing entry point must expose targeted stage invalidation.'
Assert-True ($entrypoint -match '\$MaximumImageArchiveBytes') 'The release entry point must expose the archive-size guardrail.'
Assert-True ($entrypoint -match 'Invoke-EveryArrowDockerStagedRelease\.ps1') 'The existing entry point must route to the staged controller.'

$releaseScripts = @(
    Get-Content -LiteralPath (Join-Path $repoRoot 'scripts\build\Invoke-EveryArrowDockerStagedRelease.ps1') -Raw
    Get-Content -LiteralPath (Join-Path $repoRoot 'scripts\build\Invoke-EveryArrowDockerRepackage.ps1') -Raw
) -join "`n"
Assert-True ($releaseScripts -match 'Get-EveryArrowRelativeChildPath') 'The release scripts must use the shared Windows PowerShell-compatible relative-path helper.'
Assert-True ($releaseScripts -notmatch '\[IO\.Path\]::GetRelativePath') 'The release scripts must not require the newer Path.GetRelativePath API unavailable in Windows PowerShell 5.1.'
Assert-True (@([regex]::Matches($releaseScripts, '\[string\]\$ProductRoot')).Count -eq 2) 'Both release layers must accept an explicit canonical product checkout.'
Assert-True ($releaseScripts -notmatch 'EveryArrowUiRoot|EveryArrowPrivateRoot') 'The release layers must not require sibling product repositories.'

$applicationRelease = Get-Content -LiteralPath (Join-Path $repoRoot 'scripts\build\Invoke-EveryArrowDockerApplicationRelease.ps1') -Raw
$imageBuild = Get-Content -LiteralPath (Join-Path $repoRoot 'scripts\build\Invoke-EveryArrowDockerImageBuild.ps1') -Raw
Assert-True ($imageBuild -notmatch '"ea-internals=') 'Event Manager image builds must not transfer the broad internals snapshot after plugin contexts are selected.'
Assert-True ($imageBuild -notmatch '"plugin-contracts=') 'Health contract tests must reuse selected plugin contexts without a broad private context.'
Assert-True ($imageBuild -match 'runnerJars\.Count -ne 1') 'The DITTOE image verification must require exactly one JAR.'
Assert-True ($imageBuild -match "runner\.jar', 'tap-runner\.jar', 'tap-runner\.json") 'The DITTOE image verification must reject retired and duplicate artifacts.'
Assert-True ($imageBuild -match '/workspace/\.tmp/dittoe-runner') 'The DITTOE image verification must require the isolated writable workspace path.'
Assert-True ($imageBuild -match 'runnerConfiguration\.amq\.userName') 'The DITTOE image verification must use the canonical Java AMQ username property.'
Assert-True ($imageBuild -cnotmatch 'runnerConfiguration\.amq\.username') 'The DITTOE image verification must not require a non-existent AMQ username property.'
Assert-True ($imageBuild -match '--validate-runtime') 'The DITTOE image verification must execute the packaged JAR before activation.'
Assert-True ($imageBuild -match "'--network', 'none', '--add-host', 'event-manager:127.0.0.1'") 'Packaged runner validation must resolve its socket host locally without contacting live services.'
Assert-True ($imageBuild -match 'RunnerArtifactDirectory is required') 'Docker packaging must require the canonical runner artifact directory.'
Assert-True ($imageBuild -match 'does not match the canonical runner artifact') 'Docker packaging must compare image bytes with the canonical artifact checksum.'
Assert-True ($applicationRelease -match 'function Restore-ReleaseImageTags') 'Same-version rollback must restore image tags from the prior immutable image IDs.'
Assert-True ($applicationRelease -match 'failed-candidate\.json') 'A failed same-version candidate must not replace the successful release manifest.'

$stagedController = Get-Content -LiteralPath (Join-Path $repoRoot 'scripts\build\Invoke-EveryArrowDockerStagedRelease.ps1') -Raw
Assert-True ($stagedController -match 'Import-Module.*EveryArrowDockerSourceBuild\.psm1') 'The staged controller must import the module that exports its source-build path helper.'
Assert-True ($stagedController -match "Artifact:dittoe-runner") 'The staged controller must build the canonical DITTOE Runner artifact explicitly.'
Assert-True ($stagedController -match "Validate:dittoe-runner") 'The staged controller must validate the canonical DITTOE Runner artifact before packaging.'
Assert-True ($stagedController -match 'MaximumImageArchiveBytes') 'The staged archive fingerprint and process must include the configured size limit.'
Assert-True ($stagedController -match 'size-report\.json') 'An archive must not resume without its machine-readable size report.'
Assert-True ($stagedController -match '\$previousErrorActionPreference') 'The stage runner must preserve its terminating-error preference while capturing native stderr.'
Assert-True ($stagedController -match '\$exitCode\s*=\s*\$LASTEXITCODE') 'Stage success must be determined from the child process exit code.'
Assert-True ($stagedController -match 'function Test-NativeCommand') 'Expected native command misses must be represented as boolean probes.'
Assert-True ($stagedController -notmatch '&\s+\$DockerPath\s+image\s+inspect') 'Docker image existence checks must not bypass the non-terminating native probe.'
Assert-True ($stagedController -match '"-EveryArrowPrivateRoot", \$EveryArrowPrivateRoot') 'The staged controller must pass the selected private checkout to source packaging.'
Assert-True ($stagedController -match '"-EveryArrowUiRoot", \$EveryArrowUiRoot') 'The staged controller must pass the selected UI checkout to source packaging.'

$runnerArtifactBuilder = Get-Content -LiteralPath (Join-Path $repoRoot 'scripts\build\Build-EveryArrowDittoeRunnerArtifact.ps1') -Raw
Assert-True ($runnerArtifactBuilder -match '\$previousErrorActionPreference') 'The runner artifact builder must preserve terminating-error behavior around Docker.'
Assert-True ($runnerArtifactBuilder -match '\$ErrorActionPreference\s*=\s*''Continue''') 'BuildKit progress on stderr must not terminate Windows PowerShell 5.1.'
Assert-True ($runnerArtifactBuilder -match '\$dockerExitCode\s*=\s*\$LASTEXITCODE') 'Runner artifact success must be determined by Docker exit code.'

$relativeChild = Get-EveryArrowRelativeChildPath -ParentPath 'C:\source\repo' -ChildPath 'C:\source\repo\plugins\perch'
Assert-True ($relativeChild -eq 'plugins/perch') 'The relative-path helper must return a normalized Docker/Git path.'

$repackage = Get-Content -LiteralPath (Join-Path $repoRoot 'scripts\build\Invoke-EveryArrowDockerRepackage.ps1') -Raw
Assert-True ($repackage -match 'committed-source-snapshots') 'The source plan must identify committed snapshots.'
Assert-True ($repackage -match 'Release source contains uncommitted changes') 'Dirty release inputs must stop rather than silently package old HEAD.'
Assert-True ($repackage -match 'Set-EveryArrowDittoeRunnerDockerConfiguration') 'Installer staging must migrate the runner Docker contract before image build.'
Assert-True ($repackage -notmatch 'npm\s+ci|clean\s+install') 'Host package staging must not compile Maven or npm artifacts.'

$application = Get-Content -LiteralPath (Join-Path $repoRoot 'scripts\build\Invoke-EveryArrowDockerApplicationRelease.ps1') -Raw
$operations = Get-Content -LiteralPath (Join-Path $repoRoot 'scripts\build\lib\EveryArrowBuildOperations.psm1') -Raw
Assert-True ($stagedController -match 'Invoke-EveryArrowDockerImageBuild\.ps1') 'Image stages must use their dedicated command.'
Assert-True ($application -notmatch 'BuildOnly|SkipImageBuild|docker:build-release') 'Activation must not contain an image-build path.'
Assert-True ($application -notmatch 'docker:remove-failed-image') 'A later-stage failure must not delete valid versioned images.'
Assert-True ($application -match 'failed-compose\.log') 'Candidate failure must preserve Compose diagnostics.'
Assert-True ($operations -match '\$previousErrorActionPreference') 'The shared Docker command runner must capture BuildKit stderr without treating progress as a terminating error.'
Assert-True ($imageBuild -match '"\$contextName=\$\(\[string\]\$plugin\.snapshotPath\)') 'The Event Manager build must supply the selected committed plugin snapshots.'

$export = Get-Content -LiteralPath (Join-Path $repoRoot 'scripts\build\docker\Export-EveryArrowDockerRelease.ps1') -Raw
Assert-True ($export -match 'Assert-EveryArrowDittoeRunnerArtifact') 'The release archive must validate the canonical runner artifact before copying it.'
Assert-True ($export -match 'Join-Path \$temporary ''dittoe-runner''') 'The release archive must retain the canonical runner artifact directory.'
Assert-True ($export -match 'Get-ChildItem -LiteralPath \$fileSystemTemporary -File -Recurse') 'Portable archive checksums must cover nested runner artifact files through the long-path filesystem root.'

Write-Host 'Docker source-build and release-stage tests passed.'
