# Operator-run focused tests. No Maven, Docker, service, network or database calls.
$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest
$productRoot = (Resolve-Path (Join-Path $PSScriptRoot '..\..')).Path
Import-Module (Join-Path $productRoot 'scripts/build/lib/EveryArrowDockerSourceBuild.psm1') -Force
Import-Module (Join-Path $productRoot 'scripts/build/lib/EveryArrowDittoeRunnerArtifact.psm1') -Force
Import-Module (Join-Path $productRoot 'scripts/build/lib/EveryArrowDockerRelease.psm1') -Force
$temporary = Join-Path ([IO.Path]::GetTempPath()) ('ea-development-trust-' + [guid]::NewGuid().ToString('N'))
$resource = Join-Path $temporary 'src/main/resources/META-INF/everyarrow/installation-authority.json'
$script:assertions = 0
function Assert-True([bool]$Condition, [string]$Message) {
    if (!$Condition) { throw $Message }
    $script:assertions++
}
function Assert-Rejected([scriptblock]$Action, [string]$Message) {
    $rejected = $false
    try { & $Action | Out-Null } catch { $rejected = $true }
    Assert-True $rejected $Message
}
function Save-Bundle($Bundle) {
    [IO.File]::WriteAllText($resource, ($Bundle | ConvertTo-Json -Depth 8), [Text.UTF8Encoding]::new($false))
}
try {
    New-Item -ItemType Directory -Path (Split-Path -Parent $resource) -Force | Out-Null
    # Public RFC 8032 test-vector key wrapped in an Ed25519 SubjectPublicKeyInfo.
    $hex = '302a300506032b6570032100d75a980182b10ab7d54bfed3c964073a0ee172f3daa62325af021a68f707511a'
    $bytes = [byte[]]@(for ($i = 0; $i -lt $hex.Length; $i += 2) { [Convert]::ToByte($hex.Substring($i, 2), 16) })
    $key = [ordered]@{ kid = 'dev-fixture'; publicKey = [Convert]::ToBase64String($bytes); validFrom = [DateTimeOffset]::UtcNow.AddMinutes(-5).ToString('o'); validUntil = [DateTimeOffset]::UtcNow.AddHours(1).ToString('o') }
    $bundle = [ordered]@{ version = 1; issuer = 'EveryArrow'; environment = 'development'; endpoint = 'https://host.docker.internal:8443'; keys = @($key) }
    Save-Bundle $bundle
    Assert-EveryArrowInstallationAuthority -ModuleRoot $temporary -Profile Development
    Assert-Rejected { Assert-EveryArrowInstallationAuthority -ModuleRoot $temporary } 'Production accepted development trust.'
    $source = [pscustomobject]@{ trustProfile = 'Development'; developmentTrustSha256 = (Get-FileHash $resource -Algorithm SHA256).Hash; snapshots = [pscustomobject]@{ installationAuthorization = $temporary } }
    Assert-True ((Get-EveryArrowBuildTrustProfile $source) -eq 'Development') 'Development source profile was lost.'
    $bundle.endpoint = 'https://localhost:8444'; Save-Bundle $bundle
    Assert-Rejected { Get-EveryArrowBuildTrustProfile $source } 'Modified trust passed the manifest hash check.'
    $bundle.endpoint = 'http://localhost:8443'; Save-Bundle $bundle
    Assert-Rejected { Assert-EveryArrowInstallationAuthority -ModuleRoot $temporary -Profile Development } 'HTTP authority was accepted.'
    $bundle.endpoint = 'https://public.example'; Save-Bundle $bundle
    Assert-Rejected { Assert-EveryArrowInstallationAuthority -ModuleRoot $temporary -Profile Development } 'Remote development authority was accepted.'
    $bundle.endpoint = 'https://localhost:8443'
    $bundle.privateKey = 'must-not-enter-context'; Save-Bundle $bundle
    Assert-Rejected { Assert-EveryArrowInstallationAuthority -ModuleRoot $temporary -Profile Development } 'Private top-level field was accepted.'
    $bundle.Remove('privateKey'); $key.privateKey = 'must-not-enter-context'; Save-Bundle $bundle
    Assert-Rejected { Assert-EveryArrowInstallationAuthority -ModuleRoot $temporary -Profile Development } 'Private key field was accepted.'
    $key.Remove('privateKey'); $bundle.Remove('environment'); $bundle.endpoint = 'https://authority.example'; Save-Bundle $bundle
    Assert-Rejected { Assert-EveryArrowInstallationAuthority -ModuleRoot $temporary } 'Stripping the marker allowed a dev- key into production.'
    $key.kid = 'production-fixture'; Save-Bundle $bundle
    Assert-EveryArrowInstallationAuthority -ModuleRoot $temporary
    Assert-Rejected { Assert-EveryArrowInstallationAuthority -ModuleRoot $temporary -Profile Development } 'Unmarked production trust entered development mode.'
    Assert-True ((Get-EveryArrowBuildImageTag 'everyarrow/event-manager:0.6.6' Development) -eq 'everyarrow/event-manager:0.6.6-development') 'Development image tag could overwrite production.'
    Assert-True ((Get-EveryArrowBuildImageTag 'everyarrow/event-manager:0.6.6') -eq 'everyarrow/event-manager:0.6.6') 'Production image tag changed.'
    $empty = [ordered]@{version=1; issuer='EveryArrow'; environment='development'; compilationOnly=$true; endpoint=$null; keys=@()}
    Save-Bundle $empty
    Assert-EveryArrowInstallationAuthority -ModuleRoot $temporary -Profile Development
    Assert-Rejected { Assert-EveryArrowInstallationAuthority -ModuleRoot $temporary } 'Empty compile trust was accepted for production.'
    $empty.endpoint='https://localhost:8443'; Save-Bundle $empty
    Assert-Rejected { Assert-EveryArrowInstallationAuthority -ModuleRoot $temporary -Profile Development } 'Compile-only mode accepted a configured authority.'
    $empty.endpoint=$null; $empty.Remove('compilationOnly'); Save-Bundle $empty
    Assert-Rejected { Assert-EveryArrowInstallationAuthority -ModuleRoot $temporary -Profile Development } 'Unmarked empty development trust was accepted.'
    $artifactDirectory = Join-Path $temporary 'runner'
    New-Item -ItemType Directory -Path $artifactDirectory | Out-Null
    foreach ($name in @('dittoe-runner.jar', 'dittoe-runner.jar.sha256', 'dittoe-runner.package.sha256')) {
        [IO.File]::WriteAllText((Join-Path $artifactDirectory $name), '')
    }
    [IO.File]::WriteAllText((Join-Path $artifactDirectory 'dittoe-runner.manifest.json'), '{"schemaVersion":2,"component":"dittoe-runner","build":{"trustProfile":"Development"}}')
    $distributionDenied = $false
    try { Assert-EveryArrowDittoeRunnerArtifact -Directory $artifactDirectory -ForDistribution | Out-Null }
    catch { $distributionDenied = $_.Exception.Message -like 'Development runner artifacts cannot be distributed*' }
    Assert-True $distributionDenied 'Distribution did not reject the development artifact before inspecting/loading its contents.'
    foreach ($file in @('ea-build.ps1', 'ea-docker-local-release.ps1', 'Invoke-EveryArrowDockerStagedRelease.ps1', 'Invoke-EveryArrowDockerRepackage.ps1')) {
        $tokens = $null; $errors = $null
        $ast = [Management.Automation.Language.Parser]::ParseFile((Join-Path $productRoot "scripts/build/$file"), [ref]$tokens, [ref]$errors)
        Assert-True (@($errors).Count -eq 0) "Parse failed: $file"
        Assert-True (@($ast.ParamBlock.Parameters.Name.VariablePath.UserPath) -contains 'DevelopmentAuthorityBundle') "Missing development input: $file"
        Assert-True (@($ast.ParamBlock.Parameters.Name.VariablePath.UserPath) -contains 'DevelopmentCompile') "Missing compile-only input: $file"
    }
    $retentionTokens=$null; $retentionErrors=$null
    $retentionAst=[Management.Automation.Language.Parser]::ParseFile((Join-Path $productRoot 'scripts/build/Invoke-EveryArrowDockerReleaseRetention.ps1'),[ref]$retentionTokens,[ref]$retentionErrors)
    $retentionParameter=@($retentionAst.ParamBlock.Parameters | Where-Object { $_.Name.VariablePath.UserPath -eq 'RetentionCount' })[0]
    $retentionCount=[int]$retentionParameter.DefaultValue.SafeGetValue()
    Assert-True ($retentionCount -eq 2) 'Release retention must keep the new and preceding successful releases.'
    $releases=@(
        [pscustomobject]@{releaseId='0-6-5'; activatedAt='2026-10-01T12:00:00Z'},
        [pscustomobject]@{releaseId='0-6-7'; activatedAt='2026-10-04T12:00:00Z'},
        [pscustomobject]@{releaseId='0-6-6'; activatedAt='2026-10-03T12:00:00Z'}
    )
    $removals=@(Get-EveryArrowApplicationReleaseRetentionCandidates -SuccessfulReleases $releases -RetentionCount $retentionCount)
    Assert-True ($removals.Count -eq 1 -and $removals[0].releaseId -eq '0-6-5') 'Retention must preserve both 0.6.6 and 0.6.7 regardless of input order.'
    Write-Host "PASS: $script:assertions development trust/build assertions. No build or deployment performed."
} finally {
    $resolved = [IO.Path]::GetFullPath($temporary)
    $tempParent = [IO.Path]::GetFullPath([IO.Path]::GetTempPath()).TrimEnd('\', '/') + [IO.Path]::DirectorySeparatorChar
    if (!$resolved.StartsWith($tempParent, [StringComparison]::OrdinalIgnoreCase)) { throw 'Unsafe test cleanup path.' }
    if (Test-Path -LiteralPath $resolved) { Remove-Item -LiteralPath $resolved -Recurse -Force }
}
