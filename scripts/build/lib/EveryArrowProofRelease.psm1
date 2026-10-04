# Build subsystem module; canonical location is scripts/build/lib.
Set-StrictMode -Version Latest
Import-Module (Join-Path $PSScriptRoot 'EveryArrowBuildOperations.psm1') -Force

function Write-EveryArrowJsonFile {
    param(
        [Parameter(Mandatory)]$Value,
        [Parameter(Mandatory)][string]$Path
    )

    return Write-EveryArrowBuildJsonFile -Value $Value -Path $Path -Depth 20
}

function Get-EveryArrowProofReleaseChecksumPath {
    param([Parameter(Mandatory)][string]$ProofReleasePath)

    $path = [IO.Path]::GetFullPath($ProofReleasePath)
    return "$path.sha256"
}

function Publish-EveryArrowProofReleaseDocument {
    param(
        [Parameter(Mandatory)]$Document,
        [Parameter(Mandatory)][string]$ProofReleasePath
    )

    $path = Write-EveryArrowJsonFile -Value $Document -Path $ProofReleasePath
    $checksumPath = Get-EveryArrowProofReleaseChecksumPath -ProofReleasePath $path
    $sha256 = (Get-FileHash -LiteralPath $path -Algorithm SHA256).Hash.ToLowerInvariant()
    [IO.File]::WriteAllText(
        $checksumPath,
        "$sha256  $([IO.Path]::GetFileName($path))`n",
        [Text.UTF8Encoding]::new($false))
    return [pscustomobject]@{
        path = $path
        checksumPath = $checksumPath
        sha256 = $sha256
        document = $Document
    }
}

function Assert-EveryArrowProofReleaseDocument {
    param([Parameter(Mandatory)][string]$ProofReleasePath)

    $path = (Resolve-Path -LiteralPath $ProofReleasePath -ErrorAction Stop).Path
    $checksumPath = Get-EveryArrowProofReleaseChecksumPath -ProofReleasePath $path
    if (!(Test-Path -LiteralPath $checksumPath -PathType Leaf)) {
        throw "Proof-release checksum is missing: $checksumPath"
    }
    $checksumText = (Get-Content -LiteralPath $checksumPath -Raw).Trim()
    $escapedName = [regex]::Escape([IO.Path]::GetFileName($path))
    if ($checksumText -notmatch "^(?<sha>[0-9a-fA-F]{64})\s+\*?$escapedName$") {
        throw 'Proof-release checksum has an invalid format.'
    }
    $actualSha = (Get-FileHash -LiteralPath $path -Algorithm SHA256).Hash.ToLowerInvariant()
    if ($actualSha -ne $Matches['sha'].ToLowerInvariant()) {
        throw 'Proof-release manifest checksum does not match.'
    }
    try {
        $document = Get-Content -LiteralPath $path -Raw | ConvertFrom-Json
    } catch {
        throw "Proof-release manifest is invalid JSON: $($_.Exception.Message)"
    }
    if ([int]$document.schemaVersion -ne 1 -or [string]$document.status -ne 'READY_FOR_MATRIX') {
        throw 'Proof-release manifest is not ready for the matrix.'
    }
    if ([string]$document.release.version -notmatch '^\d+\.\d+\.\d+$' -or
        [string]::IsNullOrWhiteSpace([string]$document.release.id) -or
        [string]$document.release.runnerTarget -notin @('DOCKER', 'EC2')) {
        throw 'Proof-release identity is incomplete.'
    }
    if ([string]$document.runnerArtifact.sha256 -notmatch '^[0-9a-f]{64}$') {
        throw 'Proof-release runner identity is invalid.'
    }
    if ([string]$document.runnerAmi.artifactSha256 -ne [string]$document.runnerArtifact.sha256 -or
        [string]$document.runnerAmi.amiId -notmatch '^ami-[0-9a-f]+$' -or
        [string]::IsNullOrWhiteSpace([string]$document.runnerAmi.region)) {
        throw 'Proof-release AMI is not bound to the canonical runner artifact.'
    }
    $expectedImageCount = if ([string]$document.release.runnerTarget -eq 'DOCKER') { 3 } else { 2 }
    if (@($document.images).Count -ne $expectedImageCount) {
        throw "Proof-release manifest identifies the wrong Docker image count for runner target $([string]$document.release.runnerTarget)."
    }
    $imageServices = @{}
    foreach ($image in @($document.images)) {
        if ([string]::IsNullOrWhiteSpace([string]$image.service) -or
            [string]::IsNullOrWhiteSpace([string]$image.tag) -or
            [string]$image.id -notmatch '^sha256:[0-9a-f]{64}$') {
            throw 'Proof-release Docker image identity is incomplete.'
        }
        $service = ([string]$image.service).ToLowerInvariant()
        if ($imageServices.ContainsKey($service)) { throw "Proof-release image service is duplicated: $service" }
        $imageServices[$service] = $true
    }
    foreach ($requiredService in @('event-manager', 'console-ui')) {
        if (!$imageServices.ContainsKey($requiredService)) {
            throw "Proof-release manifest is missing the required $requiredService image."
        }
    }
    $hasDockerRunner = $imageServices.ContainsKey('dittoe-runner')
    if ($hasDockerRunner -ne ([string]$document.release.runnerTarget -eq 'DOCKER')) {
        throw 'Proof-release Docker runner image does not match the selected runner target.'
    }
    if (@($document.repositories).Count -lt 3) {
        throw 'Proof-release source repository identity is incomplete.'
    }
    foreach ($repository in @($document.repositories)) {
        if ([string]::IsNullOrWhiteSpace([string]$repository.name) -or
            [string]$repository.sha -notmatch '^[0-9a-f]{40}$' -or [int]$repository.dirty -ne 0) {
            throw 'Proof-release source repositories must identify clean Git commits.'
        }
    }
    return [pscustomobject]@{
        path = $path
        checksumPath = $checksumPath
        sha256 = $actualSha
        document = $document
    }
}

function Resolve-EveryArrowArchiveChild {
    param(
        [Parameter(Mandatory)][string]$ArchiveDirectory,
        [Parameter(Mandatory)][string]$RelativePath
    )

    return Resolve-EveryArrowSafeChildPath -Root $ArchiveDirectory -RelativePath $RelativePath
}

function Assert-EveryArrowProofReleaseArchive {
    param(
        [Parameter(Mandatory)]$ProofRelease,
        [Parameter(Mandatory)][string]$ArchiveDirectory,
        [Parameter(Mandatory)][scriptblock]$RunnerArtifactValidator
    )

    $archive = (Resolve-Path -LiteralPath $ArchiveDirectory -ErrorAction Stop).Path
    $checksumsPath = Join-Path $archive 'checksums.sha256'
    foreach ($required in @('checksums.sha256', 'bundle.json', 'release.json')) {
        if (!(Test-Path -LiteralPath (Join-Path $archive $required) -PathType Leaf)) {
            throw "Release archive is missing $required."
        }
    }
    $checksummedPaths = @{}
    foreach ($line in Get-Content -LiteralPath $checksumsPath) {
        if ($line -notmatch '^([0-9a-f]{64})  (.+)$') {
            throw "Invalid release archive checksum entry: $line"
        }
        $relativePath = $Matches[2].Replace('\', '/')
        if ($checksummedPaths.ContainsKey($relativePath)) { throw "Duplicate release archive checksum entry: $relativePath" }
        $checksummedPaths[$relativePath] = $true
        $candidate = Resolve-EveryArrowArchiveChild -ArchiveDirectory $archive -RelativePath $relativePath
        if (!(Test-Path -LiteralPath $candidate -PathType Leaf)) {
            throw "Checksummed release file is missing: $($Matches[2])"
        }
        $actual = (Get-FileHash -LiteralPath $candidate -Algorithm SHA256).Hash.ToLowerInvariant()
        if ($actual -ne $Matches[1]) { throw "Release archive checksum mismatch: $($Matches[2])" }
    }
    $unchecksummed = @(Get-ChildItem -LiteralPath $archive -File -Recurse | Where-Object {
        $_.FullName -ne $checksumsPath -and
        !$checksummedPaths.ContainsKey([IO.Path]::GetRelativePath($archive, $_.FullName).Replace('\', '/'))
    })
    if ($unchecksummed.Count -gt 0) {
        throw "Release archive contains unchecksummed files: $(@($unchecksummed.Name) -join ', ')"
    }

    $releasePath = Join-Path $archive 'release.json'
    $bundlePath = Join-Path $archive 'bundle.json'
    $release = Get-Content -LiteralPath $releasePath -Raw | ConvertFrom-Json
    $bundle = Get-Content -LiteralPath $bundlePath -Raw | ConvertFrom-Json
    $expected = $ProofRelease.document
    if ([string]$release.status -ne 'SUCCESS' -or
        [string]$release.releaseVersion -ne [string]$expected.release.version -or
        [string]$release.releaseId -ne [string]$expected.release.id -or
        [string]$release.runnerTarget -ne [string]$expected.release.runnerTarget -or
        [string]$bundle.runnerTarget -ne [string]$expected.release.runnerTarget -or
        [string]$bundle.releaseVersion -ne [string]$expected.release.version) {
        throw 'Release archive identity does not match the proof release.'
    }
    $releaseManifestSha256 = (Get-FileHash -LiteralPath $releasePath -Algorithm SHA256).Hash.ToLowerInvariant()
    $bundleManifestSha256 = (Get-FileHash -LiteralPath $bundlePath -Algorithm SHA256).Hash.ToLowerInvariant()
    if ([string]$expected.archive.releaseManifestSha256 -ne $releaseManifestSha256 -or
        [string]$expected.archive.bundleManifestSha256 -ne $bundleManifestSha256) {
        throw 'Release archive manifests differ from the proof-release identity.'
    }
    $runnerDirectory = Join-Path $archive 'dittoe-runner'
    $runner = & $RunnerArtifactValidator $runnerDirectory ([string]$expected.release.version)
    if ([string]$runner.sha256 -ne [string]$expected.runnerArtifact.sha256 -or
        [string]$release.runnerArtifact.sha256 -ne [string]$runner.sha256 -or
        [string]$bundle.runnerArtifact.sha256 -ne [string]$runner.sha256) {
        throw 'Release archive runner identity does not match the proof release.'
    }
    if (@($release.images).Count -ne @($expected.images).Count) {
        throw 'Release archive Docker image count differs from the proof release.'
    }
    foreach ($expectedImage in @($expected.images)) {
        $releaseImage = @($release.images | Where-Object { [string]$_.service -eq [string]$expectedImage.service })
        if ($releaseImage.Count -ne 1 -or
            [string]$releaseImage[0].tag -ne [string]$expectedImage.tag -or
            [string]$releaseImage[0].id -ne [string]$expectedImage.id) {
            throw "Release archive image identity differs for $([string]$expectedImage.service)."
        }
    }
    return [pscustomobject]@{
        directory = $archive
        release = $release
        bundle = $bundle
        runner = $runner
        releaseManifestSha256 = $releaseManifestSha256
        bundleManifestSha256 = $bundleManifestSha256
    }
}

function Get-EveryArrowProofMatrixProfileRoot {
    param([string]$ProfileRoot = '')

    if (![string]::IsNullOrWhiteSpace($ProfileRoot)) {
        return [IO.Path]::GetFullPath($ProfileRoot)
    }
    $applicationData = [Environment]::GetFolderPath('LocalApplicationData')
    if ([string]::IsNullOrWhiteSpace($applicationData)) {
        $applicationData = [Environment]::GetFolderPath('ApplicationData')
    }
    if ([string]::IsNullOrWhiteSpace($applicationData)) {
        throw 'A proof-matrix profile root must be supplied on this host.'
    }
    return Join-Path $applicationData 'EveryArrow\proof-matrix\profiles'
}

function Resolve-EveryArrowProofMatrixProfile {
    param(
        [Parameter(Mandatory)][ValidatePattern('^[a-z][a-z0-9-]{1,39}$')][string]$Name,
        [string]$ProfileRoot = ''
    )

    $root = Get-EveryArrowProofMatrixProfileRoot -ProfileRoot $ProfileRoot
    $path = Join-Path $root "$Name.json"
    if (!(Test-Path -LiteralPath $path -PathType Leaf)) {
        throw "Proof-matrix profile '$Name' was not found at $path."
    }
    try { $profile = Get-Content -LiteralPath $path -Raw | ConvertFrom-Json }
    catch { throw "Proof-matrix profile '$Name' is invalid JSON: $($_.Exception.Message)" }
    if ([int]$profile.schemaVersion -ne 1 -or [string]$profile.name -ne $Name -or
        [string]$profile.controlPlane -notin @('LAPTOP_DOCKER', 'EC2_DOCKER_HOST')) {
        throw "Proof-matrix profile '$Name' has an invalid identity or control plane."
    }
    foreach ($property in @('installRoot', 'archiveDirectory', 'evidenceRoot')) {
        if ([string]::IsNullOrWhiteSpace([string]$profile.$property)) {
            throw "Proof-matrix profile '$Name' is missing $property."
        }
        $profile.$property = [IO.Path]::GetFullPath([string]$profile.$property)
    }
    foreach ($property in @('consoleUrl', 'eventManagerUrl', 'keycloakUrl')) {
        $value = [string]$profile.endpoints.$property
        if ([string]::IsNullOrWhiteSpace($value)) { continue }
        $uri = $null
        if (![Uri]::TryCreate($value, [UriKind]::Absolute, [ref]$uri) -or
            $uri.Scheme -notin @('http', 'https') -or !$uri.UserInfo.Equals('') -or
            !$uri.Query.Equals('') -or !$uri.Fragment.Equals('')) {
            throw "Proof-matrix profile '$Name' contains an unsafe $property."
        }
    }
    return [pscustomobject]@{ path = (Resolve-Path -LiteralPath $path).Path; document = $profile }
}

Export-ModuleMember -Function @(
    'Assert-EveryArrowProofReleaseArchive',
    'Assert-EveryArrowProofReleaseDocument',
    'Get-EveryArrowProofReleaseChecksumPath',
    'Get-EveryArrowProofMatrixProfileRoot',
    'Publish-EveryArrowProofReleaseDocument',
    'Resolve-EveryArrowProofMatrixProfile',
    'Resolve-EveryArrowArchiveChild',
    'Write-EveryArrowJsonFile'
)
