# AIBot (zoyluoblue/mc_aiplayer) — ⭐ 지금까지 찾은 것 중 가장 정확히 일치하는 레퍼런스

- **저장소**: https://github.com/zoyluoblue/mc_aiplayer
- **스타**: 186 · **라이선스**: MIT · **활성도**: 2026-05 생성, 최근(2026-08-15)까지 활발히 갱신 — 지금까지 조사한 것 중 AgentCraft(4★)·Player2NPC(16★)보다 훨씬 성숙하고 관리가 잘 되는 프로젝트
- **방식**: 경로 B — Fabric 모드(MC 1.21.3, Fabric Loader 0.18.4+, Java 21), 실제 서버 스폰 플레이어(외부 클라이언트/Mineflayer 아님)

## 왜 지금까지 본 것 중 가장 정확히 일치하나
"채팅으로 건축물을 설명하면, 봇이 실제로 그 자리로 가서 진짜 플레이어처럼 블록을 하나씩 놓는 모습을 보여준다"는 우리가 방금 확정한 요구사항을 **정확히, 그것도 프로덕션 수준 품질로 구현**하고 있음. README 첫 줄부터 우리 설계 원칙과 동일한 문장을 내세움:

> **"The LLM chooses intent. Goals define completion. Deterministic tasks execute."**
> (LLM은 의도만 고른다. 목표가 완료 조건을 정의한다. 결정론적 태스크가 실행한다.)

모델은 63개 tool 레지스트리 중 하나를 선택할 뿐, 틱 단위 이동이나 월드를 직접 수정하는 것은 절대 허용되지 않고, 34개의 결정론적 Task 상태 기계가 실행을 전담함. ~32,000줄, 197개 메인 Java 클래스 — 우리가 조사한 다른 모드들(수백~수천 줄)과 규모 자체가 다름.

## 아키텍처 (README의 mermaid 다이어그램)
```
플레이어(채팅/명령/패널) → Brain(OpenAI 호환 tool call)
→ Typed Goal + GoalPlanner → GoalExecutor + postcondition
→ 34개 결정론적 Task 상태 기계 → Actions + A* 내비게이션
→ 마인크래프트 서버 월드 → 가시적 인지(perception) → (다시 Brain으로)
```
안전/일시정지-재개/권한/생명주기 관리가 GoalExecutor와 Task 전체를 감싸고, 버전이 붙은 런타임 스냅샷이 상태를 영속화함.

## 코드 상세 조사 (실제 소스 열람 결과)

### `BuildAction.placeBlock()` — 진짜 플레이어처럼 블록을 놓음 (텔레포트 배치 아님)
가장 중요한 발견. `placeBlockAt()`은 목표 좌표 바로 아래/옆 블록에 대해 **실제 바닐라 상호작용**(`player.interactionManager.interactBlock(...)`)을 호출함 — 이는 진짜 플레이어가 우클릭으로 블록을 놓는 것과 완전히 동일한 경로. 그 전에 반드시:
1. `visibleSupportFaceHit()`로 봇의 시야(raycast)가 실제로 그 지지면(support face)에 닿는지 확인(모서리만 노출된 경우까지 고려해 9방향 오프셋 샘플링)
2. `canInteractWithBlockAt()`으로 상호작용 사거리 안에 있는지 확인
이 두 조건이 안 맞으면 실패를 반환하고, 상위 `BuildTask`가 봇을 그 블록 근처로 실제로 걸어가게 만듦(`moveWithinReach`). **즉 봇이 매 블록(또는 몇 블록)마다 실제로 이동해야 하므로, 우리가 원하는 "직접 작업하는 모습"이 아키텍처상 자연스럽게 나옴** — MinecraftGPT나 text-to-minecraft처럼 `setBlockState`/`/setblock`을 즉시 호출하는 것과는 근본적으로 다름.
`strict_survival` 프로필에서는 이 "진짜 상호작용" 경로만 허용되고, `operator` 프로필에서만 `directPlaceFallback()`(사거리/가시성 체크 후 `setBlockState` 직접 호출, 크리에이티브에 가까운 즉시 배치)이 허용됨 — **"진짜처럼 사거리 내에서 상호작용" vs "즉시 배치" 둘 다를 설정 가능한 프로필로 지원**하는 성숙한 설계. 우리가 고민하던 "실제 상호작용 기반 vs 즉시 배치" 선택을 이미 둘 다 구현해서 토글로 제공한 사례.

### `BlueprintSchema` — 우리가 찾던 "구조물 표현 방식"의 답에 가까움
```java
record BlueprintSchema(String name, int width, int height, int depth,
    List<BlockPlacement> placements, List<Op> ops)

record BlockPlacement(int dx, int dy, int dz, String blockId, String palette)
record Op(String type, int[] from, int[] to, String block, String palette)
```
Mindcraft의 3차원 배열 방식과 달리, **"개별 블록 나열(`placements`)"과 "구획 연산(`ops`)"을 섞어서 쓸 수 있음**. `Op`의 `type`은 `"layer"`(직육면체 평면 채우기), `"hollow_box"`(속이 빈 벽+바닥+천장) 등 — 큰 구조를 블록 하나하나 나열하지 않고 좌표 두 쌍(`from`/`to`)과 재질만으로 표현. 예를 들어 `smallHutOps()`:
```java
ops = [
  layer(0,0,0 → 4,0,4, palette=planks),      // 바닥
  hollow_box(0,1,0 → 4,3,4, palette=planks), // 속 빈 벽체
  layer(0,4,0 → 4,4,4, palette=planks)       // 지붕
]
placements = [air(2,1,0), air(2,2,0)]         // 문 구멍은 개별 오버라이드
```
**이 방식이 우리 계획(withdraw된 "절차적 템플릿 라이브러리")보다 실전에 더 가까움** — Claude가 매번 블록을 수백 개 나열할 필요 없이 몇 개의 `Op`만 응답하면 되므로 토큰 비용이 훨씬 낮고, 그러면서도 문/창문 같은 디테일은 `placements`로 정밀하게 얹을 수 있는 하이브리드. `parametricHouse(String spec)`는 `"custom:7x5x4:stone"` 같은 스펙 문자열을 파싱해 이 Op 조합을 자동 생성 — 폭/깊이 3~16, 높이 2~8로 클램프하는 실제 안전 범위 수치까지 확인됨.
**`palette`라는 개념도 주목할 부분**: 블록을 정확한 ID(`"minecraft:oak_planks"`) 대신 재질 계열(`"planks"`, `"stone_like"`, `"glass"` 등, `MaterialPalette`가 관리)로 지정할 수 있어, 봇이 인벤토리에 있는 아무 나무 종류나 써서 지을 수 있게 함 — Mindcraft의 `getTypeOfGeneric`(범용 재질을 인벤토리의 구체적 종류로 해석)과 같은 문제를 다른 방식으로 풂.

### `BuildTask` — 대지 고르기부터 완공까지의 전체 상태 기계
`site()`(자동으로 평평한 부지 탐색) → `planFlatten()`/`flatten()`(짓기 전에 땅을 고르는 단계, `clearFlattenBlock`/`fillFlattenBlock`로 파고 메움) → `build()`(본 건축 루프) 순서로 진행. `build()` 루프 안에서 각 블록마다: 재료가 인벤토리에 있는지(`materialSlot`, 팔레트 인식) 확인 → 없으면 스킵(`skipBuildTarget`) → 있으면 사거리 확보(`moveWithinReach`, `ensureObservableWorkPose`) → `BuildAction.placeBlock`. `progress()`가 0~1 진행률을, `placedBlocks()`/`skippedBlocks()`가 카운터를 노출해 UI/로그에서 "몇 % 지었는지" 보여줄 수 있음 — 우리가 계획한 "진행 상황을 보여주는" 요구사항에 정확히 맞는 기성 패턴.

### `StructureVerifier` — LLM에게 "성공했나?"를 절대 묻지 않는 결정론적 검증
```java
for (placement : blueprint.placements()) {
    실제 world.getBlockState(anchor + offset)를 읽어서
    기대 블록(또는 palette, 또는 air)과 정확히 일치하는지 비교
}
→ StructureReport(matched, mismatched, placed, skipped 개수)
```
[voyager.md](voyager.md)에서 확인한 "Voyager 제작자들이 LLM 기반 자기검증은 건축 작업에 못 믿는다고 판단해 아예 배제했다"는 경고에 대한 **실제 답**이 여기 있음 — AIBot은 아예 LLM에게 "성공했냐"고 묻지 않고, 계획된 각 좌표의 실제 블록 상태를 서버 코드가 직접 읽어서 일치 여부를 센다. 우리 프로젝트의 "성공 판정"도 이 패턴을 그대로 따라야 함.

### 안전/권한 설계 — 우리가 아직 고민 안 한 부분까지 앞서 있음
`strict_survival`(기본값, 숨은 블록 스캔·긴급 텔레포트·강제 줍기·수동 텔레포트 전부 비활성) vs `operator`(개별 capability를 각각 켤 수 있는 호환 프로필) 이원 체계. 소유자/오퍼레이터 인가 체크가 명령·패널·채팅 라우팅·tool·공유 job 전체를 관통. 재시작 시 체크포인트/큐/일시정지 상태/점유 중이던 job을 정확히 복원(두 개의 JVM으로 검증하는 재시작 테스트까지 있음). 우리 프로젝트가 "누구나 아무 봇에게나 무제한으로 건축을 시킬 수 있는" 상태로 가지 않으려면 이 소유자/권한 개념을 참고할 가치가 큼.

## 우리 프로젝트와의 차이 (그대로 가져올 수 없는 부분)
- **로더**: Fabric이지 NeoForge가 아님. 다만 Fabric API와 NeoForge API는 개념적으로 유사한 부분이 많아(엔티티, 이벤트, A* 내비게이션 등) 포팅 난이도는 Player2NPC(Cardinal Components+Baritone 의존)보다 훨씬 낮아 보임 — 이 프로젝트는 외부 프레임워크 의존이 거의 없이 순정 Fabric API 위에서 직접 구현된 것으로 보임(계속 조사 필요).
- **LLM provider**: 기본은 DeepSeek이고 "OpenAI 호환 tool-calling 엔드포인트"면 뭐든 가능하다고 명시 — Anthropic Claude는 OpenAI 호환 스키마가 아니므로 그대로 안 됨. 우리는 이 Brain 계층만 Claude 네이티브 tool-use(AgentCraft의 `AnthropicProvider.java` 참고)로 새로 짜야 함, 나머지(Goal/Task/BuildAction/StructureVerifier) 설계는 그대로 참고 가능.
- **범위가 훨씬 큼**: 채굴/제작/제련/농사/전투/낚시/거래/저장까지 다 포함하는 종합 서바이벌 에이전트임. 우리는 이 중 "건축(Build Goal/Task)" 한 조각만 필요 — 나머지 62개 tool 중 다수(공격, 낚시, 거래 등)는 우리 범위 밖.

## 결론
지금까지 조사한 8개 프로젝트 중 **AIBot이 우리 목표(채팅 지시 → 실제로 이동하며 블록을 하나씩 쌓는 봇 → 결정론적 완공 판정)와 아키텍처 수준에서 가장 정확히 일치**함. MIT 라이선스라 코드 재사용도 자유로움. 향후 구현 계획을 세울 때 `BuildAction`/`BlueprintSchema`/`BuildTask`/`StructureVerifier` 네 파일을 1차 참고 자료로 삼는 것을 권장. 다만 로더가 Fabric이라는 점과 LLM 계층을 Claude 전용으로 새로 짜야 한다는 점은 감안해야 함.
