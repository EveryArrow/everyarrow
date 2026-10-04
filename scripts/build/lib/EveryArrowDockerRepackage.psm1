# Build subsystem module; canonical location is scripts/build/lib.
Set-StrictMode -Version Latest

function Get-EveryArrowGitDirtyFiles {
    param(
        [Parameter(Mandatory)][string]$Repository,
        [Parameter(Mandatory)][string[]]$Pathspec
    )

    $root = [IO.Path]::GetFullPath($Repository).TrimEnd('\')
    if (!(Test-Path -LiteralPath (Join-Path $root '.git'))) {
        throw "Git repository was not found: $root"
    }
    if ($Pathspec.Count -eq 0) {
        throw 'At least one release source pathspec is required.'
    }

    $normalizedPathspec = @($Pathspec | ForEach-Object {
        $value = ([string]$_).Trim().Replace('\', '/').TrimEnd('/')
        if ([string]::IsNullOrWhiteSpace($value)) {
            throw 'Release source pathspecs must not be blank.'
        }
        if ($value -ne '.' -and ([IO.Path]::IsPathRooted($value) -or $value.StartsWith(':', [StringComparison]::Ordinal))) {
            throw "Release source pathspec must be a repository-relative literal path: $value"
        }
        $value
    })

    $dirtyFiles = @(& git.exe -C $root status --short --untracked-files=all -- @normalizedPathspec)
    if ($LASTEXITCODE -ne 0) {
        throw "Could not resolve working-tree state for $root."
    }
    return @($dirtyFiles | ForEach-Object { [string]$_ })
}

function New-EveryArrowSourceBuildSnapshot {
    param(
        [Parameter(Mandatory)][string]$SourceRoot,
        [Parameter(Mandatory)][string]$DestinationRoot,
        [string]$RobocopyPath = ''
    )

    $source = [IO.Path]::GetFullPath($SourceRoot).TrimEnd('\')
    $destination = [IO.Path]::GetFullPath($DestinationRoot).TrimEnd('\')
    if (!(Test-Path -LiteralPath $source -PathType Container)) {
        throw "Source repository was not found: $source"
    }
    if (
        $destination.Equals($source, [StringComparison]::OrdinalIgnoreCase) -or
        $destination.StartsWith("$source\", [StringComparison]::OrdinalIgnoreCase)
    ) {
        throw 'The isolated build snapshot must be outside the source repository.'
    }
    if (Test-Path -LiteralPath $destination) {
        throw "Build snapshot destination already exists: $destination"
    }
    if ([string]::IsNullOrWhiteSpace($RobocopyPath)) {
        $RobocopyPath = (Get-Command robocopy.exe -ErrorAction Stop).Source
    }

    $parent = Split-Path -Parent $destination
    New-Item -ItemType Directory -Force -Path $parent | Out-Null
    $arguments = @(
        $source,
        $destination,
        '/MIR',
        '/XJ',
        '/R:2',
        '/W:1',
        '/NFL',
        '/NDL',
        '/NJH',
        '/NJS',
        '/NP',
        '/XD',
        '.git',
        'target'
    )
    & $RobocopyPath @arguments | Out-Null
    $exitCode = $LASTEXITCODE
    if ($exitCode -gt 7) {
        throw "Source build snapshot failed with robocopy exit code $exitCode."
    }

    return [pscustomobject]@{
        source = $source
        destination = $destination
        command = "$RobocopyPath $($arguments -join ' ')"
        exitCode = $exitCode
    }
}

function New-EveryArrowCommittedBuildSnapshot {
    param(
        [Parameter(Mandatory)][string]$SourceRoot,
        [Parameter(Mandatory)][string]$DestinationRoot,
        [string]$GitPath = '',
        [string]$TarPath = ''
    )

    $source = [IO.Path]::GetFullPath($SourceRoot).TrimEnd('\')
    $destination = [IO.Path]::GetFullPath($DestinationRoot).TrimEnd('\')
    if (!(Test-Path -LiteralPath (Join-Path $source '.git'))) {
        throw "Git repository was not found: $source"
    }
    if ($destination.Equals($source, [StringComparison]::OrdinalIgnoreCase)) {
        throw 'The committed build snapshot cannot replace the source repository.'
    }
    if (Test-Path -LiteralPath $destination) {
        throw "Build snapshot destination already exists: $destination"
    }
    if ([string]::IsNullOrWhiteSpace($GitPath)) {
        $GitPath = (Get-Command git.exe -ErrorAction Stop).Source
    }
    if ([string]::IsNullOrWhiteSpace($TarPath)) {
        $TarPath = (Get-Command tar.exe -ErrorAction Stop).Source
    }

    $parent = Split-Path -Parent $destination
    New-Item -ItemType Directory -Force -Path $parent | Out-Null
    New-Item -ItemType Directory -Force -Path $destination | Out-Null
    $archivePath = Join-Path $parent ("{0}.tar" -f (Split-Path -Leaf $destination))

    try {
        & $GitPath -C $source archive --format=tar "--output=$archivePath" HEAD
        if ($LASTEXITCODE -ne 0) {
            throw "Committed source archive failed with git exit code $LASTEXITCODE."
        }

        & $TarPath -xf $archivePath -C $destination
        if ($LASTEXITCODE -ne 0) {
            throw "Committed source extraction failed with tar exit code $LASTEXITCODE."
        }
    } catch {
        if (Test-Path -LiteralPath $destination) {
            Remove-Item -LiteralPath $destination -Recurse -Force
        }
        throw
    } finally {
        if (Test-Path -LiteralPath $archivePath) {
            Remove-Item -LiteralPath $archivePath -Force
        }
    }

    return [pscustomobject]@{
        source = $source
        destination = $destination
        command = "$GitPath -C $source archive HEAD | $TarPath -xf - -C $destination"
        commit = (& $GitPath -C $source rev-parse HEAD).Trim()
    }
}

function Get-OptionalPropertyValue {
    param(
        [Parameter(Mandatory)][object]$Object,
        [Parameter(Mandatory)][string]$Name
    )
    $property = $Object.PSObject.Properties[$Name]
    if ($null -eq $property) {
        return $null
    }
    return $property.Value
}

function Get-CanonicalPath {
    param(
        [Parameter(Mandatory)]
        [string]$Path,
        [switch]$AllowMissing
    )

    if (Test-Path -LiteralPath $Path) {
        return (Resolve-Path -LiteralPath $Path).Path.TrimEnd([IO.Path]::DirectorySeparatorChar)
    }
    if (!$AllowMissing) {
        throw "Required path was not found: $Path"
    }
    return [IO.Path]::GetFullPath($Path).TrimEnd([IO.Path]::DirectorySeparatorChar)
}

function Assert-PathWithinRoot {
    param(
        [Parameter(Mandatory)]
        [string]$Root,
        [Parameter(Mandatory)]
        [string]$Path
    )

    $canonicalRoot = Get-CanonicalPath -Path $Root
    $canonicalPath = Get-CanonicalPath -Path $Path -AllowMissing
    $prefix = "$canonicalRoot$([IO.Path]::DirectorySeparatorChar)"
    if (!$canonicalPath.StartsWith($prefix, [StringComparison]::OrdinalIgnoreCase)) {
        throw "Path escapes the approved root '$canonicalRoot': $canonicalPath"
    }
    return $canonicalPath
}

function Assert-GeneratedInstallRoot {
    param([Parameter(Mandatory)][string]$InstallRoot)

    $root = Get-CanonicalPath -Path $InstallRoot
    foreach ($relativePath in @(
        "docker-compose.yml",
        ".env",
        (Join-Path "docker" "plugin-jars"),
        (Join-Path "docker" (Join-Path "config" "ea.env"))
    )) {
        $candidate = Join-Path $root $relativePath
        if (!(Test-Path -LiteralPath $candidate)) {
            throw "The selected folder is not a generated EveryArrow installation; missing $relativePath under $root."
        }
    }
    return $root
}

function Get-PluginRuntimeId {
    param([Parameter(Mandatory)][pscustomobject]$Plugin)

    $runtimeId = ([string](Get-OptionalPropertyValue -Object $Plugin -Name "runtimeId")).Trim()
    if ([string]::IsNullOrWhiteSpace($runtimeId)) {
        return ([string]$Plugin.name).Trim()
    }
    return $runtimeId
}

function Resolve-EveryArrowSurface {
    param(
        [Parameter(Mandatory)][string]$ProductRoot,
        [Parameter(Mandatory)][string]$Surface
    )

    $root = Get-CanonicalPath -Path $ProductRoot
    $surfaceName = if ($Surface.EndsWith(".json", [StringComparison]::OrdinalIgnoreCase)) {
        $Surface
    } else {
        "$Surface.json"
    }
    $manifestPath = Join-Path $root "builds\event-manager-surfaces\$surfaceName"
    if (!(Test-Path -LiteralPath $manifestPath)) {
        throw "Event Manager surface manifest was not found: $manifestPath"
    }

    $manifest = Get-Content -LiteralPath $manifestPath -Raw | ConvertFrom-Json
    $plugins = @()
    $seenRuntimeIds = [Collections.Generic.HashSet[string]]::new([StringComparer]::OrdinalIgnoreCase)
    foreach ($plugin in @($manifest.plugins)) {
        $name = ([string]$plugin.name).Trim()
        $runtimeId = Get-PluginRuntimeId -Plugin $plugin
        $artifactId = ([string](Get-OptionalPropertyValue -Object $plugin -Name "artifactId")).Trim()
        if ([string]::IsNullOrWhiteSpace($artifactId)) {
            $artifactId = $name
        }
        if ([string]::IsNullOrWhiteSpace($name) -or [string]::IsNullOrWhiteSpace($runtimeId)) {
            throw "Surface '$($manifest.surfaceId)' contains a plugin without a name or runtime id."
        }
        if (!$seenRuntimeIds.Add($runtimeId)) {
            throw "Surface '$($manifest.surfaceId)' contains duplicate runtime id '$runtimeId'."
        }

        $source = ([string]$plugin.source).Trim().Replace("/", [IO.Path]::DirectorySeparatorChar)
        $prefix = "plugins$([IO.Path]::DirectorySeparatorChar)"
        if (!$source.StartsWith($prefix, [StringComparison]::OrdinalIgnoreCase)) {
            throw "Plugin '$name' has unsupported source '$source'; expected a product-relative plugins/ source."
        }
        $pluginRoot = Assert-PathWithinRoot -Root $root -Path (Join-Path $root $source)
        $pom = Join-Path $pluginRoot "pom.xml"
        $pluginDocument = Join-Path $pluginRoot "src\main\resources\META-INF\everyarrow\plugin.json"
        foreach ($requiredPath in @($pom, $pluginDocument)) {
            if (!(Test-Path -LiteralPath $requiredPath)) {
                throw "Plugin '$name' is missing required build input: $requiredPath"
            }
        }
        $document = Get-Content -LiteralPath $pluginDocument -Raw | ConvertFrom-Json
        $documentRuntimeId = ([string]$document.plugin.id).Trim()
        if ($documentRuntimeId -ne $runtimeId) {
            throw "Surface runtime id '$runtimeId' does not match plugin '$name' manifest id '$documentRuntimeId'."
        }

        $plugins += [pscustomobject]@{
            name = $name
            runtimeId = $runtimeId
            artifactId = $artifactId
            required = [bool](Get-OptionalPropertyValue -Object $plugin -Name "required")
            source = $source.Replace([IO.Path]::DirectorySeparatorChar, "/")
            root = $pluginRoot
            pom = $pom
            document = $pluginDocument
        }
    }
    if ($plugins.Count -eq 0) {
        throw "Surface '$($manifest.surfaceId)' contains no plugins."
    }

    return [pscustomobject]@{
        surfaceId = ([string]$manifest.surfaceId).Trim()
        manifestPath = (Resolve-Path -LiteralPath $manifestPath).Path
        plugins = $plugins
    }
}

function Resolve-SingleJar {
    param(
        [Parameter(Mandatory)][string]$TargetDirectory,
        [Parameter(Mandatory)][string]$ArtifactId,
        [switch]$PreferShaded,
        [switch]$PreferExactName
    )

    if (!(Test-Path -LiteralPath $TargetDirectory)) {
        throw "Artifact target directory was not found: $TargetDirectory"
    }
    $jars = @(Get-ChildItem -LiteralPath $TargetDirectory -Filter "$ArtifactId*.jar" -File |
        Where-Object {
            $_.Name -notlike "original-*" -and
            $_.Name -notlike "*-sources.jar" -and
            $_.Name -notlike "*-javadoc.jar" -and
            $_.Name -notlike "*-tests.jar"
        })
    if ($PreferShaded) {
        $shaded = @($jars | Where-Object { $_.Name -like "*-shaded.jar" })
        if ($shaded.Count -eq 1) {
            return $shaded[0].FullName
        }
        if ($shaded.Count -gt 1) {
            throw "Expected one shaded JAR for '$ArtifactId' under $TargetDirectory; found $($shaded.Count)."
        }
    }
    if ($PreferExactName) {
        $exact = @($jars | Where-Object { $_.Name -eq "$ArtifactId.jar" })
        if ($exact.Count -eq 1) {
            return $exact[0].FullName
        }
        throw "Expected the runtime JAR '$ArtifactId.jar' under $TargetDirectory; found $($exact.Count)."
    }
    if ($jars.Count -ne 1) {
        throw "Expected one runtime JAR for '$ArtifactId' under $TargetDirectory; found $($jars.Count)."
    }
    return $jars[0].FullName
}

function Get-FileSha256 {
    param([Parameter(Mandatory)][string]$Path)
    if (!(Test-Path -LiteralPath $Path -PathType Leaf)) {
        throw "Cannot hash missing file: $Path"
    }
    return (Get-FileHash -LiteralPath $Path -Algorithm SHA256).Hash.ToLowerInvariant()
}

function New-PluginIntegrityDocument {
    param([Parameter(Mandatory)][object[]]$Artifacts)

    $jars = [ordered]@{}
    foreach ($artifact in $Artifacts | Sort-Object runtimeId, fileName) {
        $key = "$($artifact.runtimeId)/$($artifact.fileName)"
        if ($jars.Contains($key)) {
            throw "Duplicate plugin integrity entry: $key"
        }
        $jars[$key] = ([string]$artifact.sha256).ToLowerInvariant()
    }
    return [ordered]@{
        schemaVersion = 1
        algorithm = "SHA-256"
        jars = $jars
    }
}

function Set-DotEnvValue {
    param(
        [Parameter(Mandatory)][string]$Path,
        [Parameter(Mandatory)][string]$Name,
        [Parameter(Mandatory)][AllowEmptyString()][string]$Value
    )

    if (!(Test-Path -LiteralPath $Path -PathType Leaf)) {
        throw "Environment file was not found: $Path"
    }
    $lines = [Collections.Generic.List[string]]::new()
    $found = $false
    foreach ($line in Get-Content -LiteralPath $Path) {
        if ($line -match "^$([regex]::Escape($Name))=") {
            if (!$found) {
                $lines.Add("$Name=$Value")
                $found = $true
            }
        } else {
            $lines.Add($line)
        }
    }
    if (!$found) {
        $lines.Add("$Name=$Value")
    }
    [IO.File]::WriteAllLines((Get-CanonicalPath -Path $Path), $lines, [Text.UTF8Encoding]::new($false))
}

function Copy-FileAtomically {
    param(
        [Parameter(Mandatory)][string]$Source,
        [Parameter(Mandatory)][string]$Destination,
        [Parameter(Mandatory)][string]$ApprovedRoot
    )

    if (!(Test-Path -LiteralPath $Source -PathType Leaf)) {
        throw "Artifact source was not found: $Source"
    }
    $safeDestination = Assert-PathWithinRoot -Root $ApprovedRoot -Path $Destination
    $destinationDirectory = Split-Path -Parent $safeDestination
    New-Item -ItemType Directory -Force -Path $destinationDirectory | Out-Null
    $temporary = "$safeDestination.repackage-$PID"
    Copy-Item -LiteralPath $Source -Destination $temporary -Force
    Move-Item -LiteralPath $temporary -Destination $safeDestination -Force
}

function Publish-EveryArrowDemoConnectionManifest {
    param(
        [Parameter(Mandatory)][string]$ProductRoot,
        [Parameter(Mandatory)][string]$InstallRoot
    )

    $source = Join-Path $ProductRoot "builds\everyarrow-installer\demo\adventureworks-connections.json"
    if (!(Test-Path -LiteralPath $source -PathType Leaf)) {
        throw "AdventureWorks connection manifest was not found in the committed installer source: $source"
    }
    $relativePath = "demo\adventureworks-connections.json"
    $destination = Join-Path $InstallRoot $relativePath
    Copy-FileAtomically -Source $source -Destination $destination -ApprovedRoot $InstallRoot
    return [pscustomobject][ordered]@{
        relativePath = $relativePath.Replace('\', '/')
        path = (Resolve-Path -LiteralPath $destination).Path
        sha256 = Get-FileSha256 -Path $destination
    }
}

function Set-EveryArrowDittoeRunnerDockerConfiguration {
    param(
        [Parameter(Mandatory)][string]$InstallRoot,
        [string]$RunnerWorkingDirectory = "/workspace/.tmp/dittoe-runner"
    )

    $root = Assert-GeneratedInstallRoot -InstallRoot $InstallRoot
    $configurationPath = Join-Path $root "docker\runner\dittoe-runner.json"
    if (!(Test-Path -LiteralPath $configurationPath -PathType Leaf)) {
        throw "DITTOE runner configuration was not found: $configurationPath"
    }
    if (!$RunnerWorkingDirectory.StartsWith('/workspace/.tmp/', [StringComparison]::Ordinal)) {
        throw "The Docker DITTOE runner working directory must be an isolated child of /workspace/.tmp/."
    }

    try {
        $configuration = Get-Content -LiteralPath $configurationPath -Raw | ConvertFrom-Json
    } catch {
        throw "DITTOE runner configuration is not valid JSON: $($_.Exception.Message)"
    }
    if ($null -eq $configuration -or $configuration -isnot [pscustomobject]) {
        throw "DITTOE runner configuration must be a JSON object: $configurationPath"
    }

    $runnerId = if ($null -ne $configuration.PSObject.Properties['runnerId'] -and
        ![string]::IsNullOrWhiteSpace([string]$configuration.runnerId)) {
        [string]$configuration.runnerId
    } elseif ($null -ne $configuration.PSObject.Properties['localInstanceId'] -and
        ![string]::IsNullOrWhiteSpace([string]$configuration.localInstanceId)) {
        [string]$configuration.localInstanceId
    } elseif ($null -ne $configuration.PSObject.Properties['amq'] -and
        $null -ne $configuration.amq -and
        $null -ne $configuration.amq.PSObject.Properties['queueName'] -and
        ![string]::IsNullOrWhiteSpace([string]$configuration.amq.queueName)) {
        [string]$configuration.amq.queueName
    } else {
        'everyarrow-docker-runner'
    }

    foreach ($entry in ([ordered]@{
        provider = 'DOCKER'
        runnerId = $runnerId
        runnerWorkingDirectory = $RunnerWorkingDirectory
        dittoeSwarmTempDirectory = '/workspace/.tmp'
        consoleSocketAddress = 'event-manager'
    }).GetEnumerator()) {
        $property = $configuration.PSObject.Properties[[string]$entry.Key]
        if ($null -eq $property) {
            $configuration | Add-Member -NotePropertyName ([string]$entry.Key) -NotePropertyValue $entry.Value
        } else {
            $property.Value = $entry.Value
        }
    }
    foreach ($legacyProperty in @('localInstanceId', 'tapControllerTempDirectory')) {
        if ($null -ne $configuration.PSObject.Properties[$legacyProperty]) {
            $configuration.PSObject.Properties.Remove($legacyProperty)
        }
    }

    if ($null -eq $configuration.PSObject.Properties['amq'] -or
        $null -eq $configuration.amq -or
        $configuration.amq -isnot [pscustomobject]) {
        throw "DITTOE runner configuration must contain an amq object: $configurationPath"
    }
    $queueNameProperty = $configuration.amq.PSObject.Properties['queueName']
    if ($null -eq $queueNameProperty) {
        $configuration.amq | Add-Member -NotePropertyName 'queueName' -NotePropertyValue $runnerId
    } else {
        $queueNameProperty.Value = $runnerId
    }

    $temporaryPath = "$configurationPath.repackage-$PID"
    try {
        [IO.File]::WriteAllText(
            $temporaryPath,
            ($configuration | ConvertTo-Json -Depth 100),
            [Text.UTF8Encoding]::new($false)
        )
        Move-Item -LiteralPath $temporaryPath -Destination $configurationPath -Force
    } finally {
        if (Test-Path -LiteralPath $temporaryPath) {
            Remove-Item -LiteralPath $temporaryPath -Force
        }
    }

    return [pscustomobject][ordered]@{
        relativePath = 'docker/runner/dittoe-runner.json'
        path = (Resolve-Path -LiteralPath $configurationPath).Path
        runnerId = $runnerId
        runnerWorkingDirectory = $RunnerWorkingDirectory
        sha256 = Get-FileSha256 -Path $configurationPath
    }
}

Export-ModuleMember -Function @(
    "Assert-GeneratedInstallRoot",
    "Assert-PathWithinRoot",
    "Copy-FileAtomically",
    "Get-CanonicalPath",
    "Get-FileSha256",
    "Get-EveryArrowGitDirtyFiles",
    "New-EveryArrowCommittedBuildSnapshot",
    "New-EveryArrowSourceBuildSnapshot",
    "New-PluginIntegrityDocument",
    "Publish-EveryArrowDemoConnectionManifest",
    "Set-EveryArrowDittoeRunnerDockerConfiguration",
    "Resolve-EveryArrowSurface",
    "Resolve-SingleJar",
    "Set-DotEnvValue"
)
