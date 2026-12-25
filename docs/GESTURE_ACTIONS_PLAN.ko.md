# 제스처 동작 확장 계획

2026-11-06 · Minjj Gesture 0.6.0 기준 · Android 11~16(API 30~36)

사용자 목록의 **필수 14개**를 구현 범위로 삼는다. 뒤로가기·홈·최근 앱·빠른 도구 모음은 이미 제스처에 지정할 수 있다. 알림창·빠른 설정창·손전등·자동 회전은 빠른 도구에 있는 실행 경로를 제스처에도 연결한다. 메뉴 버튼·앱스 화면·이전 앱·브라우저 앞으로·화면 캡처·오른쪽 회전은 대상 기기의 호환성을 각각 검증한다. 후보 22개는 필수 동작 이후에 채택 여부를 결정하고, 불필요 14개는 개발 범위에서 제외한다.

## 레퍼런스 확인

Galaxy Tab S9+(SM-X810), Android 16, One Hand Operation+ 9.3.13.0의 한국어 동작 목록을 확인했다. 짧은·긴 제스처 모두 같은 순서로 50개가 표시됐고, **필수 14개가 모두 포함**됐다. 사용자 목록의 `Edge 패널 표시`, `화면 내리기`, `한 손 조작 모드`는 이 태블릿의 목록에서 보이지 않았다. 목록에 추가로 보인 `태스크바 표시/숨기기`, `왼쪽으로 회전`은 이번 구현 범위에서 제외한다. `설정 안 함`은 기존 `NONE`으로 제공한다. [실기기 동작 목록](device-evidence/reference-action-catalog.json) · [기존 Galaxy 관찰 기록](REFERENCE_REVIEW.ko.md)

| 동작 | Galaxy에서 확인한 결과 |
| --- | --- |
| 메뉴 버튼 | 삼성 인터넷에서 제스처와 `KEYCODE_MENU`를 각각 실행했다. 둘 다 현재 페이지 제목과 다운로드 항목이 표시되는 같은 브라우저 메뉴를 열었다. |
| 앱스 화면 | 홈에서 위로 밀면 삼성 런처 앱 서랍의 검색 UI가 나타났다. 같은 기기에서 OHO+ 제스처와 `KEYCODE_ALL_APPS`를 각각 시험했을 때는 설정에서 홈으로 이동했고, 홈에서 실행하면 홈에 머물렀다. 삼성 런처에서 `ACTION_ALL_APPS`를 처리하는 액티비티도 조회되지 않았다. |
| 이전 앱 | 설정의 디스플레이 화면과 계산기를 순서대로 연 뒤 제스처를 두 번 실행했다. 계산기 → 기존 디스플레이 화면 → 기존 계산기 화면 순서로 포커스가 돌아왔다. |
| 앞으로 (웹 브라우저) | 삼성 인터넷의 같은 탭에서 로컬 페이지 A → B → 뒤로(A)로 이동했다. OHO+ 제스처와 `KEYCODE_FORWARD`가 각각 B를 복원했다. |
| 오른쪽으로 회전 | 세로 화면에서 한 번 실행하자 실제 화면이 `ROTATION_0`에서 `ROTATION_90`으로 바뀌었다. `accelerometer_rotation`은 `1 → 0`, `user_rotation`은 `0 → 1`로 바뀌어 방향이 고정됐다. |
| 자동 회전 | 세로 상태에서 연속 두 번 실행하자 `accelerometer_rotation`이 `1 → 0 → 1`로 바뀌었다. 이때 실제 방향은 세로를 유지했다. |
| 화면 캡처 | 설정의 디스플레이 화면에서 실행하자 삼성 시스템 캡처 도구 `SmartCapture`가 열렸고 캡처 파일 1개가 저장됐다. 검증용 파일을 정리했다. |

검증 후 OHO+ 활성 상태와 첫 왼쪽 핸들의 뒤로가기 매핑, 세로 화면과 자동 회전 설정을 원래대로 복원했다. 삼성 인터넷의 테스트 탭과 임시 ADB 연결도 정리했다.

## 필수 동작과 구현 방법

| 동작 | 구현 경로 및 통과 조건 |
| --- | --- |
| 뒤로가기 버튼 | 기존 `KEYCODE_BACK` 경로를 사용한다. 핸들 안에서는 한 단계만 이동하고, 기본 모드에서 핸들 밖 시스템 Back도 동작해야 한다. |
| 홈 버튼 | 기존 `KEYCODE_HOME` 경로를 사용한다. 실제 홈 화면 표시를 확인한다. |
| 최근 앱 버튼 | 기존 `KEYCODE_APP_SWITCH` 경로를 사용한다. 런처의 최근 앱 화면 표시를 확인한다. |
| 메뉴 버튼 | Galaxy의 삼성 인터넷에서 같은 효과를 낸 `KEYCODE_MENU`를 Shizuku 경로로 검증한다. 실제 메뉴가 열리는 앱을 기준으로 검증하고 지원이 앱에 따라 다름을 표시한다. |
| 앱스 화면 | iPlay·에뮬레이터 기본 런처에서 `KEYCODE_ALL_APPS`로 **앱 서랍**이 열리는지 확인한다. Galaxy에서는 홈만 표시됐으므로 해당 키의 동작을 기기 공통으로 가정할 수 없다. 키가 앱 서랍을 열지 못하면 런처가 제공하는 호출 경로를 조사한다. |
| 이전 앱 | Shizuku에서 현재 사용자·디스플레이의 바로 전 일반 앱 task를 찾고 기존 task를 앞으로 가져오는 경로를 검증한다. 홈, 시스템 UI, 현재 task를 제외한다. 두 앱을 번갈아 열었을 때 기존 화면을 복원해야 한다. 공개 `getRecentTasks()`에는 타 앱 조회 제한이 있다. [ActivityManager](https://developer.android.com/reference/android/app/ActivityManager#getRecentTasks(int,int)) |
| 앞으로 (웹 브라우저) | Galaxy의 삼성 인터넷에서 통과한 `KEYCODE_FORWARD`를 사용 후보로 삼는다. 대상 기기 브라우저별로 A → B → 뒤로 → 앞으로 순서에서 B가 복원되는지 확인한다. |
| 알림창 열기 | 빠른 도구의 `expandStatusBar(false)`를 공유한다. 실제 알림창이 표시되는지 확인한다. |
| 빠른 설정창 열기 | 빠른 도구의 `expandStatusBar(true)`를 공유한다. 시스템 빠른 설정이 완전히 펼쳐지는지 확인한다. |
| 손전등 | 빠른 도구의 `CameraManager` 제어와 `TorchCallback`을 공유한다. 패널이 닫혀 있어도 동작하고, 플래시가 없거나 카메라가 점유 중이면 이유를 표시한다. [CameraManager](https://developer.android.com/reference/android/hardware/camera2/CameraManager#setTorchMode(java.lang.String,boolean)) |
| 화면 캡처 | Shizuku의 `KEYCODE_SYSRQ`를 우선 시험한다. 제스처 곡선과 빠른 도구를 닫은 뒤 시스템 캡처가 파일을 저장하는지 확인한다. 캡처에 오버레이가 남지 않아야 하며 보안 화면은 시스템 제한을 따른다. [AOSP 키 처리](https://android.googlesource.com/platform/frameworks/base/+/HEAD/services/core/java/com/android/server/policy/PhoneWindowManager.java) |
| 자동 회전 | 빠른 도구의 `Settings.System.ACCELEROMETER_ROTATION` 제어를 공유한다. `WRITE_SETTINGS`가 필요할 때 안내하고 실제 설정값과 빠른 도구 상태를 함께 확인한다. [Settings.System](https://developer.android.com/reference/android/provider/Settings.System) |
| 오른쪽으로 회전 | 현재 디스플레이의 방향을 기준으로 90° 회전하고 그 방향에 고정한다. Shizuku의 제한된 `wm user-rotation` 호출을 우선 검증하고, **자동 회전**을 켜면 고정이 풀리는지 확인한다. 자연 방향이 가로인 기기, 180° 제한, 방향 고정 앱, 반복 실행을 별도로 시험한다. [AOSP WindowManager 셸](https://raw.githubusercontent.com/aosp-mirror/platform_frameworks_base/android16-release/services/core/java/com/android/server/wm/WindowManagerShellCommand.java) |
| 빠른 도구 모음 | 현재 편집 설정과 패널 동작을 사용한다. 제스처로 직접 호출할 수 있게 된 공통 기능은 실행 경로를 공유한다. [빠른 도구 계획](QUICK_TOOLS_PLAN.ko.md) |

키가 주입됐다는 응답과 대상 앱에서 실제 동작이 실행됐다는 관찰을 구분한다. [Android KeyEvent](https://developer.android.com/reference/android/view/KeyEvent) · [Shizuku UserService](https://github.com/RikkaApps/Shizuku-API#userservice)

## 선택 후보

| 동작 | 채택 판단에 필요한 검증 |
| --- | --- |
| 앱에서 찾기 | `KEYCODE_SEARCH`를 받는 앱과 실제 앱 내부 찾기가 열리는 범위를 확인한다. 시스템 검색이 열리면 별도 동작으로 취급한다. |
| 음량 올리기 버튼 · 음량 내리기 버튼 · 소리 끄기 스위치 | `AudioManager` 또는 제한된 키로 구현 가능하다. 전면 앱에 따라 시스템이 조절하는 스트림을 따를지, 미디어에 한정할지 먼저 정한다. |
| 곡 재생/일시정지 · 이전 곡 · 다음 곡 | 미디어 키 후보를 재생 중인 앱과 백그라운드 앱에서 검증한다. 빠른 도구 미디어 기능과 경로를 공유할 수 있다. |
| 화면 끄기 | `KEYCODE_SLEEP`을 시험한다. 화면 끄기와 보안 잠금이 기기의 잠금 정책에 따라 작동해야 한다. |
| 앱 종료 | 레퍼런스가 현재 화면 닫기, task 제거, 강제 종료 중 어느 효과를 내는지 확인한다. 백그라운드 재생까지 영향을 주는 경우 별도로 설계한다. |
| 분할 화면 | 멀티윈도 지원 기기에서 현재 앱 고정, 두 번째 앱 선택, 전체 화면 복귀를 각각 확인한다. [Android 멀티윈도](https://developer.android.com/develop/ui/views/layout/support-multi-window-mode) |
| 퀵 팝업 보기 · 팝업창 최소화 · 팝업으로 앱 실행 | Galaxy에서 각각 현재 앱의 창 모드 변경, 최소화, 지정 앱 실행 중 어느 동작인지 확인한다. 대상 기기의 freeform 지원과 task 제어 경로가 필요하다. [ActivityOptions](https://developer.android.com/reference/android/app/ActivityOptions#setLaunchBounds(android.graphics.Rect)) |
| 화면 녹화 | 기기가 제공하는 시스템 녹화 진입 경로를 먼저 찾는다. 자체 녹화는 MediaProjection의 세션별 사용자 동의, 포그라운드 서비스, 중지·저장 UI가 필요한 별도 작업이다. [MediaProjection](https://developer.android.com/media/grow/media-projection) |
| 화면 내리기 · 한 손 조작 모드 | 이번 Galaxy 목록에 없었다. 기능이 표시되는 기기에서 원래 동작을 확인하고, 대상 OS가 제공하는 시스템 한 손 모드와 비교한다. |
| 전원 버튼 메뉴 | 전원 버튼 길게 누르기의 결과가 OEM 설정에 따라 달라지므로, 전원 메뉴를 직접 여는 경로가 확인됐을 때 채택한다. |
| 애플리케이션 실행 | `MAIN`/`LAUNCHER` 범위의 앱 선택기와 슬롯별 컴포넌트 저장으로 구현할 수 있다. 앱 삭제·실행 제한·선택 취소를 처리한다. [패키지 가시성](https://developer.android.com/training/package-visibility/declaring) · [백그라운드 실행 제한](https://developer.android.com/guide/components/activities/secure-bal) |
| 위젯 팝업 | `AppWidgetHost`와 시스템 위젯 바인딩 승인으로 구현 후보를 만들 수 있다. 위젯별 초기 설정과 오버레이 수명을 검증한다. [AppWidgetHost](https://developer.android.com/reference/android/appwidget/AppWidgetHost) |
| 작업 전환기 | 필수인 이전 앱에서 task 조회와 복원이 입증되면, 여러 task를 선택하는 목록 UI의 필요성을 판단한다. |
| 측면 내비게이션 버튼 | 기존 오버레이에서 뒤로·홈·최근 앱 버튼을 재사용할 수 있다. 위치와 닫기 동작을 설계한다. |
| 키보드 단축키 | 제한된 키 조합부터 시험하고 키가 적용되는 앱을 검증한다. 보조 키의 누름·해제와 앱 포커스가 바뀌는 경우를 처리한다. |

제외 항목은 디바이스 도우미 앱, 파인더 검색, AI 셀렉트, Edge 패널 표시, 화면 자동 꺼짐 시간, 내비게이션 바 표시/숨기기, 게임 부스터, 색상 반전, 모드, 홈 화면 바로가기, 화면 이동, 가상 터치 패드, 빠른 실행기, 핸들 숨기기다.

2026-12-02 추가 요청에 따라 **3버튼 탐색과 JJ 하단 핸들을 함께 쓸 때의 버튼 바 숨김**은 별도 검증 대상으로 편입했다. 기기별 지원 조건과 복구 시험은 [하단 제스처 적용 계획](GESTURE_COMPARISON_PLAN.ko.md)에 정리했다.

## 개발 순서와 검증

1. **기존 실행 경로 연결.** `GestureSettings.kt`의 슬롯 키와 저장 ID를 유지한다. `MainActivity.kt`의 선택 목록을 안정적인 동작 ID에 연결한다. `OverlayService.kt`에서 알림창·빠른 설정·손전등·자동 회전이 제스처와 빠른 도구 양쪽에서 실행되게 한다. 플래시 상태와 자동 회전 권한은 실행 시 다시 확인한다.
2. **키 입력과 시스템 캡처 검증.** 메뉴·앞으로·앱스 화면·화면 캡처의 후보 키를 iPlay와 Android 16 에뮬레이터에서 각각 시험한다. 성공한 키만 `InputUserService.kt` 허용 목록에 추가하고 앱·런처별 결과를 기록한다.
3. **이전 앱과 오른쪽 회전.** 기존 task 복원과 화면 방향 제어를 서로 독립적으로 검증한다. AIDL 변경이 필요하면 기존 트랜잭션 번호를 보존하고 UserService 버전을 올려 업데이트 후 재연결을 확인한다.
4. **필수 범위 회귀 확인.** 좌우 핸들의 짧은·긴 스와이프, 손을 뗄 때 한 번 실행, 시스템 Back 공존, 빠른 도구 편집, 0.6.0에서 업데이트 후 기존 매핑 유지, 회전·잠금·권한 철회·서비스 종료를 검증한다. 후보 기능의 채택은 필수 범위 검증 결과를 기준으로 결정한다.

검증은 iPlay60 mini Turbo(Android 14, 제스처 탐색)와 프로젝트 Android 16 에뮬레이터를 기준으로 한다. API 30에서도 설정과 지원 동작의 실행을 확인한다. `adb -s <serial>`로 모델·OS·런처·탐색 모드를 기록하고 `.\scripts\build.ps1`로 JVM 테스트, debug APK, Android lint를 실행한다. 기기에서는 실행 요청의 결과와 실제 화면 또는 장치 상태를 함께 기록한다. [기기 검증 기록](DEVICE_TEST.ko.md)
