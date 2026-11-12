# 비갤럭시 Android용 한 손 제스처 앱: 분석 및 개발 계획

작성일: 2026-11-04

## 1. 결론과 조사 범위

**One Hand Operation+의 핵심인 ‘좌우 가장자리 핸들 → 방향/길이 판정 → 시스템 동작 실행’은 일반 Android 앱으로 재구현할 수 있다.** 일반 앱 경로의 권장 기반은 Kotlin, AccessibilityService, TYPE_ACCESSIBILITY_OVERLAY다. 이 경로의 기본 탐색 동작에는 루팅·ADB·삼성 SDK가 필요하지 않다.

추가 확인: 사용자는 실제 OHO+가 접근성 활성화 없이 시스템 제스처를 대신하는 것처럼 동작한다고 관찰했다. 위 접근성 구조는 범용 재구현 제안이며 원본 구조를 설명한 것이 아니다. 원본에 가까운 시스템 통합을 원한다면 OEM 시스템 권한, Shizuku/ADB, root/커스텀 ROM 경로를 구분해 검토해야 한다. 커널 수정이 필수라는 뜻은 아니다. 상세 비교는 12절에 추가했다.

첫 버전은 개인용 APK, 루팅 없는 기기, Android 11(API 30) 이상을 전제로 한다. 실제 사용하는 비갤럭시 기기 1대를 우선 지원하고 다른 제조사 지원을 확대한다. 기종·OS 버전·현재 탐색 방식은 아직 확인되지 않았다.

이번 조사는 삼성 공식 도움말, 삼성의 Play 스토어 설명, Android 공식 API 문서와 AOSP 소스에 기반한다. **레퍼런스 APK를 추출·디컴파일하거나 실기기에서 실행한 결과는 아니다.** 원본의 내부 알고리즘·선언 권한·삼성 전용 API 사용 여부는 확인하지 않았다. 아래에서 ‘확인’은 공개 자료에 명시된 동작, ‘설계’는 새 앱에 대한 제안, ‘실기기 검증’은 아직 수행하지 않은 작업이다.

## 2. 레퍼런스 앱의 동작

### 공개 자료로 확인한 UX

| 항목 | 확인한 동작 | 새 앱 반영 |
|---|---|---|
| 시작 영역 | 실행 중인 앱 위에 좌우의 얇은 제스처 핸들을 표시 | 좌우 독립 활성화 및 설정 |
| 방향 | 안쪽 수평, 대각선 위, 대각선 아래 | 좌우 좌표를 정규화한 3방향 판정 |
| 짧음/긺 | 짧은 스와이프와 긴 스와이프에 별도 기능 지정 | 기본 2면 × 3방향 × 2종류 = 12개 슬롯 |
| 핸들 조절 | 손·케이스에 맞게 핸들을 조정 | 폭·높이·세로 위치·색·투명도 |
| 앱 예외 | 특정 앱 실행 시 핸들을 동작시키지 않음 | 패키지별 일시 중지 |
| 시각 피드백 | 곡선·화살표 등의 애니메이션 설정 | 방향과 실행 예정 기능을 즉시 표시 |
| 빠른 켜기/끄기 | 빠른 설정 타일에서 활성화 및 설정 진입 | 자체 TileService 제공 |

좌우 핸들, 방향·긴 스와이프, 앱별 예외는 [삼성 Play 등록 정보](https://play.google.com/store/apps/details?id=com.samsung.android.sidegesturepad)에 명시돼 있다. 핸들 설정, 앱 실행 매핑, 빠른 설정 타일과 애니메이션은 [삼성 공식 사용 안내](https://www.samsung.com/uk/support/mobile-devices/how-to-use-one-handed-mode-and-one-hand-operation-plus/)에서 확인했다.

원본의 ‘긴 스와이프’가 정확히 어떤 거리·시간·유지 조건을 사용하는지는 이 자료만으로 확정할 수 없다. 새 앱에서는 이동 거리와 유지 시간을 별도 설정으로 만들고, 원본 실기기 관찰 후 기본값을 조정한다.

### 실제 사용 흐름으로 재구성한 모델

1. 사용자가 핸들 안에서 손가락을 내린다.
2. 안쪽 이동이 최소 거리를 넘으면 수평/대각선 방향 후보를 표시한다.
3. 긴 동작 조건이 충족되면 표시와 햅틱으로 짧은 동작과 구별한다.
4. 손을 떼면 해당 매핑을 한 번 실행한다. 취소 경로에서는 실행하지 않는다.
5. 현재 앱·키보드·화면 잠금·가로 모드 설정에 따라 핸들을 숨기거나 재배치한다.

이 순서는 구현을 위한 설계 모델이며 원본 코드의 동작 순서를 확인한 것은 아니다.

## 3. 기능별 구현 가능 범위

| 기능 | 범용 Android 구현 경로 | 우선순위와 한계 |
|---|---|---|
| 뒤로/홈/최근 앱 | 접근성 global action | MVP. 최근 앱은 해당 시스템 UI 지원 필요 |
| 알림창/빠른 설정 | 접근성 global action | MVP. 알림 내용을 읽는 권한은 불필요 |
| 화면 끄기 | GLOBAL_ACTION_LOCK_SCREEN | MVP. 화면 잠금 동작이며 단순 밝기 0과 다름 |
| 전원 메뉴 | GLOBAL_ACTION_POWER_DIALOG | MVP. 재부팅·전원 끄기의 무인 실행과는 다름 |
| 스크린샷 | GLOBAL_ACTION_TAKE_SCREENSHOT | MVP. 시스템 캡처 UX 활용, 보안 화면의 캡처는 보장하지 않음 |
| 지정 앱 실행 | 명시적 launch Intent | MVP. 설치·가시성·실행 제한 확인 |
| 자체 빠른 도구/플로팅 버튼 | 자체 접근성 오버레이 UI | 2차. 제어 항목별 API와 권한은 각각 구분 |
| 손전등 | CameraManager.setTorchMode | 2차. 플래시 존재·카메라 점유·OEM 동작 확인 |
| 화면 분할 | GLOBAL_ACTION_TOGGLE_SPLIT_SCREEN | 조건부. 현재 시스템 액션으로 제공될 때만 노출 |
| 전체 앱 목록 | GLOBAL_ACTION_ACCESSIBILITY_ALL_APPS(API 31+) | 조건부. 런처 지원 확인, 자체 앱 선택창으로 대체 가능 |
| 메뉴 키 | GLOBAL_ACTION_MENU(API 36+) | 조건부. 이전 OS에서 동등 지원을 약속하지 않음 |
| 이전 앱 전환 | 관찰한 이전 패키지 실행 등 | 후순위. 정확한 이전 task 복원과 동일하지 않음 |
| 가상 터치패드 | 자체 포인터 UI + dispatchGesture | 후순위. 원격 좌표 탭부터 시작, 연속 드래그는 별도 검증 |
| 홈 화면 바로가기/위젯 팝업 | Shortcut/LauncherApps/AppWidgetHost 검토 | 후순위. 앱 바로가기 전체 접근이나 위젯 바인딩은 별도 사용자 흐름 필요 |
| 브라우저 앞으로/앱 내부 메뉴 | 앱별 Intent 또는 UI 자동화 | 공통 기능으로 제공하기 어려움. 앱별 어댑터가 필요 |
| 삼성 Finder/팝업 앱 실행 | OEM 통합에 의존하는 기능 | 범용 MVP에서 제외 |
| 전체 화면 축소·이동/삼성 한 손 모드 | 다른 앱 화면 전체의 변환 제어 필요 | 일반 앱 공개 API만으로 동일 구현을 보장할 수 없음 |
| 다른 앱의 탐색 표시줄 숨김 | 다른 앱/시스템 UI 제어 필요 | 일반 권한의 범용 기능으로 제공하지 않음 |
| 현재 앱 강제 종료 | 타 앱 task/프로세스 제어 필요 | 일반 앱에 보장되는 기능 아님. 홈 이동을 강제 종료라고 표시하지 않음 |

접근성 액션의 API 버전과 가용성은 [AccessibilityService API](https://developer.android.com/reference/android/accessibilityservice/AccessibilityService#performGlobalAction(int))를 기준으로 한다. API 상수가 존재해도 실행 가능하다는 의미는 아니므로 `getSystemActions()`와 `onSystemActionsChanged()`를 반영하고, `performGlobalAction()`의 반환값을 처리한다.

손전등은 [CameraManager 공식 API](https://developer.android.com/reference/android/hardware/camera2/CameraManager#setTorchMode(java.lang.String,%20boolean))를 사용한다. 현대 AOSP의 일반 카메라 torch 경로에 일괄적인 CAMERA 권한 검사는 없으므로 **손전등을 이유로 CAMERA 권한부터 필수 요청하지 않는다.** 실제 기기에서 무권한 경로를 검증하고, 구형/OEM 경로에 추가 요구가 있을 때만 별도 지원을 판단한다. 근거: [AOSP CameraService 구현](https://android.googlesource.com/platform/frameworks/av/+/main/services/camera/libcameraservice/CameraService.cpp).

## 4. 권한과 서비스 설정

### 최소 구성

| 항목 | 필수 여부 | 요청/선언 방식과 용도 |
|---|---|---|
| 접근성 서비스 활성화 | 필수 | 사용자가 시스템 접근성 설정에서 직접 켠다. 일반 런타임 권한 팝업과 다름 |
| BIND_ACCESSIBILITY_SERVICE | 서비스 선언 필수 | `<service android:permission="…">`에 지정해 시스템만 바인딩하도록 제한. 앱이 런타임으로 획득하는 권한이 아님 |
| TYPE_ACCESSIBILITY_OVERLAY | 권장 창 유형 | 활성화된 접근성 서비스 컨텍스트에서 핸들을 생성. 권한 이름이 아님 |
| SYSTEM_ALERT_WINDOW | 권장 구성에서는 불필요 | TYPE_APPLICATION_OVERLAY로 별도 구현할 때만 ‘다른 앱 위에 표시’ 특별 접근을 요청 |
| canRetrieveWindowContent | 기본 false | 화면 노드 트리 읽기 없이 탐색 동작 구현. 앱 제외는 우선 window-state 이벤트의 패키지명 활용 |
| canPerformGestures | MVP false | 핸들의 MotionEvent를 받는 데는 불필요. 가상 터치패드의 합성 탭/스와이프를 넣을 때 true |
| canTakeScreenshot | MVP false | 이미지 버퍼를 받는 takeScreenshot API와 시스템 캡처 global action을 구분. MVP는 후자 사용 |

서비스 활성화와 선언은 [접근성 서비스 구성 가이드](https://developer.android.com/guide/topics/ui/accessibility/views/service), capability는 [AccessibilityServiceInfo](https://developer.android.com/reference/android/accessibilityservice/AccessibilityServiceInfo)를 참고한다. 두 오버레이 유형의 차이는 [WindowManager.LayoutParams](https://developer.android.com/reference/android/view/WindowManager.LayoutParams#TYPE_ACCESSIBILITY_OVERLAY)에 명시돼 있다.

### 기능을 추가할 때만 검토할 항목

| 항목 | 검토 시점 |
|---|---|
| WRITE_SETTINGS | 시스템 밝기 등을 직접 바꾸는 빠른 도구를 넣을 때 특별 접근 요청 |
| MODIFY_AUDIO_SETTINGS | 음량 제어 구현 시 해당 API의 요구 조건에 맞게 선언 |
| POST_NOTIFICATIONS | Android 13+에서 복구·일시 중지 알림을 표시할 때 요청. 기본 제스처 동작의 필수 조건은 아님 |
| FOREGROUND_SERVICE 및 해당 type 권한 | 별도 FGS가 필요한 구조를 실제로 채택할 때. 접근성 서비스 유지용으로 처음부터 추가하지 않음 |
| 배터리 설정/자동 시작 설정 | 목표 기기의 장시간 테스트에서 종료 문제가 확인되면 안내. 모든 제조사에 통하는 생존 보장은 아님 |
| CAMERA | 일반 torch 구현의 일괄 필수 권한으로 취급하지 않음. 별도 카메라 기능 또는 기기별 추가 경로 검토 시 판단 |

MVP에는 사용 정보 접근(PACKAGE_USAGE_STATS), 알림 접근 서비스, 기기 관리자, QUERY_ALL_PACKAGES, 저장소 광역 접근, INTERNET을 기본 요구하지 않는다. 앱 선택창은 필요한 MAIN/LAUNCHER intent `<queries>`로 범위를 정한다. 설정 내보내기/가져오기는 Storage Access Framework를 사용한다. 근거: [패키지 가시성](https://developer.android.com/training/package-visibility), [시스템 설정 쓰기](https://developer.android.com/reference/android/provider/Settings.System#canWrite(android.content.Context)).

### 개인 APK 설치 흐름

설치 → 필요한 경우 앱 정보에서 제한된 설정 허용 → 접근성 활성화 → 제스처 연습 → 핸들 조절 순서로 구성한다. Android 13 이상에서 설치 출처 등에 따라 접근성 활성화가 제한될 수 있고, 제조사별 설정 위치가 다를 수 있다. 자체 APK 설치도 이 제약에서 자동으로 제외되지 않는다. [Google의 제한된 설정 안내](https://support.google.com/android/answer/12623953?hl=ko).

## 5. 글로벌 제스처 구현 구조

```mermaid
flowchart TD
    UI[Compose 설정·연습 화면] --> STORE[DataStore 설정]
    STORE --> SERVICE[AccessibilityService]
    SERVICE --> OVERLAY[좌우 핸들 WindowManager 오버레이]
    OVERLAY --> MOTION[MotionEvent]
    MOTION --> ENGINE[제스처 상태 머신]
    ENGINE --> MAP[슬롯별 액션 매핑]
    MAP --> EXEC[ActionExecutor]
    EXEC --> GLOBAL[시스템 global action]
    EXEC --> INTENT[앱 실행 Intent]
    EXEC --> PANEL[자체 빠른 도구]
    EVENTS[앱·화면·회전 상태] --> POLICY[핸들 표시 정책]
    POLICY --> OVERLAY
```

### 터치 수신

- 왼쪽과 오른쪽에 각각 실제 터치 창을 만든다. 전체 화면을 터치 가능한 투명 창으로 덮지 않는다.
- 기본 창 유형은 TYPE_ACCESSIBILITY_OVERLAY. FLAG_NOT_FOCUSABLE을 적용해 아래 앱/키보드의 입력 포커스를 빼앗지 않는다.
- 핸들 창의 가로 폭·세로 높이 자체를 작게 만든다. ‘보이는 막대만 좁고 실제 창은 전체 화면’인 구조를 피한다.
- DOWN이 핸들에서 시작되면 해당 스트림을 받아 MOVE/UP/CANCEL을 처리한다. 핸들 밖으로 이동해도 기존 스트림으로 추적한다.
- 시각 효과를 넓게 그려야 하면 입력 핸들과 별도의 NOT_TOUCHABLE 표시용 창으로 분리한다.
- 앱 제외로 비활성화할 때는 핸들 창을 제거하거나 실제로 터치 불가능하게 만든다. alpha만 낮추면 터치를 계속 가로챌 수 있다.

화면 밖 다른 앱의 모든 터치를 수동적으로 관찰하면서 그대로 전달하는 모델을 전제로 삼지 않는다. 접근성 `onGesture()`는 터치 탐색 모드와 연결돼 있고, API 34+ `onMotionEvent()`도 요청한 입력 소스가 시스템의 나머지 부분으로 전달되지 않는 조건이 있다. 일반적인 한 손 제스처 앱은 **핸들 View의 MotionEvent**를 주 경로로 삼는 것이 적합하다. [접근성 입력 API](https://developer.android.com/reference/android/accessibilityservice/AccessibilityService#onMotionEvent(android.view.MotionEvent)), [AOSP 입력 구현과 계약](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/core/java/android/accessibilityservice/AccessibilityService.java).

### 이벤트를 아래 앱으로 돌려보내는 문제

핸들이 DOWN을 받은 뒤 ‘제스처가 아니었으니 원래 앱의 정상 터치로 돌려보내기’를 일반적인 이벤트 전달로 해결할 수는 없다. View의 `return false`가 다른 프로세스의 아래 창으로 기존 스트림을 재전달해 주는 것은 아니다.

따라서 핸들을 얇게 하고 앱별 예외·일시 중지·키보드 동작 설정을 제공한다. 취소된 동작을 `dispatchGesture()`로 자동 재주입하는 기능은 MVP에 넣지 않는다. 합성 입력은 원본과 동일하지 않으며 진행 중인 사용자 터치를 취소할 수 있다. [합성 제스처 공식 설명](https://developer.android.com/guide/topics/ui/accessibility/service#perform-gestures), [dispatchGesture 동작](https://developer.android.com/reference/android/accessibilityservice/AccessibilityService#dispatchGesture(android.accessibilityservice.GestureDescription,%20android.accessibilityservice.AccessibilityService.GestureResultCallback,%20android.os.Handler)).

### 시스템 뒤로 가기와의 충돌: 첫 기술 검증 대상

1. 핸들 View에 `setSystemGestureExclusionRects()`를 설정한다. 레이아웃·회전·위치 변경 시 갱신한다.
2. 실제 터치 가능한 핸들 영역만 제외 대상으로 요청한다.
3. Android의 일반적인 제외 한도는 화면 각 측면의 세로 합계 200dp이므로, 초기 핸들 높이는 120~160dp로 시작한다. OEM 정책과 다른 창의 영향을 실기기에서 확인한다.
4. 하단 홈 제스처 등 mandatory 영역을 덮지 않는다. 기본 탐색 모드를 앱이 강제로 바꾸지 않는다.
5. 목표 기기에서 제외가 충분히 적용되지 않으면 핸들을 시스템 edge 영역보다 안쪽에 배치하거나 사용자가 선택한 3버튼 탐색 구성으로 검증한다.
6. 핸들 외 영역의 시스템 뒤로 가기는 계속 사용할 수 있도록 한다.

공식 가이드: [제스처 탐색 충돌 처리](https://developer.android.com/develop/ui/views/touch-and-input/gestures/gesturenav), [200dp 한도](https://codelabs.developers.google.com/codelabs/gesture-navigation#5). AOSP는 화면 위쪽 창부터 touchable region과 exclusion을 합성한다. 이것은 오버레이 적용 경로의 근거지만 OEM별 성공을 보증하지는 않는다. [AOSP DisplayContent](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/android16-release/services/core/java/com/android/server/wm/DisplayContent.java).

## 6. 제스처 인식기 설계

ML 없이 Kotlin 순수 로직과 상태 머신으로 구현한다. 다음 수치는 **원본에서 측정한 값이 아닌 초기 튜닝값**이다.

| 파라미터 | 초기 제안 |
|---|---|
| 핸들 폭 | 12~20dp, 케이스를 고려해 조절 |
| 핸들 높이 | 120~160dp |
| 인식 시작 | 시스템 touchSlop을 넘고 안쪽 이동 약 24dp 이상 |
| 짧은 스와이프 준비 | 안쪽 변위 약 48dp 이상 |
| 긴 동작 기본안 | 짧은 스와이프 준비 뒤 약 300ms 유지 |
| 선택 가능한 긴 동작 대안 | 더 먼 안쪽 변위 약 96dp 이상. 유지형과 구분한 설정 |
| 수평/대각 경계 | 수평 기준 ±30도, 경계에 약 5도 히스테리시스 |
| 실행 시점 | 기본 UP. 조기 실행은 충분한 실사용 후 선택 기능으로 추가 |

좌표는 화면 좌표 기준으로 통일하고 좌우에서 안쪽 이동이 양수가 되도록 정규화한다.

```text
inwardDx = leftHandle ? (x - startX) : (startX - x)
dy = y - startY
angle = atan2(-dy, inwardDx)  // 수평 0°, 위 방향 양수

IDLE → TRACKING → SHORT_READY → LONG_READY → EXECUTED
                 ↘ CANCELLED ← 어느 진행 상태에서도 취소 가능
```

`atan2`의 결과는 필요 시 degree로 변환한다. inwardDx가 양수이고 최소 이동량을 만족한 경우에만 분류한다. ±30도 안은 수평, 바깥의 적절한 안쪽 대각 영역은 위/아래로 분류하며, 거의 수직인 이동은 취소한다. 역방향 이동, 시작점 복귀, 두 번째 손가락, ACTION_CANCEL, 회전·잠금·핸들 제거는 취소 처리한다. 실행 여부 플래그로 1회만 호출한다.

긴 동작의 유지 시간은 DOWN 시점부터가 아니라 SHORT_READY 진입 이후부터 센다. 중간에 조건을 벗어나면 타이머를 취소한다. LONG_READY가 되면 다른 햅틱을 주고, 손을 뗄 때 긴 동작만 실행한다. 빠른 도구 패널은 준비 중 미리 보여주더라도 실제 실행은 한 번만 확정한다.

테스트 입력은 시간과 좌표의 시퀀스로 만들고 경계각, 느린 이동, 흔들림, 우측 좌표 반전, 타이머 취소, CANCEL 이후 중복 실행을 검사한다. 움직임 처리 근거: [Android 터치·포인터 추적](https://developer.android.com/develop/ui/views/touch-and-input/gestures/movement).

## 7. 서비스 수명·앱 인식·호환성

- **서비스 수명:** 접근성 서비스의 바인딩은 시스템이 관리한다. `onServiceConnected()`에서 설정을 읽고 핸들을 복원하며 연결 종료 시 창·콜백·타이머를 정리한다. 설정 앱 Activity가 닫혀도 핸들은 유지돼야 한다.
- **복구:** 재연결 시 중복 창 없이 복원한다. 사용자가 접근성을 끄거나 강제 종료한 뒤 무조건 자동 복구한다고 약속하지 않는다. 앱에서 ‘설정 활성화 상태’와 ‘실제 서비스 연결 상태’를 따로 표시한다.
- **일시 중지:** 빠른 설정 타일은 기본적으로 접근성 서비스를 해제하지 않고 핸들만 숨긴다. 서비스 자체를 해제하면 앱이 임의로 다시 활성화할 수 없으므로 설정의 완전 종료 기능과 구분한다.
- **앱 예외:** 우선 TYPE_WINDOW_STATE_CHANGED 등의 패키지 이벤트로 구현한다. 자기 오버레이·키보드·시스템 창으로 이전 대상 앱을 덮어쓰지 않도록 필터링한다. 알림창·PiP·분할 화면에서 패키지 이벤트만으로 전경 앱을 정확히 판정하기 어려울 수 있다. 부족할 때만 window 조회 capability 추가를 검토한다.
- **키보드:** 현재 오버레이에서 얻는 IME insets를 우선 검증한다. 신뢰할 수 없는 OEM에서는 키보드 패키지/창 신호를 보조로 쓰거나 ‘키보드 영역을 피한 고정 핸들’ 설정을 제공한다. 모든 기기에서 감지가 정확하다고 가정하지 않는다.
- **화면 상태:** 잠금/화면 꺼짐에서는 기본 숨김. 해제 후 재평가한다. 회전 시 진행 중 제스처를 취소하고 WindowMetrics/insets를 다시 계산한다.
- **앱 실행:** 연결된 접근성 서비스에서 사용자 제스처 직후 명시적 Intent로 실행한다. AOSP에는 접근성 바인딩의 background-activity-start 허용 경로가 있다. 다만 최근 Android의 실행·PendingIntent 규칙과 OEM 정책은 별도 검증한다. 비동기 작업에서 지연 실행하지 않는다.
- **입력 호환성:** 자체 Back 동작은 시스템의 손가락 진행률을 전달하는 predictive-back 애니메이션과 동일한 경로가 아니다. 자체 화살표/미리보기는 구현하되 원본 앱의 시스템 미리보기와 동일함을 보장하지 않는다.
- **오버레이 정책:** Android 12+의 untrusted touch 차단과 접근성 창 예외를 구분한다. 접근성 창이라고 모든 앱·보안 UI·시스템 화면 위에서 무조건 동작하는 것은 아니다.
- **스크린샷:** 캡처 액션 직전에 자체 핸들·시각 효과를 숨기고 렌더링 반영을 고려한다. 캡처에 잔상이 남는지 목표 기기에서 검사하고, 캡처 후에는 현재 표시 정책에 맞게 복원한다.
- **FGS:** 최소 버전에서는 별도 상시 FGS를 두지 않는다. 필요성이 확인되면 Android 14+ 유형·권한·알림·시작 조건을 검토한다. `specialUse`를 무조건적인 생존 권한으로 취급하지 않는다.

근거: [접근성 서비스 바인딩 AOSP](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/services/accessibility/java/com/android/server/accessibility/AccessibilityServiceConnection.java), [백그라운드 Activity 실행](https://developer.android.com/guide/components/activities/secure-bal), [Android 12 터치 차단](https://developer.android.com/about/versions/12/behavior-changes-all#untrusted-touch-events), [FGS 유형](https://developer.android.com/develop/background-work/services/fgs/service-types).

## 8. 구현 단위와 데이터 모델

초기에는 Gradle 단일 app 모듈 안에 책임을 나눠 개발한다. 규모가 커질 때 분리한다.

```text
ui/                 Compose 설정, 권한 상태, 연습 화면
service/            AccessibilityService, 연결/수명 처리
overlay/            핸들 View, WindowManager, 시각 효과
gesture/            순수 Kotlin 상태 머신과 분류기
actions/            시스템 액션, 앱 실행, 실패 처리
policy/             앱 제외, 키보드, 잠금, 화면 방향
data/               DataStore, 설정 버전, JSON 입출력
diagnostics/        로컬 진단, 기기별 지원 동작
```

설정 UI는 Jetpack Compose, 입력 핸들은 작은 custom View로 시작한다. 서비스 수명과 Compose 설정 화면 수명을 분리한다. MOVE마다 디스크 기록이나 앱 목록 조회를 하지 않는다.

```text
HandleConfig(id, side, enabled, widthDp, heightDp, positionFraction, opacity)
GestureBinding(handleId, direction, shortOrLong, actionId, actionArgs)
GestureTuning(swipeDistanceDp, angleThreshold, longMode, longHoldMs, longDistanceDp)
ActivationPolicy(excludedPackages, landscapeBehavior, keyboardBehavior, pauseUntil)
AppConfig(schemaVersion, handles, bindings, tuning, policy)
```

ActionExecutor는 동작별 지원 여부·필요 권한·실패 이유를 함께 제공한다. 로그에는 슬롯·분류 결과·소요 시간·오류 코드만 기본 기록하고 화면 텍스트와 스크린샷은 수집하지 않는다. 설정 파일에는 스키마 버전을 넣어 업데이트 후 마이그레이션하고, 알 수 없는 action은 비활성 상태로 읽는다.

SDK는 최소 API 30을 제안한다. Android 17 공식 문서는 compileSdk/targetSdk 37을 안내하므로 37 구성을 검증 대상으로 잡되, 실제 SDK/AGP 설치와 목표 기기 실행을 확인한 뒤 고정한다. 최신 target을 낮추는 것을 제스처 충돌 해결책으로 삼지 않는다. [Android 17 SDK 설정](https://developer.android.com/about/versions/17/setup-sdk), [target 37 동작 변경](https://developer.android.com/about/versions/17/behavior-changes-17).

## 9. 개발 순서와 완료 기준

Android 개발 경험이 있는 1인의 개인용 개발을 가정한 **약 13~21 작업일** 추정이다. 기기별 OS 제약에 따라 달라질 수 있으며 측정된 일정은 아니다.

| 단계 | 예상 | 결과물 | 통과 기준 |
|---|---|---|---|
| 0. 실기기 레퍼런스 관찰 | 1일 | 동작표·짧음/긺 비교·기기 정보 | 원본 동작과 미확인 동작 구분 |
| 1. 기술 검증 | 2~3일 | 한쪽 핸들 + Back APK | 목표 비갤럭시 기기의 다른 앱 위에서 동작, 시스템 Back 중복 없음 |
| 2. 제스처 엔진 | 2~3일 | 좌우 12슬롯·피드백 | 각 슬롯 30회, 의도 동작 인식률 목표 95% 이상, 취소/중복 실행 0건 |
| 3. 개인용 MVP | 3~5일 | 설정·기본 액션·앱 예외·타일 | 설정 앱 종료 후 동작, 재연결·회전·잠금 복원, 설정 저장 |
| 4. 안정화 | 3~5일 | 수명/입력 충돌 수정·진단 | 24시간 실사용 기록, 외부 터치 방해·불필요한 wake lock·이벤트 폭주 점검 |
| 5. 개인화 확장 | 2~4일 | 빠른 도구·torch·설정 입출력 | 목표 기기에서 선택한 기능 검증, 실패 시 명확한 상태 표시 |

**단계 1을 첫 중단/재설계 판단 지점으로 삼는다.** 목표 기기의 제스처 탐색에서 핸들 이벤트가 안정적으로 전달되지 않으면 전체 설정 UI를 만들기 전에 제외 영역·위치·탐색 방식 대안을 확인한다. 만족스러운 구성이 없으면 해당 기기의 한계를 먼저 기록한다.

MVP 기본 매핑 예시: 수평 짧음=Back, 위 짧음=최근 앱, 아래 짧음=알림창. 긴 동작은 각각 홈/지정 앱/빠른 설정으로 시작한다. 사용하지 않는 슬롯은 끌 수 있고, 좌우를 같은 값으로 복사할 수 있게 한다.

빠른 도구에는 홈·뒤로·앱 실행처럼 검증된 항목부터 넣는다. Wi-Fi/블루투스 등은 직접 토글 가능 여부를 항목별로 확인하고 필요하면 시스템 설정 패널을 연다. [Settings.Panel](https://developer.android.com/reference/android/provider/Settings.Panel).

## 10. 실기기 조사 및 검증 체크리스트

### 원본 앱에서 추가 관찰할 항목 — 미실행

- Galaxy 모델, Android/One UI 버전, One Hand Operation+ 버전, 탐색 방식 기록.
- 같은 이동 거리에 유지 시간만 바꾸고, 같은 유지 시간에 거리를 바꿔 긴 스와이프 조건 확인.
- 손을 떼기 전/후 실행 시점, 되돌려 취소, 방향 전환, 두 손가락 동작 관찰.
- 핸들 폭·높이·위치·투명도, 진동, 애니메이션, 앱 예외, 키보드·가로 모드 설정 화면 기록.
- 알림창/빠른 설정/잠금/키보드/게임/분할 화면에서 핸들이 보이는지와 실제 입력 수신을 따로 기록.
- 원본의 권한 설정과 접근성 서비스 등록 여부를 확인. 화면에 보이지 않는 권한은 추정하지 않음.

필요 시 소유 기기에 연결한 ADB로 읽기 전용 진단을 수행한다. 아래 명령은 이번 조사에서 실행하지 않았다.

```powershell
adb shell dumpsys package com.samsung.android.sidegesturepad
adb shell dumpsys accessibility
adb shell dumpsys window windows
adb shell pm path com.samsung.android.sidegesturepad
```

패키지 진단의 requested/granted 권한을 구분하고, 창·서비스 상태는 기능을 켜고 끄면서 비교한다. APK 경로가 확인되어 정적 분석을 추가한다면 버전·해시와 manifest 결과를 기록하고, 선언 권한만으로 실제 내부 사용을 단정하지 않는다.

### 새 앱 테스트

| 영역 | 확인할 내용 |
|---|---|
| 목표 기기 | 사용자의 실제 비갤럭시 모델을 최우선. AOSP/Pixel 계열과 다른 OEM 1개는 확대 검증 |
| OS | API 30, 33, 34/35, 36/37 중 지원 범위의 에뮬레이터 + 실제 기기 버전 |
| 탐색 | 3버튼/제스처 각각, 핸들 안팎, 시스템 Back과 중복 여부 |
| 입력 | 키보드 타이핑, 앱 edge 메뉴, 가로 게임, 빠른 스와이프, 멀티터치 |
| 창 상태 | 회전, 전체 화면, PiP, 분할 화면, 알림창, 빠른 설정, 잠금 |
| 수명 | 설정 화면 종료, 최근 앱 목록에서 설정 앱 제거, 프로세스 종료 후 재연결, 재부팅/첫 잠금 해제 |
| 권한 상태 | 접근성 해제/재활성화, 제한된 설정 차단, 선택 권한 거절 |
| 기능 실패 | 대상 앱 삭제, 지원하지 않는 global action, 카메라 점유, 캡처 제한 |
| 성능 | MOVE 처리 시간·프레임 지연, idle 상태 CPU, 앱 활성/비활성의 배터리 비교 |

뒤로 가기 자체는 연속 실행이 가능한 동작이므로 과도한 고정 debounce로 정상 반복 입력을 버리지 않는다. 한 터치 스트림당 한 번 실행하는 규칙으로 중복을 막는다. 지연 목표는 입력 처리부터 액션 요청까지 p95 50ms 이내로 잡고, 시스템 애니메이션 완료 시간과 분리해 측정한다. 수치는 제품 목표이며 검증 결과가 아니다.

## 11. 바로 시작할 첫 작업

1. 실제 사용할 기기의 모델·Android 버전·탐색 방식을 기록한다.
2. Kotlin 프로젝트와 최소 접근성 서비스, 연결 상태 화면을 만든다.
3. 좌측 16dp × 140dp 접근성 핸들에 수평 스와이프 Back만 연결한다.
4. 핸들 제외 영역을 설정하고 브라우저·메신저·설정·키보드 화면에서 시스템 Back과 충돌하는지 검사한다.
5. 통과하면 우측 핸들, 3방향, 긴 동작 순서로 확장한다.

첫 결과물은 풍부한 설정 화면보다 **목표 비갤럭시 기기에서 일상적으로 쓸 수 있는 Back 제스처 APK**로 정한다. 그 결과를 바탕으로 12슬롯과 빠른 도구 개발에 들어간다.

## 12. 접근성 없는 원본 동작과 시스템 통합 경로

### 커널과 시스템 권한의 구분

입력은 대략 터치 드라이버 → Android 입력 서비스(InputReader/InputDispatcher) → SystemUI/창 정책 → 앱으로 처리된다. 제스처 정책을 바꾸는 데 터치 드라이버나 커널을 직접 수정할 필요는 없다. AOSP의 SystemUI Back 처리에는 입력 모니터와 `pilferPointers()`로 진행 중 포인터 입력을 가져오는 경로가 있다. [AOSP EdgeBackGestureHandler](https://android.googlesource.com/platform/frameworks/base/+/64f07c0057b3e2b5f07fc47235c7372118dfb608/packages/SystemUI/src/com/android/systemui/navigationbar/gestural/EdgeBackGestureHandler.java).

시스템 수준 경로에는 MONITOR_INPUT, INJECT_EVENTS, SET_UNRESTRICTED_GESTURE_EXCLUSION 같은 제한된 권한이 관여할 수 있다. 이는 OHO+에서 사용한다고 확인한 목록이 아니라 AOSP가 제공하는 관련 권한의 예다. 단순 manifest 선언이나 일반적인 `adb pm grant`로 임의 앱에 모두 부여할 수 있는 권한이 아니다. 시스템 앱 위치로 옮기는 것만으로 순수 signature 권한까지 생기는 것도 아니다. [AOSP 권한 정의](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/core/res/AndroidManifest.xml), [입력 서비스 검사](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/services/core/java/com/android/server/input/InputManagerService.java).

OHO+가 접근성 서비스 없이 작동하는 이유로는 삼성 서명/권한 또는 One UI의 시스템 서비스 연동을 추론할 수 있다. 다만 해당 APK의 인증서·granted 권한·Binder 호출을 분석하지 않았으므로 구체적인 경로는 미확정이다. 스토어에서 설치된 앱도 OEM 서명과 시스템 구성에 따라 일반 앱보다 높은 권한을 받을 수 있다. [플랫폼 서명 앱과 허용 목록](https://source.android.com/docs/core/permissions/signature-permission-allowlist).

### 비갤럭시 구현 후보

| 경로 | root 필요 | 장점 | 검증해야 할 제약 |
|---|---|---|---|
| 접근성 + 핸들 오버레이 | 없음 | 일반 앱으로 설치·유지하기 쉬움 | 기본 제스처와 충돌, 제외 영역 한도 |
| 일반 핸들 오버레이 + Shizuku/ADB helper | 없음 | 일부 탐색·시스템 동작에서 접근성 대체 가능 | shell 권한 범위, 기본 제스처 충돌, 지연, 재부팅 후 helper 재시작 |
| root helper/시스템 통합 | 있음 | 입력·창 정책 제어를 확장할 수 있음 | SELinux, 권한 검사, OEM/OS별 구현. root 획득만으로 완성되는 것은 아님 |
| 커스텀 ROM/SystemUI 통합 | ROM 변경 필요 | 시스템 제스처 자체를 확장하는 직접적인 경로 | 빌드·기기 지원·업데이트 유지 부담. 런타임 root 앱은 필수가 아님 |

Shizuku의 ADB 모드는 root가 아니라 shell UID로 실행된다. 현재 확인한 AOSP Shell manifest에는 INJECT_EVENTS가 있지만 MONITOR_INPUT와 SET_UNRESTRICTED_GESTURE_EXCLUSION 선언은 없다. 따라서 접근성을 대체한 액션 실행과 시스템 제스처의 완전한 대체를 별개로 검증한다. [Shizuku 개발 문서](https://github.com/RikkaApps/Shizuku-API), [AOSP Shell 권한](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/packages/Shell/AndroidManifest.xml). 비루팅 시작 방식은 재부팅 후 다시 시작해야 한다. [Shizuku 사용 안내](https://shizuku.rikka.app/guide/setup/).

다음 기술 검증은 두 축으로 나눈다. (1) 핸들 터치 수신과 기본 Back의 충돌 해소, (2) 인식 후 동작 실행 권한. 접근성 없는 개인용 앱이 우선이면 Shizuku 경로를 먼저 검증할 수 있다. 시스템 Back 정책까지 OHO+처럼 통합하는 것이 필수라면 root/ROM 경로의 기기별 가능성을 먼저 조사한다. 커널 모듈 개발은 최초 요구사항으로 잡지 않는다.
