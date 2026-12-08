# WiFi MASTER PRO Android APK 프로젝트 v2.0.0

이 프로젝트는 WiFi MASTER PRO 독립형 웹앱 v1.2.0 화면을 Android WebView에 포함하고, 주변 Wi-Fi 검색과 현재 연결 정보를 Android 네이티브 Wi-Fi API로 제공하는 독립형 Android 앱입니다. AS FLOW 중고관리 프로그램과 데이터·로그인·저장소를 공유하지 않습니다.

## 포함 기능

- 기존 WiFi MASTER PRO 대시보드와 반응형 화면 내장
- 현재 인터넷 연결 유형 확인 (Wi-Fi / 모바일 데이터 / 유선 / 확인 불가)
- 현재 연결된 Wi-Fi SSID 자동 확인
- 현재 Wi-Fi RSSI(dBm), 주파수, 채널, 링크 속도 확인
- 주변 AP 검색: SSID, BSSID, RSSI, 주파수 대역, 채널, 보안 방식, 검색 결과 경과시간
- 전체 속도 진단 중 주변 Wi-Fi 검색 병행
- HTTP 응답시간(일반 ICMP Ping이 아님) / 다운로드 / 업로드 및 진행률 표시
- 진단 이력은 앱 내 WebView 로컬 저장소에 저장
- CSV / JSON 내보내기, JSON 복원
- Android 인쇄 서비스로 PDF 저장
- 앱 아이콘 및 독립 패키지 ID `com.wifimasterpro.app`

## Wi-Fi 검색 권한 및 Android 제약

처음 실행할 때 위치 권한(정확한 위치 포함)과 Android 13 이상에서 주변 기기 권한을 요청합니다. `WifiManager.startScan()` / `getScanResults()`는 Android 정책에 따라 위치 권한과 위치 서비스가 필요할 수 있습니다.

- 휴대폰 Wi-Fi를 켜야 합니다.
- 휴대폰 위치 서비스를 켜야 합니다.
- SSID/BSSID가 시스템 정책 또는 제조사 펌웨어에 의해 숨김 처리될 수 있습니다.
- Android는 배터리·성능 보호를 위해 검색 빈도를 제한합니다. Android 9 이상에서는 포그라운드 앱의 검색 요청도 2분 동안 최대 4회로 제한될 수 있습니다.
- 앱은 연속 검색을 줄이기 위해 30초 간격을 적용합니다.
- 검색 요청이 제한되거나 결과가 갱신되지 않으면 이전 결과를 새 검색 성공으로 표시하지 않고 `최근 결과`로 구분합니다.
- 일부 Android 제조사 기기에서는 시스템 Wi-Fi 검색 결과를 제한할 수 있습니다.

## Android Studio에서 APK 빌드

1. Android Studio 최신 안정 버전을 설치합니다.
2. 이 프로젝트 폴더 `WiFi_MASTER_PRO_Android_v2`를 Android Studio에서 Open 합니다.
3. Gradle Sync가 완료되도록 기다립니다. 첫 빌드에는 인터넷 연결이 필요합니다.
4. 메뉴에서 **Build → Build Bundle(s) / APK(s) → Build APK(s)** 를 선택합니다.
5. 빌드 성공 후 APK 경로는 `app/build/outputs/apk/debug/app-debug.apk` 입니다.
6. APK를 Android 휴대폰으로 옮겨 설치합니다. 필요하면 해당 파일 관리자에 대해 '알 수 없는 앱 설치 허용'을 켭니다.

## GitHub Actions로 APK 자동 빌드

프로젝트에는 `.github/workflows/build-apk.yml`이 포함되어 있습니다.

1. 새 GitHub 저장소를 만듭니다. 기존 AS FLOW 저장소와 분리하는 것을 권장합니다.
2. 이 프로젝트 폴더의 모든 파일과 숨김 폴더 `.github`를 저장소 최상위에 업로드합니다.
3. `main` 또는 `master` 브랜치로 push 하면 자동으로 Debug APK를 빌드합니다. Actions 탭에서 `Build WiFi MASTER PRO APK` 실행을 확인할 수 있습니다.
4. 실행이 성공하면 작업 페이지 아래 Artifacts에서 `WiFi-MASTER-PRO-APK`를 다운로드합니다.
5. 내려받은 artifact ZIP을 풀면 `app-debug.apk`가 있습니다.

GitHub Actions 산출물은 디버그 서명 APK로 직접 설치할 수 있습니다. 자동 배포를 위한 개인 릴리스 서명 키는 포함하지 않았습니다. 별도 릴리스 서명은 개인 키를 안전하게 보관한 뒤 별도로 설정해야 합니다.

## 기술 구성

- Kotlin / Android WebView
- Android Gradle Plugin 8.7.3
- Kotlin Gradle Plugin 2.0.21
- Gradle 8.9 (GitHub Actions에서 설정)
- compileSdk 35 / targetSdk 35 / minSdk 26
- AndroidX WebKit WebViewAssetLoader
- 앱 내 웹 자산은 `app/src/main/assets/`에 포함

## 빌드·테스트 범위

현재 실행 환경에는 Android SDK, Gradle, Android 빌드 도구가 설치되어 있지 않고 외부 저장소에 연결할 수 없어 이 세션에서 APK 컴파일과 실제 기기 설치 테스트를 수행하지 못했습니다. 따라서 이 ZIP은 **APK 빌드용 Android Studio 프로젝트 및 GitHub Actions 자동 빌드 구성을 포함한 소스 패키지**이며, 이미 빌드된 APK가 아닙니다.

JavaScript 문법 및 프로젝트 파일 구성을 점검했지만 Android Gradle 컴파일, 스마트폰 권한 팝업, 실제 주변 AP 검색, 속도 측정 실기기 검증은 APK 빌드 환경에서 진행해야 합니다.
