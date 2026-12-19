param(
    [Parameter(Mandatory)][string]$UnsignedApk,
    [Parameter(Mandatory)][string]$OutputApk
)
$ErrorActionPreference = 'Stop'
$vault = Join-Path $env:LOCALAPPDATA 'InnerCircle/AndroidSigning'
$inputPath = (Resolve-Path -LiteralPath $UnsignedApk).Path
$outputPath = $ExecutionContext.SessionState.Path.GetUnresolvedProviderPathFromPSPath($OutputApk)
if (Test-Path -LiteralPath $outputPath) { throw 'Output already exists' }
$expected = '4d292423c1849fc40ce73fa02b1dab5922d5f573f8cb7c59aa99a4c8cc85c9ba'
$work = New-Item -ItemType Directory -Path (Join-Path $env:TEMP ([guid]::NewGuid().ToString()))
try {
    Copy-Item -LiteralPath $inputPath -Destination "$work/input.apk"
    $secure = Import-Clixml -LiteralPath "$vault/password.xml"
    $credential = [pscredential]::new('inner-circle', $secure)
    $credential.GetNetworkCredential().Password | docker run --rm -i --network none `
        -v "${vault}/inner-circle.p12:/signing.p12:ro" -v "${work}:/work" ic-android-signer:local `
        apksigner sign --ks /signing.p12 --ks-key-alias inner-circle `
        --ks-pass stdin --out /work/signed.apk /work/input.apk
    if ($LASTEXITCODE) { throw 'Signing failed' }
    $report = docker run --rm --network none -v "${work}:/work:ro" ic-android-signer:local `
        apksigner verify --verbose --print-certs /work/signed.apk
    if ($LASTEXITCODE) { throw 'APK verification failed' }
    $signers = @($report | Where-Object { $_ -match '^Signer #\d+ certificate SHA-256 digest:' })
    if ($signers.Count -ne 1 -or $signers[0] -ne "Signer #1 certificate SHA-256 digest: $expected") {
        throw 'Unexpected Android signing identity'
    }
    [IO.File]::Copy("$work/signed.apk", $outputPath, $false)
    Write-Output $signers[0]
    Get-FileHash -LiteralPath $outputPath -Algorithm SHA256
} finally {
    foreach ($name in 'input.apk','signed.apk','signed.apk.idsig') {
        $path = Join-Path $work.FullName $name
        if (Test-Path -LiteralPath $path) { Remove-Item -LiteralPath $path }
    }
    [IO.Directory]::Delete($work.FullName)
}
