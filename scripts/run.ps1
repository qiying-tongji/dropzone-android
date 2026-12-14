# 从仓库根目录构建调试版，并在已连接的设备上安装和启动。
$ErrorActionPreference = 'Stop'
Push-Location (Split-Path -Parent $PSScriptRoot)
try {
    # 优先使用环境变量配置的 SDK，不覆写开发者的 local.properties。
    $adb = if ($env:ANDROID_HOME) {
        Join-Path $env:ANDROID_HOME 'platform-tools/adb.exe'
    } else {
        (Get-Command adb.exe).Source
    }
    & .\gradlew.bat :app:assembleDebug
    if ($LASTEXITCODE -ne 0) { throw 'Gradle build failed.' }
    & $adb install -r app/build/outputs/apk/debug/app-debug.apk
    if ($LASTEXITCODE -ne 0) { throw 'APK installation failed.' }
    & $adb shell am start -n com.bitocean.dropzone/.MainActivity
    if ($LASTEXITCODE -ne 0) { throw 'App launch failed.' }
} finally {
    Pop-Location
}
