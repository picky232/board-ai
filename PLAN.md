# AI 게시판 도우미 기획서

게시판에 RAG, MCP, Agent를 붙여 글 검색·요약·작성 점검을 돕는 웹 서비스.

## 기술 스택

| 영역 | 선택 | 이유 |
|---|---|---|
| 백엔드 | Java 21, Spring Boot 4.2, Gradle 멀티모듈 | 규칙을 한 곳(core)에 두고 REST와 MCP가 함께 씀 |
| DB | PostgreSQL 17 + pgvector | 글(원본)과 벡터(검색 색인)를 한 DB에서 관리 |
| 스키마 | Flyway | 스키마 변경을 번호 붙은 SQL로 기록 |
| AI | Gemini API (`gemini-embedding-001` 1536차원, 채팅 모델) | HTTP로 직접 호출. 키는 서버 환경변수에만 |
| 프론트 | Next.js 16, React 19, TypeScript, Tailwind | `/api`는 백엔드로 프록시 |
| 로컬 실행 | Docker Compose (`pgvector/pgvector:pg17`) | |
| 배포 (예정) | AWS ECS Fargate, RDS, Secrets Manager | |

## 모듈 구조

```
board-core   게시판 규칙 (글, 댓글, 태그)
rag-core     청킹, 임베딩, 벡터 검색, 색인
mcp-server   MCP 도구 (AI 에이전트용 입구)
ai-agent     요청 분류, 도구 반복 실행
api-server   REST API (사람용 입구), seed
frontend     목록, 상세, 작성, AI 도우미 버튼
```

## 필수 기능

**화면**
- 목록, 상세(AI 요약 버튼), 작성(AI로 점검 버튼)
- AI 도우미: 별도 페이지 없이 오른쪽 아래 원형 버튼으로 여는 패널

**API**
- `GET/POST /api/posts`, `GET /api/posts/{id}`, `POST /api/posts/{id}/comments`
- `POST /api/rag/ask`: 질문 → 관련 글 검색 → 근거와 함께 답변
- `POST /api/agent/run`: 요청 분류 → 도구 실행 → 결과

**RAG**
- 글을 500자 조각(100자 겹침)으로 나눠 임베딩 후 저장
- 질문과 코사인 거리가 가까운 조각 k개 검색
- 거리가 기준보다 멀면 "근거 부족"으로 답하고 지어내지 않음
- 게시판과 관계없는 질문은 친절한 말투로 안내 (guard)

**MCP**
- 도구 3개 이상 (예: 글 검색, 글 조회, 요약)
- 입력 검증, 오류 응답, 호출 로그

**Agent**
- 요청 유형 4개 이상 분류
- 최대 반복 횟수, 같은 도구·같은 인자 반복 금지
- 도구 실패 보고, 사용한 도구 목록, 실행 로그 저장

**통합 시나리오**
- 작성 화면 "AI로 점검" → 비슷한 글 검색 → MCP로 글 조회 → 중복 판단, 제목 개선안, 태그 추천, 사용한 도구 표시

**데이터와 문서**
- seed 글 30개 이상 (가짜 작성자, 개인정보 없음)
- 테스트 질문 5개와 결과, README

## 일정

| 날 | 내용 | 상태 |
|---|---|---|
| Day 1 | 게시판 CRUD, seed, 화면 | 완료 |
| Day 2 | 청킹, 임베딩, pgvector 색인, 검색 | 완료 |
| Day 3 | `/api/rag/ask`, 근거 부족 기준, guard, AI 버튼 연결 | 완료 (AI 요약 포함) |
| Day 4 | MCP 서버와 도구 7개, 중복 판정, 태그 추천·초안 | 완료 (2026-12-16 실행 확인, 커밋 전) |
| Day 5 | Agent, AI로 점검, 테스트 질문 5개, README | 구현 (커밋 전, 테스트 질문 3개 미실행) |
| 이후 | AWS 배포 | |

## Day 5 설계 (2026-12-16 구현)

**에이전트가 도구를 부르는 방법: (c) 진짜 MCP 클라이언트로 결정**
- ai-agent는 MCP 클라이언트(호스트)다. 모델이 도구와 인자를 고르면, 에이전트가 `/mcp`로 호출한다. Claude Desktop 같은 외부 에이전트와 같은 입구를 쓴다
- 고려한 대안: (a) core 서비스 직접 호출, (b) 같은 프로세스에서 `ToolRunner` 경유. 둘 다 프로토콜을 거치지 않아 "MCP로 조회"가 아니다
- 챙길 것: 서버가 다 뜨기 전에 자기 `/mcp`에 연결하지 않게 첫 호출 때 연결, `MCP_TOKEN`이 있으면 Bearer 헤더, Spring AI MCP 클라이언트 의존성

**모델: 역할별로 둘로 나눈다 (결정)**
| 역할 | 쓰는 곳 | 모델 | thinkingLevel | 실패하면 |
|---|---|---|---|---|
| fast | 답변·요약 스트리밍 (`stream`) | `gemini-3.1-flash-lite` (실측 완료) | minimal | 503 안내 (지금과 같음) |
| reasoning | 분류, 태그 추천, 초안, 에이전트 루프 (`generateJson`) | `gemini-3.5-flash` | low | 실패하면(503·타임아웃·한도) 같은 모델 재시도 없이 바로 fast 모델(thinkingLevel low)로 대체 |
- 3.5-flash를 고른 이유: 태그 품질 확인됨, flash-lite와 한도를 따로 쓴다
- 덜 붐비는 시간대에 다시 재서 평소에도 20초 안팎이면 reasoning을 flash-lite(low)로 바꾼다(설정 한 줄)
- 응답에 실제로 쓴 모델을 남겨(실행 로그) 대체가 얼마나 자주 일어나는지 본다 (미구현: 지금은 서버 로그 WARN으로만 보인다)

2026-12-15 실측(태그 추천과 같은 프롬프트·스키마, thinkingLevel low, 순서대로 호출):
- `gemini-3.5-flash` 3회: 37.0초, 13.4초, 29.9초. 첫 응답이 끝 직전에 와서 생각이 아니라 대기로 보인다(생각 토큰 0). 태그는 3회 모두 기존 태그 5개로 정확
- `gemini-3.8-flash` 2회: 60초, 120초 안에 응답 없음
- 둘 다 읽기 타임아웃 20초를 넘어 지금 설정으로는 실패한다. 시간대에 따라 다를 수 있어 표본이 작다
- 이어서 `gemini-3.1-flash-lite`(low) 3회: 35.4초, 2.6초, HTTP 503("high demand"). 생각 토큰 약 115개, 태그는 기존 태그 5개로 정확
- `gemini-2.5-flash`: HTTP 404("새 사용자에게 더 이상 제공하지 않음"). 모델 목록 API에는 나오지만 쓸 수 없다
- 결론: 이 시간대는 Gemini 쪽이 붐벼서(503) 모델 간 속도 비교가 안 된다. 어떤 모델이든 느림·503에 대비해야 한다
  - reasoning이 실패하면 fast 모델로 대체한다. 사용자가 기다리고 있어서 붐비는 같은 모델을 다시 부르지 않는다
  - 생각 토큰이 maxOutputTokens에 포함되는지 문서로 확인한다. 포함되면 thinkingLevel을 올릴 때 출력 한도도 같이 늘린다
- 설정 키를 `app.gemini.fast-model`, `app.gemini.reasoning-model`로 나눈다
- Gemini 한도는 모델별로 따로 걸리므로 `GeminiChatClient`에서 모델별로 센다(`app.gemini.per-model-per-minute`). `ToolRunner`의 서버 전체 제한은 MCP 남용 방지로 그대로 둔다(임베딩만 쓰는 detect_duplicate도 막아 준다)
- 사람별 공정성은 기존 `RateLimitInterceptor`(접속 주소별)가 계속 맡는다
- 읽기 타임아웃 20초 → 30초. 에이전트의 MCP 클라이언트는 도구당 90초까지 기다린다(reasoning 실패 후 대체까지)

**루프**: "AI로 점검"은 유형이 정해져 있어 코드가 정한 순서로 돌린다(detect_duplicate → get_post, 이와 동시에 suggest_tags·create_post_draft). 자유 질문만 `generateJson`으로 "다음 행동"을 받는 작은 루프(모델 차례 최대 4번, 마지막 차례는 답만, 도구+정규화한 인자가 같으면 중단)
- 구현 후 실측(2026-12-16 새벽): 점검 9.5초(태그·초안을 동시에 불러 둘 중 긴 쪽만 기다림), 자유 질문 1개 50초(reasoning 2회). 루프가 느린 것이 다음 과제

**요청 유형**: 찾기(search_posts), 읽기·요약(get_post, summarize_thread), 질문(ask_board), 작성 점검(점검 도구 3개), 범위 밖(QuestionGuard·SmallTalk 재사용)

**Gemini 호출 수**: 점검 1회에 AI 도구 3번(임베딩 1 + 채팅 2). 서버 전체 분당 20회면 약 6회/분. `/api/agent/`를 `RateLimitInterceptor`의 ai 버킷에 넣는다

**인젝션**: 쓰기 도구 없음 유지. 루프 프롬프트에 글 본문이 들어가면 랜덤 태그로 감싼다(`INJECTION_GUARD`를 rag-core 공개 도우미로 옮겨 같이 쓴다)

**실행 로그**: `V5__create_agent_runs.sql` 한 테이블, 단계는 jsonb 배열(도구, 인자, 성공 여부, 오류, 걸린 시간)

**응답·화면**: 한 번에 JSON으로 응답. 작성 화면 "AI로 점검" 버튼을 켜고 판정, 비슷한 글 링크, 제목 개선안, 추천 태그, 사용한 도구를 보여 준다. AI 도우미 위젯은 `/api/agent/run`으로 바꾸고 유형별로 다르게 그린다(찾기: 글 목록, 요약: 원글 링크+요약, 글쓰기 도움: 제목·구성·태그 카드, 질문: 답+참고한 글, 범위 밖: 안내). 대신 위젯 답이 글자 단위로 흘러나오지 않는다

**착수 전**: Day 4 코드를 빌드하고 Gemini를 안 쓰는 도구(get_post, search_posts)를 한 번 호출해 확인. 테스트 질문 5개는 Gemini를 쓰므로 돌리기 전에 비용을 묻는다

## 원칙
- API 키는 서버 환경변수(`.env`, 운영은 Secrets Manager)에만 둠. 커밋 금지
- `post_chunks`는 언제든 다시 만들 수 있는 색인. 원본은 `posts`
- 외부 AI가 실패하면 503과 친절한 안내, 글 저장 같은 핵심 기능은 계속 동작
