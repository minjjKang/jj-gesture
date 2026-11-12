# Android 16 에뮬레이터

## 끌어서 슬라이드 전용 인식 시간 — 2026-11-08

제스처 설정의 **긴 제스처** 섹션에서 **길게 밀기 인식 시간** 아래에 **끌어서 슬라이드 인식 시간**을 추가했습니다. 200~800ms 범위를 10ms 단위로 조절하며, 안쪽으로 밀기의 긴 동작에 `끌어서 슬라이드`를 지정한 핸들에만 적용합니다. 나머지 긴 제스처는 기존 인식 시간을 사용합니다. 기존 설치와 이전 JSON 백업은 기존 `hold` 값을 전용 인식 시간의 초기값으로 가져오며, 이후 두 설정은 독립적으로 저장됩니다.

Android 16(API 36) `emulator-5560` / `Minjj_Tablet_API_36`에서 새 슬라이더가 같은 긴 제스처 카드에 표시되는지 확인했습니다. 슬라이더로 200ms·800ms·310ms를 설정하고 일반 인식 시간은 유지되는지 확인한 뒤, 일반 인식 시간을 620ms로 바꿔도 슬라이드 시간 310ms가 유지되는지 확인했습니다. 앱 강제 종료·재실행 후에도 두 값과 표시가 유지됐으며, 검증 후 두 설정을 원래 값으로 복원했습니다. [설정 화면](emulator-evidence/slide-recognition-time.png). UI XML·화면 캡처·검증 스크립트와 결과는 `app/build/slide-recognition-qa/`에 저장했습니다. 모든 ADB 명령은 `adb -s emulator-5560`으로 대상을 지정했습니다.

`scripts/build.ps1`의 JVM·Robolectric 테스트 40개, debug APK 빌드와 Android lint가 통과했습니다(lint 오류 0개, 경고 13개). 좌우 핸들의 전용 시간 경계, 대각선·일반 긴 제스처의 시간 유지, 거리 미달·방향 전환 시 타이머 초기화, 손가락이 멈춘 상태의 예약 인식과 빠른 실행 설정 조합, 기존 설정·백업의 호환성을 검증했습니다.

## 빠른 도구 모음의 키보드 유지 — 2026-11-08

Android 16(API 36) `emulator-5560` / `Minjj_Tablet_API_36`의 Android 설정 검색창에서 확인했습니다. 기존 APK는 오른쪽 2번 핸들의 긴 아래 대각선 제스처로 빠른 도구 모음을 열면 키보드가 닫혔습니다. 수정 APK는 `FLAG_ALT_FOCUSABLE_IM`으로 도구 모음을 IME 입력 대상에서 제외하고 `SOFT_INPUT_STATE_UNCHANGED`로 키보드 표시 상태를 유지합니다. 창 포커스는 유지해 기존 Back 처리를 사용합니다.

접근성 오버레이에서 도구 모음 열기, Back으로 닫기, 바깥 터치로 닫기, 같은 제스처 반복 시 키보드 표시가 유지됐습니다. Back으로 도구 모음을 닫은 뒤 검색창에 텍스트를 이어 입력했습니다. 키보드가 닫힌 상태에서도 도구 모음을 열고 닫았으며 키보드가 나타나지 않았습니다. 도구 모음은 키보드 위쪽 가용 영역에 배치됐습니다. [키보드와 도구 모음 동시 표시](emulator-evidence/quick-tools-ime.png)

검증 명령은 모두 `adb -s emulator-5560`으로 대상을 지정했습니다. 검증용 접근성 활성화 설정은 성공·실패 모두 자동 원복했고, 연결된 실기기는 변경하지 않았습니다. 결과와 WindowManager·IME 상태, 화면 캡처는 `app/build/quick-tools-ime-qa/`에 저장했습니다. 일반 앱 오버레이 경로와 제조사별 실기기는 이번 검증에 포함하지 않았습니다. `scripts/build.ps1`의 JVM 테스트, debug APK 빌드와 Android lint가 통과했습니다(lint 오류 0개, 경고 13개).

## JSON 설정 백업·복원 — 2026-11-08

Android 16(API 36) `emulator-5560` / `Minjj_Tablet_API_36`에 debug APK를 설치하고 메인 화면의 **설정 백업/복원**을 확인했습니다. Android 문서 선택기로 Downloads에 JSON 백업을 저장했습니다. 파일의 `format`은 `io.github.minjj.oho.settings`, `version`은 정수 `1`이며 `gestures`와 `quickTools`에 설정을 담습니다. UTF-8로 저장하고 UTF-8 BOM이 있는 파일도 읽습니다. 읽기 제한은 256 Ki 문자입니다.

저장한 JSON에서 인식 거리·시간, 핸들 크기·위치·활성화·동작, 애니메이션과 빠른 도구 구성·순서·폭을 수정한 뒤 실제 파일 선택기로 복원했습니다. 복원된 모든 설정 키와 빠른 도구 저장값을 파일 내용과 비교했습니다. 잘못된 값(`distance`에 문자열), 복원 확인 취소, 문서 선택기 취소는 기존 설정을 유지했습니다. 제스처 사용 요청 상태도 유지했고 검증 후 원래 백업을 다시 복원했습니다. 화면 캡처, 백업과 결과는 `app/build/settings-backup-qa/`에 저장했습니다.

`scripts/build.ps1`은 `:gesture-core:test`, `:app:testDebugUnitTest`, `:app:assembleDebug`, `:app:lintDebug`를 실행하며 모두 통과했습니다(lint 오류 0개, 경고 13개). 추가한 Robolectric 테스트 5개는 Android API 30 환경에서 전체 설정 왕복, 기본값 복원, 잘못된 형식·버전·누락 필드·자료형·범위·각도·동작·도구 중복 거부, 사용 상태 보존, BOM과 크기 제한을 검증합니다.

## Shizuku 선택 안내와 연결 상태 분리 — 2026-11-08

제목의 `Shizuku 고급 제어 (선택)`은 선택 기능 안내로 유지하고, 오른쪽에는 현재 상태를 표시합니다. 서버가 꺼져 있으면 `실행 필요`, 사용 권한이 없으면 `권한 필요`, 권한이 있고 연결 전이면 `사용 가능`, 설정 화면 또는 제스처 서비스에 살아 있는 연결이 있으면 `연결됨`으로 표시합니다. `사용 가능` 설명에는 권한이 허용되어 있으며 필요한 동작에서 자동 연결한다는 안내를 추가했습니다.

Android 16(API 36) `emulator-5560`에서 서버 중지·시작, 직접 연결, 앱 강제 종료 후 재실행, 권한 해제 시 표시를 확인했습니다. 재실행 후에는 `선택 사항` 대신 `사용 가능`을 표시하고 권한 허용 안내를 유지했습니다. 화면 캡처와 UI XML은 `app/build/shizuku-status-qa/`에 저장했습니다. `scripts/build.ps1`의 JVM 테스트, debug APK 빌드와 Android lint가 통과했습니다(lint 오류 0개, 경고 12개).

## 물결 모양 연속 보간 — 2026-11-07

Android 16(API 36) `emulator-5560`에 수정한 debug APK를 설치하고 왼쪽 핸들의 수평·위 대각선·아래 대각선 스와이프 도중 물결을 캡처해 표시를 확인했습니다. 캡처는 `app/build/wave-verification/`에 저장했습니다. `scripts/build.ps1`의 JVM 테스트, debug APK 빌드, Android lint가 통과했습니다.

물결의 폭·중심·제어점은 실제 이동 각도로 연속 보간합니다. 화살표는 인식된 방향에 맞춰 위 대각선(-45°)·직선(0°)·아래 대각선(45°)을 유지합니다. 동작을 선택하는 기존 방향 판정은 유지합니다. 별도 ADB `motionevent` 호출을 이어 붙인 입력에서는 물결이 나타나지 않아, 화면 표시는 `input swipe`로 검증했습니다. 한 터치 안에서 방향을 왕복할 때의 체감과 오른쪽 핸들은 이번 캡처 검증에 포함하지 않았습니다.

다른 프로젝트에서도 쓸 수 있는 공통 절차는 [Windows Android 에뮬레이터 구성 가이드](ANDROID_EMULATOR_SETUP.ko.md)에 있습니다. 이 문서는 Minjj Gesture 설정과 검증 기록을 다룹니다.

프로젝트 전용 AVD는 **Minjj_Tablet_API_36**입니다. Pixel Tablet 프로필과 Google APIs x86_64 시스템 이미지(API 36)를 사용합니다. 화면은 2560×1600, 밀도는 320dpi입니다. Windows WHPX로 CPU를 가속하고 SwiftShader로 그래픽을 그립니다.

SDK, 이미지, AVD 데이터는 이 프로젝트의 `.tools` 아래에 둡니다. 기본 ADB 대상은 **emulator-5560**입니다. 스크립트는 포트의 AVD 이름까지 확인한 후 앱을 설치합니다.

프로젝트 루트의 PowerShell에서 실행합니다.

```powershell
# 앱 빌드
.\scripts\build.ps1

# 최초 설치 또는 에뮬레이터에 앱을 다시 배포할 때
.\scripts\emulator.ps1 -Install -Deploy

# 이미 설치한 AVD만 부팅할 때
.\scripts\emulator.ps1
```

`-Deploy`는 에뮬레이터에 앱과 공식 Shizuku 13.6.0을 설치하고 제스처 탐색을 설정합니다. Shizuku는 ADB 셸 UID로 시작합니다. 최초 실행에서는 **제스처 연결 설정 → 접근성 서비스**를 누르고 Shizuku 권한 요청이 표시되면 허용하세요. 접근성 서비스가 **허용됨**으로 바뀌면 홈 화면에서 **제스처 사용**을 켜세요.

기본 실행은 백그라운드입니다. 창을 열어서 조작하려면 실행 중인 에뮬레이터를 종료한 다음 `-Visible`로 시작하세요.

```powershell
.\.tools\android-sdk\platform-tools\adb.exe -s emulator-5560 emu kill
.\scripts\emulator.ps1 -Visible -Deploy
```

SDK 설치와 실행 옵션의 출처는 [Android Emulator 명령줄 문서](https://developer.android.com/studio/run/emulator-commandline)와 [Windows 가속 설정](https://developer.android.com/studio/run/emulator-acceleration)입니다. 테스트에 사용한 Shizuku는 [공식 v13.6.0 릴리스](https://github.com/RikkaApps/Shizuku/releases/tag/v13.6.0)입니다.

## 잠금 해제 후 핸들 표시 KPI

Android 16(API 36) `emulator-5560`의 스와이프 잠금과 런처에서 측정합니다. Shizuku와 접근성 서비스를 연결하고, 핸들을 켠 상태로 런처에서 시작합니다. 스크립트는 화면을 껐다 켜고 기본 350ms 뒤 잠금 해제를 요청합니다.

```powershell
python scripts/unlock_latency_probe.py emulator-5560 --trials 30 --expect-locked-handles --max-p95-ms 100
```

KPI는 WindowManager가 잠금 해제를 처음 보고한 샘플에서 활성 핸들 창이 모두 그려져 표시된 첫 샘플까지의 시간입니다. 목표는 p95 100ms 이하입니다. 스크립트는 첫 핸들과 전체 핸들의 p50·p95·최대값, 샘플 간격, 화면을 켠 뒤 전체 핸들 준비 시간도 기록합니다. 0ms는 해제 후 첫 샘플에 이미 모든 핸들이 표시됐다는 뜻입니다.

기준 APK에서는 `--expect-locked-handles` 없이 측정합니다. 이 옵션을 켜면 잠금 해제 전에 전체 핸들이 관측된 횟수를 기록하고, 표시 이후 잠금 해제 뒤 500ms 동안 핸들 수가 유지되는지 확인합니다. 양쪽 APK에서 화면이 꺼지면 핸들이 제거되는지도 확인합니다.

잠금 화면에서는 뒤로, 홈, 알림창, 빠른 설정, 손전등을 사용할 수 있습니다. 확장 가장자리 모드는 잠금 해제 후 적용됩니다.

2026-11-06에 핸들 3개를 켠 상태로 기준 APK와 수정 APK를 각각 30회 측정했습니다.

| 잠금 해제 후 지표 | 기준 p50 / p95 / 최대 | 수정 p50 / p95 / 최대 |
| --- | ---: | ---: |
| 첫 핸들 표시 | 172.5 / 715 / 855ms | 0 / 0 / 0ms |
| 전체 핸들 표시 | 260 / 780 / 1,000ms | 0 / 0 / 0ms |

수정 APK는 30회 모두 잠금 해제 전에 핸들 3개가 관측됐고, 화면 켜짐부터 전체 표시까지 p50 190ms, p95 255ms였습니다. WindowManager 샘플의 최대 간격은 기준 325ms, 수정 205ms였습니다. 잠금 화면에서 짧은 스와이프로 Shizuku의 뒤로 동작을 실행하고 잠금이 유지되는 것도 확인했습니다.

확장 가장자리 모드와 핸들 밖 시스템 Back 끄기를 켠 상태에서도 해제 요청 전 대기 시간을 800ms로 두고 5회 반복했습니다. 5회 모두 해제 전 전체 핸들이 표시됐습니다. 별도 잠금·해제 사이클에서 핸들 창 ID 3개가 유지됐고, 왼쪽 시스템 Back 배율은 잠금 중 원래 값으로 돌아갔다가 해제 후 다시 0으로 적용됐습니다.

## 필수 제스처 동작 검증

Android 16(API 36) Google APIs 이미지의 `emulator-5560`에서 debug APK를 검증했습니다. 설정 앱 위에서 **앱스 화면**에 매핑한 짧은 스와이프를 실행하자 Pixel Launcher의 `Taskbar Overlay`에 **All apps** 앱 목록과 검색창이 열렸습니다. [앱 서랍 캡처](emulator-evidence/gesture-app-drawer.png)

- 뒤로·홈·최근 앱으로 각각 설정 상세 화면 종료, 홈 화면, Overview 진입을 확인했습니다. 빠른 도구 모음은 설정 위에서 열리고 시스템 Back으로 닫혔습니다.
- 알림창과 펼쳐진 시스템 빠른 설정이 각각 표시됐습니다. 손전등을 두 번 실행해 시스템의 플래시 상태가 바뀌고 원래 상태로 돌아오는 것을 확인했습니다.
- 이전 앱을 두 번 실행해 설정의 디스플레이 화면과 시계 앱의 기존 창을 번갈아 복원했습니다.
- Chrome에서 메뉴 제스처로 더보기 메뉴를 열었습니다. 로컬 페이지 A에서 B로 이동하고 시스템 Back을 실행한 뒤, 앞으로 제스처로 B를 복원했습니다.
- 자동 회전을 두 번 전환했고, 오른쪽 회전 후 설정값과 실제 디스플레이 방향이 함께 바뀌는 것을 확인했습니다. 시스템 캡처는 핸들과 곡선이 빠진 이미지를 저장했고 캡처 후 핸들이 복원됐습니다.

2026-11-06에 Minjj Gesture 0.6.0을 설치해 핸들 3개로 확인했습니다. 기존 폭과 좌우 위치가 서로 다른 설정을 불러왔을 때 공통 폭과 번호별 위치가 적용됐고, 기존 안쪽 여백이 있어도 좌우 창은 화면 가장자리에 배치됐습니다. 메인 스위치는 선택한 핸들만 켜고 껐습니다. 공통 폭 변경은 세 핸들에, 오른쪽에서 바꾼 높이는 같은 번호의 왼쪽에도 반영됐습니다.

**고급 설정 → 키보드에 맞추기**를 켜고 Android 설정의 검색창을 열었습니다. 키보드 상단은 y=864px였고, 키보드와 겹치던 좌우 핸들의 하단은 y=1536px에서 y=864px로 바뀌었습니다. 위쪽에 있던 추가 핸들의 위치는 유지됐고, 키보드를 닫자 세 창이 원래 위치와 크기로 돌아왔습니다.

2026-11-05에 Minjj Gesture 0.3.0을 설치해 다음 동작을 확인했습니다.

- 기본 핸들의 짧은 수평 스와이프로 설정 상세에서 한 단계 Back.
- 기본 왼쪽 핸들에 하나를 추가해 서로 다른 높이 구간에서 입력 수신. 두 핸들 높이의 합이 200dp를 넘자 왼쪽 뒤로 가기 영역 안쪽으로 이동.
- 두 번째 핸들의 긴 대각선 아래에서 곡선과 동작 이름 표시. 손을 떼면 빠른 도구 열기.
- 빠른 도구에서 알림창과 빠른 설정을 열고 시스템 창이 표시되는 것을 확인. 미디어 음량 슬라이더로 시스템 값을 5에서 12로 변경한 뒤 복구. 시스템 Back으로 패널 닫기.
- 전체 높이 핸들이 상단 상태바 아래부터 하단 탐색 영역 위까지 1,488px를 차지. 핸들 아래쪽에서 앱 Back이 실행됐으며, 핸들보다 바깥에서는 시스템 Back이 한 번 실행됨.
- 같은 AVD에 다시 배포한 후에도 핸들 설정 유지.

[곡선 화면](emulator-evidence/curve.png) · [빠른 도구 화면](emulator-evidence/quick-tools.png) · [시스템 빠른 설정](emulator-evidence/system-quick-settings.png) · [전체 높이 설정](emulator-evidence/full-height.png) · [창 위치 기록](emulator-evidence/frames.json) · [동작 로그](emulator-evidence/actions.log)

단위 테스트 6개, debug APK 빌드, lint를 통과했습니다. lint에는 Gradle 버전 안내 경고 1개가 있습니다. 이 결과는 Google APIs 이미지 기준이며, 제조사별 제스처 정책은 별도 실기기 확인이 필요합니다.
