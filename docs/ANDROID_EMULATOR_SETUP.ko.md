# Windows에서 Android 프로젝트용 에뮬레이터 구성하기

Windows x64와 PowerShell 기준입니다. 프로젝트마다 AVD를 따로 만들고, 기존 Android SDK는 여러 프로젝트에서 공유할 수 있습니다. 예제는 Minjj Gesture에서 부팅과 앱 실행을 확인한 Android 16(API 36) Google APIs x86_64 이미지와 Pixel Tablet 프로필을 사용합니다.

## 1. SDK와 테스트 기기 선택

Android Studio가 있다면 **SDK Manager**에서 **Android SDK Command-line Tools**, **Android SDK Platform-Tools**, **Android Emulator**, 원하는 시스템 이미지를 설치합니다. **Device Manager → Create Virtual Device**에서도 같은 이미지와 기기 프로필을 선택할 수 있습니다. 아래 명령줄 예제를 함께 사용할 경우, Studio에서 만든 기기는 기본 AVD 위치를 사용하므로 프로젝트별 경로를 설정하는 대신 Studio에서 그 기기를 실행하고 ADB 번호를 확인하세요. [Android Studio의 가상 기기 관리](https://developer.android.com/studio/run/managing-avds)

Android Studio 없이 구성하려면 Windows용 **Command-line Tools**를 받아 SDK 폴더의 `cmdline-tools/latest`에 풉니다. `cmdline-tools/latest/bin/sdkmanager.bat`과 같은 경로에 배치합니다. 명령줄 도구에 필요한 JDK를 준비하고, 프로젝트 빌드에 필요한 JDK와 SDK 버전은 해당 프로젝트의 Gradle 설정을 따릅니다. [SDK Manager 설치 문서](https://developer.android.com/tools/sdkmanager)

| 설정 | 예제 | 다른 프로젝트에서 바꿀 값 |
| --- | --- | --- |
| Android SDK | `%LOCALAPPDATA%\Android\Sdk` | 이미 설치한 SDK의 실제 경로 |
| 시스템 이미지 | `system-images;android-36;google_apis;x86_64` | 테스트할 API 수준, 이미지 유형, 호스트에 맞는 ABI |
| 기기 프로필 | `pixel_tablet` | 휴대전화, 태블릿 등 테스트 대상에 맞는 프로필 |
| AVD 이름 | `MyApp_Tablet_API_36` | 프로젝트·기기·API를 구분할 수 있는 이름 |
| 콘솔 포트 | `5562` | 사용 중인 AVD와 겹치지 않는 짝수 포트 |

시스템 이미지의 API 수준은 에뮬레이터에서 실행하는 Android 버전입니다. 앱의 `minSdk` 이상을 선택하고, 호환성 검증이 필요하면 지원 하한과 주요 대상 버전의 AVD를 각각 만듭니다. Gradle의 `compileSdk`에 해당하는 SDK Platform은 빌드용으로 별도 설치합니다.

## 2. 프로젝트별 AVD 만들기

새 프로젝트 루트에서 다음 예제를 실행합니다. SDK가 다른 곳에 있다면 첫 줄을 수정합니다. JDK가 자동으로 인식되지 않으면 현재 PowerShell 세션에서 `JAVA_HOME`을 설치한 JDK의 루트로 지정합니다.

```powershell
$env:ANDROID_HOME = Join-Path $env:LOCALAPPDATA 'Android\Sdk'
$project = (Get-Location).Path
$env:ANDROID_USER_HOME = Join-Path $project '.tools\android-user'
$env:ANDROID_AVD_HOME = Join-Path $project '.tools\avd'
New-Item -ItemType Directory -Force $env:ANDROID_USER_HOME, $env:ANDROID_AVD_HOME | Out-Null

$sdkmanager = Join-Path $env:ANDROID_HOME 'cmdline-tools\latest\bin\sdkmanager.bat'
$avdmanager = Join-Path $env:ANDROID_HOME 'cmdline-tools\latest\bin\avdmanager.bat'
$emulator = Join-Path $env:ANDROID_HOME 'emulator\emulator.exe'
$adb = Join-Path $env:ANDROID_HOME 'platform-tools\adb.exe'
$image = 'system-images;android-36;google_apis;x86_64'
$profile = 'pixel_tablet'
$avdName = 'MyApp_Tablet_API_36'
$port = 5562
$serial = "emulator-$port"

& $sdkmanager "--sdk_root=$env:ANDROID_HOME" --licenses
& $sdkmanager "--sdk_root=$env:ANDROID_HOME" 'platform-tools' 'emulator' $image
if ($LASTEXITCODE -ne 0) { throw 'SDK 패키지 설치 실패' }

& $emulator -accel-check
if ($LASTEXITCODE -ne 0) { throw 'Windows 가상화 가속 상태를 확인하세요.' }

if (!(Test-Path (Join-Path $env:ANDROID_AVD_HOME "$avdName.ini"))) {
    'no' | & $avdmanager create avd --name $avdName --package $image --device $profile
    if ($LASTEXITCODE -ne 0) { throw 'AVD 생성 실패' }
}
& $emulator -list-avds
```

`-accel-check`에서 WHPX가 사용 가능하다고 표시되면 다음 단계로 진행합니다. 사용할 수 없다면 BIOS/UEFI의 CPU 가상화와 Windows 기능의 **Windows Hypervisor Platform**을 확인합니다. Windows 기능을 새로 켜는 경우 재부팅한 뒤 다시 확인합니다. [Windows 가상화 가속 설정](https://developer.android.com/studio/run/emulator-acceleration)

이미지 이름은 `sdkmanager --list`, 프로필 ID는 `avdmanager list device`로 찾을 수 있습니다. 이미 만든 AVD의 이미지나 프로필을 바꿀 때는 새 이름으로 생성합니다. `.tools/`는 로컬 환경 데이터이므로 Git에서 제외합니다. 새 PowerShell을 열면 같은 경로 변수를 다시 설정해야 프로젝트 AVD가 표시됩니다. [환경 변수](https://developer.android.com/tools/variables) · [AVD 생성 명령](https://developer.android.com/tools/avdmanager)

## 3. 실행하고 부팅 확인하기

`adb devices -l`에서 선택한 포트가 다른 에뮬레이터에 쓰이는지 확인하세요. 아래 명령은 창을 엽니다. 자동화에서 백그라운드로 실행하려면 인수에 `-no-window`를 추가하고 `-WindowStyle Hidden`으로 시작합니다. `-no-snapshot`은 빠른 부팅 스냅샷 없이 시작하는 옵션이며, 설치한 앱과 사용자 데이터는 디스크에 유지됩니다. [에뮬레이터 실행 옵션](https://developer.android.com/studio/run/emulator-commandline)

```powershell
& $adb devices -l
Start-Process -FilePath $emulator -WindowStyle Normal -ArgumentList @(
    '-avd', $avdName, '-port', $port, '-gpu', 'swiftshader', '-no-snapshot'
)

$deadline = (Get-Date).AddMinutes(4)
do {
    $boot = & $adb -s $serial shell getprop sys.boot_completed 2>$null
    if ($boot -contains '1') { break }
    Start-Sleep -Seconds 2
} while ((Get-Date) -lt $deadline)
if ($boot -notcontains '1') { throw "$serial 부팅 시간 초과" }
if ((& $adb -s $serial emu avd name) -notcontains $avdName) {
    throw "$serial 에서 다른 AVD가 실행 중입니다."
}
& $adb -s $serial shell getprop ro.build.version.sdk
```

## 4. 앱 설치와 기본 동작 확인

예제의 APK 경로와 패키지·Activity를 실제 프로젝트 값으로 바꿉니다. 멀티 모듈이나 제품 변형을 쓰는 프로젝트는 빌드 태스크와 APK 출력 경로도 확인하세요. 설치, 입력, 로그 수집, 종료 명령에 모두 `-s $serial`을 붙이면 실기기가 함께 연결돼 있어도 선택한 에뮬레이터만 조작합니다. [ADB 명령과 장치 선택](https://developer.android.com/tools/adb)

```powershell
.\gradlew.bat :app:assembleDebug
if ($LASTEXITCODE -ne 0) { throw 'APK 빌드 실패' }
& $adb -s $serial install -r '.\app\build\outputs\apk\debug\app-debug.apk'
if ($LASTEXITCODE -ne 0) { throw 'APK 설치 실패' }
& $adb -s $serial shell am start -W -n 'com.example.myapp/.MainActivity'
& $adb -s $serial logcat -d -b crash -t 100

# PowerShell 버전에 상관없이 PNG 바이트를 보존하는 캡처 방식
& $adb -s $serial shell screencap -p /data/local/tmp/emulator-screen.png
& $adb -s $serial pull /data/local/tmp/emulator-screen.png .tools/emulator-screen.png

# 테스트가 끝나면 해당 AVD만 종료
& $adb -s $serial emu kill
```

최초 확인은 앱 실행, 첫 화면 표시, 대표 사용자 흐름 1회, 크래시 로그 확인 순서로 진행합니다. 결과에는 AVD 이름, API와 ABI, 화면 크기, APK 버전, 수행한 동작을 기록하면 재현하기 쉽습니다.

## 5. 프로젝트별 추가 설정

일반 앱은 APK를 설치하고 실행하면 됩니다. Minjj Gesture처럼 다른 앱 위에 표시하거나 Shizuku를 쓰는 앱은 테스트용 AVD에서 해당 권한과 서비스를 따로 준비합니다. Shizuku는 버전에 따라 시작 명령이 다를 수 있으므로 앱의 **View command**에 표시된 명령을 사용합니다. Minjj Gesture 전용 자동 배포와 실제 검증 기록은 별도 문서에 있습니다. [Shizuku 시작 안내](https://shizuku.rikka.app/guide/setup/) · [Minjj Gesture 에뮬레이터 검증](EMULATOR.ko.md)

| 증상 | 확인할 항목 |
| --- | --- |
| `sdkmanager.bat`을 찾을 수 없음 | SDK 루트, `cmdline-tools/latest/bin` 구조, `JAVA_HOME` |
| AVD 이름이 목록에 없음 | 현재 PowerShell의 `ANDROID_AVD_HOME` 값과 AVD 생성 결과 |
| 실행은 됐지만 ADB가 `offline` | 첫 부팅 완료 여부와 에뮬레이터 출력. 실행 중인 다른 AVD와 포트가 겹치는지도 확인 |
| 화면이 검거나 그래픽 초기화에 실패 | 에뮬레이터 출력의 그래픽 오류와 `-gpu swiftshader` 적용 여부 |
| `INSTALL_FAILED_UPDATE_INCOMPATIBLE` | 기존 설치본과 새 APK의 서명 키. 테스트 데이터를 유지해야 한다면 동일한 키로 빌드 |

Google APIs 이미지에서 통과한 결과는 그 이미지에 대한 검증입니다. 제조사별 제스처, 권한 화면, 백그라운드 실행 정책에 의존하는 기능은 해당 제조사의 실기기에서 확인합니다.
