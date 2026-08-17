# 조사 개요 — 채팅으로 설명하면 지어주는 마인크래프트 AI 건축 봇

## 목표 (2026-08-17 최종본)
플레이어가 채팅으로 건축물을 설명하면(예: "이 근처에 정원 딸린 오두막 지어줘", "성당 하나 지어줘") 일꾼 봇이 그 자리에 나타나 **실제로 현장으로 이동해 진짜 플레이어처럼 블록을 하나씩 쌓아 짓고**, 완공되면(서버 코드가 결정론적으로 판정) 신호를 보내는 마인크래프트 모드. 상시 동행/잡담/장기 기억 같은 "동반자 봇" 요소는 불필요 — 채팅 지시 → 이동 → 순차 건축 → 완공 판정, 이 네 단계만 있으면 됨. 대형/복잡 구조물(성당, 여러 층짜리 아파트)은 v1 범위 밖이지만 나중에 확장 가능한 형태로 설계.

## 전략: 처음부터 새로 만들지 않고 **AIBot을 포크해서 확장한다**
지금까지 8개 이상의 오픈소스 프로젝트를 조사한 끝에, [`AIBot`(zoyluoblue/mc_aiplayer)](11-aibot-mc-aiplayer.md)이 우리가 원하는 것(실제 서버 플레이어가 이동하며 사거리 내에서 블록을 놓고, 완공 여부를 결정론적으로 검증하는 Fabric 모드)을 이미 MIT 라이선스로, 프로덕션 수준 품질(186★, 32,000줄, JUnit+GameTest+재시작 테스트까지 갖춤)로 구현해뒀다는 걸 확인함. **"참고만 하고 새로 짠다"가 아니라 "포크해서 필요한 부분만 새로 얹는다"가 훨씬 합리적** — 자세한 근거와 통합 지점은 [`14-aibot-fork-plan.md`](14-aibot-fork-plan.md) 참고.

요약하면 새로 짜야 하는 건 딱 세 가지뿐:
1. **`AnthropicApiClient`** — `BrainCoordinator.java` 한 줄(`new DeepSeekApiClient(...)`)만 교체하면 되는, Claude 네이티브 tool-use 클라이언트 (AgentCraft의 `AnthropicProvider.java` 패턴 재사용)
2. **자유 설계 tool** — Claude가 이름 붙은 블루프린트가 아니라 `BlueprintSchema`(ops+placements) 자체를 직접 설계해서 제출하는 새 tool (AIBot엔 없던 기능)
3. **`repeat` 연산** — `BlueprintLoader.expandOp()`에 반복/배열 프리미티브 추가(대형/다층 구조물 확장용, v1 이후)

## 참고 자료 — 우선순위별 정리

### 1차 (포크 대상)
| 파일 | 내용 |
|---|---|
| [`11-aibot-mc-aiplayer.md`](11-aibot-mc-aiplayer.md) | AIBot 아키텍처 전체 조사 — `BuildAction`(실제 상호작용 배치), `BlueprintSchema`(구조물 표현), `BuildTask`(상태 기계), `StructureVerifier`(결정론적 검증), 안전 프로필 |
| [`14-aibot-fork-plan.md`](14-aibot-fork-plan.md) | 포크 시 그대로 쓸 것 vs 새로 짤 것 — Brain 연동 지점, 자유 설계 tool 추가 지점, `repeat` 확장 지점 |
| [`15-claude-api-connection.md`](15-claude-api-connection.md) | Claude API 연결 방법(인증/엔드포인트/tool-use JSON) + DeepSeek·Gemini도 가능한지 조사 — 결론: Claude 전용 아님, provider 갈아끼우기 가능 |
| [`13-large-structure-scale-limits.md`](13-large-structure-scale-limits.md) | 대형 구조물(성당·아파트) 가능성 조사 — AIBot의 4096블록 캡·박스 2종 한계, T2BM 학술 논문과의 대조 |

### 2차 (패턴 참고용 — AIBot에 없는 디테일을 보충할 때)
| 파일 | 프로젝트 | 참고할 부분 |
|---|---|---|
| [`agentcraft.md`](agentcraft.md) | AgentCraft (Spigot+Claude) | `AnthropicApiClient` 작성 시 `AnthropicProvider.java`(raw HTTP+SSE 네이티브 tool-use) 그대로 이식 대상. 성격 프로필·rate limiter 수치도 참고 가치 |
| [`voyager.md`](voyager.md) | Voyager (MineDojo, ⭐7,144) | 반복적 프롬프팅(실패 피드백), 건축 실패 롤백 개념 — `repeat` 단계에서 참고 |
| [`mindcraft.md`](mindcraft.md) | Mindcraft (⭐5,648) | 자연어 지시 파싱 프롬프트, 멀티 에이전트 협업(MineCollab) — 여러 봇 확장 시 참고 |
| [`player2npc.md`](player2npc.md) | Player2NPC | 엔티티 NBT 영속화 패턴, 비동기→서버스레드 복귀 패턴(AIBot에도 이미 있지만 교차검증용) |
| [`mineflayer-gpt.md`](mineflayer-gpt.md), [`mcllm.md`](mcllm.md), [`nations-villagers-ai-reborn.md`](nations-villagers-ai-reborn.md) | 소규모 프로젝트 | 낮은 우선순위, 특정 디테일 필요시만 참조 |
| [`12-other-build-tools.md`](12-other-build-tools.md) | MinecraftGPT 등 "즉시 생성형" 도구 | 대조군 — 왜 즉시배치 대신 AIBot 방식을 택했는지의 근거 |
| [`claudecraft.md`](claudecraft.md) | Claudecraft | **참고 주의**(암호화폐/도박 요소), 아키텍처 다이어그램만 |

## 이번 조사로 해결된 결정 사항
- **로더**: NeoForge가 아니라 **Fabric** — AIBot(1차 포크 대상)과 Player2NPC(2차 참고)가 둘 다 Fabric이라 사실상 결정됨
- **엔티티 AI 방식**: AIBot은 바닐라 `GoalSelector`도, Player2NPC처럼 외부 프레임워크 전면 위임도 아닌 **자체 A* + 결정론적 Task 상태 기계**를 순정 Fabric API 위에 직접 구현 — 이 방식을 그대로 상속
- **액션 실행 경로**: AIBot은 "63개 tool 중 하나를 선택 → 34개 결정론적 Task가 실행"이라는 단일 경로만 씀(AgentCraft처럼 텍스트 파서+tool-use 두 경로가 공존하는 문제 없음) — 그대로 따름
- **구조물 표현**: AIBot의 `BlueprintSchema`(개별 placements + `layer`/`hollow_box` Op + `palette` 재질 추상화) 채택
- **완공 판정**: AIBot의 `StructureVerifier`(좌표별 실제 블록 상태 비교, LLM에게 안 물어봄) 채택
- **블록 배치 방식**: AIBot의 `strict_survival`(진짜 상호작용, 사거리/시야 체크) 프로필을 기본으로 — "직접 작업하는 모습"이 여기서 나옴
- **인벤토리 소모 여부**: AIBot은 기본이 소모형이고 `operator` 프로필에서 무제한 폴백 지원 — 우리도 이 토글 구조를 그대로 채택 가능

## 이번 조사로 추가 해결된 것 ([15-claude-api-connection.md](15-claude-api-connection.md))
- Claude 전용이 아님이 확인됨 — `LlmApiClient` 인터페이스로 분리하면 DeepSeek(이미 AIBot에 구현돼 그대로 동작)·Gemini(별도 wire format이라 새 클라이언트 필요)도 나중에 추가 가능. **v1은 Claude(`AnthropicApiClient`)만 구현하고 DeepSeek는 그대로 병행 가능하게 남겨둠** — Gemini 등 추가 provider는 필요해질 때로 미룸.

## 아직 열려 있는 결정 사항
1. **`AnthropicApiClient`를 `DeepSeekApiClient`와 나란히 둘지 완전 대체할지**: 위 조사로 "나란히 둔다"가 유력해짐(설정으로 선택) — 최종 확정만 남음
2. **자유 설계 tool의 정확한 스키마**: Claude가 제출하는 JSON이 `BlueprintSchema`를 얼마나 그대로 노출할지(placements+ops+palette 전부) vs 더 단순화한 서브셋으로 시작할지
3. **`repeat` 연산의 문법**: 축/횟수/간격을 어떻게 표현할지(`{"type":"repeat","axis":"y","count":8,"step":4,"op":{...}}` 형태 등 — 아직 구체 설계 안 함), v1에 포함할지 이후 확장으로 미룰지
4. **`MAX_EXPANDED_BLOCKS` 캡 조정**: 4096을 얼마로 올릴지, 성능(틱당 배치 페이싱과 겹쳐 너무 오래 걸리지 않는지) 고려 필요
5. **실제 포크 방식**: GitHub fork 후 우리 저장소로 옮길지, 코드를 읽고 필요한 파일만 새 프로젝트에 복사해올지(라이선스 고지 유지하며) — MIT라 둘 다 가능
