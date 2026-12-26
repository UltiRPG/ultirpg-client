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
| S2C `ultirpg:dialogue` | `type`(0 열기, 1 갱신, 2 종료) + 세션 + 화면 번호 + 화자, 대사, 배경, 그림, 선택지 | [DialoguePayload.java](src/main/java/com/ultirpg/client/network/DialoguePayload.java) |
| S2C `ultirpg:dialogue` | `type`(3 이미지 목록) + HTTPS 폴더 주소 + 이미지별 ID, SHA-256, 바이트 수 | [DialoguePayload.java](src/main/java/com/ultirpg/client/network/DialoguePayload.java) |
| C2S `ultirpg:dialogue` | `type`(0 버전, 1 답변, 2 닫기) + 버전 또는 세션 + 답변이면 화면 번호와 선택지 ID | [DialogueReplyPayload.java](src/main/java/com/ultirpg/client/network/DialogueReplyPayload.java) |

대화 패킷의 형식을 바꾸면 `DialogueReplyPayload.PROTOCOL_VERSION`과 코어의 `DialogueChannel.VERSION`을 함께 올립니다. 두 버전이 다르면 서버는 기존 BetonQuest 대화를 씁니다.

## 대화 이미지

[DialogueImageStore](src/main/java/com/ultirpg/client/dialogue/DialogueImageStore.java)가 서버의 목록을 받아 없거나 바뀐 PNG만 `<주소><해시>.png`에서 내려받고, 게임 폴더의 `ultirpg-client/dialogue-images`에 저장합니다. HTTPS 주소만 쓰며 받은 파일의 크기와 해시가 목록과 다르면 버립니다. 그림이 없거나 늦어도 대화는 먼저 열리고, 그림은 도착하면 나타납니다.

- 한도: 한 장 8MB, 한 변 4096픽셀, 전체 512MB. 코어의 `DialogueAssets`와 같은 값입니다.
- 실패한 그림은 1분 뒤 대화에서 다시 필요할 때, 또는 서버가 목록을 다시 보낼 때 다시 받습니다.
- 목록에서 빠진 파일은 30일 뒤에 지웁니다.

## 슬롯 프레임 텍스처 커스터마이징

서버 리소스팩(예: `ItemsAdder`)에서 아래 경로에 `22 × 22 px` PNG를 넣으면 클라이언트 HUD 슬롯 배경을 그대로 덮어쓸 수 있습니다:
- `assets/ultirpg-client/textures/gui/skill_slot.png` (일반 스킬 슬롯 `R/Z/X/C/V`)
- `assets/ultirpg-client/textures/gui/skill_slot_basic.png` (기본 공격 슬롯 `좌`)

## 대화창 시험 (개발용)

대화창은 [dialogue](src/main/java/com/ultirpg/client/dialogue) 패키지에 있습니다. 대사와 선택지는 서버가 `ultirpg:dialogue`로 보내며 [DialogueClient](src/main/java/com/ultirpg/client/dialogue/DialogueClient.java)가 받아 엽니다. 예문과 검사는 [src/dialogueTest](src/dialogueTest)에만 있고 배포 JAR에 들어가지 않습니다.

```powershell
.\gradlew.bat runDialogueTest                                # 시험용 월드. 채팅창에 /대화시험 <장면>
.\gradlew.bat runDialogueTest "-PdialogueCheck=C:/결과폴더"  # 자동 검사 후 종료. result.txt와 화면 저장
.\gradlew.bat runDialogueTest "-PdialogueServer=127.0.0.1:25566"  # 시험용 월드 대신 테스트 서버에 접속
```

## 빌드 및 단일 릴리즈

- **요구 환경:** JDK 21 (Gradle `8.11.1`, Fabric Loom `1.9.2`, Yarn `1.21.1+build.3`, Fabric API `0.102.0+1.21.1`)

```powershell
$env:JAVA_HOME = 'C:\Program Files\Java\jdk-21.0.12.1'
.\gradlew.bat build
```

- `release` 태그 푸시 시 `.github/workflows/release.yml`이 자동으로 빌드하여 단일 릴리즈 자산 `ultirpg-client.jar`를 갱신합니다.
- 고정 다운로드 URL: `https://github.com/UltiRPG/ultirpg-client/releases/latest/download/ultirpg-client.jar`
