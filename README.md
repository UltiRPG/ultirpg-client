# ultirpg-client

Ultimate RPG 서버용 **Fabric 1.21.1 클라이언트 전용** 커스텀 스킬·메뉴 키바인딩 모드입니다.

## 기능 개요

- **전투 스킬 키 (5개):** `R`, `Z`, `X`, `C`, `V` → `ultirpg:skill_key` (`slotIndex 0~4`, `actionType 0=PRESS`)
- **RPG 메뉴 키 (5개):** `K`(스킬창), `I`(프로필), `P`(파티), `J`(퀘스트), `H`(메인 허브) → `ultirpg:menu_key` (`menuIndex 0~4`)
- 게임 내 `설정 → 조작 → 키 설정`에서 유저가 자유롭게 키 변경 가능 (`한국어` / `영어` 지원)
- 화면이 열려 있거나(`currentScreen != null`) 플레이어가 없을 때는 입력 버퍼를 비워 GUI 닫힘 직후 오발동 방지
- 단조 시계(`System.nanoTime`) 기반 디바운스(스킬 `50ms`, 메뉴 `150ms`) 및 `ClientPlayNetworking.canSend(...)` 채널 확인

## 통신 프로토콜 (C2S `CustomPayload`)

| 채널 | 페이로드 | 비고 |
| :--- | :--- | :--- |
| `ultirpg:skill_key` | `byte slotIndex` (`0~4`) + `byte actionType` (`0/1/2`) | [SkillKeyPayload.java](src/main/java/com/ultirpg/client/network/SkillKeyPayload.java) |
| `ultirpg:menu_key` | `byte menuIndex` (`0~4`) | [MenuKeyPayload.java](src/main/java/com/ultirpg/client/network/MenuKeyPayload.java) |

## 빌드 및 단일 릴리즈

- **요구 환경:** JDK 21 (Gradle `8.11.1`, Fabric Loom `1.9.2`, Yarn `1.21.1+build.3`, Fabric API `0.102.0+1.21.1`)

```powershell
$env:JAVA_HOME = 'C:\Program Files\Java\jdk-21.0.12.1'
.\gradlew.bat build
```

- `release` 태그 푸시 시 `.github/workflows/release.yml`이 자동으로 빌드하여 단일 릴리즈 자산 `ultirpg-client.jar`를 갱신합니다.
- 고정 다운로드 URL: `https://github.com/BirdWhite/ultirpg-client/releases/latest/download/ultirpg-client.jar`
