# 강화·계승 창 사용 설명

강화창과 계승 창은 서버(UltiRpgCore의 `enhance` 패키지)와 연결되어 있다.
`ForgeClient`가 서버의 메시지를 창에 전하고, `ForgeSettings`가 아이템 설명에 티어와 강화한 공격력을 붙인다.
코드는 `src/main/java/com/ultirpg/client/enhance/`, 그림은 `assets/ultirpg-client/textures/gui/enhance/`에 있다.

창은 보여 주기만 한다. 확률, 가격, 결과는 모두 서버가 정하고, 장비는 인벤토리에서 움직이지 않는다.

## 연결 방법

`EnhanceHandler`를 구현하고 클라이언트 스레드에서 `client.setScreen(new EnhanceScreen(handler))`로 연다.
슬롯 번호는 플레이어 인벤토리 0~35이고 Bukkit의 `PlayerInventory` 번호와 같다. 입고 있는 방어구와 왼손은 고를 수 없다.

| 플레이어가 한 일 | 창이 부르는 것 | 돌려줄 것 |
|---|---|---|
| 장비 클릭 | `select(slot)` | `show(slot, offer)`, 강화할 수 없으면 `refuse(slot, highest)` |
| 강화하기 클릭 | `enhance(slot)` | `finish(result, next)`, 강화하지 않았으면 `cancel()` |
| 계승 탭 클릭 | `open(INHERIT)` | 바로 `client.setScreen(계승 창)`. 이때 `closed()`는 부르지 않는다 |
| 창 닫음 | `closed()` | 없음 |

- `EnhanceOffer`: 현재 단계, 지금 공격력과 다음 단계의 공격력, 성공·실패·대실패 확률(%), 가격, 보유 금액, 재료(이름, 필요한 개수, 가진 개수. 두 가지까지). 다음 단계는 항상 현재 + 1로 표시한다.
- 공격력은 늘어나는 %가 아니라 "50 → 56.3"처럼 실제 값으로 보여 준다. 소수 첫째 자리까지 반올림한다.
- `EnhanceResult`: `SUCCESS`, `FAILURE`, `CRITICAL_FAILURE`. 이 값이 연출과 소리를 고른다.
- `next`: 같은 장비의 다음 강화 정보. 최대 단계면 `null`.

## 계승 창

같은 티어의 장비에 강화 단계를 넘기고 재료 장비를 없앤다. `InheritHandler`를 구현하고 `new InheritScreen(handler)`로 연다.
한 클래스가 `EnhanceHandler`와 `InheritHandler`를 함께 구현하면 두 탭을 오갈 수 있다.

| 플레이어가 한 일 | 창이 부르는 것 | 돌려줄 것 |
|---|---|---|
| 인벤토리를 봄 | `rank(stack)` | 티어와 강화 단계, 강화할 수 없는 아이템이면 `null` |
| 두 장비를 모두 고름 | `select(source, target)` | `show(source, target, offer)` 또는 `refuse(source, target)` |
| 계승하기를 두 번 클릭 | `inherit(source, target)` | `finish()` 또는 `cancel()` |

- `rank`는 매 프레임 칸마다 부르므로 서버에 묻지 말고 아이템 데이터와 받아 둔 설정으로 바로 답한다.
- 티어가 다르거나 단계가 같거나 높은 장비는 창이 어둡게 하고 고르지 못하게 한다. 서버도 같은 조건을 다시 확인한다.
- `finish()`는 재료 장비가 없어지고 받는 장비가 바뀐 인벤토리가 도착한 뒤에 부른다. 그전까지 재료 장비는 빛나며 기다린다.
- `cancel()`은 아무것도 바뀌지 않았을 때 부른다. "처리하지 못했습니다. 장비를 확인하세요"를 보여 주고 처음부터 다시 고르게 한다.
- `InheritStage`가 연출을 그린다. 0.64초에 재료 장비가 빛 조각으로 부서지고, 1.40초에 받는 장비가 빛을 흡수하며
  강화 성공과 같은 연출과 소리가 나온다. 2.10초부터 다시 조작할 수 있다.

두 창의 틀, 탭, 인벤토리는 `ForgeScreen`에 있다.

## 서버를 연결할 때 지킬 것

- `enhance`를 받으면 서버가 장비, 단계, 가격을 다시 확인하고 돈 차감, 결과 결정, 장비 변경까지 바로 끝낸다.
  모션 도중 창을 닫거나 접속이 끊겨도 결과는 그대로여야 한다.
- 바뀐 장비가 인벤토리에 먼저 도착한 뒤 `finish`를 부른다. 창은 마지막 타격 순간에 인벤토리의 장비를 다시 읽고,
  그전까지는 강화 전 모습을 보여 준다.
- 답이 오지 않으면 망치를 든 채로 기다린다. `ForgeClient`가 10초 뒤에 `cancel()`을 불러 다시 고르게 한다.
- `show`와 `refuse`는 모션 중이거나 다른 슬롯이 선택되어 있으면 무시된다.
- 장비가 파괴되면 서버가 장비를 없애고 `next`를 `null`로 준다. 마지막 타격에 빈칸이 된다. 파괴 전용 연출은 없다.

## 통신

채널은 `ultirpg:forge`이고 형식은 모드의 `ForgePayload`, `ForgeReplyPayload`와 플러그인의 `EnhanceChannel`에 있다.
형식을 바꾸면 양쪽을 함께 고치고 `PROTOCOL_VERSION`과 `VERSION`을 올린다.

- 접속하면 모드가 버전을 보내고, 서버가 티어별로 단계마다 늘어나는 공격력(%)과 장비 목록을 보낸다. 설정을 다시 읽으면 또 보낸다.
- 견적에는 번호가 있고 강화와 계승은 그 번호로 요청한다. 서버가 견적을 다시 보내면 앞의 번호는 쓸 수 없으므로,
  플레이어가 보지 못한 가격이나 확률로 진행되지 않는다.
- 강화 단계는 아이템의 `ULTIRPG_ENHANCE_LEVEL` 태그에 있다. 설명 문구는 아이템에 저장하지 않고 볼 때마다
  `MMOITEMS_ATTACK_DAMAGE` 태그의 공격력과 받아 둔 %로 만든다.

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

- 보호 아이템
- 확률, 가격, 페널티의 실제 값. 서버의 `enhance.yml`에 적는다. 개발용 `EnhanceSample`의 숫자는 모두 임시 값이다.

## 확인

- `.\gradlew runDialogueTest` 후 `/계승시험`, `/강화시험`, `/강화시험 성공`, `/강화시험 실패`, `/강화시험 대실패`
- `.\gradlew runDialogueTest -PdialoguePart=enhance -PdialogueCheck=<폴더>`는 화면과 모션을 폴더에 저장하고 끝난다.
  계승 창은 `-PdialoguePart=inherit`이다.
- 테스트 서버와의 연결은 `ForgeServerChecks`가 확인한다. `-PdialogueServer`, `-PserverPlugins`(서버의 plugins 폴더)와
  `-PdialoguePart=forge` 또는 `forge-damage`를 함께 준다. 확률이 0과 100인 시험 설정이 서버에 있어야 한다.
