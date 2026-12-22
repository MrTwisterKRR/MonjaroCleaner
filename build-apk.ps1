$ErrorActionPreference = 'Stop'

$ProjectRoot = Split-Path -Parent $MyInvocation.MyCommand.Path
$OldJunction = 'D:\tmp\monjaro-boost-src'
$StageDir = 'D:\tmp\monjaro-boost-stage'
$CustomBuildDir = 'D:/tmp/monjaro-boost-build'

if (-not $env:JAVA_HOME -or -not (Test-Path "$env:JAVA_HOME\bin\java.exe")) {
    $env:JAVA_HOME = 'D:\PRODUCTION\ANDROID\Android Studio\jbr'
}
if (-not $env:ANDROID_HOME -or -not (Test-Path $env:ANDROID_HOME)) {
    $env:ANDROID_HOME = 'D:\PRODUCTION\ANDROID\SDK'
}
$env:ANDROID_SDK_ROOT = $env:ANDROID_HOME

if (-not (Test-Path "$env:JAVA_HOME\bin\java.exe")) {
    throw "JDK not found at $env:JAVA_HOME"
}
if (-not (Test-Path $env:ANDROID_HOME)) {
    throw "Android SDK not found at $env:ANDROID_HOME"
}

if (Test-Path $OldJunction) {
    $existing = Get-Item $OldJunction -Force
    if ($existing.Attributes -band [IO.FileAttributes]::ReparsePoint) {
        cmd /c "rmdir `"$OldJunction`"" | Out-Null
    }
}

$BuildDir = $ProjectRoot
$GradleArgs = @('testDebugUnitTest', 'assembleDebug')
if ($ProjectRoot -match '[^\x00-\x7F]') {
    New-Item -ItemType Directory -Force -Path $StageDir | Out-Null
    Write-Host "==> Syncing project to ASCII staging dir: $StageDir" -ForegroundColor DarkGray
    & robocopy $ProjectRoot $StageDir /MIR /NFL /NDL /NJH /NJS /XD .git .gradle build dist /XF *.apk | Out-Null
    if ($LASTEXITCODE -ge 8) {
        throw "robocopy failed with exit code $LASTEXITCODE"
    }
    $BuildDir = $StageDir
    $GradleArgs += "-Pmonjaro.buildDir=$CustomBuildDir"
}

Push-Location $BuildDir
try {
    Write-Host "==> Running unit tests and assembling APK..." -ForegroundColor Cyan
    & .\gradlew.bat @GradleArgs
    if ($LASTEXITCODE -ne 0) {
        throw "Gradle build failed with exit code $LASTEXITCODE"
    }
} finally {
    Pop-Location
}

$GradleFile = Join-Path $ProjectRoot 'app\build.gradle.kts'
$VersionName = '2.0.0'
if (Test-Path $GradleFile) {
    $match = Select-String -Path $GradleFile -Pattern 'versionName\s*=\s*"([^"]+)"' | Select-Object -First 1
    if ($match) {
        $VersionName = $match.Matches[0].Groups[1].Value
    }
}

$ApkSource = if ($ProjectRoot -match '[^\x00-\x7F]') {
    'D:\tmp\monjaro-boost-build\app\outputs\apk\debug\app-debug.apk'
} else {
    Join-Path $ProjectRoot 'app\build\outputs\apk\debug\app-debug.apk'
}
$DistDir = Join-Path $ProjectRoot 'dist'
$ApkDest = Join-Path $DistDir "MonjaroCleaner-v$VersionName.apk"

if (-not (Test-Path $ApkSource)) {
    throw "Expected APK not found at $ApkSource"
}

New-Item -ItemType Directory -Force -Path $DistDir | Out-Null
Copy-Item -Force $ApkSource $ApkDest

$SizeMb = [math]::Round((Get-Item $ApkDest).Length / 1MB, 2)
Write-Host "==> Build complete: $ApkDest ($SizeMb MB)" -ForegroundColor Green
