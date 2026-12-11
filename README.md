# ultirpg-client

Ultimate RPG 서버용 **Fabric 1.21.1 클라이언트 전용** 커스텀 스킬·메뉴 키바인딩 모드입니다.

## 기능 개요

- **전투 스킬 키 (5개):** `R`, `Z`, `X`, `C`, `V` → `ultirpg:skill_key` (`slotIndex 0~4`, `actionType 0=PRESS`)
- **6슬롯 스킬 HUD (S2C):** `ultirpg:skill_hud` 채널을 통해 서버의 `MMOCore` 바인딩 스킬 아이콘(`ItemStack` + `CustomModelData`), 마나 부족 상태, 실시간 쿨타임 오버레이/남은 시간을 수신하여 핫바 우측에 렌더링 (`Z/X/C/V` 1열 + `V` 위 `R` + `X` 위 분리된 `기본 좌클릭` 슬롯)
- **RPG 메뉴 키 (5개):** `K`(스킬창), `I`(프로필), `P`(파티), `J`(퀘스트), `H`(메인 허브) → `ultirpg:menu_key` (`menuIndex 0~4`)
- 게임 내 `설정 → 조작 → 키 설정`에서 유저가 자유롭게 키 변경 가능 (`한국어` / `영어` 지원, HUD 키 라벨 자동 반영)
- 화면이 열려 있거나(`currentScreen != null`) 플레이어가 없을 때는 입력 버퍼를 비워 GUI 닫힘 직후 오발동 방지
- 단조 시계(`System.nanoTime`) 기반 디바운스(스킬 `50ms`, 메뉴 `150ms`) 및 `ClientPlayNetworking.canSend(...)` 채널 확인

## 통신 프로토콜 (`CustomPayload`)

| 방향 / 채널 | 페이로드 | 비고 |
| :--- | :--- | :--- |
| C2S `ultirpg:skill_key` | `byte slotIndex` (`0~4`) + `byte actionType` (`0/1/2`) | [SkillKeyPayload.java](src/main/java/com/ultirpg/client/network/SkillKeyPayload.java) |
| C2S `ultirpg:menu_key` | `byte menuIndex` (`0~4`) | [MenuKeyPayload.java](src/main/java/com/ultirpg/client/network/MenuKeyPayload.java) |
| S2C `ultirpg:skill_hud` | `version(1)` + `flags` + 6슬롯(아이콘 ID, CMD, 남은/총 쿨타임 ms, 마나·패시브 상태) | [SkillHudPayload.java](src/main/java/com/ultirpg/client/network/SkillHudPayload.java) |

## 슬롯 프레임 텍스처 커스터마이징

서버 리소스팩(예: `ItemsAdder`)에서 아래 경로에 `22 × 22 px` PNG를 넣으면 클라이언트 HUD 슬롯 배경을 그대로 덮어쓸 수 있습니다:
- `assets/ultirpg-client/textures/gui/skill_slot.png` (일반 스킬 슬롯 `R/Z/X/C/V`)
- `assets/ultirpg-client/textures/gui/skill_slot_basic.png` (기본 공격 슬롯 `좌`)

## 빌드 및 단일 릴리즈

- **요구 환경:** JDK 21 (Gradle `8.11.1`, Fabric Loom `1.9.2`, Yarn `1.21.1+build.3`, Fabric API `0.102.0+1.21.1`)

```powershell
$env:JAVA_HOME = 'C:\Program Files\Java\jdk-21.0.12.1'
.\gradlew.bat build
```

- `release` 태그 푸시 시 `.github/workflows/release.yml`이 자동으로 빌드하여 단일 릴리즈 자산 `ultirpg-client.jar`를 갱신합니다.
- 고정 다운로드 URL: `https://github.com/UltiRPG/ultirpg-client/releases/latest/download/ultirpg-client.jar`
