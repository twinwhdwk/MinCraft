# Mindcraft — Crafting minds for Minecraft with LLMs and Mineflayer

- **저장소**: https://github.com/mindcraft-bots/mindcraft
- **스타**: 5,648 · **라이선스**: MIT · **활성도**: 매우 활발(오늘도 갱신됨, Trendshift 등재)
- **방식**: 경로 A — 외부 Mineflayer 봇 (Node.js)

## 한 줄 요약
Mineflayer 위에 다양한 LLM provider(OpenAI/Gemini/Anthropic/xAI/DeepSeek/Ollama 로컬 모델 등 15개 이상)를 붙여 자연어로 봇을 조종하는, 현재 가장 큰/활발한 Minecraft-LLM 오픈소스 프로젝트 중 하나.

## 요구사항 및 설치
- Minecraft Java Edition (최대 v1.21.11 지원, v1.21.6 권장)
- Node.js v18/v20 LTS (v24+는 네이티브 의존성 문제 가능성 있다고 경고)
- 지원 provider 중 최소 하나의 API 키 — `keys.json`에 설정, `ANTHROPIC_API_KEY`도 지원됨
- 봇을 붙일 월드를 "LAN에 공개"(포트 55916) 하는 방식으로 로컬 서버에 접속 (온라인 서버 접속 시 정식 마이크로소프트 계정 필요)
- 로컬 모델도 지원: 자체 파인튜닝한 `sweaterdog/andy-4` 계열 모델을 Ollama로 구동 가능

## 설정 구조
- `settings.js` — 프로젝트 전역 설정
- `andy.json` 같은 프로필 파일 — 봇 이름, 모델(`model: "gemini-2.5-pro"` 같은 필드), 프롬프트를 개별 정의. **봇 이름이 실제 마인크래프트 프로필 이름과 정확히 일치해야 함**(아니면 봇이 자기 자신에게 말을 거는 버그 발생) — 이런 사소하지만 실무적인 함정이 README에 명시돼 있어 참고할 만함.
- `MineCollab`이라는 별도 벤치마크/태스크 세트도 제공(다중 에이전트 협업 과제 평가용) — 우리의 "봇들과 함께 마을 꾸미기"라는 멀티 에이전트 협업 목표와 관련성 높음, 나중에 참고할 것.

## ⚠️ 보안 경고 (README 최상단, 그대로 인용)
> **Do not connect this bot to public servers with coding enabled.** This project allows an LLM to write/execute code on your computer. The code is sandboxed, but still vulnerable to injection attacks. Code writing is disabled by default.

즉 Mindcraft는 기본적으로 "LLM이 자유 코드를 작성해 실행"하는 기능을 갖고 있고(Voyager와 유사한 코드-생성 스킬 방식으로 추정), 이게 꺼진 상태가 기본값이며 공개 서버에서 켜면 인젝션 공격에 취약하다고 스스로 경고함.

## 코드 상세 조사 (실제 소스 열람 결과, develop 브랜치)

### 기본 행동 방식은 Voyager와 다름 — "이름 붙은 명령 카탈로그"가 먼저, 코드 생성은 opt-in 탈출구
`src/agent/commands/actions.js`에 정의된 `actionsList`를 실제로 열어보면 `!goToPlayer`, `!followPlayer`, `!collectBlocks`, `!craftRecipe`, `!placeHere`, `!attack`, `!goal`, `!startConversation` 등 **40개 정도의 이름 붙은 명령**이 있고, Claude는 이 중 하나를 `!명령어(인자)` 형식으로 호출하는 식으로 동작함. **자유 코드 생성(`!newAction`)은 이 목록의 항목 중 하나일 뿐이고, 심지어 기본적으로 꺼져 있음**(`settings.allow_insecure_coding`이 `false`가 아니면 "newAction not allowed!"라고 거부). README 최상단의 보안 경고([00-overview.md](00-overview.md) 참고)가 가리키는 게 바로 이 `!newAction` 탈출구임 — **평상시 동작은 우리가 원래 계획했던 "구조화된 명령 카탈로그" 방식과 훨씬 가깝고, Voyager처럼 매번 코드를 생성하는 게 기본이 아님.** 이 점에서 Voyager보다 Mindcraft 쪽이 우리 목표(안전하고 예측 가능한 액션 실행)에 더 가까운 참고 대상.

### `src/agent/npc/construction/*.json` — 우리가 찾던 "구조물 템플릿 라이브러리"가 이미 존재함
`large_house.json` 등의 파일을 열어보면 건물이 **`blocks[y][z][x]` 3차원 배열에 블록 이름 문자열(빈 문자열은 "이 칸은 건드리지 않음")**로 정의돼 있고, `offset` 필드로 Y축 기준점을 지정함(지하 기초부터 시작하는 경우 음수). 예: `large_house.json`은 14층(y) × 최대 14×11(z×x) 배열로, 1층은 통나무 기초, 중간층은 판자 벽+유리창+횃불+책장+화로+작업대+침대+상자, 지붕은 통나무 프레임 — **우리가 계획했던 "절차적으로 생성하는 소규모 템플릿"이 아니라 손으로 설계한 완성형 3D 배열**을 그대로 데이터로 저장하는 방식. 우리 계획(코드로 절차 생성)보다 이 방식(데이터로 명시)이 오히려 더 단순하고 디버깅하기 쉬울 수 있음 — Claude에게 "이 3D 배열 형식으로 직접 건물을 설계해줘"라고 요청하는 것도 가능한 대안 설계로 검토할 가치가 있음.
- `BuildGoal.executeNext()`(`src/agent/npc/build_goal.js`)가 이 배열을 순회하며: 현재 블록이 목표와 다르면(`blockSatisfied` 체크) 먼저 부수고, 목표가 air가 아니면 **인벤토리에 그 블록이 있는지 확인 후 있으면 배치, 없으면 `missing` 목록에 추가**. `missing` 목록은 상위 `NPCContoller.executeGoal()`에서 "이 재료부터 모아와" 라는 새 하위 목표(`temp_goals`)로 자동 변환됨 — **AgentCraft의 `BuildStructureTool`과 완전히 같은 "인벤토리 소모형" 설계를 독립적으로 재발명**했음이 확인됨. 서로 다른 두 프로젝트가 같은 결론에 도달했다는 건 이 설계가 "자연스러운 기본값"이라는 신호 — 우리도 특별한 이유가 없다면 이쪽을 기본으로 채택하는 게 안전.
- `rotateXZ(x, z, orientation, sizex, sizez)`로 0/90/180/270도 회전을 지원 — 우리 계획의 "회전 지원" 요구사항과 정확히 같은 기능이 실전에 있음, 좌표 회전 공식 자체를 그대로 참고 가능.
- `getBuildingDoor()`는 배열 안에서 이름에 `"door"`가 포함된 블록을 찾아 그 위치를 문으로 인식하고, 봇이 건물에 들어가고 나갈 때 실제로 문을 열고 지나가게(`skills.useDoor`) 함 — 템플릿 안에 "문"이라는 의미론적 태그가 블록 이름만으로 암묵적으로 인코딩돼 있는 실용적인 트릭.
- 이 건축 시스템은 **일반 대화형 에이전트의 `!명령어` 목록에는 없고**, `NPCContoller`라는 별도 "마을 주민 NPC" 서브시스템에서만 쓰임 — `bot.on('idle', ...)` 이벤트로 5초 대기 후 자동으로 다음 목표(`!goal`로 설정된 것)를 추구하는 자율 루프. 즉 Mindcraft에서도 "플레이어가 채팅으로 직접 건축을 지시"하는 기능과 "미리 설계된 건물을 자율적으로 짓는 마을 주민 AI"는 서로 다른 코드 경로임 — 우리가 원하는 "플레이어가 지시 → 봇이 그 자리에 맞춤 건축"은 사실 이 두 프로젝트(AgentCraft·Mindcraft) 중 어느 쪽에도 정확히 없고, 우리가 새로 조합해야 하는 조합이라는 걸 확인시켜줌.

### `src/models/claude.js` — 공식 Anthropic SDK를 그대로 사용, 순수 텍스트 응답
공식 `@anthropic-ai/sdk`로 `anthropic.messages.create({model, system, messages, ...params})`를 호출하고 응답의 첫 `text` 콘텐츠 블록만 꺼내 씀 — **네이티브 tool-use는 전혀 쓰지 않음.** 즉 Mindcraft의 액션 디스패치(`!명령어(인자)` 파싱)는 API 레벨 tool-calling이 아니라 **응답 텍스트를 자체 파서로 긁어서** 명령을 추출하는 방식으로 추정됨(AgentCraft의 CLI 경로와 유사한 텍스트 컨벤션). 기본 모델 폴백은 `"claude-sonnet-4-6"`. 에러 처리는 이미지 미지원 모델 감지 정도만 하고 나머지는 뭉뚱그려 "My brain disconnected, try again." — 우리 계획의 정교한 에러 분기(rate limit/5xx/timeout 구분)보다 훨씬 단순함, 참고보다는 반면교사에 가까움.

## 우리 프로젝트에 대한 시사점
- **Provider 추상화 설계의 좋은 참고 대상** — `model` 필드 하나로 15개+ provider를 교체 가능하게 만든 구조. 우리가 Claude 전용으로 갈 계획이지만, 나중에 로컬 Ollama 폴백이나 비용 절감용 다른 provider를 붙일 가능성을 열어두고 싶다면 이 패턴을 참고.
- **보안 원칙 재확인**: "LLM이 코드를 직접 실행"하는 방식은 강력하지만 인젝션 위험이 실존함. 우리 설계(강제 tool-use로 JSON 구조화 계획만 받고, 서버 쪽에서 화이트리스트/클램프 검증 후 실행)가 이 리스크를 원천 차단하는 더 안전한 방향이라는 근거가 됨.
- **멀티 에이전트 협업(MineCollab)** — "봇들과 함께 마을을 꾸미는" 것이 여러 봇의 협업까지 포함한다면, 이 프로젝트의 다중 에이전트 벤치마크/코디네이션 코드를 나중에 深掘り할 가치가 있음.
- 경로 A(외부 봇) 전제라 경로 B를 택하면 코드 재사용은 어렵지만, **자연어 지시 → 행동 매핑 프롬프트 설계**와 **프로필/성격 시스템** 아이디어는 그대로 옮겨올 수 있음.
