# Execute the real wrapper with recording Git/path adapters; no real Git operations.
$ErrorActionPreference = 'Stop'
$wrapperPath = Join-Path $PSScriptRoot '../ea-commit.ps1'
$savedExitCode = $global:LASTEXITCODE

function Assert-True([bool]$Condition, [string]$Message) {
    if (!$Condition) { throw $Message }
}
function Get-Command($Name, $CommandType, $ErrorAction) {
    if ($Name -ne 'git') { throw "Unexpected command lookup: $Name." }
    return [pscustomobject]@{ Source = 'Invoke-FakeGit' }
}
function Resolve-Path([string]$LiteralPath) {
    return [pscustomobject]@{ Path = [IO.Path]::GetFullPath($LiteralPath) }
}
function Test-Path([string]$LiteralPath) {
    $privateName = Split-Path -Leaf (Split-Path -Parent $LiteralPath)
    return $privateName -in $script:fixture.privateNames
}
function Invoke-FakeGit([string]$C) {
    $arguments = @($args)
    Assert-True ($arguments[0] -eq '--no-pager') 'Every Git invocation must disable the interactive output pager.'
    $arguments = @($arguments | Select-Object -Skip 1)
    $name = Split-Path -Leaf $C
    $script:fixture.calls.Add([pscustomobject]@{ Repository = $name; Arguments = $arguments })
    $global:LASTEXITCODE = 0
    switch ($arguments[0]) {
        'rev-parse' { $C }
        'remote' {
            if ($name -eq 'everyarrow') { 'https://github.com/EveryArrow/everyarrow.git' }
            elseif ($script:fixture.invalidOrigin) { 'https://github.com/Other/wrong.git' }
            else { 'git@github.com:EveryArrow/everyarrow-internal.git' }
        }
        'symbolic-ref' { 'fixture-branch' }
        'diff' {
            if ($arguments -contains '--diff-filter=U') {
                if ($script:fixture.conflict -and $name -ne 'everyarrow') { 'conflict.txt' }
            } elseif ($arguments -contains '--quiet') {
                if (!$script:fixture.clean) { $global:LASTEXITCODE = 1 }
            } else { 'fixture.txt | 1 +' }
        }
        'commit' {
            if ($script:fixture.failInternal -and $name -ne 'everyarrow') { $global:LASTEXITCODE = 1 }
        }
    }
}
function Reset-Fixture {
    $script:fixture = @{
        privateNames = @('everyarrow-ui')
        invalidOrigin = $false
        conflict = $false
        clean = $false
        failInternal = $false
        calls = [Collections.Generic.List[object]]::new()
    }
}
function Get-RecordedCommits {
    return @($script:fixture.calls | Where-Object { $_.Arguments[0] -eq 'commit' })
}

try {
    $message = 'Keep quotes "literal" and $(not-a-command) unchanged'
    Reset-Fixture
    & $wrapperPath -Message $message
    $commits = @(Get-RecordedCommits)
    Assert-True ($commits.Count -eq 1 -and $commits[0].Repository -eq 'everyarrow') 'Default must commit only the product.'
    Assert-True ($commits[0].Arguments[2] -ceq $message) 'Message must be passed as one literal Git argument.'

    foreach ($privateName in @('everyarrow-ui', 'everyarrow-internal')) {
        foreach ($option in @('-Internal', '--internal')) {
            Reset-Fixture
            $script:fixture.privateNames = @($privateName)
            if ($option -eq '-Internal') { & $wrapperPath -Internal -Message $message }
            else { & $wrapperPath --internal -Message $message }
            $commits = @(Get-RecordedCommits)
            Assert-True ($commits.Count -eq 2) "$option must commit both repositories."
            Assert-True ($commits[0].Repository -eq 'everyarrow' -and $commits[1].Repository -eq $privateName) 'Product must precede private.'
            foreach ($commit in $commits) { Assert-True ($commit.Arguments[2] -ceq $message) 'Both messages must remain literal and identical.' }
        }
    }

    Reset-Fixture
    $failed = $false
    try { & $wrapperPath --unknown -Message $message } catch { $failed = $true }
    Assert-True $failed 'Unknown options must fail during parameter binding.'
    Assert-True ($script:fixture.calls.Count -eq 0) 'Invalid options must fail before any Git command.'

    foreach ($failure in @('invalidOrigin', 'conflict', 'ambiguous', 'missing')) {
        Reset-Fixture
        if ($failure -eq 'ambiguous') { $script:fixture.privateNames = @('everyarrow-ui', 'everyarrow-internal') }
        elseif ($failure -eq 'missing') { $script:fixture.privateNames = @() }
        else { $script:fixture[$failure] = $true }
        $failed = $false
        try { & $wrapperPath -Internal -Message $message } catch { $failed = $true }
        Assert-True $failed "Invalid private preflight must fail: $failure."
        Assert-True (@($script:fixture.calls | Where-Object { $_.Arguments[0] -in @('add', 'commit') }).Count -eq 0) 'No staging or commit is allowed before both preflights pass.'
    }

    Reset-Fixture
    $script:fixture.clean = $true
    & $wrapperPath -Internal -Message $message
    Assert-True (@(Get-RecordedCommits).Count -eq 0) 'Clean repositories must be skipped.'

    Reset-Fixture
    $script:fixture.failInternal = $true
    $failed = $false
    try { & $wrapperPath -Internal -Message $message } catch { $failed = $true }
    Assert-True $failed 'Private commit failure must propagate.'
    Assert-True (@(Get-RecordedCommits).Count -eq 2) 'A successful product commit precedes the failed private attempt.'
    Assert-True (@($script:fixture.calls | Where-Object { $_.Arguments[0] -in @('push', 'reset', 'clean') }).Count -eq 0) 'No publishing or rollback is permitted.'
    Write-Host 'ea-commit recording-adapter contracts passed (issue #39).'
} finally {
    $global:LASTEXITCODE = $savedExitCode
}
