# Build subsystem module; canonical location is scripts/build/lib.
Set-StrictMode -Version Latest

$script:ArtifactFileName = 'dittoe-runner.jar'
$script:ChecksumFileName = 'dittoe-runner.jar.sha256'
$script:PackageChecksumFileName = 'dittoe-runner.package.sha256'
$script:PackageArchiveFileName = 'dittoe-runner.package.tar.gz'
$script:PackageArchiveChecksumFileName = 'dittoe-runner.package.tar.gz.sha256'
$script:ManifestFileName = 'dittoe-runner.manifest.json'
$script:ExpectedMainClass = 'com.everyarrow.dittoe.swarm.runner.DittoeRunner'

function ConvertTo-EveryArrowRunnerFileSystemPath {
    param([Parameter(Mandatory)][string]$Path)

    $fullPath = [IO.Path]::GetFullPath($Path)
    if ($env:OS -ne 'Windows_NT' -or $fullPath.StartsWith('\\?\')) { return $fullPath }
    if ($fullPath.StartsWith('\\')) { return '\\?\UNC\' + $fullPath.Substring(2) }
    return '\\?\' + $fullPath
}

function Get-EveryArrowSha256 {
    param([Parameter(Mandatory)][string]$Path)

    if (!(Test-Path -LiteralPath $Path -PathType Leaf)) {
        throw "Required file was not found: $Path"
    }
    return (Get-FileHash -LiteralPath $Path -Algorithm SHA256).Hash.ToLowerInvariant()
}

function Get-EveryArrowJarMainClass {
    param([Parameter(Mandatory)][string]$Path)

    Add-Type -AssemblyName System.IO.Compression.FileSystem
    $archive = [IO.Compression.ZipFile]::OpenRead($Path)
    try {
        $entry = $archive.GetEntry('META-INF/MANIFEST.MF')
        if ($null -eq $entry) { throw "Runner JAR has no META-INF/MANIFEST.MF: $Path" }
        if ($entry.Length -gt 65536) { throw 'Runner JAR manifest exceeds the inspection limit.' }
        $reader = [IO.StreamReader]::new($entry.Open())
        try {
            $manifestText = $reader.ReadToEnd() -replace "`r?`n ", ''
        } finally {
            $reader.Dispose()
        }
    } finally {
        $archive.Dispose()
    }

    $match = [regex]::Match($manifestText, '(?m)^Main-Class:\s*(?<value>[^\r\n]+)\s*$')
    if (!$match.Success) { throw "Runner JAR manifest has no Main-Class: $Path" }
    return $match.Groups['value'].Value.Trim()
}

function Get-EveryArrowRunnerPackageFiles {
    param([Parameter(Mandatory)][string]$Directory)

    # Transitive license resources exceed MAX_PATH on Windows PowerShell 5.1.
    # Keep the prefix for filesystem access; manifest paths stay relative.
    $root = ConvertTo-EveryArrowRunnerFileSystemPath -Path $Directory
    $rootItem = Get-Item -LiteralPath $root -Force
    if (!$rootItem.PSIsContainer -or ($rootItem.Attributes -band [IO.FileAttributes]::ReparsePoint)) {
        throw 'Runner package root must be a real directory, not a link.'
    }
    $items = @(Get-ChildItem -LiteralPath $root -Recurse -Force)
    if (@($items | Where-Object { $_.Attributes -band [IO.FileAttributes]::ReparsePoint }).Count) {
        throw 'Runner package may not contain links or reparse points.'
    }
    $paths = [Collections.Generic.List[string]]::new()
    $filesByPath = @{}
    foreach ($item in $items) {
        $relative = $item.FullName.Substring($root.TrimEnd('\', '/').Length + 1).Replace('\', '/')
        if ($relative -match '(^|/)\.{1,2}(/|$)|[:\x00-\x1f]') { throw "Unsafe Runner package path: $relative" }
        if ($item.PSIsContainer) {
            if ($relative -cnotmatch '^(drivers|licenses)(/|$)') { throw "Unexpected Runner package directory: $relative" }
            continue
        }
        if ($relative -cin @($script:ChecksumFileName, $script:PackageChecksumFileName, $script:ManifestFileName,
            $script:PackageArchiveFileName, $script:PackageArchiveChecksumFileName)) { continue }
        if ($relative -cne $script:ArtifactFileName -and
            $relative -cnotmatch '^drivers/[^/]+$' -and
            $relative -cnotmatch '^licenses/(LICENSE|NOTICE|LICENSES\.md)$' -and
            $relative -cnotmatch '^licenses/everyarrow/(installation-authorization|utilities|dittoe-schema|dittoe-engine|dittoe-runner)/.+$') {
            throw "Unexpected Runner package file: $relative"
        }
        if ($filesByPath.ContainsKey($relative)) { throw "Duplicate Runner package path: $relative" }
        $filesByPath[$relative] = $item
        $paths.Add($relative)
    }
    foreach ($required in @('dittoe-runner.jar', 'licenses/LICENSE', 'licenses/NOTICE', 'licenses/LICENSES.md')) {
        if (!$filesByPath.ContainsKey($required)) { throw "Missing Runner package input: $required" }
    }
    foreach ($component in @('installation-authorization', 'utilities', 'dittoe-schema', 'dittoe-engine', 'dittoe-runner')) {
        foreach ($name in @('LICENSE', 'bom.json')) {
            $required = "licenses/everyarrow/$component/$name"
            if (!$filesByPath.ContainsKey($required)) { throw "Missing Runner legal input: $required" }
        }
    }
    $driverFiles = @($paths | Where-Object { $_ -clike 'drivers/*' })
    $binary = @($driverFiles | Where-Object { $_ -cmatch '^drivers/mariadb-java-client-[0-9.]+\.jar$' })
    if ($driverFiles.Count -ne 3 -or $binary.Count -ne 1) { throw 'Runner package must contain one MariaDB binary, matching source and notice.' }
    $sources = $binary[0] -creplace '\.jar$', '-sources.jar'
    $notice = 'drivers/MARIADB-CONNECTOR-J-NOTICE.txt'
    if ($driverFiles -cnotcontains $sources -or $driverFiles -cnotcontains $notice) {
        throw 'Runner package is missing matching driver source or notice.'
    }
    $noticeText = Get-Content -LiteralPath $filesByPath[$notice].FullName -Raw
    if ($noticeText.Contains('${') -or !$noticeText.Contains([IO.Path]::GetFileName($sources)) -or
        !$noticeText.Contains('LGPL-2.1-or-later')) { throw 'Runner driver notice is incomplete or unfiltered.' }
    $orderedPaths = $paths.ToArray()
    [Array]::Sort($orderedPaths, [StringComparer]::Ordinal)
    return @($orderedPaths | ForEach-Object {
        [pscustomobject][ordered]@{
            path = $_
            sha256 = Get-EveryArrowSha256 -Path $filesByPath[$_].FullName
            sizeBytes = [int64]$filesByPath[$_].Length
        }
    })
}

function Get-EveryArrowRunnerPackageDigest {
    param([Parameter(Mandatory)][object[]]$Files)

    $text = ($Files | ForEach-Object {
        "$( [string]$_.path )`t$( [string]$_.sha256 )`t$(([int64]$_.sizeBytes).ToString([Globalization.CultureInfo]::InvariantCulture))`n"
    }) -join ''
    $algorithm = [Security.Cryptography.SHA256]::Create()
    try {
        return ([BitConverter]::ToString($algorithm.ComputeHash([Text.Encoding]::UTF8.GetBytes($text)))).Replace('-', '').ToLowerInvariant()
    } finally { $algorithm.Dispose() }
}

function Get-EveryArrowRunnerPackageChecksums {
    param([Parameter(Mandatory)][object[]]$Files)
    return (($Files | ForEach-Object { "$([string]$_.sha256)  $([string]$_.path)`n" }) -join '')
}

function New-EveryArrowDittoeRunnerArtifactManifest {
    param(
        [Parameter(Mandatory)][string]$ArtifactPath,
        [Parameter(Mandatory)][string]$ReleaseVersion,
        [Parameter(Mandatory)]$SourceManifest
    )

    $artifact = Get-Item -LiteralPath $ArtifactPath
    $mainClass = Get-EveryArrowJarMainClass -Path $artifact.FullName
    if ($mainClass -ne $script:ExpectedMainClass) {
        throw "Runner JAR Main-Class is '$mainClass'; expected '$script:ExpectedMainClass'."
    }
    $packageFiles = @(Get-EveryArrowRunnerPackageFiles -Directory $artifact.Directory.FullName)
    $trustProperty = $SourceManifest.sourceBuild.PSObject.Properties['trustProfile']
    $trustProfile = if ($null -eq $trustProperty) { 'Production' } else { [string]$trustProperty.Value }

    return [ordered]@{
        schemaVersion = 2
        component = 'dittoe-runner'
        releaseVersion = $ReleaseVersion
        artifact = [ordered]@{
            fileName = $script:ArtifactFileName
            sha256 = Get-EveryArrowSha256 -Path $artifact.FullName
            sizeBytes = [int64]$artifact.Length
        }
        package = [ordered]@{
            sha256 = Get-EveryArrowRunnerPackageDigest -Files $packageFiles
            files = $packageFiles
        }
        runtime = [ordered]@{
            javaMajorVersion = 21
            mainClass = $mainClass
        }
        build = [ordered]@{
            owner = 'docker-buildkit'
            trustProfile = $trustProfile
            developmentTrustSha256 = if ($trustProfile -eq 'Development') { [string]$SourceManifest.sourceBuild.developmentTrustSha256 } else { $null }
            testsRun = [bool]$SourceManifest.sourceBuild.runTests
        }
        repositories = @($SourceManifest.repositories | ForEach-Object {
            [ordered]@{
                name = [string]$_.name
                sha = [string]$_.sha
            }
        })
        consumers = if ($trustProfile -eq 'Development') { @('local-development-image') } else { @('docker-image', 'ec2-artifact-publication') }
    }
}

function Assert-EveryArrowDittoeRunnerArtifact {
    param(
        [Parameter(Mandatory)][string]$Directory,
        [string]$ReleaseVersion = '',
        [switch]$ForDistribution
    )

    if (!(Test-Path -LiteralPath $Directory -PathType Container)) {
        throw "DITTOE Runner artifact directory was not found: $Directory"
    }

    foreach ($name in @($script:ArtifactFileName, $script:ChecksumFileName, $script:PackageChecksumFileName, $script:ManifestFileName)) {
        if (!(Test-Path -LiteralPath (Join-Path $Directory $name) -PathType Leaf)) { throw "Missing Runner artifact input: $name" }
    }

    $artifactPath = Join-Path $Directory $script:ArtifactFileName
    $checksumPath = Join-Path $Directory $script:ChecksumFileName
    $manifestPath = Join-Path $Directory $script:ManifestFileName
    try {
        $manifest = Get-Content -LiteralPath $manifestPath -Raw | ConvertFrom-Json
    } catch {
        throw "DITTOE Runner artifact manifest is invalid JSON: $($_.Exception.Message)"
    }

    if ([int]$manifest.schemaVersion -ne 2 -or [string]$manifest.component -ne 'dittoe-runner') {
        throw 'DITTOE Runner artifact manifest has an unsupported contract.'
    }
    if ($ForDistribution -and $null -ne $manifest.build.PSObject.Properties['trustProfile'] -and
        [string]$manifest.build.trustProfile -ne 'Production') {
        throw 'Development runner artifacts cannot be distributed or deployed through the production release tools.'
    }
    if (![string]::IsNullOrWhiteSpace($ReleaseVersion) -and [string]$manifest.releaseVersion -ne $ReleaseVersion) {
        throw "DITTOE Runner artifact release is '$([string]$manifest.releaseVersion)'; expected '$ReleaseVersion'."
    }

    $actualSha = Get-EveryArrowSha256 -Path $artifactPath
    $checksumText = (Get-Content -LiteralPath $checksumPath -Raw).Trim()
    if ($checksumText -notmatch '^(?<sha>[0-9a-fA-F]{64})\s+\*?dittoe-runner\.jar$') {
        throw 'DITTOE Runner checksum file has an invalid format.'
    }
    $checksumSha = $Matches['sha'].ToLowerInvariant()
    if ($actualSha -ne $checksumSha -or $actualSha -ne ([string]$manifest.artifact.sha256).ToLowerInvariant()) {
        throw 'DITTOE Runner artifact checksum does not match its file and manifest.'
    }

    $artifact = Get-Item -LiteralPath $artifactPath
    if ([int64]$manifest.artifact.sizeBytes -ne [int64]$artifact.Length) {
        throw 'DITTOE Runner artifact size does not match its manifest.'
    }
    $mainClass = Get-EveryArrowJarMainClass -Path $artifactPath
    if ($mainClass -ne $script:ExpectedMainClass -or [string]$manifest.runtime.mainClass -ne $mainClass) {
        throw 'DITTOE Runner artifact Main-Class does not match the required runtime contract.'
    }
    $actualFiles = @(Get-EveryArrowRunnerPackageFiles -Directory $Directory)
    $declaredFiles = @($manifest.package.files)
    if ($actualFiles.Count -ne $declaredFiles.Count) { throw 'Runner package file inventory does not match its manifest.' }
    for ($index = 0; $index -lt $actualFiles.Count; $index++) {
        $expected = $declaredFiles[$index]
        $actual = $actualFiles[$index]
        if ([string]$expected.path -cne [string]$actual.path -or [string]$expected.sha256 -cne [string]$actual.sha256 -or
            [int64]$expected.sizeBytes -ne [int64]$actual.sizeBytes) { throw "Runner package file does not match its manifest: $($actual.path)" }
    }
    $packageSha = Get-EveryArrowRunnerPackageDigest -Files $actualFiles
    if ([string]$manifest.package.sha256 -cne $packageSha) { throw 'Runner package digest does not match its manifest.' }
    $packageChecksumPath = Join-Path $Directory $script:PackageChecksumFileName
    $packageChecksumText = (Get-Content -LiteralPath $packageChecksumPath -Raw).Replace("`r`n", "`n")
    if ($packageChecksumText -cne (Get-EveryArrowRunnerPackageChecksums -Files $actualFiles)) {
        throw 'Runner package checksum file does not match its complete inventory.'
    }
    $packageArchivePath = Join-Path $Directory $script:PackageArchiveFileName
    $packageArchiveChecksumPath = Join-Path $Directory $script:PackageArchiveChecksumFileName
    $hasArchive = Test-Path -LiteralPath $packageArchivePath -PathType Leaf
    $hasArchiveChecksum = Test-Path -LiteralPath $packageArchiveChecksumPath -PathType Leaf
    if ($hasArchive -ne $hasArchiveChecksum) { throw 'Runner release archive requires its matching checksum sidecar.' }
    $archiveSha = ''
    if ($hasArchive) {
        $archiveSha = Get-EveryArrowSha256 -Path $packageArchivePath
        $archiveChecksum = (Get-Content -LiteralPath $packageArchiveChecksumPath -Raw).Trim()
        if ($archiveChecksum -cne "$archiveSha  $script:PackageArchiveFileName") { throw 'Runner release archive checksum does not match.' }
    }

    return [pscustomobject]@{
        directory = [IO.Path]::GetFullPath($Directory)
        artifactPath = [IO.Path]::GetFullPath($artifactPath)
        checksumPath = [IO.Path]::GetFullPath($checksumPath)
        manifestPath = [IO.Path]::GetFullPath($manifestPath)
        sha256 = $actualSha
        packageSha256 = $packageSha
        packageFiles = $actualFiles
        packageChecksumPath = [IO.Path]::GetFullPath($packageChecksumPath)
        packageArchivePath = if ($hasArchive) { [IO.Path]::GetFullPath($packageArchivePath) } else { '' }
        packageArchiveChecksumPath = if ($hasArchive) { [IO.Path]::GetFullPath($packageArchiveChecksumPath) } else { '' }
        packageArchiveSha256 = $archiveSha
        sizeBytes = [int64]$artifact.Length
        releaseVersion = [string]$manifest.releaseVersion
        manifest = $manifest
    }
}

function New-EveryArrowRunnerReleaseArchive {
    param([Parameter(Mandatory)][string]$Directory, [string]$TarPath = 'tar')

    $verified = Assert-EveryArrowDittoeRunnerArtifact -Directory $Directory
    $parent = Split-Path -Parent $verified.directory
    $temporaryArchive = Join-Path $parent ('.runner-archive-' + [guid]::NewGuid().ToString('N') + '.tar.gz')
    $fileList = "$temporaryArchive.files"
    $paths = @($verified.packageFiles | ForEach-Object { [string]$_.path }) +
        @($script:ChecksumFileName, $script:PackageChecksumFileName, $script:ManifestFileName)
    $previousTarOptions = [Environment]::GetEnvironmentVariable('TAR_OPTIONS')
    try {
        [Environment]::SetEnvironmentVariable('TAR_OPTIONS', $null)
        # Nested third-party notices can exceed Windows' command-line limit.
        # NUL delimiters preserve each validated relative path literally.
        [IO.File]::WriteAllText($fileList, (($paths -join "`0") + "`0"), [Text.UTF8Encoding]::new($false))
        & $TarPath '-czf' $temporaryArchive '-C' $verified.directory '--null' '-T' $fileList
        if ($LASTEXITCODE -ne 0) { throw "Runner release archive creation failed with exit code $LASTEXITCODE." }
        Move-Item -LiteralPath $temporaryArchive -Destination (Join-Path $verified.directory $script:PackageArchiveFileName) -Force
        $archivePath = Join-Path $verified.directory $script:PackageArchiveFileName
        $sha = Get-EveryArrowSha256 -Path $archivePath
        [IO.File]::WriteAllText((Join-Path $verified.directory $script:PackageArchiveChecksumFileName),
            "$sha  $script:PackageArchiveFileName`n", [Text.UTF8Encoding]::new($false))
        return Assert-EveryArrowDittoeRunnerArtifact -Directory $verified.directory
    } finally {
        [Environment]::SetEnvironmentVariable('TAR_OPTIONS', $previousTarOptions)
        if (Test-Path -LiteralPath $fileList) { Remove-Item -LiteralPath $fileList -Force -ErrorAction SilentlyContinue }
        if (Test-Path -LiteralPath $temporaryArchive) { Remove-Item -LiteralPath $temporaryArchive -Force }
    }
}

Export-ModuleMember -Function @(
    'ConvertTo-EveryArrowRunnerFileSystemPath',
    'Assert-EveryArrowDittoeRunnerArtifact',
    'Get-EveryArrowJarMainClass',
    'Get-EveryArrowSha256',
    'Get-EveryArrowRunnerPackageFiles',
    'Get-EveryArrowRunnerPackageChecksums',
    'New-EveryArrowRunnerReleaseArchive',
    'New-EveryArrowDittoeRunnerArtifactManifest'
)
