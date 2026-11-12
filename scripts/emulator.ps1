param(
    [switch]$Install,
    [switch]$Deploy,
    [switch]$Visible,
    [ValidateRange(5554, 5682)][int]$Port = 5560
)

$ErrorActionPreference = 'Stop'
if ($Port % 2 -ne 0) { throw 'Choose an even emulator console port.' }
$projectRoot = Split-Path -Parent $PSScriptRoot
$toolRoot = Join-Path $projectRoot '.tools'
$env:JAVA_HOME = Join-Path $toolRoot 'jdk'
$env:ANDROID_HOME = Join-Path $toolRoot 'android-sdk'
$env:ANDROID_USER_HOME = Join-Path $toolRoot 'android-user'
$env:ANDROID_AVD_HOME = Join-Path $toolRoot 'avd'
$managerBin = Join-Path $env:ANDROID_HOME 'cmdline-tools\latest\bin'
$emulator = Join-Path $env:ANDROID_HOME 'emulator\emulator.exe'
$adb = Join-Path $env:ANDROID_HOME 'platform-tools\adb.exe'
$image = 'system-images;android-36;google_apis;x86_64'
$imagePath = Join-Path $env:ANDROID_HOME 'system-images\android-36\google_apis\x86_64\package.xml'
$name = 'Minjj_Tablet_API_36'
$serial = "emulator-$Port"

New-Item -ItemType Directory -Force -Path $env:ANDROID_USER_HOME, $env:ANDROID_AVD_HOME | Out-Null
if ($Install -and (!(Test-Path $emulator) -or !(Test-Path $imagePath))) {
    & "$managerBin\sdkmanager.bat" "--sdk_root=$env:ANDROID_HOME" emulator $image
    if ($LASTEXITCODE -ne 0) { throw 'Emulator SDK installation failed.' }
}
if (!(Test-Path $emulator) -or !(Test-Path $imagePath)) {
    throw 'Emulator SDK is missing. Run with -Install first.'
}
if (!(Test-Path (Join-Path $env:ANDROID_AVD_HOME "$name.ini"))) {
    'no' | & "$managerBin\avdmanager.bat" create avd --name $name --package $image --device pixel_tablet
    if ($LASTEXITCODE -ne 0) { throw 'AVD creation failed.' }
}

$existing = & $adb devices
if ($existing -match "^$serial\s") {
    $runningName = & $adb -s $serial emu avd name
    if ($runningName -notcontains $name) { throw "$serial is occupied by a different emulator." }
} else {
    & $emulator -accel-check
    if ($LASTEXITCODE -ne 0) { throw 'Enable a supported Windows hypervisor before starting the emulator.' }
    $arguments = @('-avd', $name, '-port', $Port, '-gpu', 'swiftshader', '-no-snapshot', '-no-boot-anim')
    $windowStyle = 'Normal'
    if (!$Visible) {
        $arguments += '-no-window'
        $windowStyle = 'Hidden'
    }
    $process = Start-Process -FilePath $emulator -ArgumentList $arguments -WindowStyle $windowStyle -PassThru `
        -RedirectStandardOutput (Join-Path $toolRoot "$name.stdout.log") `
        -RedirectStandardError (Join-Path $toolRoot "$name.stderr.log")
}

$deadline = (Get-Date).AddMinutes(4)
while ((Get-Date) -lt $deadline) {
    if ($process -and $process.HasExited) {
        throw "Emulator exited. Read .tools/$name.stderr.log."
    }
    $ready = & $adb -s $serial shell getprop sys.boot_completed 2>$null
    if ($ready -contains '1') {
        break
    }
    Start-Sleep -Seconds 2
}
if ($ready -notcontains '1') {
    throw "Emulator did not finish booting in four minutes. Read .tools/$name.stderr.log."
}
if ((& $adb -s $serial emu avd name) -notcontains $name) {
    throw "$serial is not the project's emulator."
}

if ($Deploy) {
    $appApk = Join-Path $projectRoot 'app\build\outputs\apk\debug\app-debug.apk'
    if (!(Test-Path $appApk)) { throw 'Run scripts/build.ps1 first.' }
    $shizukuApk = Join-Path $toolRoot 'shizuku-emulator.apk'
    if (!(Test-Path $shizukuApk)) {
        $url = 'https://github.com/RikkaApps/Shizuku/releases/download/v13.6.0/shizuku-v13.6.0.r1086.2650830c-release.apk'
        Invoke-WebRequest -Uri $url -OutFile $shizukuApk
    }
    $expectedHash = '6E273AB0E991C4E79BC8B1BBB9B9DD739CCAC1A8712A541A214078886B7B790F'
    if ((Get-FileHash -LiteralPath $shizukuApk -Algorithm SHA256).Hash -ne $expectedHash) {
        throw 'Shizuku APK hash mismatch. Replace the cached APK with the official v13.6.0 asset.'
    }
    foreach ($apk in @($shizukuApk, $appApk)) {
        & $adb -s $serial install -r $apk
        if ($LASTEXITCODE -ne 0) { throw "Could not install $apk on $serial." }
    }
    & $adb -s $serial shell cmd overlay enable-exclusive --category com.android.internal.systemui.navbar.gestural
    if ($LASTEXITCODE -ne 0) { throw 'Could not enable gesture navigation on the emulator.' }
    $installed = & $adb -s $serial shell pm path moe.shizuku.privileged.api
    $apkRoot = [regex]::Match(($installed -join "`n"), '(?m)^package:(/data/app/[^\s]+/moe\.shizuku\.privileged\.api-[\w+=-]+)/base\.apk\s*$').Groups[1].Value
    if (!$apkRoot) { throw 'Could not locate the installed Shizuku APK.' }
    & $adb -s $serial shell "$apkRoot/lib/x86_64/libshizuku.so"
    if ($LASTEXITCODE -ne 0) { throw 'Could not start Shizuku as ADB shell.' }
    & $adb -s $serial shell am start -n io.github.minjj.oho/.MainActivity
}
Write-Output "$name is ready at $serial"
