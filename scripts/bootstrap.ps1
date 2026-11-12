$ErrorActionPreference = 'Stop'
$taskRoot = Split-Path -Parent $PSScriptRoot
$taskTools = Join-Path $taskRoot '.tools'
New-Item -ItemType Directory -Force $taskTools | Out-Null
function Get-VerifiedArchive([string]$Url, [string]$File, [string]$Hash) {
    if (-not (Test-Path -LiteralPath $File)) { Invoke-WebRequest -Uri $Url -OutFile $File }
    if ((Get-FileHash -LiteralPath $File -Algorithm SHA256).Hash -ne $Hash) {
        throw "Checksum mismatch: $File. Remove the failed download and retry."
    }
}
$taskJava = Join-Path $taskTools 'jdk'
if (-not (Test-Path "$taskJava\bin\java.exe")) {
    $taskRelease = Invoke-RestMethod 'https://api.adoptium.net/v3/assets/latest/17/hotspot?architecture=x64&image_type=jdk&os=windows&vendor=eclipse'
    $taskPackage = @($taskRelease)[0].binary.package
    $taskArchive = Join-Path $taskTools 'jdk17.zip'
    Get-VerifiedArchive $taskPackage.link $taskArchive $taskPackage.checksum
    $taskExtract = Join-Path $taskTools 'jdk-extract'
    Expand-Archive -LiteralPath $taskArchive -DestinationPath $taskExtract -Force
    $taskSource = Get-ChildItem $taskExtract -Directory | Select-Object -First 1
    Copy-Item -LiteralPath $taskSource.FullName -Destination $taskJava -Recurse
}
$env:JAVA_HOME = $taskJava
$env:GRADLE_USER_HOME = Join-Path $taskTools 'gradle-cache'
$taskSdk = Join-Path $taskTools 'android-sdk'
$taskManager = Join-Path $taskSdk 'cmdline-tools\latest\bin\sdkmanager.bat'
if (-not (Test-Path $taskManager)) {
    $taskArchive = Join-Path $taskTools 'commandline-15859902.zip'
    Get-VerifiedArchive 'https://dl.google.com/android/repository/commandlinetools-win-15859902_latest.zip' $taskArchive '90ae805d20434428bffcb699c290860f19bb5f66a67e6b330067e3de801fb04a'
    $taskExtract = Join-Path $taskTools 'android-extract'
    Expand-Archive -LiteralPath $taskArchive -DestinationPath $taskExtract -Force
    New-Item -ItemType Directory -Force "$taskSdk\cmdline-tools" | Out-Null
    Copy-Item -LiteralPath "$taskExtract\cmdline-tools" -Destination "$taskSdk\cmdline-tools\latest" -Recurse
}
# sdkmanager presents any licenses that need review interactively.
& $taskManager "--sdk_root=$taskSdk" 'platforms;android-36' 'build-tools;35.0.0' 'platform-tools'
if ($LASTEXITCODE -ne 0 -or -not (Test-Path "$taskSdk\platforms\android-36\android.jar")) {
    throw 'SDK setup failed. Run sdkmanager --licenses, then retry.'
}
Set-Content -LiteralPath (Join-Path $taskRoot 'local.properties') -Value ('sdk.dir=' + $taskSdk.Replace('\', '/').Replace(':', '\:')) -Encoding ASCII
Write-Host 'Ready. Run .\scripts\build.ps1'
