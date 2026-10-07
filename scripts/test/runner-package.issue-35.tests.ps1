# Disposable package/archive fixtures only: no Java, Maven, Docker, SQL or Git writes.
$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest
$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot '../..')).Path
Import-Module (Join-Path $repoRoot 'scripts/build/lib/EveryArrowDittoeRunnerArtifact.psm1') -Force
Import-Module (Join-Path $repoRoot 'scripts/build/lib/EveryArrowDockerSourceBuild.psm1') -Force
Import-Module (Join-Path $repoRoot 'scripts/build/lib/EveryArrowReleaseStages.psm1') -Force
Add-Type -AssemblyName System.IO.Compression.FileSystem
$script:assertions = 0

function Assert-True {
    param([bool]$Condition, [string]$Message)
    $script:assertions++
    if (!$Condition) { throw $Message }
}
function Assert-Rejected {
    param([scriptblock]$Action, [string]$Expected)
    $errorMessage = ''
    try { & $Action | Out-Null } catch { $errorMessage = $_.Exception.Message }
    Assert-True ($errorMessage -match $Expected) "Expected rejection '$Expected', got '$errorMessage'."
}
function Write-FixtureFile {
    param([string]$Root, [string]$Relative, [string]$Text)
    $destination = ConvertTo-EveryArrowRunnerFileSystemPath -Path (Join-Path $Root $Relative)
    New-Item -ItemType Directory -Path (Split-Path -Parent $destination) -Force | Out-Null
    [IO.File]::WriteAllText($destination, $Text, [Text.UTF8Encoding]::new($false))
}
function Write-Manifest {
    param([string]$Root, $Manifest)
    Write-FixtureFile $Root 'dittoe-runner.manifest.json' ($Manifest | ConvertTo-Json -Depth 20)
}
function New-PackageFixture {
    param([string]$Root, [string]$MainClass = 'com.everyarrow.dittoe.swarm.runner.DittoeRunner', [switch]$LongPaths,
        [string]$ReleaseVersion = 'fixture-version')
    New-Item -ItemType Directory -Path $Root -Force | Out-Null
    $jar = [IO.Compression.ZipFile]::Open((Join-Path $Root 'dittoe-runner.jar'), [IO.Compression.ZipArchiveMode]::Create)
    try {
        $entry = $jar.CreateEntry('META-INF/MANIFEST.MF')
        $writer = [IO.StreamWriter]::new($entry.Open())
        try { $writer.Write("Manifest-Version: 1.0`nMain-Class: $MainClass`n") } finally { $writer.Dispose() }
    } finally { $jar.Dispose() }
    foreach ($name in @('LICENSE', 'NOTICE', 'LICENSES.md')) {
        Write-FixtureFile $Root "licenses/$name" (Get-Content -LiteralPath (Join-Path $repoRoot $name) -Raw)
    }
    foreach ($component in @('installation-authorization', 'utilities', 'dittoe-schema', 'dittoe-engine', 'dittoe-runner')) {
        $source = if ($component -eq 'dittoe-runner') { 'tools/Java/dittoe-runner/LICENSE' } else { "$component/LICENSE" }
        Write-FixtureFile $Root "licenses/everyarrow/$component/LICENSE" (Get-Content -LiteralPath (Join-Path $repoRoot $source) -Raw)
        Write-FixtureFile $Root "licenses/everyarrow/$component/bom.json" '{"bomFormat":"CycloneDX","specVersion":"1.6"}'
    }
    # Integrity fixtures deliberately do not pretend to be upstream binary/source archives.
    Write-FixtureFile $Root 'drivers/mariadb-java-client-3.5.9.jar' 'binary fixture - never executed'
    Write-FixtureFile $Root 'drivers/mariadb-java-client-3.5.9-sources.jar' 'source fixture - never executed'
    Write-FixtureFile $Root 'drivers/MARIADB-CONNECTOR-J-NOTICE.txt' 'LGPL-2.1-or-later; mariadb-java-client-3.5.9-sources.jar'
    if ($LongPaths) {
        $nested = 'licenses/everyarrow/dittoe-engine/third-party/' + (('dependency-' * 10) + '/') * 3
        for ($index = 0; $index -lt 200; $index++) {
            Write-FixtureFile $Root "$nested$index-NOTICE.txt" "Notice $index"
        }
    }
    $sourceManifest = [pscustomobject]@{ sourceBuild = [pscustomobject]@{runTests = $false}; repositories = @() }
    $manifest = New-EveryArrowDittoeRunnerArtifactManifest -ArtifactPath (Join-Path $Root 'dittoe-runner.jar') `
        -ReleaseVersion $ReleaseVersion -SourceManifest $sourceManifest
    Write-Manifest $Root $manifest
    Write-FixtureFile $Root 'dittoe-runner.jar.sha256' "$($manifest.artifact.sha256)  dittoe-runner.jar`n"
    Write-FixtureFile $Root 'dittoe-runner.package.sha256' (Get-EveryArrowRunnerPackageChecksums -Files @($manifest.package.files))
    return $manifest
}

$temporaryRoot = Join-Path ([IO.Path]::GetTempPath()) ('ea-runner-package-' + [Guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Path $temporaryRoot -Force | Out-Null
try {
    $valid = Join-Path $temporaryRoot 'valid'
    $manifest = New-PackageFixture $valid
    $verified = Assert-EveryArrowDittoeRunnerArtifact -Directory $valid -ReleaseVersion 'fixture-version'
    Assert-True ($manifest.schemaVersion -eq 2) 'The complete package must have a schema-2 contract.'
    Assert-True ($verified.packageFiles.Count -eq 17) 'Every JAR/driver/legal payload file must be inventoried.'
    Assert-True ($verified.packageSha256 -eq $manifest.package.sha256) 'The payload digest must match generation.'
    Assert-True ($verified.packageSha256 -ne $verified.sha256) 'Package identity must account for more than the main JAR.'
    Assert-True ($verified.packageChecksumPath -eq (Join-Path $valid 'dittoe-runner.package.sha256')) 'Consumers must receive the full checksum path.'
    $wrapped = New-EveryArrowRunnerReleaseArchive -Directory $valid
    $longRoot = Join-Path $temporaryRoot 'long-paths'
    $longManifest = New-PackageFixture -Root $longRoot -LongPaths
    Assert-True ((($longManifest.package.files.path -join ' ').Length) -gt 32767) 'Fixture must exceed the Windows command-line limit.'
    $longArchive = New-EveryArrowRunnerReleaseArchive -Directory $longRoot
    Assert-True ($longArchive.packageFiles.Count -eq $longManifest.package.files.Count) 'Deep legal paths must survive package inventory and archival.'
    $archiveEntries = @(& tar '-tf' $longArchive.packageArchivePath)
    Assert-True ($LASTEXITCODE -eq 0) 'The long-path archive must be readable.'
    foreach ($entry in $longManifest.package.files) {
        Assert-True ($archiveEntries -ccontains $entry.path) "Archive must retain payload: $($entry.path)"
    }
    Assert-True (Test-Path -LiteralPath $wrapped.packageArchivePath -PathType Leaf) 'The builder must produce an installer archive.'
    Assert-True ($wrapped.packageArchiveSha256 -eq (Get-EveryArrowSha256 -Path $wrapped.packageArchivePath)) 'The archive must have its own verified digest.'
    $node = (Get-Command node.exe -ErrorAction Stop).Source
    & $node (Join-Path $repoRoot 'builds/everyarrow-installer/test/runner-package-cross-language.mjs') `
        $wrapped.packageArchivePath $wrapped.packageArchiveSha256 (Join-Path $temporaryRoot 'node-installed') $wrapped.packageSha256
    Assert-True ($LASTEXITCODE -eq 0) 'The Node installer must accept the PowerShell artifact contract.'
    Assert-Rejected { Assert-EveryArrowDittoeRunnerArtifact -Directory $valid -ReleaseVersion 'wrong-version' } 'expected'

    $cases = @(
        @{name='missing-source'; message='one MariaDB'; mutate={param($root,$m) Remove-Item -LiteralPath (Join-Path $root 'drivers/mariadb-java-client-3.5.9-sources.jar')}},
        @{name='wrong-source'; message='matching driver'; mutate={param($root,$m) Move-Item -LiteralPath (Join-Path $root 'drivers/mariadb-java-client-3.5.9-sources.jar') -Destination (Join-Path $root 'drivers/mariadb-java-client-3.6.0-sources.jar')}},
        @{name='driver-tamper'; message='does not match'; mutate={param($root,$m) Write-FixtureFile $root 'drivers/mariadb-java-client-3.5.9.jar' 'changed'}},
        @{name='legal-tamper'; message='does not match'; mutate={param($root,$m) Write-FixtureFile $root 'licenses/everyarrow/utilities/LICENSE' 'changed'}},
        @{name='missing-bom'; message='Missing Runner legal'; mutate={param($root,$m) Remove-Item -LiteralPath (Join-Path $root 'licenses/everyarrow/dittoe-engine/bom.json')}},
        @{name='unfiltered-notice'; message='unfiltered'; mutate={param($root,$m) Write-FixtureFile $root 'drivers/MARIADB-CONNECTOR-J-NOTICE.txt' '${driver.version} LGPL-2.1-or-later'}},
        @{name='extra-root'; message='Unexpected Runner'; mutate={param($root,$m) Write-FixtureFile $root '.env' 'excluded fixture'}},
        @{name='extra-legal'; message='inventory does not match'; mutate={param($root,$m) Write-FixtureFile $root 'licenses/everyarrow/utilities/extra-notice' 'unmanifested'}},
        @{name='private-legal'; message='Unexpected Runner'; mutate={param($root,$m) Write-FixtureFile $root 'licenses/everyarrow/private-service/LICENSE' 'excluded fixture'}},
        @{name='digest-tamper'; message='digest does not match'; mutate={param($root,$m) $m.package.sha256='0'*64; Write-Manifest $root $m}},
        @{name='inventory-traversal'; message='does not match'; mutate={param($root,$m) $m.package.files[0].path='../outside'; Write-Manifest $root $m}},
        @{name='inventory-duplicate'; message='does not match'; mutate={param($root,$m) $m.package.files[-1]=$m.package.files[0]; Write-Manifest $root $m}},
        @{name='checksum-tamper'; message='checksum file'; mutate={param($root,$m) Write-FixtureFile $root 'dittoe-runner.package.sha256' "$('0'*64)  dittoe-runner.jar`n"}},
        @{name='legacy-contract'; message='unsupported contract'; mutate={param($root,$m) $m.schemaVersion=1; Write-Manifest $root $m}}
    )
    foreach ($case in $cases) {
        $root = Join-Path $temporaryRoot $case.name
        $m = New-PackageFixture $root
        & $case.mutate $root $m
        Assert-Rejected { Assert-EveryArrowDittoeRunnerArtifact -Directory $root } $case.message
    }
    Assert-Rejected { New-PackageFixture (Join-Path $temporaryRoot 'wrong-main') 'wrong.Main' } 'Main-Class'

    $linkedRoot = Join-Path $temporaryRoot 'linked'
    $null = New-PackageFixture $linkedRoot
    $target = Join-Path $temporaryRoot 'link-target'
    New-Item -ItemType Directory -Path $target -Force | Out-Null
    $link = Join-Path $linkedRoot 'licenses/linked'
    New-Item -ItemType Junction -Path $link -Target $target | Out-Null
    try { Assert-Rejected { Assert-EveryArrowDittoeRunnerArtifact -Directory $linkedRoot } 'links or reparse' }
    finally { Remove-Item -LiteralPath $link -Force }

    $builder = Get-EveryArrowDittoeRunnerArtifactDockerfile
    $runtime = Get-EveryArrowDittoeRunnerDockerfile -CoreRevision 'fixture-sha' -InternalsRevision 'fixture-sha' -ReleaseVersion 'fixture-version'
    Assert-True ($builder.Contains('dittoe-engine/target/drivers/. /out/drivers/')) 'The artifact builder must export the engine driver package.'
    Assert-True ($builder.Contains('target/classes/META-INF/everyarrow/.')) 'The artifact builder must export namespaced legal resources.'
    Assert-True ($builder.Contains('LICENSE NOTICE LICENSES.md')) 'The artifact builder must consume canonical root legal inputs.'
    Assert-True ($runtime.Contains('COPY --chown=1000:1000 drivers/ ./drivers/')) 'The runtime must carry drivers.'
    Assert-True ($runtime.Contains('COPY --chown=1000:1000 licenses/ ./licenses/')) 'The runtime must carry accessible legal resources.'
    Assert-True ($runtime.Contains('RUN sha256sum --check dittoe-runner.package.sha256')) 'The image must verify every payload checksum.'
    Assert-True ($runtime -notmatch 'mvn|JAVA_BUILDER_IMAGE') 'The runtime must consume the one artifact without recompiling.'
    $consumer = Get-Content -LiteralPath (Join-Path $repoRoot 'scripts/build/Invoke-EveryArrowDockerImageBuild.ps1') -Raw
    Assert-True ($consumer.Contains('foreach ($file in $runner.packageFiles)')) 'Docker contexts must copy the complete verified inventory.'
    $controller = Get-Content -LiteralPath (Join-Path $repoRoot 'scripts/build/Invoke-EveryArrowDockerStagedRelease.ps1') -Raw
    Assert-True ($controller.Contains('$runnerPackageChecksumPath,')) 'Stage output evidence must include the package checksum.'
    Assert-True ($controller.Contains("legal = @('LICENSE', 'NOTICE', 'LICENSES.md'")) 'Root legal changes must invalidate Runner source/package fingerprints.'
    $controllerTokens = $null
    $controllerErrors = $null
    $controllerAst = [Management.Automation.Language.Parser]::ParseFile((Join-Path $repoRoot 'scripts/build/Invoke-EveryArrowDockerStagedRelease.ps1'), [ref]$controllerTokens, [ref]$controllerErrors)
    $sourceFingerprintFunction = $controllerAst.Find({param($node) $node -is [Management.Automation.Language.FunctionDefinitionAst] -and $node.Name -eq 'Get-DittoeSourceFingerprintAtRevisions'}, $true)
    Invoke-Expression $sourceFingerprintFunction.Extent.Text
    $changedTree = ''
    function Get-GitTreeFingerprintAtRevision {
        param([string]$Repository, [string]$Revision, [string]$Path)
        if ($Path -eq $changedTree) { return 'changed-tree' }
        return "original-tree:$Path"
    }
    $originalFingerprint = Get-DittoeSourceFingerprintAtRevisions -ProductRepository $repoRoot -ProductRevision 'fixture-sha'
    foreach ($path in @('LICENSE', 'NOTICE', 'LICENSES.md')) {
        $changedTree = $path
        $updatedFingerprint = Get-DittoeSourceFingerprintAtRevisions -ProductRepository $repoRoot -ProductRevision 'fixture-sha'
        Assert-True ($updatedFingerprint -ne $originalFingerprint) "Runner source/package fingerprint must change with $path."
    }

    # Execute only the real archive consumer's bounded file-copy section, not
    # the exporter, Docker commands, image archiving or any release operation.
    $archiveSource = Get-Content -LiteralPath (Join-Path $repoRoot 'scripts/build/docker/Export-EveryArrowDockerRelease.ps1') -Raw
    $copyStart = $archiveSource.IndexOf('$runnerArtifactArchive =')
    $copyEnd = $archiveSource.IndexOf('$operationsRoot =', $copyStart)
    Assert-True ($copyStart -ge 0 -and $copyEnd -gt $copyStart) 'The bounded archive copy section must exist.'
    $runnerArtifact = $verified
    $version = 'fixture-version'
    $temporary = Join-Path $temporaryRoot 'archive'
    New-Item -ItemType Directory -Path $temporary -Force | Out-Null
    Invoke-Expression $archiveSource.Substring($copyStart, $copyEnd - $copyStart)
    $archiveVerified = Assert-EveryArrowDittoeRunnerArtifact -Directory (Join-Path $temporary 'dittoe-runner') -ReleaseVersion $version
    Assert-True ($archiveVerified.packageSha256 -eq $verified.packageSha256) 'The real archive copy must preserve the complete package digest.'
    Assert-True ($archiveVerified.packageFiles.Count -eq $verified.packageFiles.Count) 'The archive must retain every nested driver and legal file.'

    # Evaluate only literal quoting and the upload/download list construction.
    # Never invoke the publisher, its AWS helper or generated shell commands.
    $publisherPath = Join-Path $repoRoot 'scripts/build/Publish-EveryArrowDittoeRunnerAmi.ps1'
    $publisherTokens = $null
    $publisherErrors = $null
    $publisherAst = [Management.Automation.Language.Parser]::ParseFile($publisherPath, [ref]$publisherTokens, [ref]$publisherErrors)
    Assert-True ($publisherErrors.Count -eq 0) 'AMI publisher must parse.'
    $quoteFunction = $publisherAst.Find({param($node) $node -is [Management.Automation.Language.FunctionDefinitionAst] -and $node.Name -eq 'ConvertTo-ShellSingleQuoted'}, $true)
    Invoke-Expression $quoteFunction.Extent.Text
    Assert-True ((ConvertTo-ShellSingleQuoted "path's notice") -ceq "'path'\''s notice'") 'Legal filenames must be quoted as shell literals.'
    $artifact = $verified
    $artifactKeyRoot = 'fixture-release/' + $verified.packageSha256
    $manifestKey = "$artifactKeyRoot/dittoe-runner.manifest.json"
    $checksumKey = "$artifactKeyRoot/dittoe-runner.jar.sha256"
    $packageChecksumKey = "$artifactKeyRoot/dittoe-runner.package.sha256"
    $bucketShell = "'fixture-bucket'"
    $regionShell = "'fixture-region'"
    $publicationFiles = @()
    $packageDownloadScript = ''
    foreach ($variable in @('publicationFiles', 'packageDownloadScript')) {
        $assignment = $publisherAst.Find({param($node) $node -is [Management.Automation.Language.AssignmentStatementAst] -and $node.Left -is [Management.Automation.Language.VariableExpressionAst] -and $node.Left.VariablePath.UserPath -eq $variable}, $true)
        Assert-True ($null -ne $assignment) "AMI package list assignment must exist: $variable"
        Invoke-Expression $assignment.Extent.Text
    }
    Assert-True ($publicationFiles.Count -eq $verified.packageFiles.Count + 3) 'AMI upload inputs must include every payload and all control files.'
    Assert-True (@([regex]::Matches($packageDownloadScript, 'aws s3api get-object')).Count -eq $publicationFiles.Count) 'AMI downloads must cover exactly the same inputs as uploads.'
    Assert-True ($packageDownloadScript.Contains('drivers/mariadb-java-client-3.5.9-sources.jar')) 'AMI must download matching driver source.'
    Assert-True ($packageDownloadScript.Contains('licenses/everyarrow/utilities/LICENSE')) 'AMI must download preserved Apache terms.'
    $publisherSource = Get-Content -LiteralPath $publisherPath -Raw
    Assert-True ($publisherSource.Contains('$artifactKeyRoot = "$ArtifactPrefix/$ReleaseVersion/$packageSha256"')) 'S3 identity must include the complete payload digest.'
    Assert-True ($publisherSource.Contains('Name=tag:DittoeRunnerPackageSha256,Values=$packageSha256')) 'AMI reuse must include the package digest.'
    Assert-True ($publisherSource.Contains('ExecStartPre=/usr/bin/sha256sum --check /home/ec2-user/dittoe-runner/dittoe-runner.package.sha256')) 'AMI service must verify all payload files before starting.'
    $checksumBackup = Get-Content -LiteralPath $wrapped.packageArchiveChecksumPath -Raw
    [IO.File]::WriteAllText($wrapped.packageArchiveChecksumPath, "$('0'*64)  dittoe-runner.package.tar.gz`n")
    Assert-Rejected { Assert-EveryArrowDittoeRunnerArtifact -Directory $valid } 'archive checksum does not match'
    [IO.File]::WriteAllText($wrapped.packageArchiveChecksumPath, $checksumBackup)

    # Exercise the real development exporter with an inert Docker replacement.
    # No engine, image, container or production installation is touched.
    $developmentRoot = Join-Path $temporaryRoot 'development-runner'
    $developmentManifest = New-PackageFixture -Root $developmentRoot -ReleaseVersion '0.6.7'
    $developmentManifest.build.trustProfile = 'Development'
    Write-Manifest $developmentRoot $developmentManifest
    $developmentRunner = New-EveryArrowRunnerReleaseArchive -Directory $developmentRoot
    $fakeDocker = Join-Path $temporaryRoot 'fake-docker.ps1'
    [IO.File]::WriteAllText($fakeDocker, @'
$DockerArguments = @($args)
$global:LASTEXITCODE = 0
switch ("$($DockerArguments[0]) $($DockerArguments[1])") {
    'image save' { [IO.File]::WriteAllText($DockerArguments[3], 'synthetic image archive - never loaded') }
    'image inspect' { @{Id=('sha256:' + ('a'*64)); Size=128} | ConvertTo-Json -Compress }
    'image history' { @{ID='fixture'; CreatedAt='fixture'; CreatedBy='fixture'; Size='128B'; Comment='fixture'} | ConvertTo-Json -Compress }
    default { throw 'Unexpected Docker operation in archive fixture.' }
}
'@, [Text.UTF8Encoding]::new($false))
    $buildManifestPath = Join-Path $temporaryRoot 'development-build.json'
    $archiveRoot = Join-Path $temporaryRoot 'archives'
    $buildManifest = [ordered]@{
        status='BUILT'; trustProfile='Development'; releaseVersion='0.6.7'; archiveKey=('b'*64)
        images=@([ordered]@{tag='everyarrow/dittoe-runner:0.6.7-development'; id=('sha256:' + ('a'*64))})
        repositories=@(); runnerArtifact=[ordered]@{artifactPath=$developmentRunner.artifactPath}
    }
    $exporter = Join-Path $repoRoot 'scripts/build/docker/Export-EveryArrowDockerRelease.ps1'
    [IO.File]::WriteAllText($buildManifestPath, ($buildManifest | ConvertTo-Json -Depth 10))
    Assert-Rejected { & $exporter -ReleaseManifestPath $buildManifestPath -ArchiveRoot $archiveRoot -DockerPath $fakeDocker } 'Only a successful release'
    & $exporter -ReleaseManifestPath $buildManifestPath -ArchiveRoot $archiveRoot -DockerPath $fakeDocker -DevelopmentArchive | Out-Null
    $savedArchive = Join-Path $archiveRoot "development\0.6.7\$($buildManifest.archiveKey)"
    Assert-True (Test-Path -LiteralPath (Join-Path $savedArchive 'everyarrow-images.tar')) 'Development images must be archived.'
    Assert-True (!(Test-Path -LiteralPath (Join-Path $savedArchive 'release.json'))) 'Development output must not masquerade as an installable release.'
    Assert-True (!(Test-Path -LiteralPath (Join-Path $savedArchive 'operations'))) 'Development archive must not contain production activation scripts.'
    foreach ($line in Get-Content -LiteralPath (Join-Path $savedArchive 'checksums.sha256')) {
        Assert-True ($line -match '^([0-9a-f]{64})  (.+)$') 'Archive checksum line must be valid.'
        $expectedHash = $Matches[1]; $relativePath = $Matches[2]
        Assert-True ((Get-EveryArrowSha256 -Path (Join-Path $savedArchive $relativePath)) -eq $expectedHash) 'Every development archive file must match its checksum.'
    }
    $buildManifest.archiveKey = 'c'*64
    [IO.File]::WriteAllText($buildManifestPath, ($buildManifest | ConvertTo-Json -Depth 10))
    & $exporter -ReleaseManifestPath $buildManifestPath -ArchiveRoot $archiveRoot -DockerPath $fakeDocker -DevelopmentArchive | Out-Null
    Assert-True (Test-Path -LiteralPath $savedArchive) 'A second build of the same version must preserve the first archive.'
    $buildManifest.archiveKey = 'd'*64
    $buildManifest.images[0].id = 'sha256:' + ('e'*64)
    [IO.File]::WriteAllText($buildManifestPath, ($buildManifest | ConvertTo-Json -Depth 10))
    Assert-Rejected { & $exporter -ReleaseManifestPath $buildManifestPath -ArchiveRoot $archiveRoot -DockerPath $fakeDocker -DevelopmentArchive } 'image changed'
    Assert-True (!(Test-Path -LiteralPath (Join-Path $archiveRoot "development\0.6.7\$($buildManifest.archiveKey)"))) 'Identity mismatch must not publish an archive.'
    $buildManifest.images[0].tag = '--output-development'
    [IO.File]::WriteAllText($buildManifestPath, ($buildManifest | ConvertTo-Json -Depth 10))
    Assert-Rejected { & $exporter -ReleaseManifestPath $buildManifestPath -ArchiveRoot $archiveRoot -DockerPath $fakeDocker -DevelopmentArchive } 'development image tags'

    $productionRoot = Join-Path $temporaryRoot 'production-runner'
    New-PackageFixture -Root $productionRoot -ReleaseVersion '0.6.7' | Out-Null
    $composeFixture = Join-Path $temporaryRoot 'compose.release.yml'
    [IO.File]::WriteAllText($composeFixture, 'services: {}')
    $productionManifest = [ordered]@{
        status='SUCCESS'; releaseVersion='0.6.7'; releaseId='0-6-7'; runnerTarget='DOCKER'
        images=@([ordered]@{tag='everyarrow/dittoe-runner:0.6.7'; id=('sha256:' + ('a'*64))})
        repositories=@(); runnerArtifact=[ordered]@{artifactPath=(Join-Path $productionRoot 'dittoe-runner.jar')}
        composeOverridePath=$composeFixture
    }
    [IO.File]::WriteAllText($buildManifestPath, ($productionManifest | ConvertTo-Json -Depth 10))
    & $exporter -ReleaseManifestPath $buildManifestPath -ArchiveRoot $archiveRoot -DockerPath $fakeDocker | Out-Null
    $productionArchive = Join-Path $archiveRoot '0.6.7'
    Assert-True (Test-Path -LiteralPath (Join-Path $productionArchive 'release.json')) 'Production archive destination must survive payload copying.'
    Assert-True (Test-Path -LiteralPath (Join-Path $productionArchive 'operations/Install-EveryArrowDockerRelease.ps1')) 'Production archive must retain installation tooling.'
    Assert-True (Test-Path -LiteralPath $savedArchive) 'Production archival must preserve development archives.'
} finally {
    $resolvedTemporary = [IO.Path]::GetFullPath($temporaryRoot)
    $temporaryParent = [IO.Path]::GetFullPath([IO.Path]::GetTempPath()).TrimEnd('\', '/') + [IO.Path]::DirectorySeparatorChar
    if (!$resolvedTemporary.StartsWith($temporaryParent, [StringComparison]::OrdinalIgnoreCase)) { throw 'Unsafe temporary cleanup target.' }
    Remove-Item -LiteralPath (ConvertTo-EveryArrowRunnerFileSystemPath -Path $resolvedTemporary) -Recurse -Force
}
Write-Host "PASS: $script:assertions Runner package assertions. Synthetic archives only; no build or dependency execution."
