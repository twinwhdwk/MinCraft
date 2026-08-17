# AgentCraft — AI-powered NPC agents for Minecraft, driven by Claude

- **저장소**: https://github.com/wrxck/AgentCraft
- **스타**: 4 · **라이선스**: TBD(미정) · **활성도**: 초기 단계(2026-02 생성, 2026-07 최근 갱신) · README 상단에 "Experimental — early alpha"라고 명시
- **방식**: 경로 B — Spigot(Bukkit) **플러그인**, Claude API 또는 Claude CLI로 구동

## 한 줄 요약
Java Spigot 플러그인으로 서버에 여러 AI NPC를 스폰하고, 각 NPC가 Claude를 백엔드로 자율적으로 이동/채굴/농사/건축/대화하는 프로젝트. **우리가 원하는 것("플레이어를 따라다니다 임무를 받아 수행하고 돌아오는 Claude 기반 NPC")과 목표가 가장 가까움.** 다만 별 4개짜리 알파 단계 개인 프로젝트라 성숙도는 낮음.

## 아키텍처 (README 표 그대로 정리)
| 컴포넌트 | 역할 |
|---|---|
| `BehaviorController` | 틱 기반(1틱 간격) 상태 기계로 에이전트 행동 전체를 구동 |
| `NavigationController` | 커스텀 A* 경로탐색 — 틱당 200회 반복 예산, 4방향 이동, 계단 오르내림 지원 |
| `ActionQueue` | 이동/채굴/설치 등 행동을 순차 실행하는 큐 |
| `ConversationManager` | 디바운스(debounce)된 채팅 처리 + 근접 감지 |
| `MemoryManager` | Qdrant 벡터 DB로 유사도 검색하는 장기 기억 |
| `AutonomousController` | 유휴 상태일 때 주기적으로 자율 사고 사이클 실행 |
| `ToolRegistry` | Claude가 호출 가능한 **35개 tool** 등록(break/place/craft/smelt/farm/breed/eat/sleep/store/build 등) |
| `PersistenceManager` | PostgreSQL 기반 에이전트 상태 저장/복원(서버 재시작 후에도 유지) |
| `ExpeditionController` | 채굴/채집/탐험 등 장기 임무(터널 마이닝, 분기 마이닝, 동굴 탐험 전략 포함) |

## 인프라 요구사항 (Docker Compose 기반)
- Spigot 1.21.1 서버 + Java 21
- ProtocolLib 5.4.0+ (패킷 기반 NPC 구현 — NMS 직접 접근 없이 "진짜 플레이어처럼" 보이는 NPC를 만드는 방식, 스킨/장비/애니메이션 포함)
- PostgreSQL(영속성), Qdrant(벡터 기억), sentence-transformers 임베딩 서비스
- Claude CLI 또는 Anthropic API 키

## 설정 파일(config.yml)에서 우리가 그대로 참고할 수치들
| 키 | 기본값 | 의미 |
|---|---|---|
| `chat-model` | `haiku` | 대화용 모델 (haiku/sonnet 선택) |
| `max-turns` | `25` | 작업당 최대 에이전틱 턴 수 |
| `action-delay-ticks` | `4` | 행동 간 간격(20틱=1초 → 0.2초마다 한 행동) |
| `chat-radius` | `15` | 블록 반경 안에서만 NPC에게 말 걸기 가능 |
| `chat-debounce-seconds` | `2` | 연속 메시지를 묶어서 응답하기 전 대기 시간 |
| `rate-limit-tokens` / `rate-limit-refill-seconds` | `5` / `60` | 플레이어별 토큰 버킷 rate limiter — 60초마다 5개 토큰 충전 |
| `autonomous.interval-seconds` | `60` | 유휴 시 자율 사고 사이클 간격 |
| `chunk-forcing.radius` | `1` | 플레이어가 없어도 NPC 주변 청크를 강제 로드 |

## 명령어 체계
`/agent spawn <profile> [count]`, `/agent task <name> <task>`, `/agent expedition ...`, `/agent recall <name>`(즉시 플레이어에게 소환) 등 — "임무를 주고, 상태를 확인하고, 불러오는" 명령 체계가 우리가 원하는 UX와 거의 동일.

## 에이전트 프로필(성격) 시스템
8종(Builder/Explorer/Farmer/Guard/Hermit/Merchant/Miner/Trickster), 각각 고유 이름/스킨/전문분야/두려움/욕망/기질/특이습관을 가짐 — 우리가 "마을 꾸미기 봇"에 캐릭터성을 부여하고 싶다면 그대로 참고할 구조.

## 코드 상세 조사 (실제 소스 열람 결과)

실제 저장소(`develop` 브랜치, 100개+ 파일)를 열어서 확인한 구체적인 구현 내용. README 요약과 다르거나 더 구체적인 부분 위주로 정리.

### `BehaviorController` — 생각보다 훨씬 큰 "유휴 행동" 시스템
README의 상태 기계 설명은 단순화된 것이고, 실제로는 **유휴 상태에서도 상당히 정교한 행동**을 함: 주변 적대 몹 감지 시 15% 확률로 도망(`FLEEING`), 심지어 3% 확률로 아무 이유 없이 플레이어에게서도 도망(장난 요소), 근처 꽃/농작물을 스스로 채집(`GATHERING`, 10단계 파괴 애니메이션 재현), 모은 아이템을 플레이어에게 무작위로 나눠줌(`GIVING`), 홈 포지션에서 벗어나면 복귀. 상태는 `AgentState`(IDLE/THINKING/WORKING/PAUSED/ON_EXPEDITION)라는 **큰 상태**와 `IdleBehavior`(STANDING/WANDERING/GATHERING/GIVING/FOLLOWING/FLEEING/ON_EXPEDITION)라는 **IDLE 내부의 하위 상태** 두 계층으로 나뉨 — 우리가 계획한 단일 계층 `BotState`보다 한 단계 더 세분화된 구조. "따라다니기"(`startFollowing`)는 `IdleBehavior.FOLLOWING`으로 구현되어 있고, 3블록 이하 근거리는 직접 벡터 이동(사인파 wobble로 자연스러운 흔들림 추가), 3블록 초과는 `NavigationController`(A*)에 위임 — 짧은 거리/긴 거리 이동을 다른 알고리즘으로 처리하는 최적화가 실전에서 쓰이고 있음.

### `executeAction(String)` — 텍스트 명령 파서가 실제로 존재
AI 응답에서 `"> command"` 형식으로 나온 문자열을 파싱해 `goto`, `follow <player>`, `home`, `mine <material>`, `place <material> x y z`, `attack <name>`, `gather <material> [count]`, `expedition <material> [count]`, `drop [material]` 등을 실행하는 별도의 **경량 텍스트 명령 시스템**이 있음. 좌표는 정수 파싱, 실패 시 조용히 무시(예외 없이 null 리턴). 이건 아래 `ToolRegistry`(강력한 네이티브 tool-use 시스템)와는 **별개의, 더 단순한 두 번째 액션 디스패치 경로**로 보임 — 아마 프로젝트가 커지면서 처음에는 텍스트 명령으로 시작했다가 나중에 `ToolRegistry`를 얹은 것으로 추정됨. **우리에게 주는 교훈: 액션 디스패치 경로를 하나로 통일해서 시작할 것** — 두 경로가 공존하면 어떤 명령이 어떤 경로로 가는지 추적하기 어려워짐(이 프로젝트에서 실제로 그런 흔적이 보임).

### `AnthropicProvider` — 실제로 네이티브 tool-use를 SDK 없이 구현
- **SDK를 쓰지 않고 `java.net.http.HttpClient` + Gson으로 SSE 스트리밍을 직접 파싱함.** 이는 우리 계획서(withdraw된 계획)의 "SDK shading이 불안하면 raw HttpClient+Gson로 폴백"이라는 전략이 실전에서 통하는 접근임을 검증해줌 — 오히려 이 프로젝트는 처음부터 SDK 없이 raw HTTP로 갔음.
- 실제 사용 모델 ID: `claude-haiku-4-5-20251001`(haiku), `claude-sonnet-4-5-20250929`(sonnet), `claude-opus-4-6`(opus) — 날짜 스냅샷이 붙는 명명 규칙 확인.
- **tool_choice를 강제하지 않음.** 매 턴마다 Claude가 텍스트만 응답할 수도, `tool_use` 블록 하나를 포함할 수도 있음(둘 다 가능, 강제 안 함). 우리가 "매번 반드시 구조화된 계획을 강제로 받는다"고 세웠던 원래 계획과 다른 선택 — 대화형 NPC는 "그냥 대답만 하는 턴"이 훨씬 잦으므로 매번 강제하면 부자연스러운 반면, 우리처럼 "임무 배정 시 1회" 같은 명확한 트리거가 있는 설계라면 그 순간만큼은 강제하는 게 여전히 타당해 보임.
- **한 턴에 tool_use 블록 하나만 처리**(배열이 아니라 단일 `toolUseId`/`toolUseName` 변수) — Claude의 최신 API가 지원하는 병렬 tool 호출(한 응답에 여러 tool_use)은 활용하지 않음. 단순화를 위한 의도적 제약으로 보임.
- 도구 파라미터 스키마가 **엄격한 JSON Schema가 아니라 `"integer: end Z"` 같은 콜론 구분 문자열을 파싱해서 타입 추론**하는 방식(`AnthropicProvider.buildToolsArray`) — 우리가 원래 계획한 `additionalProperties:false` 수준의 엄격한 strict schema보다 훨씬 느슨함. 빨리 만들기엔 편하지만 모델이 스키마를 어겨도 걸러내기 어려움 — 우리는 이보다 엄격하게 가는 게 안전.
- 대화 히스토리는 세션 ID별로 메모리에 저장(재시작 시 소실 추정), 50개 메시지 초과 시 앞에서부터 삭제(FIFO 프루닝) — prompt caching은 쓰지 않음(우리 계획의 `cache_control: ephemeral` 아이디어가 이 프로젝트엔 없음 — 우리가 더 최적화된 부분).
- 레이트 리미터는 플레이어 UUID별 토큰 버킷을 `synchronized` 메서드로 스레드 안전하게 구현 — 우리 계획의 쿨다운 로직에 그대로 이식 가능한 간단하고 검증된 패턴.

### `BuildStructureTool` — "인벤토리 소모형" 건축이라는 설계 선택
`line`/`wall`/`floor` 세 가지 모양만 지원, 호출당 최대 64블록, NPC로부터 최대 32블록 거리 제한, **그리고 결정적으로 NPC의 인벤토리에 해당 블록이 실제로 있어야 건축 가능**(없으면 실패 메시지 반환). 즉 이 프로젝트는 "마법처럼 블록을 만들어내는" 게 아니라 "채집한 자원으로 짓는" 서바이벌적 일관성을 택함. **우리 계획은 이 부분을 아직 안 정했음** — 장식/건축용 블록을 무한정 소환하게 할지(단순하고 우리 목표인 "꾸미기"에 더 어울림), 아니면 봇이 먼저 자원을 모아와야 하게 할지(더 게임적 일관성, 하지만 GatherAction 같은 서브시스템이 추가로 필요) 결정이 필요.

## 우리 프로젝트에 대한 시사점
- **목표가 가장 근접한 프로젝트지만, 플러그인(Spigot/Paper) 방식이지 모드(Forge/NeoForge/Fabric)가 아님** — 서버 사이드 API만 쓰고 클라이언트 렌더링/모델링은 건드리지 않음(패킷으로 "가짜 플레이어"를 보여주는 방식). 우리가 커스텀 모델/텍스처를 가진 진짜 몹 엔티티를 원한다면 이 접근은 그대로 쓸 수 없고, PathfinderMob 같은 모드 엔티티 접근이 필요.
- **상태 기계 + 행동 큐 + 강제 tool 목록 + rate limiter**라는 조합은 로더에 무관하게 그대로 이식 가능한 설계 원칙. 특히 수치 기본값(`action-delay-ticks=4`, `rate-limit-tokens=5/60s`)은 실전 튜닝값으로서 참고 가치가 높음.
- **인프라가 무겁다**(Postgres + Qdrant + 임베딩 서비스 + Docker Compose) — "장기 기억"과 "영속성"까지 우리 프로젝트 범위에 넣을 경우 이만한 인프라가 필요해질 수 있음을 시사. 첫 버전에서는 이 정도 인프라 없이 상태를 엔티티 NBT에 직접 저장하는 더 가벼운 방식으로 시작하는 게 합리적.
- **라이선스가 TBD(미정)** — 코드를 직접 가져다 쓰긴 애매함, 패턴만 참고하고 직접 구현해야 함.
