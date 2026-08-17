# Player2NPC — PlayerEngine 프레임워크 데모

- **저장소**: https://github.com/Goodbird-git/Player2NPC
- **스타**: 16 · **라이선스**: 미정 · **활성도**: 2025-08 생성, 2026-07 최근 갱신 · "Player2 AI Game Jam" 출품작
- **방식**: 경로 B — 모드 내 서버사이드 **엔티티** (기반 프레임워크: PlayerEngine)
- **관련 CurseForge 배포판**: [Player2 AI NPC](https://www.curseforge.com/minecraft/mc-mods/player2npc) — Fabric/Forge/NeoForge, MC 1.20.1·1.21.1 지원, 다운로드 213K+

## 한 줄 요약
"진짜 플레이어처럼 인벤토리를 갖고 블록을 부수고 놓을 수 있는" NPC를 만들기 위해, 커스텀 몹 엔티티에 플레이어의 핵심 인터페이스(인벤토리/상호작용/허기)를 그대로 붙여버리는 접근. AI 두뇌는 **Player2 데스크톱 앱**(별도 로컬 프로그램)이 담당하고, 모드는 "몸"만 제공.

## 두 부분으로 나뉜 시스템
1. **Player2 앱** — 로컬에서 백그라운드로 실행되는 데스크톱 앱. "AI 브레인" 역할, 자연어를 이해하고 고수준 명령(`get oak_log 10` 같은)으로 변환.
2. **모드(PlayerEngine 기반)** — 그 명령을 받아 실제 게임 액션으로 수행하는 "몸".

## 핵심 기술 구조
- `AutomatoneEntity`가 `LivingEntity`를 상속하면서 `IAutomatone`, `IInventoryProvider`, `IInteractionManagerProvider`, `IHungerManagerProvider` 네 개의 PlayerEngine 인터페이스를 구현 — 이것만으로 "일반 몹"이 "플레이어처럼 행동 가능한 개체"가 됨.
- **Cardinal Components**(Fabric 생태계의 컴포넌트 부착 라이브러리)로 인터랙션 컨트롤러, 선택 관리자, 내비게이션(`IBaritone`) 같은 기능을 엔티티에 "블록처럼" 붙임 — 상속이나 믹스인 없이 이미 만들어진 시스템을 재사용.
- **AI 제어 루프**: 플레이어 채팅 → Player2 앱(LLM)이 자연어를 해석해 명령 생성(`get oak_log 10`) → `AltoClefController`(원래 AltoClef라는 유명 자동 채굴 봇 프로젝트의 태스크 시스템에서 따온 것으로 보임)가 명령을 받아 `MineAndCollectTask` 같은 구체적 태스크를 생성/실행 → 엔티티가 Automatone(=Baritone 포크) 경로탐색으로 실제 행동.
- 내비게이션은 **Baritone**(가장 유명한 마인크래프트 자동 이동/채굴 클라이언트 모드) 계열인 **Automatone**을 기반으로 함 — 바닥부터 pathfinding을 새로 짜지 않고 검증된 라이브러리를 재사용.

## 우리 프로젝트에 대한 시사점
- **"몸(엔티티+실행)과 두뇌(LLM 해석)를 분리"하는 구조가 명확한 참고 사례** — 우리도 `AiPlannerService`(두뇌, Claude 호출)와 `DecoratorBotEntity`+`BuildExecutor`(몸, 실제 게임 로직 실행)를 분리하는 설계를 이미 하고 있었는데, 이 프로젝트가 같은 분리를 실제로 구현해 보여줌.
- **"엔티티를 플레이어처럼 만드는" 인터페이스 조합(인벤토리/상호작용/허기)은 우리 범위엔 과함** — 우리 봇은 전투/생존이 아니라 "장식/건축"만 하면 되므로 `IHungerManagerProvider` 같은 건 불필요. 다만 `IInteractionManagerProvider`(블록 破/설치 능력)는 우리도 필요한 부분이라 이 인터페이스의 존재 자체가 "NeoForge/Fabric에서 몹이 블록을 놓으려면 이런 능력을 프레임워크 레벨에서 부여해야 한다"는 걸 알려주는 좋은 단서.
- **내비게이션을 직접 구현하지 않고 Baritone/Automatone 같은 기존 라이브러리를 재사용하는 선택지**가 있음을 확인 — 우리 계획의 `TravelToSiteGoal`을 바닐라 `PathNavigation`으로 자체 구현할지, Baritone 계열을 의존성으로 끌어올지 검토해볼 가치가 있음(단, Baritone은 원래 "클라이언트 모드"라 서버사이드 NPC에 그대로 쓰려면 포크/어댑터가 필요 — Automatone이 바로 그 포크).
- **Player2 앱이라는 외부 상용/독자 서비스에 의존** — 우리는 이 앱 대신 직접 Claude API를 호출하는 것으로 대체하면 됨(설계상 어렵지 않은 치환).
- CurseForge 배포판은 Fabric/Forge/NeoForge 세 로더를 다 지원한다고 나오지만, **실제 파일 트리를 확인한 결과 이 GitHub 저장소는 순수 Fabric 전용**임이 확인됨(`src/main/resources/fabric.mod.json` 존재, Cardinal Components(`dev.onyxstudios.cca.*`) 의존). CurseForge의 "멀티 로더 지원"은 Player2 AI NPC 제품군 전체(로더별 별도 빌드)를 가리키는 것으로 보이고, 이 GitHub 저장소는 그중 Fabric 빌드의 소스로 추정됨. NeoForge로 옮기려면 Cardinal Components 대신 NeoForge의 Capability API/Attachment 시스템으로, Baritone/Automatone 의존성도 NeoForge 포트가 있는지 별도 확인 필요.

## 코드 상세 조사 (실제 소스 열람 결과, master 브랜치)

### 저장소 구조가 생각보다 훨씬 작음
전체 소스가 Java 파일 13개뿐(클라이언트 GUI/렌더링 포함) — `AutomatoneEntity`, `Player2NPCComponents`, `CompanionManager`, 그리고 스폰/디스폰 네트워크 패킷 3개, 클라이언트 렌더러/GUI 파일들. **PlayerEngine/Automatone/Baritone/AltoClef의 실제 AI·경로탐색·태스크 로직은 전부 `libs/PlayerEngine-1.0.45.jar`라는 미리 빌드된 라이브러리 안에 있고 이 저장소엔 소스가 없음.** 즉 이 저장소가 보여주는 건 "PlayerEngine이라는 기존 프레임워크를 얇게 감싸는 통합 코드"이지, AI 봇 알고리즘 자체의 구현은 아님 — 알고리즘을 배우려면 `PlayerEngine`/`Automatone`/`AltoClef` 원 저장소를 따로 봐야 함(이 문서에선 아직 조사 안 함).

### `AutomatoneEntity` — 바닐라 AI 시스템을 아예 안 씀
가장 중요한 발견: 이 엔티티는 `PathfinderMob`이 아니라 **`LivingEntity`를 직접 상속**하고, `GoalSelector`/`Goal`이나 `Brain`/`Activity` 같은 바닐라 AI 프레임워크를 **전혀 쓰지 않음**. 대신 `tick()`에서 매 틱마다 `controller.serverTick()`(PlayerEngine의 `AltoClefController`) 하나만 호출해서 이동/행동 결정을 완전히 외부 라이브러리에 위임함. 우리 원래 계획(withdraw됨)은 `PathfinderMob` + `GoalSelector`를 전제로 했는데, 이 프로젝트는 "바닐라 AI 시스템을 버리고 외부 pathfinding/태스크 라이브러리에 얹는" 정반대 접근이 가능함을 보여줌 — 각각 트레이드오프:
  - 바닐라 `Goal` 시스템: 별도 의존성 없음, Mojang 매핑 변화에만 대응하면 됨, 다만 우리가 상태 기계·이동·건축을 전부 직접 구현해야 함.
  - PlayerEngine류 위임: 이동/채굴/인벤토리 등이 이미 구현돼 있어 빠르지만, 거대한 서드파티 프레임워크(+Baritone+Cardinal Components) 의존성이 생기고 그 라이브러리의 버그/버전 호환성에 발목 잡힘.
- NBT 저장 패턴은 단순하고 그대로 참고할 만함: `character`(성격 데이터)와 인벤토리를 `readCustomDataFromNbt`/`writeCustomDataToNbt`에서 직접 읽고 씀 — 우리도 봇의 소유자 UUID·상태·현재 작업을 같은 방식으로 엔티티 NBT에 저장하면 됨(AgentCraft처럼 별도 DB 없이).
- 흥미로운 버그처럼 보이는 코드: `init()`의 컨트롤러 생성 조건이 `if (!getWorld().isClient && character != null)`인데 주석은 "ONLY ON CLIENT SIDE!"라고 반대로 적혀 있음 — 주석-코드 불일치. 실제 로직(서버에서만 컨트롤러 생성)이 맞는 동작으로 보이나, **초기 알파~게임잼 코드 특유의 문서화 부실**을 보여주는 사례이니 이 저장소를 참고할 때 주석보다 실제 코드를 항상 우선 신뢰할 것.

### `CompanionManager` — "소유자별 봇 목록" 관리를 플레이어에 붙이는 패턴
`ServerPlayerEntity`에 Cardinal Components로 붙는 컴포넌트(`Component`+`ServerTickingComponent`)로 구현되어 있고, `Map<String characterName, UUID entityId>`로 "이 플레이어가 어떤 봇들을 소유하고 있는지"를 추적. 봇 소환은 `CompletableFuture.supplyAsync(...).handleAsync(..., server)`로 외부 API(Player2 앱)를 비동기 호출한 뒤 **반드시 서버 스레드로 되돌아와서(`handleAsync`의 두 번째 인자로 `server`라는 Executor를 넘김)** 실제 엔티티 스폰(`world.spawnEntity`)을 수행함 — 우리 계획서에 있던 "AI 콜백은 항상 `server.execute()`를 거쳐야 한다"는 원칙과 **정확히 동일한 패턴**이 실전에서 검증됨. 컴패니언 목록도 플레이어 NBT에 `readFromNbt`/`writeToNbt`로 영속화됨.
- 다만 NeoForge에는 Cardinal Components가 없으므로 이 "플레이어에 컴포넌트를 붙이는" 패턴은 NeoForge의 `AttachmentType`(1.20.5+) 또는 별도의 서버사이드 `Map<UUID, List<UUID>>` 레지스트리로 대체해야 함.
