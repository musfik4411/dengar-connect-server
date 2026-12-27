# Windows, PowerShell 7 and JDK 21. Run after :app:assembleRelease.
[CmdletBinding()]
param([string]$OutputName = 'Dengar-2.6.1.apk')

$ErrorActionPreference = 'Stop'
if (!$IsWindows) { throw 'Windows DPAPI is required for this personal signing helper.' }
if ($OutputName -notmatch '^[a-zA-Z0-9._-]+\.apk$') { throw 'Expected an APK file name.' }
$root = Split-Path -Parent $PSScriptRoot
$private = Join-Path $root '.signing'
$out = Join-Path $root 'dist'
$inputApk = Join-Path $root 'app\build\outputs\apk\release\app-release-unsigned.apk'
$apk = Join-Path $out $OutputName
$store = Join-Path $private 'dengar.p12'
$protected = Join-Path $private 'password.dpapi'
$tools = Join-Path $env:ANDROID_HOME 'build-tools\36.0.0'
$keytool = Join-Path $env:JAVA_HOME 'bin\keytool.exe'
$signer = Join-Path $tools 'apksigner.bat'
$align = Join-Path $tools 'zipalign.exe'
foreach ($file in @($inputApk, $keytool, $signer, $align)) {
    if (!(Test-Path -LiteralPath $file -PathType Leaf)) { throw "Missing $file" }
}
New-Item -ItemType Directory -Force $private, $out | Out-Null
if ((Test-Path -LiteralPath $store) -ne (Test-Path -LiteralPath $protected)) {
    throw 'Signing files incomplete. Restore the original pair before updating this app.'
}
$mode = [Security.Cryptography.DataProtectionScope]::CurrentUser
try {
    if (!(Test-Path -LiteralPath $store)) {
        $bytes = [byte[]]::new(32)
        [Security.Cryptography.RandomNumberGenerator]::Fill($bytes)
        $env:DENGAR_SIGNING_PASS = [Convert]::ToBase64String($bytes)
        [IO.File]::WriteAllBytes($protected, [Security.Cryptography.ProtectedData]::Protect($bytes, $null, $mode))
        & $keytool -genkeypair -keystore $store -storetype PKCS12 -alias dengar -keyalg RSA -keysize 3072 -validity 10000 -dname 'CN=Dengar Personal' -storepass:env DENGAR_SIGNING_PASS
        if ($LASTEXITCODE) { throw 'Could not create the personal signing key.' }
    } else {
        $bytes = [Security.Cryptography.ProtectedData]::Unprotect([IO.File]::ReadAllBytes($protected), $null, $mode)
        $env:DENGAR_SIGNING_PASS = [Convert]::ToBase64String($bytes)
    }
    & $signer sign --ks $store --ks-key-alias dengar --ks-pass env:DENGAR_SIGNING_PASS --v4-signing-enabled false --out $apk $inputApk
    if ($LASTEXITCODE) { throw 'APK signing failed.' }
} finally {
    $env:DENGAR_SIGNING_PASS = $null
    if ($bytes) { [Array]::Clear($bytes, 0, $bytes.Length) }
}
& $signer verify --verbose --print-certs $apk
if ($LASTEXITCODE) { throw 'APK signature verification failed.' }
& $align -c -P 16 4 $apk
if ($LASTEXITCODE) { throw 'APK alignment verification failed.' }
$hash = (Get-FileHash -LiteralPath $apk -Algorithm SHA256).Hash.ToLowerInvariant()
"$hash  $OutputName" | Set-Content -LiteralPath "$apk.sha256" -Encoding ascii
Write-Output "$apk  SHA-256 $hash"
