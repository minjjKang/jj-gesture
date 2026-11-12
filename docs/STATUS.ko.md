# 개발 상태 — 2026-11-04

> 이 파일은 첫 개발 시점 기록입니다. 2026-11-05 실제 기기 분석·개선 결과는 [최신 보고서](REFERENCE_REVIEW.ko.md)를 참고하세요.

## 이번 작업에서 완료

- 이전 대화의 개발 계획 원문을 `docs/DEVELOPMENT_PLAN.ko.md`로 복사
- 마지막 제안인 접근성 없는 오버레이 + Shizuku 경로를 우선 구현
- 사용자 목표 기기: iPlay 80 mini Turbo / Android 16 / 제스처 탐색
- 프로젝트 내부 JDK 17, Android SDK 36, Build Tools 35.0.0, Gradle 8.13 준비
- Kotlin 앱 및 독립적인 gesture-core 모듈 생성
- 권한·연결 안내, 핸들 시작/중지, 좌우 핸들·위치·크기 설정 저장
- 12슬롯 방향/유지 판정 및 뒤로/홈/최근 앱 매핑
- 제한된 키 코드만 실행하는 Shizuku UserService와 AIDL 연결
- 잠금/화면 꺼짐/회전/연결 해제 처리, 알림 중지
- 재설정/빌드 스크립트와 기기 검증 절차 작성

## 실행한 검증

명령: `.\scripts\build.ps1`

- `:gesture-core:test`: 6개 테스트, 실패 0, 오류 0
- `:app:assembleDebug`: 성공
- `:app:lintDebug`: 성공, 오류 0. 경고 2건: Gradle 새 버전 안내 및 구버전 백업 설정 안내. Gradle 8.13을 고정하고 백업은 비활성화함
- `apksigner verify --verbose`: APK v2 서명 검증 성공
- `aapt dump badging`: 패키지 `io.github.minjj.oho`, minSdk 30, targetSdk 36 확인
- 최종 manifest에는 접근성 서비스, 인터넷 권한, 화면 내용 조회 권한이 없음
- `adb devices -l`: 연결 기기 없음

APK: `app/build/outputs/apk/debug/app-debug.apk`

SHA-256:
`966e303d0c5e25171b3f74b851bc2c05c1f7bb45e998929ff4228243a2f8ffbd`

## 아직 검증하지 않은 사항

기기나 에뮬레이터에서 앱을 실행하지 않았습니다. UI 실제 렌더링, Shizuku 허용/연결,
OEM 오버레이 제스처 제외, 기본 Back 중복 여부, keyevent 실행, 잠금/회전 복원,
권한 철회·재연결, 배터리와 실행 지연은 실기기 검증이 필요합니다.

최초 계획의 p95 50ms 목표는 미측정입니다. 현재 `/system/bin/input` 프로세스를 사용하므로
목표를 넘길 수 있으며, 기기 측정 후 직접 입력 API 사용을 검토해야 합니다.

## 다음 작업

1. [기기 체크리스트](DEVICE_TEST.ko.md)의 수평 Back과 기본 시스템 Back 공존을 우선 확인
2. 기기 결과에 따라 제외 영역, 안쪽 여백, 시간·각도 임계값 조정
3. 액션 지연 개선 및 Shizuku 재연결 회귀 검사
4. 앱 예외·키보드 정책·빠른 설정 타일 구현

원본 계획의 Compose/DataStore 화면은 기술 검증 이후로 이월했습니다.
현재는 Android View + SharedPreferences로 기본 설정 흐름을 구현했습니다.
