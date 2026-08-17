# AIBot 포크 전략 — 그대로 쓸 것 vs 새로 짤 것

[11-aibot-mc-aiplayer.md](11-aibot-mc-aiplayer.md)에서 AIBot(zoyluoblue/mc_aiplayer, MIT, Fabric)이 우리 목표와 아키텍처 수준에서 가장 가깝다는 걸 확인한 뒤, "그럼 그냥 포크해서 확장하면 되지 않나?"를 검증하기 위해 LLM 연동 지점(`brain` 패키지)과 건축 목표(`goal.Goal.Build`) 코드를 직접 열어본 결과.

## 결론: 새로 짜야 하는 건 딱 세 조각뿐
32,000줄, 197개 클래스짜리 프로젝트 전체를 다시 만들 필요 없이, 아래 세 가지만 추가/교체하면 됨.

---

## 1. `AnthropicApiClient` — Brain을 Claude로 교체

**연동 지점이 놀랍도록 좁음, 그리고 이제 정확한 계약까지 확인됨.** `AsyncDecisionExecutor.java`(46줄, 전체 확인)를 열어보면:
```java
public final class AsyncDecisionExecutor {
    private final DeepSeekApiClient apiClient;
    private final ExecutorService executor = Executors.newFixedThreadPool(4);
    ...
    public void submit(AIPlayerEntity bot, DecisionLease lease,
                       List<ChatMessage> historySnapshot, List<ToolDefinition> tools,
                       BiConsumer<DecisionLease, ChatResponse> onResponse,
                       BiConsumer<DecisionLease, Throwable> onError) {
        ...
        executor.submit(() -> {
            ChatResponse response = apiClient.chat(historySnapshot, tools); // 블로킹 HTTP 호출
            server.execute(() -> onResponse.accept(lease, response));       // 반드시 서버 스레드로 복귀
            ...
        });
    }
}
```
**우리 계획서(withdraw된 구버전)에 있던 "AI 콜백은 반드시 `server.execute()`로 메인 스레드에 되돌려야 한다"는 원칙이 정확히 이 코드에 그대로 구현돼 있음** — 자체 4스레드 풀에서 블로킹 HTTP 호출을 하고, 응답이 오면 `server.execute()`로 감싸서 콜백을 실행. 새로 만들 필요 없이 그대로 재사용.

**`DeepSeekApiClient`가 구현해야 할 정확한 계약도 확인됨**: `ChatResponse chat(List<ChatMessage> history, List<ToolDefinition> tools) throws Exception`. `DeepSeekApiClient`는 `final class`라 상속은 안 되지만, `AsyncDecisionExecutor`의 `apiClient` 필드 타입을 이 메서드 하나짜리 인터페이스로 뽑아내면(`LlmApiClient` 같은 이름) `DeepSeekApiClient`와 새 `AnthropicApiClient` 둘 다 구현체로 나란히 둘 수 있음 — 변경 지점이 정확히 3곳으로 좁혀짐: (1) 새 인터페이스 정의, (2) `DeepSeekApiClient`에 `implements` 한 줄 추가, (3) `AsyncDecisionExecutor`의 필드 타입과 `BrainCoordinator.java:50`(`new AsyncDecisionExecutor(new DeepSeekApiClient(...))`)의 생성 분기.

**`ToolDefinition.parametersSchema` 포맷도 확인됨 — Anthropic과 변환 없이 호환**: `ToolRegistry.java`(1264줄, 전체 확인)의 헬퍼들을 보면
```java
private static JsonObject stringSchema(String d) { type: "string", description: d }
private static JsonObject integerSchema(String d, int min, int max) { type: "integer", description, minimum, maximum }
private static ObjectSchemaBuilder objectSchema() { type: "object", properties: {...}, required: [...] }
```
이건 **표준 JSON Schema 그대로**임 — Anthropic Messages API의 `tools[].input_schema`가 요구하는 형식과 완전히 같은 구조라, `AnthropicApiClient`에서 `ToolDefinition.parametersSchema()`를 별도 변환 없이 그대로 `input_schema`에 꽂아 넣으면 됨. 실제 tool 등록 예시(`build_house` tool, 아래 2번 섹션 참고)도 이 헬퍼로 만들어져 있어 실전 검증됨.

**해야 할 일:**
- `AnthropicApiClient.java`를 새로 작성 — [agentcraft.md](agentcraft.md)의 `AnthropicProvider.java`(SDK 없이 `java.net.http.HttpClient` + SSE로 네이티브 tool-use 구현) 패턴을 그대로 이식, `chat(List<ChatMessage>, List<ToolDefinition>) -> ChatResponse` 계약만 맞추면 됨
- `ChatResponse(content, toolCalls, finishReason, promptTokens, completionTokens, promptCacheHitTokens)` — Anthropic 응답의 `stop_reason: "tool_use"`→`finishReason: "tool_calls"`, `"end_turn"`→`"stop"`으로 매핑, `usage.cache_read_input_tokens`를 `promptCacheHitTokens`에 매핑(AIBot이 이미 prompt caching 히트율을 추적하는 필드를 갖고 있음 — 우리 prompt caching 계획과 자연스럽게 맞물림)
- `LlmApiClient` 인터페이스 추출 + `AsyncDecisionExecutor`/`BrainCoordinator` 배선 변경
- **설정**: `AIBotConfig.java`(411줄, 전체 확인)의 `DeepSeek` record(`apiKey, baseUrl, model, maxTokens, temperature, timeout, retries, ...`)와 `withDeepSeek()`/`withApiKey()` wither 패턴을 그대로 본떠 `Anthropic` record + `withAnthropic()` 추가. 환경변수 폴백 패턴(`envKey`로 `deepseek().apiKey()` 채우는 로직, 91번째 줄)도 `ANTHROPIC_API_KEY`용으로 그대로 재사용 가능

---

## 2. 자유 설계 tool — "말하면 뭐든 짓는다"의 핵심, AIBot에 없는 유일한 기능

**`goal/Goal.java`를 열어보면:**
```java
sealed interface Goal permits ..., Goal.Build {
    /** 盖房目标:按蓝图建造("盖房子"一句话全链:自动备料→建造),蓝图名如 small_hut/hut_5x5。 */
    record Build(String blueprint) implements Goal { }
}
```
`Goal.Build`는 **이름 붙은 블루프린트 문자열**만 받음 — `"small_hut"`, `"hut_5x5"`, 또는 `"custom:7x5x4:stone"`(파라메트릭 스펙) 중 하나. **즉 Claude가 "성당"처럼 카탈로그에 없는 걸 자유롭게 설계해서 제출하는 경로는 AIBot에 아예 없음** — 이게 우리가 실제로 새로 만들어야 하는 거의 유일한 핵심 조각.

**기존 `build_house` tool의 실제 등록 코드를 확인함 — 이게 그대로 우리 확장의 템플릿이 됨:**
```java
register("build_house", "Build a house/shelter. ... Either pass blueprint (small_hut default, hut_5x5), "
    + "OR pass width/depth/height/material for a custom house ...", objectSchema()
        .property("blueprint", stringSchema("preset blueprint name..."))
        .property("width", integerSchema("...", 3, 16))
        .property("depth", integerSchema("...", 3, 16))
        .property("height", integerSchema("...", 2, 8))
        .property("material", stringSchema("wall material palette..."))
        .build(), (bot, args) -> {
    boolean custom = args != null && (args.has("width") || ...);
    String bp = custom ? "custom:" + w + "x" + d + "x" + h + ":" + material
                        : optionalString(args, "blueprint", "small_hut");
    boolean started = GoalExecutor.INSTANCE.submit(bot, new Goal.Build(bp));
    return started ? ok("goal_assigned: build " + bp) : fail("goal_plan_failed");
});
```
그리고 `GoalPlanner.java`의 `ensureBuild()`를 확인해보면 실제로 하는 일은 **`BlueprintLoader.load(g.blueprint())`를 호출해 이름을 스키마로 바꾸는 것뿐** — 그 이후(재료 확보 계획, `BuildTask` 시작 등)는 스키마가 어디서 왔는지 전혀 신경 쓰지 않음.

**→ 결론: 새 Goal 변형도, `GoalPlanner`/`GoalExecutor`/`BuildTask` 변경도 필요 없음.** 가장 적은 변경으로 끝나는 경로가 확정됨:
1. 새 `ToolDefinition`(예: `design_and_build_structure`) 추가 — 파라미터 스키마는 `BlueprintSchema`의 `placements`/`ops`(각 Op의 `type`/`from`/`to`/`block`/`palette`) 구조를 노출
2. Handler가 Claude의 JSON을 `BlueprintSchema`로 파싱 → 검증(`BlueprintLoader.expand(schema)`로 4096 캡 등 기존 안전장치 통과 확인)
3. 검증된 스키마를 `blueprintDir()/{생성된이름}.json`에 파일로 씀(`ensureDefaultBlueprintsWritten()`이 이미 같은 방식으로 `hut_5x5.json`을 씀 — 완전히 같은 패턴 재사용, 부수 효과로 AI가 설계한 구조물이 디스크에 남아 디버깅/재사용에도 좋음)
4. `build_house`와 **정확히 같은 한 줄**로 마무리: `GoalExecutor.INSTANCE.submit(bot, new Goal.Build(생성된이름))`

**이 부분만 새로 짜면 되고, `BuildAction`(실제 배치)·`BuildTask`(상태 기계·부지 선정·평탄화)·`StructureVerifier`(완공 판정)·`GoalPlanner`(재료 확보 계획)는 단 한 줄도 안 건드리고 그대로 재사용됨.**

---

## 3. `repeat` 연산 — 대형/다층 구조물용, v1 이후 확장

[13-large-structure-scale-limits.md](13-large-structure-scale-limits.md)에서 확인한 대로, `BlueprintLoader.expandOp()`의 `includes()` switch문:
```java
return switch (type) {
    case "box", "fill", "layer" -> true;
    case "hollow_box" -> x==minX || x==maxX || y==minY || y==maxY || z==minZ || z==maxZ;
    default -> throw new IOException("unknown_blueprint_op: " + type);
};
```
이 switch에 새 case를 추가하는 게 아니라(이 함수는 "한 Op를 좌표 집합으로 펼치는" 단일 Op 처리기라 반복은 다른 층위 문제), **`BlueprintSchema.Op` 자체에 반복을 표현하는 새 필드나 새 Op 타입**(예: `{"type":"repeat_stack","unit":{...ops...},"axis":"y","count":8,"step":4}`)을 추가하고, `BlueprintLoader.expand()`(개별 Op들을 순회하며 `placements` 맵에 합치는 상위 함수)에서 `repeat_stack` 타입을 만나면 `unit`을 count번 offset을 누적하며 재귀적으로 펼치는 로직을 추가해야 함. `MAX_EXPANDED_BLOCKS = 4096` 캡도 같은 파일에 있어 규모를 키울 때 함께 조정.

**v1에는 포함 안 함** — 오두막~중간 집 규모(AIBot 기본 캡 안쪽)부터 검증하고, 확장은 그 다음 단계로 미룸([00-overview.md](00-overview.md)의 열린 결정 사항 3번 참고).

---

## 조사 완료 — 이제 미확인 파일 없음
`ToolRegistry.java`(1264줄), `ChatToolCall.java`/`ChatMessage.java`/`ChatResponse.java`, `AsyncDecisionExecutor.java`, `GoalPlanner.java`(build 관련 부분), `AIBotConfig.java` 전부 확인 완료. 세 조각(위 1~3번) 모두 정확한 통합 지점·계약·기존 패턴이 확정됨 — 실제 착수 시 막힐 만한 미지수는 남아있지 않음(단, `GoalPlanner.java`의 `ensureBuild()` 전체와 `craft`/`gather` 계열 재료 확보 로직은 build 호출부만 확인했고 전체 정독은 안 함 — 필요시 착수 단계에서 마저 확인).

## 요약 표 — 포크 후 파일 단위 작업 목록
| 파일 | 작업 |
|---|---|
| `brain/LlmApiClient.java` (신규) | `ChatResponse chat(List<ChatMessage>, List<ToolDefinition>) throws Exception` 인터페이스 추출 |
| `brain/DeepSeekApiClient.java` | `implements LlmApiClient` 한 줄 추가 (그대로 유지, 선택적 폴백으로 남겨둘지는 열린 결정 사항 1번) |
| `brain/AnthropicApiClient.java` (신규) | `AgentCraft`의 `AnthropicProvider.java` 패턴 이식, `LlmApiClient` 구현 |
| `brain/AsyncDecisionExecutor.java` | 필드 타입 `DeepSeekApiClient` → `LlmApiClient` |
| `brain/BrainCoordinator.java` | 50번째 줄 생성 분기 (config 기반으로 Anthropic/DeepSeek 선택) |
| `brain/ToolRegistry.java` | 새 tool `design_and_build_structure` 등록 (`build_house` 옆에 추가) |
| `AIBotConfig.java` | `Anthropic` record + `withAnthropic()`, env key 폴백 추가 (`DeepSeek` record 패턴 그대로) |
| `task/BlueprintLoader.java` | (v1 이후) `repeat` 계열 Op 확장, `MAX_EXPANDED_BLOCKS` 조정 |

`Goal.java`, `GoalPlanner.java`, `GoalExecutor.java`, `task/BuildTask.java`, `task/BuildAction`(정확히는 `action/BuildAction.java`), `goal/StructureVerifier.java`는 **전혀 수정 불필요**.
