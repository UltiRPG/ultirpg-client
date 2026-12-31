# 강화창 사용 설명

강화창, 망치 모션, 성공·실패·대실패 연출은 완성되어 있다. 새로 만들지 말고 이 창에 서버를 연결한다.
코드는 `src/main/java/com/ultirpg/client/enhance/`, 그림은 `assets/ultirpg-client/textures/gui/enhance/`에 있다.

창은 보여 주기만 한다. 확률, 가격, 결과는 모두 서버가 정하고, 장비는 인벤토리에서 움직이지 않는다.

## 연결 방법

`EnhanceHandler`를 구현하고 클라이언트 스레드에서 `client.setScreen(new EnhanceScreen(handler))`로 연다.
슬롯 번호는 플레이어 인벤토리 0~35이고 Bukkit의 `PlayerInventory` 번호와 같다. 입고 있는 방어구와 왼손은 고를 수 없다.

| 플레이어가 한 일 | 창이 부르는 것 | 돌려줄 것 |
|---|---|---|
| 장비 클릭 | `select(slot)` | `show(slot, offer)`, 강화할 수 없으면 `refuse(slot)` |
| 강화하기 클릭 | `enhance(slot)` | `finish(result, next)` |
| 창 닫음 | `closed()` | 없음 |

- `EnhanceOffer`: 현재 단계, 성공·실패·대실패 확률(%), 가격, 보유 금액. 다음 단계는 항상 현재 + 1로 표시한다.
- `EnhanceResult`: `SUCCESS`, `FAILURE`, `CRITICAL_FAILURE`. 이 값이 연출과 소리를 고른다.
- `next`: 같은 장비의 다음 강화 정보. 더 강화할 수 없으면 `null`.

## 서버를 연결할 때 지킬 것

- `enhance`를 받으면 서버가 장비, 단계, 가격을 다시 확인하고 돈 차감, 결과 결정, 장비 변경까지 바로 끝낸다.
  모션 도중 창을 닫거나 접속이 끊겨도 결과는 그대로여야 한다.
- 바뀐 장비가 인벤토리에 먼저 도착한 뒤 `finish`를 부른다. 창은 마지막 타격 순간에 인벤토리의 장비를 다시 읽고,
  그전까지는 강화 전 모습을 보여 준다.
- `finish`가 오지 않으면 망치가 든 채로 계속 기다리고, 창을 닫는 것 말고는 조작할 수 없다. 서버가 강화를 거절할 때의
  응답과 시간 초과 처리는 아직 없으므로 연결할 때 추가한다.
- `show`와 `refuse`는 모션 중이거나 다른 슬롯이 선택되어 있으면 무시된다.
- 장비가 파괴되면 서버가 장비를 없애고 `next`를 `null`로 준다. 마지막 타격에 빈칸이 된다. 파괴 전용 연출은 없다.
- 통신은 대화창의 `DialoguePayload`, `DialogueReplyPayload`와 플러그인의 `DialogueChannel`을 참고한다.

## 모션

`EnhanceStage`가 망치와 타격을, `EnhanceEffect`가 결과 연출을 그린다.

| 시각 | 동작 |
|---|---|
| 0.50초, 1.05초 | 첫 번째, 두 번째 타격 |
| 1.88초 | 망치를 든 채 `finish`를 기다림 (이미 왔으면 바로 진행) |
| 1.98초 | 마지막 타격, 결과 글자·연출·소리 |
| 2.70초 | 다시 강화할 수 있음. 연출은 3.68초까지 이어짐 |

타격 시각은 `HITS`, 망치 움직임은 `MOTION`, 결과별 소리는 `playResult()`에서 바꾼다.

## 없는 것

- 재료나 보호 아이템을 표시하는 칸
- 확률, 가격, 페널티의 실제 값. 개발용 `EnhanceSample`의 숫자는 모두 임시 값이다.

## 확인

- `.\gradlew runDialogueTest` 후 `/강화시험`, `/강화시험 성공`, `/강화시험 실패`, `/강화시험 대실패`
- `.\gradlew runDialogueTest -PdialoguePart=enhance -PdialogueCheck=<폴더>`는 화면과 모션을 폴더에 저장하고 끝난다.
