# Claude API 연결 방법 + "클로드만 되나?" 조사

## 1. Java에서 Claude API에 연결하는 실제 방법

**엔드포인트**: `POST https://api.anthropic.com/v1/messages` — Claude의 모든 기능(일반 대화, tool-use, 스트리밍, 구조화 출력)이 이 단일 엔드포인트를 통함.

**인증 헤더 3개**(REST 호출 시 필수):
```
Content-Type: application/json
x-api-key: <ANTHROPIC_API_KEY>
anthropic-version: 2023-06-01
```
공식 SDK(`com.anthropic:anthropic-java`)를 쓰면 이 헤더들을 직접 안 넣어도 됨 — `AnthropicOkHttpClient.fromEnv()`가 환경변수 `ANTHROPIC_API_KEY`를 읽어서 자동 처리. AgentCraft의 `AnthropicProvider.java`처럼 SDK 없이 raw `HttpClient`로 직접 짤 경우엔 이 3개 헤더를 수동으로 붙여야 함.

**모델 ID**(2026-08-17 기준 최신): `claude-opus-4-8`(가장 강력), `claude-sonnet-5`(속도/성능 균형), `claude-haiku-4-5`(가장 빠르고 저렴 — 우리 기본값으로 골랐던 모델). 우리 봇처럼 "작업당 1회 호출"하는 이벤트 기반 사용 패턴엔 haiku나 sonnet이 적당하고, 성당처럼 복잡한 구조물 설계엔 opus가 더 나은 결과를 낼 가능성이 높음 — [14-aibot-fork-plan.md](14-aibot-fork-plan.md)에 계획한 대로 설정 파일에서 모델을 고를 수 있게 하면 됨.

**Tool-use 요청/응답 JSON 모양** (핵심 부분):
```json
// 요청
{
  "model": "claude-opus-4-8",
  "max_tokens": 16000,
  "tools": [{
    "name": "design_and_build_structure",
    "description": "...",
    "input_schema": { "type": "object", "properties": {...}, "required": [...] }
  }],
  "messages": [{"role": "user", "content": "성당 지어줘"}]
}
```
```json
// 응답 (Claude가 tool을 쓰기로 결정한 경우)
{
  "stop_reason": "tool_use",
  "content": [
    {"type": "text", "text": "성당을 설계해볼게요."},
    {"type": "tool_use", "id": "toolu_abc123", "name": "design_and_build_structure", "input": {...}}
  ]
}
```
tool 결과를 다시 보낼 땐 `role: "user"` 메시지 안에 `{"type": "tool_result", "tool_use_id": "toolu_abc123", "content": "..."}`를 넣어서 대화를 이어감. **Java 공식 SDK 사용 시**: `Tool.builder().name(...).description(...).inputSchema(...).build()`로 tool 정의, `client.messages().create(params)`로 호출, 응답의 `ContentBlock`을 순회하며 `.toolUse()`/`.text()`(`Optional<T>` 반환)로 분기.

## 2. 반드시 Claude만 되는가? — 아니오

**우리가 계획한 아키텍처(AIBot 포크, `LlmApiClient` 인터페이스로 provider 추출)가 정확히 이 질문에 "여러 provider가 가능하다"고 답하도록 설계돼 있음.** 실제로 확인한 근거:

### DeepSeek — 이미 그냥 됨 (코드 변경 0)
AIBot은 **기본값이 DeepSeek**이고, `DeepSeekApiClient.java`가 OpenAI 호환 Chat Completions 포맷(`messages[].role/content`, `tools[].function`, `finish_reason: "tool_calls"`)으로 이미 구현돼 있음. 우리가 `AnthropicApiClient`를 추가하는 것과 별개로, DeepSeek는 **포크한 순간부터 이미 동작함** — 아무것도 안 건드려도 됨.

### Claude — 우리가 새로 짤 것 (계획 완료)
[14-aibot-fork-plan.md](14-aibot-fork-plan.md)에서 이미 확정: `LlmApiClient` 인터페이스(`ChatResponse chat(List<ChatMessage>, List<ToolDefinition>)`) 하나를 뽑아내고, `AnthropicApiClient`가 이를 구현. Claude의 tool-use는 위 1번 섹션의 JSON 모양이고, `ToolDefinition.parametersSchema()`가 이미 표준 JSON Schema라 스키마 변환도 거의 필요 없음.

### Google Gemini — 되긴 하는데, 세 번째 별도 클라이언트가 또 필요함
Mindcraft의 `src/models/gemini.js`를 직접 열어 확인한 결과, Gemini는 **OpenAI 호환 포맷도, Claude Messages API 포맷도 아닌 완전히 다른 세 번째 wire format**을 씀:
```js
// Gemini 고유 포맷 — DeepSeek(OpenAI 호환)와도, Claude와도 다름
contents: [{ role: 'model' /* 'assistant' 아님! */, parts: [{ text: ... }] }]
```
`role` 값부터 다르고(`"assistant"`가 아니라 `"model"`), 메시지가 `content` 문자열이 아니라 `parts` 배열, 공식 SDK도 `@google/genai`라는 완전히 별개 패키지. 즉 **Gemini를 추가하려면 `AnthropicApiClient`와 마찬가지로 `GeminiApiClient`를 처음부터 새로 짜야 함** — DeepSeek처럼 "이미 있는 걸 재사용"할 수 없음. Tool-use(function calling) 자체는 Gemini도 지원하지만 스키마 형태가 또 다름.

## 3. 세 가지 wire format 비교 요약

| | DeepSeek (OpenAI 호환) | Claude | Gemini |
|---|---|---|---|
| 엔드포인트 | `/chat/completions` | `/v1/messages` | `generateContent` (SDK 내부) |
| 메시지 role | `system`/`user`/`assistant`/`tool` | `user`/`assistant` (system은 별도 최상위 필드) | `user`/`model` |
| 메시지 내용 | `content: string` | `content: string \| block[]` | `parts: [{text}]` |
| tool 정의 위치 | `tools[].function.{name,description,parameters}` | `tools[].{name,description,input_schema}` | SDK별 상이 |
| 완료 신호 | `finish_reason: "tool_calls"` | `stop_reason: "tool_use"` | SDK가 감싸서 제공 |
| AIBot 내 상태 | ✅ 이미 구현됨(`DeepSeekApiClient`) | 🔨 우리가 새로 작성(계획 완료) | 🔨 새로 작성 필요(원하면) |

## 결론
"클로드만 되냐"의 답은 **아니오** — 오히려 우리가 세운 포크 전략 자체가 "provider를 갈아끼울 수 있게" `LlmApiClient` 인터페이스로 분리하는 설계였고, DeepSeek는 이미 무료로 딸려오며, Gemini도 원한다면 세 번째 클라이언트를 추가하는 것만으로 가능함. 다만 **Claude 하나만 목표로 한다면 지금 계획(14번 문서)대로 `AnthropicApiClient` 하나만 작성하면 충분**하고, Gemini/DeepSeek 지원까지 미리 준비할 필요는 없음(필요해지면 그때 `LlmApiClient` 구현체를 하나 더 추가하면 되는 구조라 나중으로 미뤄도 비용이 적음).
