[CmdletBinding()]
param(
    [Parameter(Mandatory)][string]$SourceProvenancePath,
    [Parameter(Mandatory)][string]$ReleaseVersion,
    [Parameter(Mandatory)][string]$OutputDirectory,
    [Parameter(Mandatory)][string]$ResultPath,
    [string]$DockerPath = ''
)

$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest

$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot '..\..')).Path
Import-Module (Join-Path $PSScriptRoot 'lib\EveryArrowDockerSourceBuild.psm1') -Force
Import-Module (Join-Path $PSScriptRoot 'lib\EveryArrowDittoeRunnerArtifact.psm1') -Force

if ([string]::IsNullOrWhiteSpace($DockerPath)) {
    $DockerPath = (Get-Command docker.exe -ErrorAction Stop).Source
}
$sourcePath = (Resolve-Path -LiteralPath $SourceProvenancePath -ErrorAction Stop).Path
$sourceManifest = Get-Content -LiteralPath $sourcePath -Raw | ConvertFrom-Json
if ([int]$sourceManifest.sourceBuild.schemaVersion -ne 2) { throw 'Regenerate the source plan from the canonical everyarrow checkout; this build requires single-repository inputs.' }
if ($null -eq $sourceManifest.PSObject.Properties['sourceBuild'] -or
    [string]$sourceManifest.sourceBuild.owner -ne 'docker-buildkit') {
    throw 'The canonical runner artifact requires a Docker BuildKit committed-source manifest.'
}

$repositories = @{}
foreach ($repository in @($sourceManifest.repositories)) {
    $repositories[[string]$repository.name] = $repository
}
$trustProfile = Get-EveryArrowBuildTrustProfile -SourceBuild $sourceManifest.sourceBuild

foreach ($required in @('everyarrow')) {
    if (!$repositories.ContainsKey($required) -or [string]::IsNullOrWhiteSpace([string]$repositories[$required].sha)) {
        throw "Source manifest is missing committed provenance for '$required'."
    }
}

$output = [IO.Path]::GetFullPath($OutputDirectory)
$result = [IO.Path]::GetFullPath($ResultPath)
$buildRoot = Join-Path $repoRoot 'target\dittoe-runner-artifact-build'
$context = Join-Path $buildRoot ($ReleaseVersion.Replace('.', '-'))
if ($trustProfile -eq 'Development') { $context += '-development' }
$temporaryOutput = "$output.$PID.tmp"

foreach ($path in @($context, $temporaryOutput)) {
    $fileSystemPath = ConvertTo-EveryArrowRunnerFileSystemPath -Path $path
    if (Test-Path -LiteralPath $fileSystemPath) { Remove-Item -LiteralPath $fileSystemPath -Recurse -Force }
    New-Item -ItemType Directory -Path $path -Force | Out-Null
}

try {
    $dockerfile = Join-Path $context 'Dockerfile'
    [IO.File]::WriteAllText(
        $dockerfile,
        (Get-EveryArrowDittoeRunnerArtifactDockerfile),
        [Text.UTF8Encoding]::new($false)
    )
    $runTests = if ([bool]$sourceManifest.sourceBuild.runTests) { 'true' } else { 'false' }
    $arguments = @(
        'build', '--progress=plain',
        '--build-arg', "RUN_TESTS=$runTests",
        '--build-context', "product=$([string]$sourceManifest.sourceBuild.snapshots.product)",
        '--build-context', "dittoe-runner-source=$([string]$sourceManifest.sourceBuild.snapshots.dittoeRunner)",
        '--output', "type=local,dest=$temporaryOutput",
        '--file', $dockerfile,
        $context
    )
    $previousErrorActionPreference = $ErrorActionPreference
    $dockerExitCode = 1
    try {
        # Docker BuildKit writes ordinary progress to stderr. Windows PowerShell
        # 5.1 otherwise converts that stream into a terminating error before its
        # successful native exit code can be evaluated.
        $ErrorActionPreference = 'Continue'
        & $DockerPath @arguments 2>&1 | ForEach-Object { Write-Host ([string]$_) }
        $dockerExitCode = $LASTEXITCODE
    } finally {
        $ErrorActionPreference = $previousErrorActionPreference
    }
    if ($dockerExitCode -ne 0) { throw "DITTOE Runner artifact build failed with exit code $dockerExitCode." }

    $artifactPath = Join-Path $temporaryOutput 'dittoe-runner.jar'
    $manifest = New-EveryArrowDittoeRunnerArtifactManifest `
        -ArtifactPath $artifactPath `
        -ReleaseVersion $ReleaseVersion `
        -SourceManifest $sourceManifest
    $checksum = [string]$manifest.artifact.sha256
    [IO.File]::WriteAllText(
        (Join-Path $temporaryOutput 'dittoe-runner.jar.sha256'),
        "$checksum  dittoe-runner.jar`n",
        [Text.UTF8Encoding]::new($false)
    )
    [IO.File]::WriteAllText(
        (Join-Path $temporaryOutput 'dittoe-runner.manifest.json'),
        "$(($manifest | ConvertTo-Json -Depth 20))`n",
        [Text.UTF8Encoding]::new($false)
    )
    [IO.File]::WriteAllText(
        (Join-Path $temporaryOutput 'dittoe-runner.package.sha256'),
        (Get-EveryArrowRunnerPackageChecksums -Files @($manifest.package.files)),
        [Text.UTF8Encoding]::new($false)
    )
    $verified = Assert-EveryArrowDittoeRunnerArtifact -Directory $temporaryOutput -ReleaseVersion $ReleaseVersion
    $verified = New-EveryArrowRunnerReleaseArchive -Directory $temporaryOutput

    $outputFileSystemPath = ConvertTo-EveryArrowRunnerFileSystemPath -Path $output
    if (Test-Path -LiteralPath $outputFileSystemPath) { Remove-Item -LiteralPath $outputFileSystemPath -Recurse -Force }
    New-Item -ItemType Directory -Path (Split-Path -Parent $output) -Force | Out-Null
    [IO.Directory]::Move((ConvertTo-EveryArrowRunnerFileSystemPath -Path $temporaryOutput), $outputFileSystemPath)

    $resultDocument = [ordered]@{
        schemaVersion = 1
        issue = 92
        status = 'SUCCESS'
        operation = 'BUILD_DITTOE_RUNNER_ARTIFACT'
        releaseVersion = $ReleaseVersion
        artifactDirectory = $output
        artifactPath = Join-Path $output 'dittoe-runner.jar'
        manifestPath = Join-Path $output 'dittoe-runner.manifest.json'
        checksumPath = Join-Path $output 'dittoe-runner.jar.sha256'
        packageChecksumPath = Join-Path $output 'dittoe-runner.package.sha256'
        sha256 = $verified.sha256
        packageSha256 = $verified.packageSha256
        packageFileCount = $verified.packageFiles.Count
        packageArchivePath = Join-Path $output 'dittoe-runner.package.tar.gz'
        packageArchiveChecksumPath = Join-Path $output 'dittoe-runner.package.tar.gz.sha256'
        packageArchiveSha256 = $verified.packageArchiveSha256
        sizeBytes = $verified.sizeBytes
    }
    New-Item -ItemType Directory -Path (Split-Path -Parent $result) -Force | Out-Null
    [IO.File]::WriteAllText($result, "$(($resultDocument | ConvertTo-Json -Depth 20))`n", [Text.UTF8Encoding]::new($false))
    Write-Host "[summary] canonical DITTOE Runner artifact ${ReleaseVersion}: $($verified.sha256)"
} catch {
    # Preserve exported files for diagnosis and never mask packaging failures
    # with a second exception from recursive cleanup.
    Write-Warning "Runner packaging failed; retained output for diagnosis: $temporaryOutput"
    throw
}
