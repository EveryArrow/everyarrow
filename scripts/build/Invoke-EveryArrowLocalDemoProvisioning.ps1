# Build subsystem local demo stage.
[CmdletBinding()]
param(
    [Parameter(Mandatory = $true)]
    [string] $StartupEnvFile,

    [Parameter(Mandatory = $true)]
    [string] $ResultPath
)

$ErrorActionPreference = "Stop"
Set-StrictMode -Version Latest

function Read-EnvValues {
    param([string] $Path)

    $values = @{}
    foreach ($line in Get-Content -LiteralPath $Path) {
        if ($line -match '^([^#=]+)=(.*)$') {
            $values[$matches[1].Trim()] = $matches[2].Trim()
        }
    }
    return $values
}

function Resolve-PostgresTool {
    param([string] $Name)

    $command = Get-Command $Name -ErrorAction SilentlyContinue
    if ($command) {
        return $command.Source
    }
    $candidate = Get-ChildItem -LiteralPath 'C:\Program Files\PostgreSQL' `
        -Filter "$Name.exe" -Recurse -ErrorAction SilentlyContinue |
        Where-Object { $_.FullName -notlike '*pgAdmin*' } |
        Sort-Object FullName -Descending |
        Select-Object -First 1
    if (!$candidate) {
        throw "Unable to locate $Name. Install PostgreSQL client tools or add them to PATH."
    }
    return $candidate.FullName
}

function Invoke-PostgresChecked {
    param(
        [Parameter(Mandatory = $true)]
        [string] $Tool,

        [Parameter(Mandatory = $true)]
        [string[]] $Arguments,

        [Parameter(Mandatory = $true)]
        [string] $FailureMessage
    )

    # psql writes successful NOTICE/WARNING diagnostics to stderr. Keep those
    # records visible but non-terminating and use the process exit code to
    # distinguish a real provisioning failure.
    $previousErrorActionPreference = $ErrorActionPreference
    try {
        $ErrorActionPreference = 'Continue'
        $output = @(& $Tool @Arguments 2>&1)
        $exitCode = $LASTEXITCODE
    } finally {
        $ErrorActionPreference = $previousErrorActionPreference
    }
    if ($exitCode -ne 0) {
        throw "$FailureMessage (exit code $exitCode)."
    }
    return $output
}

function Invoke-PsqlFile {
    param(
        [string] $Database,
        [string] $Path,
        [string[]] $Variables = @()
    )

    $arguments = @(
        '-h', $script:DbHost,
        '-p', $script:DbPort,
        '-U', $script:DbUser,
        '-d', $Database,
        '-v', 'ON_ERROR_STOP=1',
        '-f', $Path
    )
    foreach ($variable in $Variables) {
        $arguments += @('-v', $variable)
    }
    Invoke-PostgresChecked -Tool $script:Psql -Arguments $arguments -FailureMessage "psql failed for $Path" |
        Out-Host
}

function Test-DatabaseExists {
    param([string] $Database)

    $arguments = @(
        '-h', $script:DbHost,
        '-p', $script:DbPort,
        '-U', $script:DbUser,
        '-d', 'postgres',
        '-At',
        '-v', 'ON_ERROR_STOP=1',
        '-c', "SELECT 1 FROM pg_database WHERE datname = '$Database';"
    )
    $result = @(Invoke-PostgresChecked -Tool $script:Psql -Arguments $arguments -FailureMessage 'Unable to query PostgreSQL database catalog')
    return ($result | Select-Object -First 1) -eq '1'
}

function Ensure-Database {
    param([string] $Database)

    if (Test-DatabaseExists -Database $Database) {
        return $false
    }
    Invoke-PostgresChecked `
        -Tool $script:Createdb `
        -Arguments @('-h', $script:DbHost, '-p', $script:DbPort, '-U', $script:DbUser, $Database) `
        -FailureMessage "createdb failed for $Database" |
        Out-Host
    return $true
}

$resolvedEnvFile = (Resolve-Path -LiteralPath $StartupEnvFile).Path
$values = Read-EnvValues -Path $resolvedEnvFile
foreach ($required in @('DB_HOST', 'DB_PORT', 'DB_NAME', 'DB_USERNAME', 'DB_PASSWORD')) {
    if (!$values.ContainsKey($required) -or [string]::IsNullOrWhiteSpace($values[$required])) {
        throw "Startup environment is missing $required."
    }
}
if ($values['DB_NAME'] -cne 'EveryArrow') {
    throw "Local demo provisioning is restricted to the exact EveryArrow database."
}
$allowedHosts = @('127.0.0.1', 'localhost', '::1')
if ($allowedHosts -notcontains $values['DB_HOST']) {
    throw "Local demo provisioning requires a loopback PostgreSQL host."
}

$script:DbHost = $values['DB_HOST']
$script:DbPort = $values['DB_PORT']
$script:DbUser = $values['DB_USERNAME']
$script:Psql = Resolve-PostgresTool -Name 'psql'
$script:Createdb = Resolve-PostgresTool -Name 'createdb'
$demoPassword = if ($values.ContainsKey('EA_DEMO_DB_PASSWORD')) {
    $values['EA_DEMO_DB_PASSWORD']
} else {
    $randomBytes = New-Object byte[] 24
    $randomGenerator = [Security.Cryptography.RandomNumberGenerator]::Create()
    try {
        $randomGenerator.GetBytes($randomBytes)
    } finally {
        $randomGenerator.Dispose()
    }
    ([Convert]::ToBase64String($randomBytes) -replace '[^A-Za-z0-9]', '') + '!9a'
}

$previousPgPassword = $env:PGPASSWORD
$previousDemoPassword = $env:EA_DEMO_DB_PASSWORD
$env:PGPASSWORD = $values['DB_PASSWORD']
$env:EA_DEMO_DB_PASSWORD = $demoPassword
try {
    $sourceCreated = Ensure-Database -Database 'everyarrow_demo_source'
    $targetCreated = Ensure-Database -Database 'everyarrow_demo_target'

    Invoke-PsqlFile -Database postgres -Path (
        Join-Path $PSScriptRoot '..\database-upgrades\everyarrow-demo-role.sql'
    )
    Invoke-PsqlFile -Database 'everyarrow_demo_source' -Path (
        Join-Path $PSScriptRoot '..\database-upgrades\everyarrow-demo-source.sql'
    )
    Invoke-PsqlFile -Database 'everyarrow_demo_target' -Path (
        Join-Path $PSScriptRoot '..\database-upgrades\everyarrow-demo-target.sql'
    )
    Invoke-PsqlFile -Database 'EveryArrow' -Path (
        Join-Path $PSScriptRoot '..\database-upgrades\everyarrow-demo-connections.sql'
    ) -Variables @(
        "demo_host=$($values['DB_HOST'])",
        "demo_port=$($values['DB_PORT'])"
    )

    $result = [ordered]@{
        status = 'SUCCESS'
        sourceDatabase = 'everyarrow_demo_source'
        targetDatabase = 'everyarrow_demo_target'
        sourceCreated = $sourceCreated
        targetCreated = $targetCreated
        defaultConnectionIds = @(900001, 900002, 900003, 900004)
    }
    $resultDirectory = Split-Path -Parent $ResultPath
    if ($resultDirectory) {
        New-Item -ItemType Directory -Force -Path $resultDirectory | Out-Null
    }
    $result | ConvertTo-Json -Depth 5 | Set-Content -LiteralPath $ResultPath -Encoding utf8
} finally {
    if ($null -eq $previousPgPassword) { Remove-Item Env:PGPASSWORD -ErrorAction SilentlyContinue }
    else { $env:PGPASSWORD = $previousPgPassword }
    if ($null -eq $previousDemoPassword) { Remove-Item Env:EA_DEMO_DB_PASSWORD -ErrorAction SilentlyContinue }
    else { $env:EA_DEMO_DB_PASSWORD = $previousDemoPassword }
}
