# Claudecraft — ⚠️ 참고 시 주의 필요

- **저장소**: https://github.com/louz514/Claudecraft
- **스타**: 14 · **라이선스**: MIT · **활성도**: 2026-02 생성, 2026-08 최근 갱신(활발)
- **방식**: 경로 A — Mineflayer 기반 멀티 에이전트, Paper 서버 사용

## 한 줄 요약
"완전한 자유의지"를 가진 3개의 Claude 기반 에이전트(Explorer/Builder/Adventurer)가 마인크래프트 안에서 탐험·건축·채굴·협업하며 24/7 라이브 스트리밍되는 실험 프로젝트.

## ⚠️ 왜 주의가 필요한가
README 상단부터 **Solana 암호화폐 토큰($CRAFT)**, pump.fun 발행 주소, "1v1 게임에 $CRAFT나 SOL을 베팅"하는 도박성 기능(`!wager`, `!games`, `!join` 명령)이 프로젝트의 핵심 설명에 섞여 있음. 순수 기술 프로젝트가 아니라 **암호화폐 토큰 홍보/도박 요소가 결합된 프로젝트**로, 코드 신뢰도·유지보수 동기(토큰 가격 방어용일 가능성)를 의심할 근거가 있음. **코드를 그대로 가져다 쓰는 것은 권장하지 않음.**

## 그래도 참고할 만한 부분 — 아키텍처 다이어그램만
README의 시스템 다이어그램은 다음과 같이 계층을 분리함:
```
Claude Explorer / Builder / Adventurer  (개별 에이전트, 성격 프로필)
        ↓
Autonomous Agent Core
  - Decision Engine (Claude API 직접 호출)
  - Memory System (에이전트당 500개+ 기억)
  - World Memory (에이전트 간 공유되는 발견 정보)
  - Failure Learning (실패 패턴 인식/회피)
        ↓
Minecraft Interface
  - Mineflayer Bot Control
  - Pathfinding & Navigation
  - Building & Mining Actions
```
- **개별 기억(Memory)과 공유 기억(World Memory)을 분리**하는 아이디어는 "여러 봇이 협업해서 마을을 꾸민다"는 우리 목표에 유효한 개념 — 한 봇이 "여기 이미 화단을 만들었다"는 사실을 다른 봇도 알아야 중복 작업/충돌을 피할 수 있음.
- **Failure Learning**(실패 패턴을 기억해 반복하지 않음)은 Voyager의 반복적 프롬프팅과 비슷한 개념 — 별도 프로젝트에서도 같은 아이디어가 재발명될 만큼 유효하다는 방증.

## 우리 프로젝트에 대한 시사점
- **코드 재사용 금지, 아키텍처 다이어그램만 참고.** 특히 실제 서비스에 결제/토큰/베팅 기능이 얽힌 코드베이스에서 어떤 클래스도 그대로 가져오지 말 것 — 라이선스가 MIT라도 코드 품질과 의도(토큰 프로모션 목적일 가능성)를 신뢰하기 어려움.
- 개인 기억(per-agent) vs 공유 기억(world-shared) 분리, 실패 학습이라는 **개념** 두 가지만 챙기고 나머지는 무시.
