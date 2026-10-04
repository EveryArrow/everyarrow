[CmdletBinding()]
param(
    [Parameter(Mandatory)][string]$InstallRoot,
    [string]$WorkspaceRoot = "",
    [string]$ProductRoot = "",
    [string]$DevelopmentAuthorityBundle = '',
    [switch]$DevelopmentCompile,
    [ValidateSet("everyarrow-public")]
    [string]$Surface = "everyarrow-public",
    [string]$MavenPath = "",
    [string]$MavenRepository = "",
    [switch]$SkipBuild,
    [switch]$SkipTests,
    [switch]$SkipConsole,
    [switch]$RunConsoleLint,
    [switch]$ContinueWithDockerActivation,
    [switch]$AllowDirty
)

$ErrorActionPreference = "Stop"
Set-StrictMode -Version Latest

$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot '..\..')).Path
Import-Module (Join-Path $PSScriptRoot "lib\EveryArrowDockerRepackage.psm1") -Force
Import-Module (Join-Path $PSScriptRoot "lib\EveryArrowDockerDatabaseUpgrade.psm1") -Force
Import-Module (Join-Path $PSScriptRoot "lib\EveryArrowDockerSourceBuild.psm1") -Force
Import-Module (Join-Path $PSScriptRoot "lib\EveryArrowDockerAdventureWorks.psm1") -Force

if ([string]::IsNullOrWhiteSpace($WorkspaceRoot)) {
    $WorkspaceRoot = Split-Path -Parent $repoRoot
}
$WorkspaceRoot = Get-CanonicalPath -Path $WorkspaceRoot
$ProductRoot = if ([string]::IsNullOrWhiteSpace($ProductRoot)) { $repoRoot } else { Get-CanonicalPath -Path $ProductRoot }
$InstallRoot = Assert-GeneratedInstallRoot -InstallRoot $InstallRoot
if (($DevelopmentCompile -or ![string]::IsNullOrWhiteSpace($DevelopmentAuthorityBundle)) -and
    !(Test-Path -LiteralPath (Join-Path $InstallRoot '.everyarrow-development-build') -PathType Leaf)) {
    throw 'Development source plans require a separate generated installation marked .everyarrow-development-build.'
}

$repositories = [ordered]@{ "everyarrow" = $ProductRoot }
$releasePathspecs = [ordered]@{ "everyarrow" = @('.') }
$runId = (Get-Date).ToUniversalTime().ToString("yyyyMMddTHHmmssfffZ")
$runRoot = Join-Path $repoRoot "target\local-docker-repackage\$runId"
$sourceSnapshotRoot = Join-Path $runRoot "source"
$packageRoot = Join-Path $runRoot "package"
$resultPath = Join-Path $runRoot "local-docker-repackage-result.json"
New-Item -ItemType Directory -Force -Path $packageRoot | Out-Null

$startedAt = (Get-Date).ToUniversalTime()
$steps = [Collections.Generic.List[object]]::new()
$databaseUpgradePackage = $null
$adventureWorksSeedPackage = $null
$repositoryStates = @()

function Add-StepResult {
    param(
        [Parameter(Mandatory)][string]$Label,
        [Parameter(Mandatory)][string]$Command,
        [Parameter(Mandatory)][datetime]$Started,
        [Parameter(Mandatory)][bool]$Succeeded
    )

    $steps.Add([ordered]@{
        label = $Label
        command = $Command
        startedAt = $Started.ToString("o")
        finishedAt = (Get-Date).ToUniversalTime().ToString("o")
        succeeded = $Succeeded
    })
}

function Get-RepositoryState {
    param(
        [Parameter(Mandatory)][string]$Name,
        [Parameter(Mandatory)][string]$Root,
        [Parameter(Mandatory)][string[]]$ReleasePathspec
    )

    $branch = (& git.exe -C $Root branch --show-current | Out-String).Trim()
    if ($LASTEXITCODE -ne 0) { throw "Could not resolve branch for $Name." }
    $sha = (& git.exe -C $Root rev-parse HEAD | Out-String).Trim()
    if ($LASTEXITCODE -ne 0) { throw "Could not resolve HEAD for $Name." }
    $dirtyFiles = @(Get-EveryArrowGitDirtyFiles -Repository $Root -Pathspec @('.'))
    $releaseDirtyFiles = @(Get-EveryArrowGitDirtyFiles -Repository $Root -Pathspec $ReleasePathspec)
    return [pscustomobject][ordered]@{
        name = $Name
        root = $Root
        branch = $branch
        sha = $sha
        dirty = $dirtyFiles.Count -gt 0
        dirtyFiles = @($dirtyFiles)
        releaseDirty = $releaseDirtyFiles.Count -gt 0
        releaseDirtyFiles = @($releaseDirtyFiles)
    }
}

function New-CommittedSnapshot {
    param([Parameter(Mandatory)][string]$Name, [Parameter(Mandatory)][string]$Root)

    $destination = Join-Path $sourceSnapshotRoot $Name
    $started = (Get-Date).ToUniversalTime()
    try {
        $snapshot = New-EveryArrowCommittedBuildSnapshot -SourceRoot $Root -DestinationRoot $destination
        Add-StepResult -Label "source:$Name" -Command $snapshot.command -Started $started -Succeeded $true
        return $destination
    } catch {
        Add-StepResult -Label "source:$Name" -Command "git -C $Root archive HEAD" -Started $started -Succeeded $false
        throw
    }
}

function Write-JsonAtomically {
    param([Parameter(Mandatory)]$Value, [Parameter(Mandatory)][string]$Destination)

    $temporary = Join-Path $packageRoot ([IO.Path]::GetFileName($Destination))
    [IO.File]::WriteAllText(
        $temporary,
        "$(($Value | ConvertTo-Json -Depth 20))`n",
        [Text.UTF8Encoding]::new($false)
    )
    Copy-FileAtomically -Source $temporary -Destination $Destination -ApprovedRoot $InstallRoot
}

function Write-RunResult {
    param([ValidateSet("SUCCESS", "FAILED")][string]$Status, [string]$Failure = "")

    $result = [ordered]@{
        schemaVersion = 2
        issues = @(51, 55, 60, 61)
        status = $Status
        startedAt = $startedAt.ToString("o")
        finishedAt = (Get-Date).ToUniversalTime().ToString("o")
        surfaceId = $Surface
        sourceMode = "committed-source-snapshots"
        dockerOwnsCompilation = $true
        skipBuildRequested = [bool]$SkipBuild
        skipTests = [bool]$SkipTests
        consoleIncluded = !$SkipConsole
        consoleLintRequested = [bool]$RunConsoleLint
        installRoot = $InstallRoot
        repositories = @($repositoryStates)
        steps = @($steps)
        databaseUpgrades = if ($null -eq $databaseUpgradePackage) { $null } else {
            [ordered]@{
                database = $databaseUpgradePackage.database
                packageRoot = $databaseUpgradePackage.root
                migrationCount = @($databaseUpgradePackage.migrations).Count
            }
        }
        resultPath = $resultPath
        failure = $Failure
    }
    New-Item -ItemType Directory -Force -Path (Split-Path -Parent $resultPath) | Out-Null
    [IO.File]::WriteAllText($resultPath, "$(($result | ConvertTo-Json -Depth 20))`n", [Text.UTF8Encoding]::new($false))
    return $result
}

try {
    if ($SkipConsole) {
        throw "-SkipConsole is not valid for a complete application release. Use the stage controller to rebuild only the component you intend to change."
    }
    if ($SkipBuild) {
        Write-Warning "-SkipBuild is obsolete: Docker now owns compilation. Existing successful image stages are reused by the resumable controller."
    }
    if (![string]::IsNullOrWhiteSpace($MavenPath) -or ![string]::IsNullOrWhiteSpace($MavenRepository)) {
        Write-Warning "Host Maven settings are ignored because Maven now runs only inside the pinned Docker builder."
    }

    $repositoryStates = @($repositories.GetEnumerator() | ForEach-Object {
        Get-RepositoryState -Name ([string]$_.Key) -Root ([string]$_.Value) -ReleasePathspec $releasePathspecs[$_.Key]
    })
    $dirtyRepositories = @($repositoryStates | Where-Object { $_.releaseDirty })
    if ($dirtyRepositories.Count -gt 0 -and !$AllowDirty) {
        $details = @($dirtyRepositories | ForEach-Object {
            "$($_.name): $(@($_.releaseDirtyFiles) -join ', ')"
        }) -join [Environment]::NewLine
        throw "Release source contains uncommitted changes. Commit or intentionally discard them before releasing; the release script never commits code automatically.$([Environment]::NewLine)$details"
    }
    if ($dirtyRepositories.Count -gt 0) {
        Write-Warning "-AllowDirty was specified. Dirty files remain excluded; Docker will build the committed HEAD snapshots only."
    }

    $productSnapshot = New-CommittedSnapshot -Name "everyarrow" -Root $repositories["everyarrow"]
    $trustProfile = 'Production'
    $developmentTrustSha256 = $null
    if ($DevelopmentCompile -and $DevelopmentAuthorityBundle) { throw 'Choose unprovisioned compile or provisioned development trust.' }
    if ($DevelopmentCompile -or ![string]::IsNullOrWhiteSpace($DevelopmentAuthorityBundle)) {
        $trustProfile = 'Development'
        $authorizationRoot = Join-Path $productSnapshot 'installation-authorization'
        # Copy only the reviewed public JSON, never its directory or issuer environment.
        $destination = Join-Path $authorizationRoot 'src/main/resources/META-INF/everyarrow/installation-authority.json'
        if ($DevelopmentCompile) {
            [IO.File]::WriteAllText($destination, '{"version":1,"issuer":"EveryArrow","environment":"development","compilationOnly":true,"endpoint":null,"keys":[]}', [Text.UTF8Encoding]::new($false))
        } else {
            Assert-EveryArrowInstallationAuthority -ModuleRoot $authorizationRoot -Profile Development -BundlePath $DevelopmentAuthorityBundle
            Copy-Item -LiteralPath $DevelopmentAuthorityBundle -Destination $destination
        }
        Assert-EveryArrowInstallationAuthority -ModuleRoot $authorizationRoot -Profile Development
        $developmentTrustSha256 = (Get-FileHash -LiteralPath $destination -Algorithm SHA256).Hash
    }
    $demoConnectionManifest = Publish-EveryArrowDemoConnectionManifest `
        -ProductRoot $productSnapshot `
        -InstallRoot $InstallRoot
    $adventureWorksSeedPackage = Publish-EveryArrowAdventureWorksSeedPackage `
        -ProductRoot $productSnapshot `
        -InstallRoot $InstallRoot

    $surfaceDefinition = Resolve-EveryArrowSurface -ProductRoot $productSnapshot -Surface $Surface
    $plugins = @($surfaceDefinition.plugins | ForEach-Object {
        $relativePath = Get-EveryArrowRelativeChildPath -ParentPath $productSnapshot -ChildPath ([string]$_.root)
        [ordered]@{
            runtimeId = [string]$_.runtimeId
            artifactId = [string]$_.artifactId
            sourceDirectory = Split-Path -Leaf $relativePath
            required = [bool]$_.required
            source = ([string]$_.source)
            snapshotPath = Join-Path $productSnapshot $relativePath
        }
    })

    $databaseUpgradePackage = Publish-EveryArrowDatabaseUpgradePackage `
        -ManifestPath (Join-Path $productSnapshot "scripts\database-upgrades\everyarrow-docker-manifest.json") `
        -RepositoryRoot $productSnapshot `
        -InstallRoot $InstallRoot

    $runtimeIds = @($plugins | ForEach-Object { [string]$_.runtimeId })
    $requiredRuntimeIds = @($plugins | Where-Object { $_.required } | ForEach-Object { [string]$_.runtimeId })
    Set-DotEnvValue -Path (Join-Path $InstallRoot ".env") -Name "EVERYARROW_PLUGINS" -Value ($runtimeIds -join ",")
    Set-DotEnvValue -Path (Join-Path $InstallRoot "docker\config\ea.env") -Name "EA_REQUIRED_PLUGIN_IDS" -Value ($requiredRuntimeIds -join ",")
    $runnerConfiguration = Set-EveryArrowDittoeRunnerDockerConfiguration -InstallRoot $InstallRoot

    $sourceBuild = [ordered]@{
        schemaVersion = 2
        owner = "docker-buildkit"
        trustProfile = $trustProfile
        developmentTrustSha256 = $developmentTrustSha256
        contextMode = "named-contexts"
        runTests = !$SkipTests
        runConsoleLint = [bool]$RunConsoleLint
        snapshots = [ordered]@{
            product = $productSnapshot
            installationAuthorization = Join-Path $productSnapshot "installation-authorization"
            console = Join-Path $productSnapshot "console"
            dittoeRunner = Join-Path $productSnapshot "tools\Java\dittoe-runner"
        }
        plugins = $plugins
        builderImages = Get-EveryArrowDockerSourceBuildImages
    }
    $localManifest = [ordered]@{
        schemaVersion = 2
        issues = @(51, 55, 60, 61, 69)
        generatedAt = (Get-Date).ToUniversalTime().ToString("o")
        source = "committed-source-snapshots"
        dockerOwnsCompilation = $true
        surfaceId = [string]$surfaceDefinition.surfaceId
        surfaceManifestSha256 = Get-FileSha256 -Path $surfaceDefinition.manifestPath
        repositories = @($repositoryStates | ForEach-Object {
            [ordered]@{ name = $_.name; root = $_.root; branch = $_.branch; sha = $_.sha; dirty = $_.dirty }
        })
        sourceBuild = $sourceBuild
        demo = [ordered]@{
            adventureWorksConnections = [ordered]@{
                path = $demoConnectionManifest.relativePath
                sha256 = $demoConnectionManifest.sha256
            }
            adventureWorksSeed = [ordered]@{
                path = 'docker/demo/adventureworks/manifest.json'
                compressedSha256 = $adventureWorksSeedPackage.compressedSha256
                tableCount = [int]$adventureWorksSeedPackage.expected.tableCount
                rowCount = [long]$adventureWorksSeedPackage.expected.rowCount
            }
        }
        runner = [ordered]@{
            configurationPath = $runnerConfiguration.relativePath
            configurationSha256 = $runnerConfiguration.sha256
            workingDirectory = $runnerConfiguration.runnerWorkingDirectory
        }
        artifacts = @()
        databaseUpgrades = [ordered]@{
            database = $databaseUpgradePackage.database
            migrationCount = @($databaseUpgradePackage.migrations).Count
            migrations = @($databaseUpgradePackage.migrations | ForEach-Object {
                [ordered]@{ id = $_.id; sha256 = $_.sha256 }
            })
        }
        applicationReleaseRetention = 2
    }
    Write-JsonAtomically -Value $localManifest -Destination (Join-Path $InstallRoot "docker\local-artifact-manifest.json")

    Write-RunResult -Status "SUCCESS" | Out-Null
    Write-Host "Committed Docker source plan completed."
    Write-Host "Surface: $($surfaceDefinition.surfaceId)"
    Write-Host "Docker owns Maven, plugin, runner, and Console compilation."
    Write-Host "Result: $resultPath"
    if (!$ContinueWithDockerActivation) {
        Write-Host "Run the application-release stage to build images from these snapshots."
    }
} catch {
    $failure = $_.Exception.Message
    try { Write-RunResult -Status "FAILED" -Failure $failure | Out-Null } catch { }
    [Console]::Error.WriteLine("$failure Result: $resultPath")
    exit 1
}
