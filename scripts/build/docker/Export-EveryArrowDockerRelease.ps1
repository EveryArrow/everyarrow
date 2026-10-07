# Build subsystem portable release exporter.
[CmdletBinding()]
param(
    [Parameter(Mandatory)][string]$ReleaseManifestPath,
    [Parameter(Mandatory)][string]$ArchiveRoot,
    [string]$DockerPath = "",
    [int64]$MaximumImageArchiveBytes = 1200000000,
    [switch]$ReplaceExisting,
    [switch]$DevelopmentArchive
)

$ErrorActionPreference = "Stop"
Set-StrictMode -Version Latest
Import-Module (Join-Path $PSScriptRoot '..\lib\EveryArrowDockerSize.psm1') -Force
Import-Module (Join-Path $PSScriptRoot '..\lib\EveryArrowDittoeRunnerArtifact.psm1') -Force
Import-Module (Join-Path $PSScriptRoot '..\lib\EveryArrowDockerSourceBuild.psm1') -Force
if ([string]::IsNullOrWhiteSpace($DockerPath)) { $DockerPath = (Get-Command docker.exe -ErrorAction Stop).Source }
if ($MaximumImageArchiveBytes -lt 1) { throw 'MaximumImageArchiveBytes must be positive.' }

function Get-DockerImageSizeEvidence {
    param([Parameter(Mandatory)][string]$Tag)

    $inspectOutput = @(& $DockerPath image inspect $Tag)
    if ($LASTEXITCODE -ne 0) { throw "Docker image inspection failed for $Tag with exit code $LASTEXITCODE." }
    $inspected = @(($inspectOutput -join "`n") | ConvertFrom-Json)
    if ($inspected.Count -ne 1) { throw "Docker image inspection returned $($inspected.Count) records for $Tag." }

    $historyOutput = @(& $DockerPath image history --no-trunc --format '{{json .}}' $Tag)
    if ($LASTEXITCODE -ne 0) { throw "Docker image history failed for $Tag with exit code $LASTEXITCODE." }
    $layers = @($historyOutput | Where-Object { ![string]::IsNullOrWhiteSpace([string]$_) } | ForEach-Object {
        $entry = ([string]$_) | ConvertFrom-Json
        [ordered]@{
            id = [string]$entry.ID
            createdAt = [string]$entry.CreatedAt
            createdBy = [string]$entry.CreatedBy
            size = [string]$entry.Size
            sizeBytes = ConvertFrom-DockerSizeText -Value ([string]$entry.Size)
            comment = [string]$entry.Comment
        }
    })
    return [pscustomobject][ordered]@{
        tag = $Tag
        id = [string]$inspected[0].Id
        logicalSizeBytes = [int64]$inspected[0].Size
        layers = $layers
    }
}

$manifestPath = (Resolve-Path -LiteralPath $ReleaseManifestPath -ErrorAction Stop).Path
$release = Get-Content -LiteralPath $manifestPath -Raw | ConvertFrom-Json
if ($DevelopmentArchive) {
    if ([string]$release.status -ne 'BUILT' -or [string]$release.trustProfile -ne 'Development' -or
        [string]$release.archiveKey -notmatch '^[0-9a-f]{64}$') {
        throw 'Development archive requires a completed development build and its fingerprint.'
    }
} elseif ([string]$release.status -ne "SUCCESS") {
    throw "Only a successful release can be archived: $manifestPath"
}
$version = [string]$release.releaseVersion
if ($version -notmatch '^\d+\.\d+\.\d+$') { throw "Invalid release version: $version" }
$imageTags = @($release.images | ForEach-Object { [string]$_.tag } | Where-Object { $_ })
if ($imageTags.Count -eq 0) { throw "Release $version does not identify any Docker images." }
if ($DevelopmentArchive -and @($release.images | Where-Object {
        [string]$_.tag -notmatch '^[A-Za-z0-9][A-Za-z0-9._:/-]*-development$' -or [string]$_.id -notmatch '^sha256:[0-9a-f]{64}$'
    }).Count) { throw 'Development archive requires development image tags and immutable identities.' }

$root = [IO.Path]::GetFullPath($ArchiveRoot)
if ($DevelopmentArchive) { $root = Join-Path $root "development\$version" }
New-Item -ItemType Directory -Force -Path $root | Out-Null
$archiveName = if ($DevelopmentArchive) { [string]$release.archiveKey } else { $version }
$destination = Join-Path $root $archiveName
if ((Test-Path -LiteralPath $destination) -and !$ReplaceExisting) { throw "Release archive already exists: $destination" }
$temporary = Join-Path $root ".$archiveName-$PID.tmp"
$previous = Join-Path $root ".$archiveName-$PID.previous"
New-Item -ItemType Directory -Path $temporary | Out-Null

try {
    if ($null -eq $release.PSObject.Properties['runnerArtifact'] -or
        [string]::IsNullOrWhiteSpace([string]$release.runnerArtifact.artifactPath)) {
        throw 'Release manifest does not identify its canonical DITTOE Runner artifact.'
    }
    $runnerArtifact = Assert-EveryArrowDittoeRunnerArtifact `
        -ForDistribution:(!$DevelopmentArchive) `
        -Directory (Split-Path -Parent ([string]$release.runnerArtifact.artifactPath)) `
        -ReleaseVersion $version
    if ($DevelopmentArchive -and ([string]$runnerArtifact.manifest.build.trustProfile -ne 'Development' -or
        [string]::IsNullOrWhiteSpace($runnerArtifact.packageArchivePath))) {
        throw 'Development archive requires a verified development Runner package archive.'
    }
    $imagesPath = Join-Path $temporary "everyarrow-images.tar"
    & $DockerPath image save --output $imagesPath @imageTags
    if ($LASTEXITCODE -ne 0) { throw "Docker image export failed with exit code $LASTEXITCODE." }
    $imagesFile = Get-Item -LiteralPath $imagesPath
    $sizeReportPath = Join-Path $temporary 'size-report.json'
    $sizeReport = New-EveryArrowDockerReleaseSizeReport `
        -ReleaseVersion $version `
        -ImageArchiveBytes $imagesFile.Length `
        -MaximumImageArchiveBytes $MaximumImageArchiveBytes `
        -Images @($imageTags | ForEach-Object { Get-DockerImageSizeEvidence -Tag $_ })
    [IO.File]::WriteAllText($sizeReportPath, "$($sizeReport | ConvertTo-Json -Depth 20)`n", [Text.UTF8Encoding]::new($false))
    Assert-EveryArrowDockerReleaseSize -Report $sizeReport | Out-Null
    if ($DevelopmentArchive) {
        foreach ($expected in $release.images) {
            $actual = @($sizeReport.images | Where-Object { $_.tag -eq $expected.tag })
            if ($actual.Count -ne 1 -or [string]$actual[0].id -ne [string]$expected.id) {
                throw "Development image changed before archival completed: $($expected.tag)"
            }
        }
        Copy-Item -LiteralPath $manifestPath -Destination (Join-Path $temporary 'build.json')
        Copy-Item -LiteralPath $runnerArtifact.packageArchivePath -Destination (Join-Path $temporary 'dittoe-runner.package.tar.gz')
        if ((Get-EveryArrowSha256 -Path (Join-Path $temporary 'dittoe-runner.package.tar.gz')) -ne $runnerArtifact.packageArchiveSha256) {
            throw 'Archived development Runner package does not match its verified digest.'
        }
        [IO.File]::WriteAllText((Join-Path $temporary 'README.txt'),
            "Development build archive. Not a production release or activation approval.`nVerify checksums.sha256 before loading everyarrow-images.tar with docker image load.`nImages retain development tags. No live volumes or host configuration files are copied.`n",
            [Text.UTF8Encoding]::new($false))
        $bundle = [ordered]@{
            schemaVersion = 1; kind = 'development-build'; status = 'BUILT'; trustProfile = 'Development'
            releaseVersion = $version; archiveKey = [string]$release.archiveKey
            archivedAt = (Get-Date).ToUniversalTime().ToString('o')
            imageArchive = $imagesFile.Name; imageArchiveBytes = $imagesFile.Length
            images = @($release.images); repositories = @($release.repositories)
            runnerPackage = 'dittoe-runner.package.tar.gz'; runnerPackageSha256 = $runnerArtifact.packageArchiveSha256
            sizeReport = 'size-report.json'; buildManifest = 'build.json'
        }
    } else {
        Copy-Item -LiteralPath $manifestPath -Destination (Join-Path $temporary "release.json")
        Copy-Item -LiteralPath ([string]$release.composeOverridePath) -Destination (Join-Path $temporary "compose.release.yml")
        $runnerArtifactArchive = Join-Path $temporary 'dittoe-runner'
        New-Item -ItemType Directory -Path $runnerArtifactArchive | Out-Null
        foreach ($file in $runnerArtifact.packageFiles) {
            $payloadDestination = ConvertTo-EveryArrowRunnerFileSystemPath -Path (Join-Path $runnerArtifactArchive ([string]$file.path))
            New-Item -ItemType Directory -Path (Split-Path -Parent $payloadDestination) -Force | Out-Null
            Copy-Item -LiteralPath (ConvertTo-EveryArrowRunnerFileSystemPath -Path (Join-Path $runnerArtifact.directory ([string]$file.path))) -Destination $payloadDestination -Force
        }
        foreach ($control in @($runnerArtifact.manifestPath, $runnerArtifact.checksumPath, $runnerArtifact.packageChecksumPath)) {
            Copy-Item -LiteralPath $control -Destination $runnerArtifactArchive -Force
        }
        $null = Assert-EveryArrowDittoeRunnerArtifact -Directory $runnerArtifactArchive -ReleaseVersion $version
        $operationsRoot = Join-Path $temporary 'operations'
        $operationsLibRoot = Join-Path $operationsRoot 'lib'
        $operationsTestRoot = Join-Path $operationsRoot 'test'
        New-Item -ItemType Directory -Path $operationsLibRoot -Force | Out-Null
        New-Item -ItemType Directory -Path $operationsTestRoot -Force | Out-Null
        foreach ($scriptName in @('Install-EveryArrowDockerRelease.ps1', 'Invoke-EveryArrowDockerReleaseLifecycle.ps1')) {
            Copy-Item -LiteralPath (Join-Path (Split-Path -Parent $PSScriptRoot) $scriptName) -Destination $operationsRoot
        }
        foreach ($moduleName in @(
            'EveryArrowBuildOperations.psm1',
            'EveryArrowDittoeRunnerArtifact.psm1',
            'EveryArrowDockerAdventureWorks.psm1',
            'EveryArrowDockerDemoTarget.psm1',
            'EveryArrowDockerReadiness.psm1',
            'EveryArrowDockerRelease.psm1',
            'EveryArrowDockerRepackage.psm1'
        )) {
            Copy-Item -LiteralPath (Join-Path (Split-Path -Parent $PSScriptRoot) "lib\$moduleName") -Destination $operationsLibRoot
        }
        Copy-Item -LiteralPath (Join-Path (Split-Path -Parent $PSScriptRoot) 'test\Test-EveryArrowDockerReadiness.ps1') -Destination $operationsTestRoot

        $restore = @'
[CmdletBinding()]
param([string]$DockerPath = "")
$ErrorActionPreference = "Stop"
if ([string]::IsNullOrWhiteSpace($DockerPath)) { $DockerPath = (Get-Command docker.exe -ErrorAction Stop).Source }
foreach ($line in Get-Content -LiteralPath (Join-Path $PSScriptRoot "checksums.sha256")) {
    if ($line -notmatch '^([0-9a-f]{64})  (.+)$') { throw "Invalid checksum entry: $line" }
    $actual = (Get-FileHash -Algorithm SHA256 -LiteralPath (Join-Path $PSScriptRoot $Matches[2])).Hash.ToLowerInvariant()
    if ($actual -ne $Matches[1]) { throw "Checksum mismatch: $($Matches[2])" }
}
& $DockerPath image load --input (Join-Path $PSScriptRoot "everyarrow-images.tar")
if ($LASTEXITCODE -ne 0) { throw "Docker image restore failed with exit code $LASTEXITCODE." }
'@
        [IO.File]::WriteAllText((Join-Path $temporary "Restore-EveryArrowDockerRelease.ps1"), "$restore`n", [Text.UTF8Encoding]::new($false))
        $bundle = [ordered]@{
            schemaVersion = 1; releaseVersion = $version; releaseId = [string]$release.releaseId
            runnerTarget = [string]$release.runnerTarget
            archivedAt = (Get-Date).ToUniversalTime().ToString("o")
            imageArchive = $imagesFile.Name; imageArchiveBytes = $imagesFile.Length
            maximumImageArchiveBytes = $MaximumImageArchiveBytes; sizeReport = 'size-report.json'
            images = @($release.images); repositories = @($release.repositories)
            runnerArtifact = [ordered]@{
                directory = 'dittoe-runner'
                manifest = 'dittoe-runner/dittoe-runner.manifest.json'
                sha256 = $runnerArtifact.sha256
                packageSha256 = $runnerArtifact.packageSha256
                packageChecksums = 'dittoe-runner/dittoe-runner.package.sha256'
                sizeBytes = $runnerArtifact.sizeBytes
            }
            composeOverride = "compose.release.yml"
            restoreScript = "Restore-EveryArrowDockerRelease.ps1"
            installScript = "operations/Install-EveryArrowDockerRelease.ps1"
            lifecycleScript = "operations/Invoke-EveryArrowDockerReleaseLifecycle.ps1"
        }
    }
    [IO.File]::WriteAllText((Join-Path $temporary "bundle.json"), "$($bundle | ConvertTo-Json -Depth 12)`n", [Text.UTF8Encoding]::new($false))
    $fileSystemTemporary = ConvertTo-EveryArrowRunnerFileSystemPath -Path $temporary
    $hashes = @(Get-ChildItem -LiteralPath $fileSystemTemporary -File -Recurse | Sort-Object FullName | ForEach-Object {
        $relativePath = Get-EveryArrowRelativeChildPath -ParentPath $fileSystemTemporary -ChildPath $_.FullName
        "$((Get-FileHash -Algorithm SHA256 -LiteralPath $_.FullName).Hash.ToLowerInvariant())  $relativePath"
    })
    [IO.File]::WriteAllLines((Join-Path $temporary "checksums.sha256"), $hashes, [Text.UTF8Encoding]::new($false))
    if (Test-Path -LiteralPath $destination) {
        Move-Item -LiteralPath $destination -Destination $previous
    }
    try {
        Move-Item -LiteralPath $temporary -Destination $destination
    } catch {
        if (Test-Path -LiteralPath $previous) {
            Move-Item -LiteralPath $previous -Destination $destination
        }
        throw
    }
    if (Test-Path -LiteralPath $previous) {
        Remove-Item -LiteralPath (ConvertTo-EveryArrowRunnerFileSystemPath -Path $previous) -Recurse -Force
    }
    [ordered]@{
        archiveDirectory = $destination
        imageArchiveBytes = $imagesFile.Length
        maximumImageArchiveBytes = $MaximumImageArchiveBytes
        sizeReportPath = Join-Path $destination 'size-report.json'
    } | ConvertTo-Json -Compress
} catch {
    Remove-Item -LiteralPath (ConvertTo-EveryArrowRunnerFileSystemPath -Path $temporary) -Recurse -Force -ErrorAction SilentlyContinue
    if (!(Test-Path -LiteralPath $destination) -and (Test-Path -LiteralPath $previous)) {
        Move-Item -LiteralPath $previous -Destination $destination
    }
    throw
}
