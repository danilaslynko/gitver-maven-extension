$ErrorActionPreference = 'Stop'

$bestHome = $null
$bestVer = 0

foreach ($dir in ($env:PATH -split ';' | Where-Object { $_ -ne '' })) {
    $javaExe = Join-Path $dir 'java.exe'
    if (-not (Test-Path $javaExe)) { continue }

    $ErrorActionPreference = 'SilentlyContinue'
    $versionOutput = & $javaExe --version 2>$null
    $ErrorActionPreference = 'Stop'
    $ver = $versionOutput | Select-String '^java (\d+)' | ForEach-Object {
        [int]$_.Matches[0].Groups[1].Value
    } | Select-Object -First 1

    if ($null -eq $ver -or $ver -lt 17) { continue }

    if ($null -eq $bestHome -or $ver -lt $bestVer) {
        $bestVer = $ver
        $bestHome = (Get-Item $dir).Parent.FullName
    }
    if ($ver -eq 17) { break }
}

if ($null -eq $bestHome) {
    Write-Error "ERROR: No Java >= 17 found in PATH"
    exit 1
}

$savedJavaHome = $env:JAVA_HOME
$env:JAVA_HOME = $bestHome
$javaVer = & "$bestHome\bin\java.exe" --version | Select-Object -First 1
Write-Host "Using Java at: $bestHome ($javaVer)"

try {
    & mvn @args
} finally {
    $env:JAVA_HOME = $savedJavaHome
}
