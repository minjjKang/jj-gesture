param([string[]]$Tasks = @(':gesture-core:test', ':app:testDebugUnitTest', ':app:assembleDebug', ':app:lintDebug'))
$ErrorActionPreference = 'Stop'
$taskRoot = Split-Path -Parent $PSScriptRoot
$env:JAVA_HOME = "$taskRoot\.tools\jdk"
$env:ANDROID_HOME = "$taskRoot\.tools\android-sdk"
$env:GRADLE_USER_HOME = "$taskRoot\.tools\gradle-cache"
if (-not (Test-Path "$env:JAVA_HOME\bin\java.exe")) { throw 'JDK 17 is missing; see README.md.' }
& "$taskRoot\gradlew.bat" -p $taskRoot @Tasks --console=plain --no-daemon
exit $LASTEXITCODE
