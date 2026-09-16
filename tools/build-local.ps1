param([switch]$NoOcr)
$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path $PSScriptRoot -Parent
$appVersion = [regex]::Match((Get-Content (Join-Path $projectRoot 'app/build.gradle') -Raw), "versionName = '([^']+)'").Groups[1].Value
if (-not $appVersion) { throw 'Cannot read app version.' }
$sibling = Join-Path (Split-Path $projectRoot -Parent) 'lifehub-android'
if (-not $env:JAVA_HOME -and (Test-Path (Join-Path $sibling '.build-tools/jdk-17.0.20+8'))) {
    $env:JAVA_HOME = (Resolve-Path (Join-Path $sibling '.build-tools/jdk-17.0.20+8')).Path
}
if (-not $env:ANDROID_SDK_ROOT -and (Test-Path (Join-Path $sibling '.android-sdk'))) {
    $env:ANDROID_SDK_ROOT = (Resolve-Path (Join-Path $sibling '.android-sdk')).Path
}
if (-not $env:GRADLE_USER_HOME -and (Test-Path (Join-Path $sibling '.gradle'))) {
    $env:GRADLE_USER_HOME = (Resolve-Path (Join-Path $sibling '.gradle')).Path
}
$gradle = Join-Path $sibling '.build-tools/gradle-9.4.1/bin/gradle.bat'
if (-not (Test-Path $gradle)) { $gradle = Join-Path $projectRoot 'gradlew.bat' }
$ocrValue = if ($NoOcr) { 'false' } else { 'true' }
& $gradle -p $projectRoot "-PwithOcr=$ocrValue" :app:clean :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
$dist = Join-Path $projectRoot 'dist'
New-Item -ItemType Directory -Force $dist | Out-Null
$filename = if ($NoOcr) { "folio-$appVersion-no-ocr-debug.apk" } else { "folio-$appVersion-debug.apk" }
Copy-Item -LiteralPath (Join-Path $projectRoot 'app/build/outputs/apk/debug/app-debug.apk') -Destination (Join-Path $dist $filename)
Get-FileHash -LiteralPath (Join-Path $dist $filename) -Algorithm SHA256
