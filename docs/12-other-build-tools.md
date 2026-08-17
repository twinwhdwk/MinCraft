# 그 외 "텍스트 → 건축" 도구들 — 대부분 "즉시 생성" 방식 (대조군)

`AIBot`([11-aibot-mc-aiplayer.md](11-aibot-mc-aiplayer.md))을 찾기 전, "채팅으로 설명하면 지어주는" 컨셉을 검색해서 나온 나머지 프로젝트들. **이 카테고리 대부분이 "봇이 실제로 움직이며 짓는" 게 아니라 순간적으로/오프라인으로 구조물을 생성**한다는 걸 확인했다는 점 자체가 의미 있는 조사 결과 — AIBot이 왜 특별한지 대조해서 보여줌.

## 실제 소스를 열어본 것 — 둘 다 "즉시 배치"로 확인됨

### MinecraftGPT (phazejeff) — Fabric 모드, `/build [prompt]`
- ⭐27 · GPLv3 · Fabric, ChatGPT(GPT-3.5/4) 사용
- `Build.java`를 열어보면 `world.setBlockState(pos, blockState)`를 블록 목록에 대해 그냥 for문으로 즉시 순회 호출 — 페이싱/딜레이 없음, 순간적으로 전체 구조물이 나타남. `fill` 속성으로 직육면체 영역을 통째로 채우는 축약 스키마는 있음(우리 `Op` 개념과 유사하되 훨씬 단순).
- 재밌는 UX: 건축 후 그 프롬프트 이름이 붙은 아이템을 플레이어에게 지급, 그 아이템을 들고 `/edit [prompt]`하면 이전 대화 맥락을 이어서 방금 지은 걸 수정할 수 있음 — "같은 건물을 계속 대화로 다듬기" 기능은 참고할 만한 아이디어.

### text-to-minecraft (ryyHardy) — Mineflayer 데스크톱 앱, `봇이름: build "prompt"`
- ⭐2 · 라이선스 없음 · Mineflayer + Gemini
- `BotAPI.placeBlock()`이 `bot.chat('/setblock ~x ~y ~z block')`을 그대로 호출 — 즉 봇이 직접 블록을 놓는 게 아니라 **자기 자신 기준 상대좌표로 `/setblock` 치트 명령을 순간적으로 연발**하는 방식(그래서 "Allow Cheats: On" 필수). AI가 생성한 JS 코드를 Node.js `vm` 모듈로 **샌드박스 실행**하되, 그 코드가 호출할 수 있는 API를 `placeBlock` 하나로 극도로 좁혀놓은 점은 흥미로움 — Voyager처럼 완전 자유로운 Mineflayer API 접근이 아니라, "코드를 쓰게는 하되 할 수 있는 일을 하나로 제한"하는 중간 지점의 안전장치.
- `come`(플레이어에게 오기), `where` 같은 명령은 실제 pathfinder로 진짜 이동함 — 즉 "이동"은 진짜인데 "건축"만 치트 명령으로 순간 처리하는 비대칭 구조.

## 소스까지는 안 본 것 — 라이브 봇이 아니라 "스키매틱 생성기" 카테고리
이름만 확인, 구조는 대체로 비슷할 것으로 추정(직접 조사 안 함):
- **BlockGPT** (blockgpt.ai) — 프롬프트 → `.schem`/`.litematic`/`.schematic` 파일 생성, WorldEdit/Litematica로 불러와야 함. 게임 내 봇 자체가 없음.
- **BuilderGPT**(CyniaAI), **minecraft-buildergpt**(mk-pmb) — 역시 `.schem`/`.mcfunction` 파일이나 명령을 생성하는 오프라인 도구.
- **Structmatic** — 문장이나 참고 이미지를 3D 모델로 만들고 블록에 매칭해 스키매틱으로 변환.
- **AI Builder**(SpigotMC) — Spigot 플러그인, Gemini 기반. 설명상 "생성 + 수정 + 잡담"까지 되는 것으로 보이나 순간 생성인지 점진적 배치인지는 확인 안 함.

이 카테고리는 우리 목표(봇이 눈에 보이게 직접 짓는 것)와는 다른 문제(오프라인 구조물 설계 → 사람이 WorldEdit로 붙여넣기)를 풀고 있어 참고 우선순위가 낮음.

## 참고: GDMC (Generative Design in Minecraft) — 학술 대회
2018년부터 이어진 절차적 정착지 생성 학술 대회([arxiv:1803.09853](https://arxiv.org/abs/1803.09853)). MCEdit 기반 프레임워크 위에서 "주어진 미지의 지형에 어울리는 정착지를 만드는 알고리즘"을 평가(지형 적응성, 기능성, 미학 등 기준). LLM 이전 시대의 절차적 생성(PCG) 연구가 주류라 우리의 "LLM 기반 실시간 대화형 건축"과는 접근이 다르지만, "지형에 어울리게 짓는다"는 평가 기준 자체는 우리가 나중에 "봇이 지형을 고려해서 짓는지"를 판단할 때 참고할 개념적 틀은 될 수 있음. 깊게 조사 안 함.

## 결론
이번 조사로 "텍스트 → 마인크래프트 건축"이라는 아이디어 자체는 이미 여러 번 시도됐지만, **"실제 플레이어처럼 현장에 걸어가서 사거리 안에서 블록을 하나씩 놓는" 방식으로 구현한 건 AIBot이 사실상 유일**하다는 게 확인됨. 나머지는 전부 순간 생성(치트/직접 setBlockState) 아니면 오프라인 스키매틱 생성기.
