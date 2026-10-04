[CmdletBinding()]
param(
    [Parameter(Mandatory)][string]$ArtifactDirectory,
    [Parameter(Mandatory)][string]$ReleaseVersion,
    [Parameter(Mandatory)][string]$ArtifactBucket,
    [Parameter(Mandatory)][string]$BaseAmiId,
    [Parameter(Mandatory)][string]$BuilderInstanceProfile,
    [Parameter(Mandatory)][string]$BuilderSecurityGroup,
    [Parameter(Mandatory)][string]$BuilderSubnetId,
    [string]$ArtifactPrefix = 'everyarrow/releases/dittoe-runner',
    [string]$AwsProfile = 'default',
    [string]$AwsRegion = 'us-east-1',
    [string]$BuilderInstanceType = 't3.small',
    [string]$AwsPath = '',
    [string]$ResultPath = '',
    [switch]$PlanOnly,
    [switch]$NoCompletionTone
)

$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest

$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot '..\..')).Path
Import-Module (Join-Path $PSScriptRoot 'lib\EveryArrowDittoeRunnerArtifact.psm1') -Force

if ([string]::IsNullOrWhiteSpace($ResultPath)) {
    $releaseId = $ReleaseVersion.Replace('.', '-')
    $ResultPath = Join-Path $repoRoot "target\dittoe-runner-ami\$releaseId\result.json"
}
$ResultPath = [IO.Path]::GetFullPath($ResultPath)
$artifact = Assert-EveryArrowDittoeRunnerArtifact `
    -ForDistribution `
    -Directory $ArtifactDirectory `
    -ReleaseVersion $ReleaseVersion

foreach ($value in @(
    @{ name = 'ArtifactBucket'; value = $ArtifactBucket },
    @{ name = 'BaseAmiId'; value = $BaseAmiId },
    @{ name = 'BuilderInstanceProfile'; value = $BuilderInstanceProfile },
    @{ name = 'BuilderSecurityGroup'; value = $BuilderSecurityGroup },
    @{ name = 'BuilderSubnetId'; value = $BuilderSubnetId },
    @{ name = 'AwsProfile'; value = $AwsProfile },
    @{ name = 'AwsRegion'; value = $AwsRegion }
)) {
    if ([string]::IsNullOrWhiteSpace([string]$value.value)) {
        throw "$($value.name) must not be blank."
    }
}
if ($ArtifactBucket -notmatch '^[a-z0-9][a-z0-9.-]{1,61}[a-z0-9]$') {
    throw 'ArtifactBucket is not a valid S3 bucket name.'
}
if ($ArtifactPrefix.Contains('..') -or $ArtifactPrefix.StartsWith('/') -or $ArtifactPrefix.EndsWith('/')) {
    throw 'ArtifactPrefix must be a relative S3 prefix without parent traversal or surrounding slashes.'
}

$sha256 = [string]$artifact.sha256
$packageSha256 = [string]$artifact.packageSha256
$artifactKeyRoot = "$ArtifactPrefix/$ReleaseVersion/$packageSha256"
$artifactKey = "$artifactKeyRoot/dittoe-runner.jar"
$manifestKey = "$artifactKeyRoot/dittoe-runner.manifest.json"
$checksumKey = "$artifactKeyRoot/dittoe-runner.jar.sha256"
$packageChecksumKey = "$artifactKeyRoot/dittoe-runner.package.sha256"
$amiName = "everyarrow-dittoe-runner-$($ReleaseVersion.Replace('.', '-'))-$($packageSha256.Substring(0, 12))"
$resultDirectory = Split-Path -Parent $ResultPath
New-Item -ItemType Directory -Path $resultDirectory -Force | Out-Null
$userDataPath = Join-Path $resultDirectory 'ami-builder-user-data.sh'

function ConvertTo-ShellSingleQuoted {
    param([Parameter(Mandatory)][string]$Value)
    if ($Value -match '[\x00\r\n]') {
        throw 'AMI publication values may not contain nulls or line breaks.'
    }
    return "'" + $Value.Replace("'", "'\''") + "'"
}

$runtimeConfig = [ordered]@{
    provider = 'EC2'
    idleMinutes = 5
    runnerWorkingDirectory = '/home/ec2-user/dittoe-runner/work'
    pipelineThreads = 1
    shutdownGraceSeconds = 300
    shutdownTerminationWaitSeconds = 15
    pipelineExecutionDeadlineSeconds = 3600
    processForcedTerminationWaitSeconds = 15
    processStreamJoinWaitSeconds = 5
    diagnosticTailCharacters = 32768
    runnerArtifactRetentionDays = 7
    runnerArtifactRetentionCount = 20
    logStreamInterval = 30
    instrumentationUri = ''
    metadataRepositoryUri = ''
    dittoeSwarmTempDirectory = '/tmp'
    consoleSocketAddress = ''
    aws = [ordered]@{ regionName = $AwsRegion; s3BucketName = '' }
    amq = [ordered]@{
        brokerUrl = ''; queueName = ''; statusQueueName = 'swarm.controller.commands'
        userName = ''; password = ''; topicName = 'pipeline-topic'
    }
    db = [ordered]@{
        username = ''; password = ''; serverName = ''; portNumber = 5432
        databaseName = ''; secretKey = ''
    }
}
$boundedProcessCleanupSeconds = [Math]::Max(
    [int64]$runtimeConfig.shutdownTerminationWaitSeconds,
    2 * [int64]$runtimeConfig.processStreamJoinWaitSeconds)
$shutdownAllowanceSeconds = [int64]$runtimeConfig.shutdownGraceSeconds +
    [int64]$runtimeConfig.shutdownTerminationWaitSeconds +
    [int64]$runtimeConfig.processForcedTerminationWaitSeconds +
    $boundedProcessCleanupSeconds +
    (2 * [int64]$runtimeConfig.shutdownTerminationWaitSeconds) +
    5
$runtimeConfigBase64 = [Convert]::ToBase64String(
    [Text.Encoding]::UTF8.GetBytes(($runtimeConfig | ConvertTo-Json -Depth 10)))

$bucketShell = ConvertTo-ShellSingleQuoted $ArtifactBucket
$artifactKeyShell = ConvertTo-ShellSingleQuoted $artifactKey
$manifestKeyShell = ConvertTo-ShellSingleQuoted $manifestKey
$checksumKeyShell = ConvertTo-ShellSingleQuoted $checksumKey
$shaShell = ConvertTo-ShellSingleQuoted $sha256
$releaseShell = ConvertTo-ShellSingleQuoted $ReleaseVersion
$configShell = ConvertTo-ShellSingleQuoted $runtimeConfigBase64
$regionShell = ConvertTo-ShellSingleQuoted $AwsRegion
$packageShaShell = ConvertTo-ShellSingleQuoted $packageSha256
$publicationFiles = @($artifact.packageFiles | ForEach-Object {
    @{ path = Join-Path $artifact.directory ([string]$_.path); key = "$artifactKeyRoot/$([string]$_.path)"; relative = [string]$_.path }
}) + @(
    @{ path = $artifact.manifestPath; key = $manifestKey; relative = 'dittoe-runner.manifest.json' },
    @{ path = $artifact.checksumPath; key = $checksumKey; relative = 'dittoe-runner.jar.sha256' },
    @{ path = $artifact.packageChecksumPath; key = $packageChecksumKey; relative = 'dittoe-runner.package.sha256' }
)
$packageDownloadScript = ($publicationFiles | ForEach-Object {
    $destination = '/home/ec2-user/dittoe-runner/' + [string]$_.relative
    $parent = $destination.Substring(0, $destination.LastIndexOf('/'))
    "install -d -o ec2-user -g ec2-user -m 0750 $(ConvertTo-ShellSingleQuoted $parent)`n" +
    "aws s3api get-object --bucket $bucketShell --key $(ConvertTo-ShellSingleQuoted ([string]$_.key)) --region $regionShell $(ConvertTo-ShellSingleQuoted $destination)"
}) -join "`n"

$userData = @"
#!/bin/bash
set -euo pipefail
exec > >(tee /var/log/everyarrow-ami-builder.log | logger -t everyarrow-ami-builder -s 2>/dev/console) 2>&1
dnf install -y java-21-amazon-corretto-headless awscli jq
install -d -o ec2-user -g ec2-user -m 0750 /home/ec2-user/dittoe-runner/work
$packageDownloadScript
cd /home/ec2-user/dittoe-runner
sha256sum --check dittoe-runner.package.sha256
test "`$(sha256sum /home/ec2-user/dittoe-runner/dittoe-runner.jar | awk '{print `$1}')" = $shaShell
echo $configShell | base64 -d > /home/ec2-user/dittoe-runner/dittoe-runner.json
chown -R ec2-user:ec2-user /home/ec2-user/dittoe-runner
chmod 0440 /home/ec2-user/dittoe-runner/dittoe-runner.jar /home/ec2-user/dittoe-runner/dittoe-runner.manifest.json /home/ec2-user/dittoe-runner/dittoe-runner.jar.sha256
chmod 0440 /home/ec2-user/dittoe-runner/dittoe-runner.package.sha256
find /home/ec2-user/dittoe-runner/drivers /home/ec2-user/dittoe-runner/licenses -type f -exec chmod 0440 {} +
chmod 0600 /home/ec2-user/dittoe-runner/dittoe-runner.json
install -d -m 0755 /etc/everyarrow
jq -n --arg release $releaseShell --arg sha256 $shaShell --arg packageSha256 $packageShaShell --arg bucket $bucketShell --arg key $artifactKeyShell \
  '{schemaVersion:2,releaseVersion:`$release,artifactSha256:`$sha256,packageSha256:`$packageSha256,source:{bucket:`$bucket,key:`$key}}' \
  > /etc/everyarrow/dittoe-runner-release.json
cat > /etc/systemd/system/dittoe-runner.service <<'SERVICE'
[Unit]
Description=EveryArrow DITTOE Runner
After=network-online.target
Wants=network-online.target

[Service]
Type=simple
User=ec2-user
Group=ec2-user
WorkingDirectory=/home/ec2-user/dittoe-runner
EnvironmentFile=-/etc/dittoe-runner.env
Environment="JAVA_TOOL_OPTIONS=-XX:MaxRAMPercentage=20"
Environment="DITTOE_ENGINE_HEAP_PERCENT=60"
ExecStartPre=/usr/bin/sha256sum --check /home/ec2-user/dittoe-runner/dittoe-runner.jar.sha256
ExecStartPre=/usr/bin/sha256sum --check /home/ec2-user/dittoe-runner/dittoe-runner.package.sha256
ExecStart=/usr/bin/java -jar /home/ec2-user/dittoe-runner/dittoe-runner.jar
KillSignal=SIGTERM
TimeoutStopSec=$($shutdownAllowanceSeconds)s
Restart=no
NoNewPrivileges=true
PrivateTmp=true
ProtectSystem=strict
ReadWritePaths=/home/ec2-user/dittoe-runner/work /tmp

[Install]
WantedBy=multi-user.target
SERVICE
systemctl daemon-reload
systemctl enable dittoe-runner.service
dnf clean all
rm -rf /var/cache/dnf /tmp/*
shutdown -h now
"@
[IO.File]::WriteAllText($userDataPath, $userData.Replace("`r`n", "`n"), [Text.UTF8Encoding]::new($false))

function Write-Result {
    param([Parameter(Mandatory)][string]$Status, [string]$AmiId = '', [string]$BuilderInstanceId = '')
    $document = [ordered]@{
        schemaVersion = 1
        issue = 94
        status = $Status
        releaseVersion = $ReleaseVersion
        artifactSha256 = $sha256
        packageSha256 = $packageSha256
        artifact = [ordered]@{
            bucket = $ArtifactBucket
            key = $artifactKey
            manifestKey = $manifestKey
            checksumKey = $checksumKey
            packageChecksumKey = $packageChecksumKey
            fileCount = $publicationFiles.Count
        }
        aws = [ordered]@{
            profile = $AwsProfile
            region = $AwsRegion
            baseAmiId = $BaseAmiId
            amiName = $amiName
            amiId = $AmiId
            builderInstanceId = $BuilderInstanceId
        }
        userDataPath = $userDataPath
        generatedAt = (Get-Date).ToUniversalTime().ToString('o')
    }
    [IO.File]::WriteAllText(
        $ResultPath,
        "$(($document | ConvertTo-Json -Depth 12))`n",
        [Text.UTF8Encoding]::new($false))
}

if ($PlanOnly) {
    Write-Result -Status 'PLANNED'
    Write-Host "[plan] canonical runner $ReleaseVersion $sha256"
    Write-Host "[plan] private S3 object s3://$ArtifactBucket/$artifactKey"
    Write-Host "[plan] AMI $amiName from $BaseAmiId in $AwsRegion"
    Write-Host "[plan] result $ResultPath"
    return
}

function Send-CompletionTone {
    param([Parameter(Mandatory)][bool]$Succeeded)
    if ($NoCompletionTone) { return }
    try { [Console]::Beep(($Succeeded ? 880 : 440), 3000) } catch { }
}

if ([string]::IsNullOrWhiteSpace($AwsPath)) {
    $AwsPath = (Get-Command aws.exe -ErrorAction SilentlyContinue).Source
    if ([string]::IsNullOrWhiteSpace($AwsPath)) {
        $AwsPath = (Get-Command aws -ErrorAction Stop).Source
    }
}

function Invoke-Aws {
    param([Parameter(Mandatory)][string[]]$Arguments, [switch]$Json)
    $fullArguments = @($Arguments) + @('--profile', $AwsProfile, '--region', $AwsRegion, '--no-cli-pager')
    $output = @(& $AwsPath @fullArguments 2>&1)
    if ($LASTEXITCODE -ne 0) {
        throw "AWS command failed: aws $($Arguments[0..([Math]::Min(1, $Arguments.Count - 1))] -join ' ')"
    }
    $text = $output -join "`n"
    return $Json ? ($text | ConvertFrom-Json) : $text
}

$builderInstanceId = ''
$amiId = ''
$succeeded = $false
try {
    $null = Invoke-Aws -Arguments @('sts', 'get-caller-identity') -Json
    $image = Invoke-Aws -Arguments @('ec2', 'describe-images', '--image-ids', $BaseAmiId) -Json
    if (@($image.Images).Count -ne 1 -or [string]$image.Images[0].State -ne 'available') {
        throw "Base AMI $BaseAmiId is not available in $AwsRegion."
    }
    $existingImages = Invoke-Aws -Arguments @(
        'ec2', 'describe-images', '--owners', 'self',
        '--filters', "Name=name,Values=$amiName", "Name=tag:DittoeRunnerSha256,Values=$sha256",
        "Name=tag:DittoeRunnerPackageSha256,Values=$packageSha256") -Json
    $availableImages = @($existingImages.Images | Where-Object { [string]$_.State -eq 'available' })
    if ($availableImages.Count -gt 1) {
        throw "More than one available AMI claims canonical runner identity $ReleaseVersion $sha256."
    }
    if ($availableImages.Count -eq 1) {
        $amiId = [string]$availableImages[0].ImageId
        Write-Result -Status 'SUCCESS' -AmiId $amiId
        $succeeded = $true
        Write-Host "[summary] reused immutable DITTOE Runner AMI $amiId containing $ReleaseVersion $sha256"
        return
    }
    $null = Invoke-Aws -Arguments @('s3api', 'head-bucket', '--bucket', $ArtifactBucket)

    foreach ($upload in $publicationFiles) {
        $null = Invoke-Aws -Arguments @(
            's3api', 'put-object', '--bucket', $ArtifactBucket, '--key', $upload.key,
            '--body', $upload.path, '--server-side-encryption', 'AES256',
            '--tagging', "release=$ReleaseVersion&sha256=$sha256") -Json
    }

    $tags = @(
        @{ Key = 'Name'; Value = "$amiName-builder" },
        @{ Key = 'ManagedBy'; Value = 'everyarrow-release' },
        @{ Key = 'EveryArrowRelease'; Value = $ReleaseVersion },
        @{ Key = 'DittoeRunnerSha256'; Value = $sha256 }
        @{ Key = 'DittoeRunnerPackageSha256'; Value = $packageSha256 }
    )
    $tagSpecification = @(@{ ResourceType = 'instance'; Tags = $tags }) | ConvertTo-Json -Depth 8 -Compress
    $launch = Invoke-Aws -Arguments @(
        'ec2', 'run-instances', '--image-id', $BaseAmiId,
        '--instance-type', $BuilderInstanceType,
        '--iam-instance-profile', "Name=$BuilderInstanceProfile",
        '--security-group-ids', $BuilderSecurityGroup,
        '--subnet-id', $BuilderSubnetId,
        '--metadata-options', 'HttpTokens=required,HttpEndpoint=enabled',
        '--no-associate-public-ip-address',
        '--user-data', "file://$userDataPath",
        '--tag-specifications', $tagSpecification,
        '--min-count', '1', '--max-count', '1') -Json
    $builderInstanceId = [string]$launch.Instances[0].InstanceId
    if ([string]::IsNullOrWhiteSpace($builderInstanceId)) {
        throw 'EC2 did not return an AMI builder instance ID.'
    }

    $null = Invoke-Aws -Arguments @('ec2', 'wait', 'instance-stopped', '--instance-ids', $builderInstanceId)
    $imageTags = @(
        @{ Key = 'Name'; Value = $amiName },
        @{ Key = 'ManagedBy'; Value = 'everyarrow-release' },
        @{ Key = 'EveryArrowRelease'; Value = $ReleaseVersion },
        @{ Key = 'DittoeRunnerSha256'; Value = $sha256 }
        @{ Key = 'DittoeRunnerPackageSha256'; Value = $packageSha256 }
    )
    $created = Invoke-Aws -Arguments @(
        'ec2', 'create-image', '--instance-id', $builderInstanceId,
        '--name', $amiName,
        '--description', "EveryArrow DITTOE Runner $ReleaseVersion ($sha256)",
        '--tag-specifications', (@(@{ ResourceType = 'image'; Tags = $imageTags }) | ConvertTo-Json -Depth 8 -Compress)) -Json
    $amiId = [string]$created.ImageId
    if ([string]::IsNullOrWhiteSpace($amiId)) {
        throw 'EC2 did not return an AMI ID.'
    }
    $null = Invoke-Aws -Arguments @('ec2', 'wait', 'image-available', '--image-ids', $amiId)
    Write-Result -Status 'SUCCESS' -AmiId $amiId -BuilderInstanceId $builderInstanceId
    $succeeded = $true
    Write-Host "[summary] immutable DITTOE Runner AMI $amiId contains $ReleaseVersion $sha256"
} catch {
    Write-Result -Status 'FAILED' -AmiId $amiId -BuilderInstanceId $builderInstanceId
    throw
} finally {
    if (![string]::IsNullOrWhiteSpace($builderInstanceId)) {
        try {
            $null = Invoke-Aws -Arguments @('ec2', 'terminate-instances', '--instance-ids', $builderInstanceId) -Json
        } catch {
            Write-Warning "Could not terminate AMI builder $builderInstanceId; operator cleanup is required."
        }
    }
    Send-CompletionTone -Succeeded $succeeded
}
