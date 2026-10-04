<#
.SYNOPSIS
Stages and commits the product checkout, optionally followed by the internal checkout.
.EXAMPLE
& ./scripts/ea-commit.ps1 -Message 'Update product source'
.EXAMPLE
& ./scripts/ea-commit.ps1 --internal -Message 'Update product and internal tooling'
#>
[CmdletBinding()]
param(
    [Parameter(Mandatory)]
    [ValidateScript({ ![string]::IsNullOrWhiteSpace($_) })]
    [string]$Message,

    [switch]$Internal,

    [Parameter(ValueFromRemainingArguments)]
    [ValidateSet('--internal')]
    [string[]]$Options = @()
)

$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest
$Internal = $Internal -or ($Options -contains '--internal')
$gitExecutable = (Get-Command git -CommandType Application -ErrorAction Stop).Source

function Invoke-CheckedGit([string]$Repository, [string[]]$GitArguments) {
    & $gitExecutable --no-pager -C $Repository @GitArguments
    if ($LASTEXITCODE -ne 0) {
        throw "Git $($GitArguments[0]) failed in $Repository (exit $LASTEXITCODE)."
    }
}

$productRoot = (Resolve-Path -LiteralPath (Join-Path $PSScriptRoot '..')).Path
$repositories = @(@{ Name = 'everyarrow'; Path = $productRoot })
if ($Internal) {
    $workspaceRoot = Split-Path -Parent $productRoot
    # The old directory name remains in use until the approved local rename succeeds.
    $privateRoots = @('everyarrow-internal', 'everyarrow-ui') | ForEach-Object {
        $candidate = Join-Path $workspaceRoot $_
        if (Test-Path -LiteralPath (Join-Path $candidate '.git')) {
            (Resolve-Path -LiteralPath $candidate).Path
        }
    }
    if (@($privateRoots).Count -ne 1) {
        throw 'Expected exactly one private sibling checkout: everyarrow-internal or everyarrow-ui.'
    }
    $repositories += @{ Name = 'everyarrow-internal'; Path = @($privateRoots)[0] }
}

# Check every selected repository before staging anything.
foreach ($repository in $repositories) {
    $topLevel = Invoke-CheckedGit $repository.Path @('rev-parse', '--show-toplevel')
    if ([IO.Path]::GetFullPath($topLevel) -ne [IO.Path]::GetFullPath($repository.Path)) {
        throw "Selected path is not the repository root: $($repository.Path)."
    }
    $origin = Invoke-CheckedGit $repository.Path @('remote', 'get-url', 'origin')
    $expectedRepository = [regex]::Escape("EveryArrow/$($repository.Name)")
    if ($origin -notmatch "^(?:https://github\.com/|git@github\.com:|ssh://git@github\.com/)$expectedRepository(?:\.git)?/?$") {
        throw "Origin must identify EveryArrow/$($repository.Name) in $($repository.Path)."
    }
    $branch = Invoke-CheckedGit $repository.Path @('symbolic-ref', '--quiet', '--short', 'HEAD')
    $conflicts = @(Invoke-CheckedGit $repository.Path @('diff', '--name-only', '--diff-filter=U'))
    if ($conflicts.Count) { throw "Resolve unmerged files in $($repository.Path) before committing." }
    Write-Host "Repository: $($repository.Name) | Branch: $branch | Path: $($repository.Path)"
    Invoke-CheckedGit $repository.Path @('status', '--short')
}

$completedCommits = [Collections.Generic.List[string]]::new()
try {
    foreach ($repository in $repositories) {
        Write-Host "Staging all pending changes in $($repository.Name)."
        Invoke-CheckedGit $repository.Path @('add', '-A')
        Invoke-CheckedGit $repository.Path @('diff', '--cached', '--stat')
        & $gitExecutable --no-pager -C $repository.Path diff --cached --quiet
        $diffExitCode = $LASTEXITCODE
        if ($diffExitCode -eq 0) {
            Write-Host "Nothing to commit in $($repository.Name)."
            continue
        }
        if ($diffExitCode -ne 1) { throw "Unable to check staged changes in $($repository.Path)." }
        Invoke-CheckedGit $repository.Path @('commit', '--message', $Message)
        $completedCommits.Add($repository.Name)
        Write-Host "Committed $($repository.Name)."
    }
} catch {
    if ($completedCommits.Count) {
        Write-Warning "Already committed: $($completedCommits -join ', '). These commits remain in place."
    }
    throw
}
