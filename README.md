# Neo Mail Automator

Neo Mail Automator는 Neo Smartpen / Neo Studio에서 Gmail 작성 화면으로 넘어온 직후에만 Gmail의 전송 버튼을 자동으로 눌러주는 전용 Android AccessibilityService 앱입니다. Neo Studio 사용 중 펜 연결 끊김 문구가 보이면 Neo Studio 내부에서 재연결도 보조합니다.

기본 동작은 Android 접근성 노드의 `text`, `contentDescription`, `viewIdResourceName`, `className`, `clickable` 상태를 조합해 Gmail 작성 화면과 버튼을 찾습니다. 단, 일부 Gmail/Neo Studio 화면은 접근성 노드가 비어 있어 실사용 우회용 좌표 fallback을 설정으로 제공합니다.

## Portfolio Summary

반복적인 Neo Smartpen 업무 흐름에서 Gmail 전송 단계만 수동으로 남아 있던 문제를 해결하기 위해 만든 Android 자동화 앱입니다. 외부 서버나 Gmail API를 사용하지 않고, 기기 내부의 AccessibilityService 이벤트와 UI 노드 탐색만으로 상황을 판단하도록 설계했습니다.

핵심 포인트:

- Kotlin 기반 Android 앱
- Android AccessibilityService를 이용한 foreground 앱 전환 감지
- Gmail 작성 화면과 전송 버튼 후보를 접근성 노드 기반으로 탐색
- Neo Studio 세션 기반 gating으로 평소 Gmail 사용 중 오작동 방지
- DataStore Preferences 기반 설정 저장
- 접근성 노드가 비어 있는 기기를 위한 좌표 fallback
- 테스트 모드, 최근 로그 50개, 실패 알림 제공
- 네트워크 권한 없음

## Tech Stack

- Kotlin
- Android SDK 35
- minSdk 26
- Android AccessibilityService
- DataStore Preferences
- Kotlin Coroutines

## Architecture

- `MainActivity`: 설정 UI와 최근 로그 화면
- `NeoMailAccessibilityService`: 접근성 이벤트 수신 진입점
- `AutomationController`: Neo Studio 세션, Gmail 감지, 전송/재시도/복귀 흐름 제어
- `GmailComposeDetector`: Gmail 작성 화면 판별
- `AccessibilityNodeFinder`: 전송 버튼 후보 탐색 및 클릭 가능한 부모 노드 처리
- `NeoStudioPenDetector`: Neo Studio 펜 연결 UI 판별
- `SettingsRepository`: DataStore 기반 설정 저장
- `LogRepository`: 앱 내부 로그와 Logcat 출력

## 빌드

1. Android Studio에서 이 폴더를 엽니다.
2. Gradle Sync를 실행합니다.
3. `app` 모듈을 기기에 설치합니다.

프로젝트 설정:

- Kotlin
- minSdk 26
- targetSdk 35
- DataStore Preferences
- Coroutines
- 네트워크 권한 없음
- 루팅/ADB 불필요

## 초기 설정

1. 앱을 실행합니다.
2. `AccessibilityService 권한 열기`를 누릅니다.
3. 접근성 목록에서 `Neo Mail Automator Service`를 켭니다.
4. 앱으로 돌아와 Neo Studio 패키지명을 입력합니다.
5. `자동화 ON/OFF`를 켭니다.

## Neo Studio 패키지명 찾기

Neo Studio 계열 앱의 패키지명은 기기/버전에 따라 다를 수 있어 기본값을 넣지 않았습니다.

찾는 방법:

- Android 설정 > 애플리케이션 > Neo Studio 앱 > 앱 정보 화면에서 패키지명이 표시되는 기기라면 그 값을 사용합니다.
- 패키지명이 보이지 않으면 `Package Name Viewer` 같은 오프라인 앱을 사용해 Neo Studio의 패키지명을 확인합니다.
- 개발용 PC가 있다면 `adb shell pm list packages | grep -i neo`로 확인할 수 있지만, 이 앱 자체는 ADB가 없어도 동작합니다.

## 동작 방식

자동화가 켜져 있을 때만 동작합니다.

1. AccessibilityService가 foreground 앱 변경을 감지합니다.
2. 사용자가 설정한 Neo Studio 패키지가 foreground였던 시간을 기록합니다.
3. Neo Studio가 현재 작업 앱으로 감지되면 최대 2시간 동안 Neo Studio 세션을 유지하고 Gmail 작성창을 대기합니다.
4. Gmail `com.google.android.gm`이 foreground로 오거나 Gmail 창이 polling으로 감지되면 화면을 검사합니다.
5. Gmail 작성 화면으로 보이는 조건이 최소 2개 이상 맞는지 확인합니다.
6. 설정된 Gmail 버튼 대기 시간 동안 전송 버튼 후보를 찾습니다. 좌표 fallback이 켜져 있으면 이 대기는 최대 1초로 제한됩니다.
7. 테스트 모드가 아니면 접근성 `ACTION_CLICK`으로 전송 버튼 또는 클릭 가능한 부모 노드를 누릅니다.
8. 기본 4초 대기 후 이미 Neo Studio로 돌아왔거나 Gmail 창이 사라졌으면 추가 조작을 하지 않습니다.
9. Gmail 창이 계속 남아 있으면 Neo Studio 앱을 launch intent로 다시 엽니다.
10. Neo Studio 화면에서 `펜 연결이 끊어졌습니다.`, `스마트펜 검색 중`, `연결`, `등록` 같은 펜 연결 UI가 감지되면 별도 쿨다운 안에서 펜 복구 루프를 1회 수행합니다.
11. 2시간 Neo Studio 세션 중 Gmail/Neo Studio가 아닌 홈, 위젯, 일반 앱 화면에 머물면 10초 뒤 Neo Studio로 복귀합니다.

일부 기기/Gmail 조합에서는 Gmail 창은 foreground로 잡히지만 접근성 root node가 `null`로 반환될 수 있습니다. 이 경우 노드 기반 탐색이 불가능하므로, 앱에는 마지막 우회 수단으로 `좌표 fallback 사용`, `좌표 fallback X`, `좌표 fallback Y` 설정이 있습니다. 이 fallback은 자동화 ON, Neo Studio 대기 모드 armed, Gmail 감지라는 조건을 통과한 경우에만 동작합니다. 좌표 fallback은 짧게 탭 후 Gmail 창이 계속 남아 있으면 설정된 재시도 횟수만큼 다시 탭하고, 그래도 남아 있으면 빠르게 Neo Studio로 복귀합니다.

펜 복구는 Neo Studio 패키지가 foreground일 때만 동작합니다. 우선 `discoverPens`/`Connected pen count` 같은 상단 펜 상태 버튼, `연결`, `등록` 버튼 노드를 누르고, 노드 클릭이 실패할 때만 `펜 복구 좌표 fallback`을 사용합니다. 기본 연결 버튼 fallback 좌표는 1600x2560 태블릿 기준 `800,2395`입니다.

## 오작동 방지

평소 Gmail 사용 중 임의 전송을 막기 위해 다음 조건을 모두 둡니다.

- 자동화 스위치가 ON이어야 합니다.
- Neo Studio 패키지명이 설정되어 있어야 합니다.
- Neo Studio가 작업 앱으로 감지되어 2시간 세션 안에 있어야 합니다. 메일 처리 후에도 이 세션은 유지되므로 오래 필기하다가 Gmail로 넘어가도 직전 Neo Studio 이벤트가 없어도 인식할 수 있습니다.
- Gmail/Neo Studio/키보드/시스템 오버레이/이 앱 자체는 허용 화면으로 둡니다.
- 홈, 위젯, 런처, 다른 일반 앱 화면에 머물면 10초 뒤 Gmail 창이 없는 경우 Neo Studio로 복귀합니다.
- Gmail 작성 화면 조건이 여러 개 맞아야 합니다.
- 자동화 실행 중에는 락이 걸리고, Gmail 전송 완료 직후에는 2.5초짜리 짧은 중복 방지만 적용됩니다.
- 펜 복구는 Neo Studio 화면에서 펜 관련 UI가 실제로 보일 때만 실행되고, 기본 60초 쿨다운을 둡니다.

## 테스트 모드

`테스트 모드`를 켜면 실제 전송 버튼을 누르지 않습니다.

대신 Gmail 작성 화면과 전송 버튼 후보가 감지되는지만 로그에 남깁니다. 실사용 전에 테스트 모드로 다음을 확인하세요.

- Neo Studio에서 Gmail로 넘어왔을 때만 감지되는지
- 전송 버튼 후보가 발견되는지
- 평소 Gmail을 열었을 때 자동화가 무시되는지

테스트 모드에서는 메일 전송도, Neo Studio 복귀도 수행하지 않습니다.
펜 복구도 실제 클릭 없이 감지만 기록합니다.

## 로그

앱 화면 하단에 최근 50개 이벤트가 표시됩니다. 같은 내용은 Logcat에도 `NeoMailAutomator` 태그로 출력됩니다.

로그 예:

- foreground 앱 변경
- Neo Studio 감지됨
- Gmail 작성 화면 후보 감지
- 전송 버튼 후보 발견
- 전송 클릭 성공/실패
- 재시도 수행
- Neo Studio 복귀 성공/실패
- 펜 연결 복구 조건 감지
- 펜 연결/등록/상태 버튼 클릭 성공/실패
- 자동화 무시 사유

개인정보 보호를 위해 일반 메일 본문/제목/수신자 텍스트는 로그에 그대로 남기지 않고, View ID와 안전한 버튼 설명 위주로 기록합니다.

## 설정 항목

- 자동화 ON/OFF: 전체 자동화 활성화
- 테스트 모드: 실제 클릭 없이 감지만 수행
- Neo Studio 패키지명: 사용자가 직접 입력
- Gmail 버튼 대기 시간: 기본 2초
- 재시도 횟수: 기본 1회
- 전송 후 복귀 지연: 기본 4초
- 복귀 전 Back 1회 수행: 기본 OFF
- 쿨다운: 기본 30초
- 좌표 fallback 사용: 기본 OFF
- 좌표 fallback X/Y: Gmail 전송 버튼 위치. MacroDroid에서 쓰던 좌표를 그대로 넣거나 개발자 옵션의 포인터 위치로 확인합니다.
- 펜 연결 감시/복구: 기본 ON
- 펜 복구 좌표 fallback 사용: 기본 ON
- 펜 복구 쿨다운: 기본 60초
- 펜 연결 버튼 fallback X/Y: Neo Studio의 하단 `연결` 버튼 위치. 기본 `800,2395`

## 한계

Gmail은 외부 앱이고, Gmail UI는 업데이트로 바뀔 수 있습니다. Gmail의 전송 버튼 `viewIdResourceName`, `contentDescription`, 화면 구조가 바뀌면 `AccessibilityNodeFinder` 또는 `GmailComposeDetector`의 탐색 조건을 수정해야 할 수 있습니다.

전송 성공 여부를 Gmail 내부 API로 확인하지 않습니다. MVP에서는 전송 버튼 클릭 후 일정 시간 기다리고, 작성 화면/전송 버튼이 사라졌는지 보는 방식으로 성공을 추정합니다.

계정 선택 화면, 권한 화면, Gmail 오류 팝업, 네트워크 지연, 첨부파일 업로드 지연처럼 Gmail 내부 상태가 개입하는 경우 실패로 처리하고 Neo Studio 복귀를 시도합니다.

좌표 fallback은 접근성 노드가 Gmail 내용을 읽지 못하는 기기에서만 쓰는 우회책입니다. Gmail UI 배치, 화면 회전, 해상도, 키보드 표시 상태가 바뀌면 좌표가 어긋날 수 있으므로 가능한 고정된 화면 방향과 동일한 Gmail 작성 화면 상태에서 사용하세요.

펜 자동 재연결은 Neo Studio가 화면에 노출한 버튼과 문구를 기반으로 합니다. Neo Studio 내부 Bluetooth API를 직접 호출하지 않으며, 앱 UI가 바뀌거나 펜이 검색되지 않는 상태에서는 복구에 실패할 수 있습니다. 실제 필기 중에는 펜 배터리, 블루투스 상태, Neo Studio 자체 연결 상태의 영향을 받습니다.

## 주요 코드

- `MainActivity`: 설정 UI와 로그 화면
- `SettingsRepository`: DataStore 기반 설정 저장
- `NeoMailAccessibilityService`: 접근성 이벤트 수신
- `AutomationController`: Neo Studio 직후 Gmail 감지, 전송/재시도/복귀 상태 제어
- `GmailComposeDetector`: Gmail 작성 화면 판별
- `NeoStudioPenDetector`: Neo Studio 펜 연결 UI 판별
- `AccessibilityNodeFinder`: 전송 버튼 후보 탐색 및 클릭 가능한 부모 노드 클릭
- `LogRepository`: 최근 로그 50개 저장 및 Logcat 출력
- `NotificationHelper`: 실패 알림

## 주의

이 앱은 사용자 기기 안에서만 동작하며, 메일 내용이나 개인정보를 서버로 보내지 않습니다. 네트워크 권한도 선언하지 않았습니다.
