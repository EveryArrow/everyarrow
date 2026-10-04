# Build subsystem module; canonical location is scripts/build/lib.
Set-StrictMode -Version Latest

function ConvertFrom-DockerSizeText {
    param([Parameter(Mandatory)][string]$Value)

    $match = [regex]::Match($Value.Trim(), '^(?<number>\d+(?:\.\d+)?)\s*(?<unit>B|kB|MB|GB|TB|KiB|MiB|GiB|TiB)$', 'IgnoreCase')
    if (!$match.Success) {
        throw "Docker returned an unsupported size value: '$Value'."
    }

    $multipliers = @{
        B = [int64]1
        KB = [int64]1000
        MB = [int64]1000000
        GB = [int64]1000000000
        TB = [int64]1000000000000
        KIB = [int64]1024
        MIB = [int64]1048576
        GIB = [int64]1073741824
        TIB = [int64]1099511627776
    }
    $number = [decimal]::Parse($match.Groups['number'].Value, [Globalization.CultureInfo]::InvariantCulture)
    $unit = $match.Groups['unit'].Value.ToUpperInvariant()
    return [int64][decimal]::Round($number * [decimal]$multipliers[$unit], 0, [MidpointRounding]::AwayFromZero)
}

function New-EveryArrowDockerReleaseSizeReport {
    param(
        [Parameter(Mandatory)][string]$ReleaseVersion,
        [Parameter(Mandatory)][int64]$ImageArchiveBytes,
        [Parameter(Mandatory)][int64]$MaximumImageArchiveBytes,
        [Parameter(Mandatory)][object[]]$Images
    )

    if ($ImageArchiveBytes -lt 1) { throw 'The Docker image archive must contain at least one byte.' }
    if ($MaximumImageArchiveBytes -lt 1) { throw 'The maximum Docker image archive size must be positive.' }
    if ($Images.Count -eq 0) { throw 'At least one Docker image is required for a release size report.' }

    $logicalImageBytes = [int64]0
    foreach ($image in $Images) { $logicalImageBytes += [int64]$image.logicalSizeBytes }
    return [pscustomobject][ordered]@{
        schemaVersion = 1
        issue = 60
        releaseVersion = $ReleaseVersion
        measuredAt = (Get-Date).ToUniversalTime().ToString('o')
        imageArchiveBytes = $ImageArchiveBytes
        maximumImageArchiveBytes = $MaximumImageArchiveBytes
        withinLimit = $ImageArchiveBytes -le $MaximumImageArchiveBytes
        logicalImageBytes = $logicalImageBytes
        layerSizeSemantics = 'Docker history logical sizes; shared layers may appear under more than one image.'
        images = @($Images)
    }
}

function Assert-EveryArrowDockerReleaseSize {
    param([Parameter(Mandatory)]$Report)

    if (![bool]$Report.withinLimit) {
        throw "Docker image archive is $([int64]$Report.imageArchiveBytes) bytes; the release limit is $([int64]$Report.maximumImageArchiveBytes) bytes. Review size-report.json and reduce the release payload before publishing."
    }
    return $Report
}

Export-ModuleMember -Function @(
    'Assert-EveryArrowDockerReleaseSize',
    'ConvertFrom-DockerSizeText',
    'New-EveryArrowDockerReleaseSizeReport'
)
