param([switch]$NoOcr, [switch]$Upgrade, [string]$SigningFile)
$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path $PSScriptRoot -Parent
$appVersion = [regex]::Match((Get-Content (Join-Path $projectRoot 'app/build.gradle') -Raw), "versionName = '([^']+)'").Groups[1].Value
if (-not $appVersion) { throw 'Cannot read app version.' }
$sibling = Join-Path (Split-Path $projectRoot -Parent) 'lifehub-android'
if (-not $env:JAVA_HOME -and (Test-Path (Join-Path $sibling '.build-tools/jdk-17.0.20+8'))) {
    $env:JAVA_HOME = (Resolve-Path (Join-Path $sibling '.build-tools/jdk-17.0.20+8')).Path
}
if (-not $env:GRADLE_USER_HOME -and (Test-Path (Join-Path $sibling '.gradle'))) {
    $env:GRADLE_USER_HOME = (Resolve-Path (Join-Path $sibling '.gradle')).Path
}
$gradle = Join-Path $sibling '.build-tools/gradle-9.4.1/bin/gradle.bat'
if (-not (Test-Path $gradle)) { $gradle = Join-Path $projectRoot 'gradlew.bat' }
if ($SigningFile -and -not $Upgrade) {
    $signing = Get-Content -LiteralPath $SigningFile -Raw | ConvertFrom-Json
    $env:FOLIO_KEYSTORE = $signing.keystore
    $env:FOLIO_STORE_PASSWORD = $signing.password
    $env:FOLIO_KEY_PASSWORD = $signing.password
    $env:FOLIO_KEY_ALIAS = $signing.alias
}
if (-not $Upgrade -and -not $env:FOLIO_KEYSTORE) { throw 'Set a private SigningFile or FOLIO_* signing environment variables.' }
try {
    $ocrValue = if ($NoOcr) { 'false' } else { 'true' }
    $upgradeValue = if ($Upgrade) { 'true' } else { 'false' }
    & $gradle -p $projectRoot "-PwithOcr=$ocrValue" "-PupgradeSigning=$upgradeValue" :app:clean :app:assembleRelease :app:bundleRelease :app:testDebugUnitTest :app:lintRelease
    if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
    & python (Join-Path $projectRoot 'tools/verify-release-resources.py') (Join-Path $projectRoot 'app/build/outputs/apk/release/app-release.apk')
    if ($LASTEXITCODE -ne 0) { throw 'Release resource/license gate failed.' }
    $dist = Join-Path $projectRoot 'dist'
    New-Item -ItemType Directory -Force $dist | Out-Null
    $suffix = if ($NoOcr) { '-no-ocr' } else { '' }
    if ($Upgrade) { $suffix += '-upgrade' }
    Copy-Item -LiteralPath (Join-Path $projectRoot 'app/build/outputs/apk/release/app-release.apk') -Destination (Join-Path $dist "folio-$appVersion$suffix.apk")
    if (-not $Upgrade) { Copy-Item -LiteralPath (Join-Path $projectRoot 'app/build/outputs/bundle/release/app-release.aab') -Destination (Join-Path $dist "folio-$appVersion$suffix.aab") }
    Get-FileHash -LiteralPath (Join-Path $dist "folio-$appVersion$suffix.apk") -Algorithm SHA256
} finally {
    Remove-Item Env:FOLIO_STORE_PASSWORD,Env:FOLIO_KEY_PASSWORD -ErrorAction SilentlyContinue
}
