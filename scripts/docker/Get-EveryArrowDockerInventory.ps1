[CmdletBinding()]
param(
    [string]$ReleaseVersion = "0.6.1",
    [string]$InstallRoot = "",
    [string]$DockerPath = "",
    [string]$OutputRoot = "",
    [ValidateRange(5, 300)][int]$DockerTimeoutSeconds = 45
)

$ErrorActionPreference = "Stop"
Set-StrictMode -Version Latest

$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot "..\..")).Path
$configurationPath = Join-Path ([Environment]::GetFolderPath("LocalApplicationData")) "EveryArrow\ea-docker-local-release.json"

function Invoke-DockerText {
    param([Parameter(Mandatory)][string[]]$Arguments, [switch]$AllowFailure)

    $token = [guid]::NewGuid().ToString("N")
    $stdoutPath = Join-Path ([IO.Path]::GetTempPath()) "ea-docker-$token.out"
    $stderrPath = Join-Path ([IO.Path]::GetTempPath()) "ea-docker-$token.err"
    try {
        $quotedArguments = @($Arguments | ForEach-Object { '"' + ([string]$_).Replace('"', '\"') + '"' })
        $process = Start-Process -FilePath $DockerPath -ArgumentList ($quotedArguments -join " ") -NoNewWindow -PassThru `
            -RedirectStandardOutput $stdoutPath -RedirectStandardError $stderrPath
        if (!$process.WaitForExit($DockerTimeoutSeconds * 1000)) {
            $process.Kill()
            $process.WaitForExit()
            throw "Docker did not respond within $DockerTimeoutSeconds seconds: docker $($Arguments -join ' ')"
        }
        $process.WaitForExit()
        $process.Refresh()
        $stdoutValue = if (Test-Path -LiteralPath $stdoutPath) { Get-Content -LiteralPath $stdoutPath -Raw } else { "" }
        $stderrValue = if (Test-Path -LiteralPath $stderrPath) { Get-Content -LiteralPath $stderrPath -Raw } else { "" }
        $stdout = if ($null -eq $stdoutValue) { "" } else { ([string]$stdoutValue).Trim() }
        $stderr = if ($null -eq $stderrValue) { "" } else { ([string]$stderrValue).Trim() }
        if ($process.ExitCode -ne 0 -and !$AllowFailure) {
            throw "Docker command failed with exit code $($process.ExitCode): docker $($Arguments -join ' ')`n$stderr"
        }
        return [pscustomobject]@{ exitCode = $process.ExitCode; stdout = $stdout; stderr = $stderr }
    } finally {
        Remove-Item -LiteralPath $stdoutPath, $stderrPath -Force -ErrorAction SilentlyContinue
    }
}

function ConvertFrom-JsonLines {
    param([string]$Text)
    if ([string]::IsNullOrWhiteSpace($Text)) { return @() }
    return @($Text -split "`r?`n" | Where-Object { $_ } | ForEach-Object { $_ | ConvertFrom-Json })
}

function Get-DockerInspect {
    param([Parameter(Mandatory)][ValidateSet("container", "image", "volume", "network")][string]$Type)

    $listArguments = switch ($Type) {
        "container" { @("ps", "-a", "--no-trunc", "--format", "{{json .ID}}") }
        "image" { @("image", "ls", "-a", "--no-trunc", "--format", "{{json .ID}}") }
        "volume" { @("volume", "ls", "--format", "{{json .Name}}") }
        "network" { @("network", "ls", "--no-trunc", "--format", "{{json .ID}}") }
    }
    $identifiers = @(ConvertFrom-JsonLines (Invoke-DockerText $listArguments).stdout |
        ForEach-Object { [string]$_ } | Where-Object { $_ } | Sort-Object -Unique)
    if ($identifiers.Count -eq 0) { return @() }
    return @(((Invoke-DockerText (@($Type, "inspect") + $identifiers)).stdout | ConvertFrom-Json))
}

if ([string]::IsNullOrWhiteSpace($DockerPath)) {
    $DockerPath = (Get-Command docker.exe -ErrorAction Stop).Source
}
if ([string]::IsNullOrWhiteSpace($InstallRoot)) {
    $configuration = Get-Content -LiteralPath $configurationPath -Raw | ConvertFrom-Json
    $InstallRoot = [string]$configuration.installRoot
}
$InstallRoot = [IO.Path]::GetFullPath($InstallRoot)
$composePath = Join-Path $InstallRoot "docker-compose.yml"
$releaseRoot = Join-Path $InstallRoot "docker\application-releases"

$release = @(Get-ChildItem -LiteralPath $releaseRoot -Filter "release.json" -File -Recurse -ErrorAction SilentlyContinue |
    ForEach-Object { Get-Content -LiteralPath $_.FullName -Raw | ConvertFrom-Json } |
    Where-Object { [string]$_.releaseVersion -eq $ReleaseVersion -and [string]$_.status -eq "SUCCESS" } |
    Select-Object -First 1)
if ($release.Count -ne 1) {
    throw "Exactly one successful release manifest for $ReleaseVersion is required under $releaseRoot."
}

if ([string]::IsNullOrWhiteSpace($OutputRoot)) {
    $runId = (Get-Date).ToUniversalTime().ToString("yyyyMMddTHHmmssfffZ")
    $OutputRoot = Join-Path $repoRoot "target\docker-inventory\$runId"
}
$OutputRoot = [IO.Path]::GetFullPath($OutputRoot)
New-Item -ItemType Directory -Force -Path $OutputRoot | Out-Null

$server = (Invoke-DockerText @("version", "--format", "{{json .Server}}")).stdout | ConvertFrom-Json
$containers = @(Get-DockerInspect container)
$images = @(Get-DockerInspect image)
$volumes = @(Get-DockerInspect volume)
$networks = @(Get-DockerInspect network)

$containerInventory = @($containers | ForEach-Object {
    $labels = $_.Config.Labels
    [ordered]@{
        id = [string]$_.Id
        name = ([string]$_.Name).TrimStart("/")
        imageId = [string]$_.Image
        image = [string]$_.Config.Image
        status = [string]$_.State.Status
        composeProject = if ($null -eq $labels) { "" } else { [string]$labels.'com.docker.compose.project' }
        composeService = if ($null -eq $labels) { "" } else { [string]$labels.'com.docker.compose.service' }
        everyArrowReleaseId = if ($null -eq $labels) { "" } else { [string]$labels.'com.everyarrow.release-id' }
        mounts = @($_.Mounts | ForEach-Object {
            [ordered]@{
                type = [string]$_.Type
                name = [string]$_.Name
                source = [string]$_.Source
                destination = [string]$_.Destination
                readWrite = [bool]$_.RW
            }
        })
        networks = @($_.NetworkSettings.Networks.PSObject.Properties | ForEach-Object {
            [ordered]@{ name = $_.Name; id = [string]$_.Value.NetworkID; aliases = @($_.Value.Aliases) }
        })
    }
})

$imageInventory = @($images | ForEach-Object {
    $imageId = [string]$_.Id
    [ordered]@{
        id = $imageId
        parent = [string]$_.Parent
        repoTags = @($_.RepoTags)
        repoDigests = @($_.RepoDigests)
        created = [string]$_.Created
        sizeBytes = [int64]$_.Size
        usedByContainers = @($containerInventory | Where-Object { $_.imageId -eq $imageId } | ForEach-Object { $_.name })
    }
})

$volumeInventory = @($volumes | ForEach-Object {
    $volumeName = [string]$_.Name
    [ordered]@{
        name = $volumeName
        driver = [string]$_.Driver
        scope = [string]$_.Scope
        labels = $_.Labels
        usedByContainers = @($containerInventory | Where-Object {
            @($_.mounts | Where-Object { $_.type -eq "volume" -and $_.name -eq $volumeName }).Count -gt 0
        } | ForEach-Object { $_.name })
    }
})

$networkInventory = @($networks | ForEach-Object {
    $networkId = [string]$_.Id
    [ordered]@{
        id = $networkId
        name = [string]$_.Name
        driver = [string]$_.Driver
        scope = [string]$_.Scope
        labels = $_.Labels
        usedByContainers = @($containerInventory | Where-Object {
            @($_.networks | Where-Object { $_.id -eq $networkId }).Count -gt 0
        } | ForEach-Object { $_.name })
    }
})

$systemDf = Invoke-DockerText @("system", "df", "-v") -AllowFailure
$buildxDu = Invoke-DockerText @("buildx", "du") -AllowFailure
$result = [ordered]@{
    schemaVersion = 1
    issue = 46
    createdAt = (Get-Date).ToUniversalTime().ToString("o")
    release = [ordered]@{
        version = $ReleaseVersion
        id = [string]$release[0].releaseId
        composeProject = [string]$release[0].projectName
        services = @($release[0].services)
        images = @($release[0].images)
    }
    installRoot = $InstallRoot
    composePath = $composePath
    dockerServer = $server
    inventory = [ordered]@{
        containers = $containerInventory
        images = $imageInventory
        volumes = $volumeInventory
        networks = $networkInventory
    }
    diagnostics = [ordered]@{
        systemDfExitCode = $systemDf.exitCode
        systemDf = $systemDf.stdout
        systemDfError = $systemDf.stderr
        buildxDuExitCode = $buildxDu.exitCode
        buildxDu = $buildxDu.stdout
        buildxDuError = $buildxDu.stderr
    }
}

$resultPath = Join-Path $OutputRoot "docker-inventory.json"
[IO.File]::WriteAllText($resultPath, "$(($result | ConvertTo-Json -Depth 20))`n", [Text.UTF8Encoding]::new($false))

Write-Host "Docker inventory completed."
Write-Host "Release: $ReleaseVersion ($($release[0].projectName))"
Write-Host "Containers/images/volumes/networks: $($containerInventory.Count)/$($imageInventory.Count)/$($volumeInventory.Count)/$($networkInventory.Count)"
Write-Host "Result: $resultPath"
