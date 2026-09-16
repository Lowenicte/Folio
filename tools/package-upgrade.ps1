param([switch]$NoOcr)
$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path $PSScriptRoot -Parent
$appVersion = [regex]::Match((Get-Content (Join-Path $projectRoot 'app/build.gradle') -Raw), "versionName = '([^']+)'").Groups[1].Value
if (-not $appVersion) { throw 'Cannot read app version.' }
$sibling = Join-Path (Split-Path $projectRoot -Parent) 'lifehub-android'
if (-not $env:JAVA_HOME) { $env:JAVA_HOME = (Resolve-Path (Join-Path $sibling '.build-tools/jdk-17.0.20+8')).Path }
$sdkRoot = if ($env:ANDROID_SDK_ROOT) { $env:ANDROID_SDK_ROOT } else { Join-Path $sibling '.android-sdk' }
$signer = Join-Path $sdkRoot 'build-tools/36.0.0/apksigner.bat'
$suffix = if ($NoOcr) { '-no-ocr' } else { '' }
$sourceApk = Join-Path $projectRoot "dist/folio-$appVersion$suffix.apk"
$targetApk = Join-Path $projectRoot "dist/folio-$appVersion$suffix-upgrade.apk"
$debugKey = Join-Path $env:USERPROFILE '.android/debug.keystore'
if (-not (Test-Path -LiteralPath $debugKey)) { throw 'The original debug signing key is required for an upgrade package.' }
# Re-sign the unchanged non-debuggable release APK. The Android debug-key password is public.
& $signer sign --ks $debugKey --ks-key-alias androiddebugkey --ks-pass pass:android --key-pass pass:android --out $targetApk $sourceApk
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
& $signer verify --verbose --print-certs $targetApk
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
